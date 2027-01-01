package pt.isep.labdsof.events.adapters.out.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pt.isep.labdsof.events.application.EventSummaryView;
import pt.isep.labdsof.events.application.Events;
import pt.isep.labdsof.events.domain.DateRange;
import pt.isep.labdsof.events.domain.Event;
import pt.isep.labdsof.events.domain.EventStatus;

/**
 * The event table (spec #192 D3). The publish carries the status <em>and</em> the version it read, so the row it
 * changes is the draft the use case saw: without that, two publishes starting from the same read both commit and
 * publish two EventChanged carrying one version, and a consumer that applies only a strictly newer version keeps
 * whichever arrived first (US-11 D4, decision 3 of 21 November 2026). The one transition is therefore atomic, and
 * no event can end up with two join codes.
 */
@Repository
class JdbcEvents implements Events {

  private static final String EVENT_ID = "eventId";
  private static final String VERSION = "version";

  private final JdbcClient jdbc;

  JdbcEvents(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public Optional<Event> findById(UUID eventId) {
    return jdbc.sql("""
        SELECT event_id, name, organiser_name, start_date, end_date, description, status, previous_status,
               join_code, version
        FROM event WHERE event_id = :eventId
        """)
        .param(EVENT_ID, eventId)
        .query(JdbcEvents::event)
        .optional();
  }

  @Override
  public void insert(Event event, UUID actor, Instant at) {
    // The id is the use case's, so no key is contended and two creates never wait for each other (US-06)
    jdbc.sql("""
        INSERT INTO event (event_id, name, organiser_name, start_date, end_date, description, status, version,
                           created_at, created_by, updated_at, updated_by)
        VALUES (:eventId, :name, :organiser, :start, :end, :description, :status, :version, :at, :actor, :at,
                :actor)
        """)
        .param(EVENT_ID, event.eventId())
        .param("name", event.name())
        .param("organiser", event.organiserName())
        .param("start", event.dates().start())
        .param("end", event.dates().end())
        .param("description", event.description())
        .param("status", event.status().name())
        .param(VERSION, event.version())
        .param("at", Timestamp.from(at))
        .param("actor", actor)
        .update();
  }

  /**
   * The five fields §4.1 allows the FarolAdmin, newest first (US-07 AC-1). The EventAdmins are aggregated from
   * {@code membership_copy} — the only thing this service knows about memberships (ADR-006) — and only the
   * <em>active</em> ones count, so an event whose last EventAdmin was removed comes back with an empty array,
   * like one whose first has not been named yet (US-06 D12). A LEFT JOIN keeps such an event in the list.
   */
  @Override
  public List<EventSummaryView> summaries() {
    return jdbc.sql("""
        SELECT e.event_id, e.name, e.organiser_name, e.start_date, e.end_date, e.status,
               COALESCE(ARRAY_AGG(m.user_id ORDER BY m.user_id)
                        FILTER (WHERE m.user_id IS NOT NULL), '{}') AS event_admins
        FROM event e
        LEFT JOIN membership_copy m
               ON m.event_id = e.event_id AND m.role = 'EventAdmin' AND m.status = 'Active'
        GROUP BY e.event_id, e.name, e.organiser_name, e.start_date, e.end_date, e.status, e.created_at
        ORDER BY e.created_at DESC, e.event_id
        """)
        .query(JdbcEvents::summary)
        .list();
  }

  @Override
  public Write publish(Event event, UUID actor, Instant at) {
    // A join code already in the table (event_join_code_unique) lets the unique violation roll the transaction
    // back, publishing nothing: at 2⁻¹⁶⁰ per publish it is not worth a savepoint (US-11 D1).
    return jdbc.sql("""
        UPDATE event SET status = 'Published', join_code = :code, version = :version, updated_at = :at,
                         updated_by = :actor
        WHERE event_id = :eventId AND status = 'Draft' AND version = :version - 1
        """)
        .param("code", event.joinCode())
        .param(VERSION, event.version())
        .param("at", Timestamp.from(at))
        .param("actor", actor)
        .param(EVENT_ID, event.eventId())
        .update() == 1 ? Write.STORED : missed(event, EventStatus.Draft);
  }

  /**
   * The edit of US-10, guarded on the version the caller read and on the status still taking changes. It is the
   * only write here that accepts <em>two</em> statuses, because it moves the event between none: the row must be
   * at the version this transaction read and still be a draft or a published event, so a suspend or a close that
   * landed in between makes this write miss and be reported as a status that takes no change (US-10 D3, D4).
   */
  @Override
  public Write edit(Event event, UUID actor, Instant at) {
    return jdbc.sql("""
        UPDATE event SET name = :name, start_date = :start, end_date = :end, description = :description,
                         version = :version, updated_at = :at, updated_by = :actor
        WHERE event_id = :eventId AND status IN ('Draft', 'Published') AND version = :version - 1
        """)
        .param("name", event.name())
        .param("start", event.dates().start())
        .param("end", event.dates().end())
        .param("description", event.description())
        .param(VERSION, event.version())
        .param("at", Timestamp.from(at))
        .param("actor", actor)
        .param(EVENT_ID, event.eventId())
        .update() == 1 ? Write.STORED : missed(event, EventStatus.Draft, EventStatus.Published);
  }

  /**
   * The organiser's name (#335), guarded on the version alone. {@code updated_at} is the only record of when an event
   * was closed, and the check-in retention reads it (spec 346 D2), so a correction after the closure leaves it.
   */
  @Override
  public Write correctOrganiser(Event event, UUID actor, Instant at) {
    return jdbc.sql("""
        UPDATE event SET organiser_name = :organiser, version = :version, updated_by = :actor,
                         updated_at = CASE WHEN status = 'Closed' THEN updated_at ELSE :at END
        WHERE event_id = :eventId AND version = :version - 1
        """)
        .param("organiser", event.organiserName())
        .param(VERSION, event.version())
        .param("at", Timestamp.from(at))
        .param("actor", actor)
        .param(EVENT_ID, event.eventId())
        .update() == 1 ? Write.STORED : missed(event, EventStatus.values());
  }

  /**
   * The close of US-13, guarded as every status change here is: the row must still be the published event the use
   * case read, at the version it read. The join code is deliberately not touched —
   * {@code event_join_code_once_published} names {@code Closed}, so a closed event keeps the code it published
   * with (US-13 D5).
   */
  @Override
  public Write close(Event event, UUID actor, Instant at) {
    return jdbc.sql("""
        UPDATE event SET status = 'Closed', version = :version, updated_at = :at, updated_by = :actor
        WHERE event_id = :eventId AND status = 'Published' AND version = :version - 1
        """)
        .param(VERSION, event.version())
        .param("at", Timestamp.from(at))
        .param("actor", actor)
        .param(EVENT_ID, event.eventId())
        .update() == 1 ? Write.STORED : missed(event, EventStatus.Published);
  }

  /**
   * The suspend of US-09, guarded the same way: the row must still be in the status the event remembers having
   * come from, at the version the use case read. {@code previous_status IS NULL} is implied by that status — the
   * table's {@code event_previous_status_only_suspended} ties the two — and is stated anyway, so the statement
   * reads as the one transition it is.
   */
  @Override
  public Write suspend(Event event, UUID actor, Instant at) {
    return jdbc.sql("""
        UPDATE event SET status = 'Suspended', previous_status = :previous, version = :version, updated_at = :at,
                         updated_by = :actor
        WHERE event_id = :eventId AND status = :previous AND previous_status IS NULL AND version = :version - 1
        """)
        .param("previous", event.previousStatus().name())
        .param(VERSION, event.version())
        .param("at", Timestamp.from(at))
        .param("actor", actor)
        .param(EVENT_ID, event.eventId())
        .update() == 1 ? Write.STORED : missed(event, event.previousStatus());
  }

  /**
   * The reactivate of US-09: the row must still be suspended <em>from the status this event returns to</em>, at
   * the version the use case read. The join code is left as it is, which is what keeps a link printed before the
   * suspension working again (US-09 D5).
   */
  @Override
  public Write reactivate(Event event, UUID actor, Instant at) {
    return jdbc.sql("""
        UPDATE event SET status = :status, previous_status = NULL, version = :version, updated_at = :at,
                         updated_by = :actor
        WHERE event_id = :eventId AND status = 'Suspended' AND previous_status = :status
          AND version = :version - 1
        """)
        .param("status", event.status().name())
        .param(VERSION, event.version())
        .param("at", Timestamp.from(at))
        .param("actor", actor)
        .param(EVENT_ID, event.eventId())
        .update() == 1 ? Write.STORED : missed(event, EventStatus.Suspended);
  }

  /**
   * Why a write wrote no row: there is no such event, it is no longer in a status the write would have accepted,
   * or it is still in one at another version, which is a lost race against a write this one never saw. Read in the
   * same transaction as the UPDATE that missed, so it sees the row that blocked it.
   *
   * <p>{@code accepted} is a set since US-10, which is the first write that takes more than one status because it
   * changes none: with a single expected status an edit would report a suspended event as a lost race, and a
   * published event edited from a stale read as a status that takes no change — both the wrong way round.
   */
  private Write missed(Event event, EventStatus... accepted) {
    var statuses = EnumSet.copyOf(List.of(accepted));
    return jdbc.sql("SELECT status FROM event WHERE event_id = :eventId")
        .param(EVENT_ID, event.eventId())
        .query(String.class)
        .optional()
        .map(status -> statuses.contains(EventStatus.valueOf(status)) ? Write.CONFLICT : Write.WRONG_STATUS)
        .orElse(Write.GONE);
  }

  private static EventSummaryView summary(ResultSet rs, int row) throws SQLException {
    var admins = rs.getArray("event_admins");
    return new EventSummaryView(
        rs.getObject("event_id", UUID.class),
        rs.getString("name"),
        rs.getString("organiser_name"),
        new DateRange(rs.getObject("start_date", LocalDate.class), rs.getObject("end_date", LocalDate.class)),
        EventStatus.valueOf(rs.getString("status")),
        admins == null ? List.of() : List.of((UUID[]) admins.getArray()));
  }

  private static Event event(ResultSet rs, int row) throws SQLException {
    return new Event(
        rs.getObject("event_id", UUID.class),
        rs.getString("name"),
        rs.getString("organiser_name"),
        new DateRange(rs.getObject("start_date", LocalDate.class), rs.getObject("end_date", LocalDate.class)),
        rs.getString("description"),
        EventStatus.valueOf(rs.getString("status")),
        previousStatus(rs),
        rs.getString("join_code"),
        rs.getLong("version"));
  }

  /** Null for every event but a suspended one, which is what the table's check guarantees (US-09). */
  private static EventStatus previousStatus(ResultSet rs) throws SQLException {
    var previous = rs.getString("previous_status");
    return previous == null ? null : EventStatus.valueOf(previous);
  }
}
