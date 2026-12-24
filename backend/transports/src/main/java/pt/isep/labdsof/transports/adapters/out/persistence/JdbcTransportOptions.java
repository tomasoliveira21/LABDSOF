package pt.isep.labdsof.transports.adapters.out.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pt.isep.labdsof.transports.application.TransportOptions;
import pt.isep.labdsof.transports.domain.BusRoute;
import pt.isep.labdsof.transports.domain.Departure;
import pt.isep.labdsof.transports.domain.EventStatus;
import pt.isep.labdsof.transports.domain.ListedOption;
import pt.isep.labdsof.transports.domain.OptionStatus;
import pt.isep.labdsof.transports.domain.ShuttleStatus;
import pt.isep.labdsof.transports.domain.StoredOption;
import pt.isep.labdsof.transports.domain.TransportMode;

/** The event's transport options in {@code transport_option} (specs US-41 D4 and US-37 D4, D6, D7; V1, V2). */
@Repository
class JdbcTransportOptions implements TransportOptions {

  private static final String EVENT_ID = "eventId";
  private static final String OPTION_ID = "optionId";
  private static final String VERSION = "version";

  private final JdbcClient jdbc;

  JdbcTransportOptions(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public Added addBusRoute(BusRoute route, List<UUID> stopPoiIds, int limit) {
    var open = openForWriting(route.eventId());
    if (open != null) {
      return open;
    }
    if (held(route.eventId(), TransportMode.ExternalBus) >= limit) {
      return Added.FULL;
    }
    var inserted = jdbc.sql("""
        INSERT INTO transport_option (option_id, event_id, mode, name, external_route, stop_poi_ids, version,
                                      created_at, last_updated_at, last_updated_by)
        VALUES (:optionId, :eventId, 'ExternalBus', :name, :route, :stops, 1, :at, :at, :by)
        ON CONFLICT (event_id, external_route) WHERE mode = 'ExternalBus' DO NOTHING
        """)
        .param(OPTION_ID, route.optionId())
        .param(EVENT_ID, route.eventId())
        .param("name", route.name())
        .param("route", route.externalRoute())
        .param("stops", stopPoiIds.toArray(UUID[]::new))
        .param("at", Timestamp.from(route.addedAt()))
        .param("by", route.addedBy())
        .update();
    return inserted == 1 ? Added.ADDED : Added.TAKEN;
  }

  @Override
  public Added addShuttle(StoredOption shuttle, UUID by, Instant at, int limit) {
    var open = openForWriting(shuttle.eventId());
    if (open != null) {
      return open;
    }
    if (held(shuttle.eventId(), TransportMode.Shuttle) >= limit) {
      return Added.FULL;
    }
    jdbc.sql("""
        INSERT INTO transport_option (option_id, event_id, mode, name, stop_poi_ids, version, created_at,
                                      last_updated_at, last_updated_by)
        VALUES (:optionId, :eventId, 'Shuttle', :name, :stops, 1, :at, :at, :by)
        """)
        .param(OPTION_ID, shuttle.optionId())
        .param(EVENT_ID, shuttle.eventId())
        .param("name", shuttle.name())
        .param("stops", shuttle.stopPoiIds().toArray(UUID[]::new))
        .param("at", Timestamp.from(at))
        .param("by", by)
        .update();
    insertDepartures(shuttle);
    return Added.ADDED;
  }

  @Override
  public Optional<StoredOption> find(UUID eventId, UUID optionId) {
    return jdbc.sql("""
        SELECT option_id, event_id, mode, name, external_route, stop_poi_ids, version, status, delay_minutes,
               status_note, status_changed_at
        FROM transport_option WHERE event_id = :eventId AND option_id = :optionId
        """)
        .param(EVENT_ID, eventId)
        .param(OPTION_ID, optionId)
        .query((rs, row) -> option(rs, departures(eventId, optionId)))
        .optional();
  }

  @Override
  public Optional<StoredOption> findForWriting(UUID eventId, UUID optionId) {
    lock(eventId); // Its own statement: the read after it sees what was committed while this one waited
    return find(eventId, optionId);
  }

  /** The version the caller read is {@code updated.version() - 1}: the row moves on only if it is still that one. */
  @Override
  public Write change(StoredOption updated, UUID by, Instant at) {
    var open = openForWriting(updated.eventId());
    if (open != null) {
      return open == Added.CLOSED ? Write.CLOSED : Write.EVENT_GONE;
    }
    var changed = jdbc.sql("""
        UPDATE transport_option
           SET name = :name, stop_poi_ids = :stops, version = :version, last_updated_at = :at, last_updated_by = :by,
               status = :status, delay_minutes = :delayMinutes, status_note = :note, status_changed_at = :changedAt,
               -- The change decided the status only if it moved it, as when it takes the last late departure (#331 D5)
               status_changed_by = CASE WHEN status = :status THEN status_changed_by ELSE :by END
         WHERE event_id = :eventId AND option_id = :optionId AND version = :readVersion
        """)
        .param("status", updated.status().status().name())
        .param("delayMinutes", updated.status().delayMinutes())
        .param("note", updated.status().note())
        .param("changedAt", timestamp(updated.status().changedAt()))
        .param("name", updated.name())
        .param("stops", updated.stopPoiIds().toArray(UUID[]::new))
        .param(VERSION, updated.version())
        .param("at", Timestamp.from(at))
        .param("by", by)
        .param(EVENT_ID, updated.eventId())
        .param(OPTION_ID, updated.optionId())
        .param("readVersion", updated.version() - 1)
        .update();
    if (changed == 0) {
      // Either the option is gone or another change got there first: the row itself says which
      return find(updated.eventId(), updated.optionId()).isPresent() ? Write.STALE : Write.GONE;
    }
    jdbc.sql("DELETE FROM transport_departure WHERE option_id = :optionId AND event_id = :eventId")
        .param(OPTION_ID, updated.optionId())
        .param(EVENT_ID, updated.eventId())
        .update();
    insertDepartures(updated); // Each with the delay it kept (#331 D7)
    return Write.DONE;
  }

  @Override
  public Write remove(UUID eventId, UUID optionId) {
    var open = openForWriting(eventId);
    if (open != null) {
      return open == Added.CLOSED ? Write.CLOSED : Write.EVENT_GONE;
    }
    // The departures go with it through the ON DELETE CASCADE of V1; the stops are Events' points (D7)
    var removed = jdbc.sql("DELETE FROM transport_option WHERE event_id = :eventId AND option_id = :optionId")
        .param(EVENT_ID, eventId)
        .param(OPTION_ID, optionId)
        .update();
    return removed == 1 ? Write.DONE : Write.GONE;
  }

  @Override
  public Write setStatus(StoredOption shuttle, UUID by, Instant at) {
    var open = openForWriting(shuttle.eventId());
    if (open != null) {
      return open == Added.CLOSED ? Write.CLOSED : Write.EVENT_GONE;
    }
    var status = shuttle.status();
    // D4 is guarded here and not only in the domain: a delay worked out from a read before this lock would overwrite a
    // cancellation committed in between with a 200. A clear (Scheduled, no minutes) is what may undo one.
    var delays = status.status() == ShuttleStatus.Delayed;
    var changed = jdbc.sql("""
        UPDATE transport_option
           SET status = :status, delay_minutes = :delayMinutes, status_note = :note, status_changed_at = :at,
               status_changed_by = :by
         WHERE event_id = :eventId AND option_id = :optionId AND mode = 'Shuttle'
           AND NOT (status = 'Cancelled' AND :delays)
        """)
        .param("status", status.status().name())
        .param("delayMinutes", status.delayMinutes())
        .param("note", status.note())
        .param("at", Timestamp.from(at))
        .param("by", by)
        .param(EVENT_ID, shuttle.eventId())
        .param(OPTION_ID, shuttle.optionId())
        .param("delays", delays)
        .update();
    if (changed == 0) {
      // The row itself says which: a cancellation that got there first, or no such shuttle at all
      return find(shuttle.eventId(), shuttle.optionId())
          .filter(stored -> stored.status().isCancelled())
          .map(stored -> Write.CANCELLED)
          .orElse(Write.GONE);
    }
    if (status.status() == ShuttleStatus.Cancelled) {
      // A cancelled shuttle keeps the expected times it had: nobody waits for it (US-38 D4)
      return Write.DONE;
    }
    writeExpectedTimes(shuttle);
    return Write.DONE;
  }

  /** Each departure's own delay, or none (#331 D1); destination and time are what tells two apart (US-37 D4). */
  private void writeExpectedTimes(StoredOption shuttle) {
    for (var departure : shuttle.departures()) {
      jdbc.sql("""
          UPDATE transport_departure SET expected_at = :expectedAt
           WHERE event_id = :eventId AND option_id = :optionId
             AND destination = :destination AND scheduled_at = :scheduledAt
          """)
          .param("expectedAt", timestamp(departure.expectedAt()))
          .param(EVENT_ID, shuttle.eventId())
          .param(OPTION_ID, shuttle.optionId())
          .param("destination", departure.destination())
          .param("scheduledAt", Timestamp.from(departure.scheduledAt()))
          .update();
    }
  }

  /** One row per departure, and one for an option that has none: the rows of an option come together. */
  @Override
  public List<ListedOption> list(UUID eventId) {
    return jdbc.sql("""
        SELECT o.option_id, o.event_id, o.mode, o.name, o.external_route, o.stop_poi_ids, o.version, o.status,
               o.delay_minutes, o.status_note, o.status_changed_at,
               GREATEST(o.last_updated_at, o.status_changed_at) AS updated_at, -- a null is ignored
               d.destination, d.scheduled_at, d.expected_at
        FROM transport_option o
        LEFT JOIN transport_departure d ON d.option_id = o.option_id AND d.event_id = o.event_id
        WHERE o.event_id = :eventId
        ORDER BY o.created_at, o.option_id, d.scheduled_at, d.destination
        """)
        .param(EVENT_ID, eventId)
        .query(JdbcTransportOptions::listed);
  }

  private static List<ListedOption> listed(ResultSet rs) throws SQLException {
    var listed = new ArrayList<ListedOption>();
    UUID current = null;
    List<Departure> departures = List.of();
    while (rs.next()) {
      var optionId = rs.getObject("option_id", UUID.class);
      if (!optionId.equals(current)) {
        current = optionId;
        departures = new ArrayList<>();
        listed.add(new ListedOption(option(rs, departures), rs.getTimestamp("updated_at").toInstant()));
      }
      if (rs.getTimestamp("scheduled_at") != null) {
        departures.add(departure(rs));
      }
    }
    return listed;
  }

  @Override
  public List<BusRoute> busRoutes(UUID eventId) {
    return jdbc.sql("""
        SELECT option_id, event_id, external_route, name, created_at, last_updated_by
        FROM transport_option WHERE event_id = :eventId AND mode = 'ExternalBus'
        ORDER BY created_at, option_id
        """)
        .param(EVENT_ID, eventId)
        .query(JdbcTransportOptions::route)
        .list();
  }

  /**
   * Serialises the writes of one event, so the limits hold for requests at the same time (US-41 D4), and reads its
   * status again under the lock: an {@code EventChanged} applied after the caller's access check still counts (D3).
   *
   * @return null when the event still takes writes, or the answer it refuses them with
   */
  private Added openForWriting(UUID eventId) {
    var status = lock(eventId);
    if (status.isEmpty() || EventStatus.Suspended.name().equals(status.get())) {
      return Added.GONE;
    }
    return EventStatus.Closed.name().equals(status.get()) ? Added.CLOSED : null;
  }

  /** Takes the event's lock, until the transaction ends, and reads its status under it; empty for an unknown event. */
  private Optional<String> lock(UUID eventId) {
    return jdbc.sql("SELECT status FROM event_copy WHERE event_id = :eventId FOR UPDATE")
        .param(EVENT_ID, eventId).query(String.class).optional();
  }

  private int held(UUID eventId, TransportMode mode) {
    return jdbc.sql("SELECT count(*) FROM transport_option WHERE event_id = :eventId AND mode = :mode")
        .param(EVENT_ID, eventId).param("mode", mode.name()).query(Integer.class).single();
  }

  private void insertDepartures(StoredOption option) {
    for (var departure : option.departures()) {
      jdbc.sql("""
          INSERT INTO transport_departure (departure_id, option_id, event_id, destination, scheduled_at, expected_at)
          VALUES (:departureId, :optionId, :eventId, :destination, :scheduledAt, :expectedAt)
          """)
          .param("departureId", UUID.randomUUID())
          .param(OPTION_ID, option.optionId())
          .param(EVENT_ID, option.eventId())
          .param("destination", departure.destination())
          .param("scheduledAt", Timestamp.from(departure.scheduledAt()))
          .param("expectedAt", timestamp(departure.expectedAt()))
          .update();
    }
  }

  private static Timestamp timestamp(Instant at) {
    return at == null ? null : Timestamp.from(at);
  }

  private static StoredOption option(ResultSet rs, List<Departure> departures) throws SQLException {
    var delayMinutes = rs.getObject("delay_minutes", Integer.class);
    var changedAt = Optional.ofNullable(rs.getTimestamp("status_changed_at")).map(Timestamp::toInstant).orElse(null);
    var status = new OptionStatus(ShuttleStatus.valueOf(rs.getString("status")), delayMinutes,
        rs.getString("status_note"), changedAt);
    return new StoredOption(rs.getObject("option_id", UUID.class), rs.getObject("event_id", UUID.class),
        TransportMode.valueOf(rs.getString("mode")), rs.getString("name"), rs.getString("external_route"),
        List.of((UUID[]) rs.getArray("stop_poi_ids").getArray()), departures, rs.getLong(VERSION), status);
  }

  private List<Departure> departures(UUID eventId, UUID optionId) {
    return jdbc.sql("""
        SELECT destination, scheduled_at, expected_at FROM transport_departure
        WHERE event_id = :eventId AND option_id = :optionId ORDER BY scheduled_at, destination
        """)
        .param(EVENT_ID, eventId)
        .param(OPTION_ID, optionId)
        .query((rs, row) -> departure(rs))
        .list();
  }

  private static Departure departure(ResultSet rs) throws SQLException {
    return new Departure(rs.getString("destination"), rs.getTimestamp("scheduled_at").toInstant(),
        Optional.ofNullable(rs.getTimestamp("expected_at")).map(Timestamp::toInstant).orElse(null));
  }

  private static BusRoute route(ResultSet rs, int row) throws SQLException {
    return new BusRoute(rs.getObject("option_id", UUID.class), rs.getObject("event_id", UUID.class),
        rs.getString("external_route"), rs.getString("name"), rs.getTimestamp("created_at").toInstant(),
        rs.getObject("last_updated_by", UUID.class));
  }
}
