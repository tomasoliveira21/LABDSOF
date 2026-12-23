package pt.isep.labdsof.transports.adapters.out.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pt.isep.labdsof.transports.application.LocalCopies;
import pt.isep.labdsof.transports.application.ProcessedMessages;
import pt.isep.labdsof.transports.domain.EventCopy;
import pt.isep.labdsof.transports.domain.EventStatus;
import pt.isep.labdsof.transports.domain.Membership;
import pt.isep.labdsof.transports.domain.Permission;
import pt.isep.labdsof.transports.domain.StopName;
import pt.isep.labdsof.transports.domain.Team;
import pt.isep.labdsof.transports.domain.TransportStop;

/**
 * The copies of memberships, events, teams and transport stops, each upserted only by a newer version (spec #193 D3,
 * US-37 D2), and the processed messageIds.
 */
@Repository
class JdbcLocalCopies implements LocalCopies, ProcessedMessages {

  private static final String EVENT_ID = "eventId";
  private static final String VERSION = "version";

  private final JdbcClient jdbc;

  JdbcLocalCopies(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public boolean markProcessed(UUID messageId) {
    return jdbc.sql("INSERT INTO processed_message (message_id) VALUES (:id) ON CONFLICT DO NOTHING")
        .param("id", messageId)
        .update() == 1;
  }

  @Override
  public Optional<Membership> membership(UUID eventId, UUID userId) {
    return jdbc.sql("""
        SELECT event_id, user_id, role, status, team_ids, version
        FROM membership_copy WHERE event_id = :eventId AND user_id = :userId
        """)
        .param(EVENT_ID, eventId)
        .param("userId", userId)
        .query(JdbcLocalCopies::membership)
        .optional();
  }

  @Override
  public Optional<EventCopy> event(UUID eventId) {
    return jdbc.sql("SELECT event_id, status, version FROM event_copy WHERE event_id = :eventId")
        .param(EVENT_ID, eventId)
        .query((rs, row) -> new EventCopy(rs.getObject("event_id", UUID.class),
            EventStatus.valueOf(rs.getString("status")), rs.getLong(VERSION)))
        .optional();
  }

  @Override
  public Optional<Team> team(UUID teamId) {
    return jdbc.sql("SELECT team_id, event_id, permissions, deleted, version FROM team_copy WHERE team_id = :teamId")
        .param("teamId", teamId)
        .query(JdbcLocalCopies::team)
        .optional();
  }

  @Override
  public Optional<TransportStop> stop(UUID poiId) {
    return jdbc.sql("""
        SELECT poi_id, event_id, map_version, name, x, y, deleted, version
        FROM transport_stop_copy WHERE poi_id = :poiId
        """)
        .param("poiId", poiId)
        .query((rs, row) -> new TransportStop(rs.getObject("poi_id", UUID.class),
            rs.getObject("event_id", UUID.class), rs.getInt("map_version"), rs.getString("name"),
            rs.getDouble("x"), rs.getDouble("y"), rs.getBoolean("deleted"), rs.getLong(VERSION)))
        .optional();
  }

  @Override
  public boolean upsertIfNewer(Membership m) {
    return jdbc.sql("""
        INSERT INTO membership_copy (event_id, user_id, role, status, team_ids, version)
        VALUES (:eventId, :userId, :role, :status, :teamIds, :version)
        ON CONFLICT (event_id, user_id) DO UPDATE
          SET role = excluded.role, status = excluded.status, team_ids = excluded.team_ids,
              version = excluded.version
          WHERE membership_copy.version < excluded.version
        """)
        .param(EVENT_ID, m.eventId())
        .param("userId", m.userId())
        .param("role", m.role().name())
        .param("status", m.status().name())
        .param("teamIds", m.teamIds().toArray(UUID[]::new))
        .param(VERSION, m.version())
        .update() == 1;
  }

  @Override
  public boolean upsertIfNewer(EventCopy e) {
    return jdbc.sql("""
        INSERT INTO event_copy (event_id, status, version) VALUES (:eventId, :status, :version)
        ON CONFLICT (event_id) DO UPDATE SET status = excluded.status, version = excluded.version
          WHERE event_copy.version < excluded.version
        """)
        .param(EVENT_ID, e.eventId())
        .param("status", e.status().name())
        .param(VERSION, e.version())
        .update() == 1;
  }

  /** A team never moves to another event (#214 D7): a row of another event is left as it is. */
  @Override
  public boolean upsertIfNewer(Team t) {
    return jdbc.sql("""
        INSERT INTO team_copy (team_id, event_id, permissions, deleted, version)
        VALUES (:teamId, :eventId, :permissions, :deleted, :version)
        ON CONFLICT (team_id) DO UPDATE
          SET permissions = excluded.permissions, deleted = excluded.deleted, version = excluded.version
          WHERE team_copy.version < excluded.version AND team_copy.event_id = excluded.event_id
        """)
        .param("teamId", t.teamId())
        .param(EVENT_ID, t.eventId())
        .param("permissions", t.permissions().stream().map(Permission::wireName).sorted().toArray(String[]::new))
        .param("deleted", t.deleted())
        .param(VERSION, t.version())
        .update() == 1;
  }

  /**
   * US-37 D2: a removed stop keeps its row, so it is read as gone instead of coming back with a late message. A stop
   * never moves to another event either, as a team does not (#214 D7): a row of another event is left as it is, so a
   * producer bug cannot hand one event's stop to another.
   */
  @Override
  public boolean upsertIfNewer(TransportStop stop) {
    return jdbc.sql("""
        INSERT INTO transport_stop_copy (poi_id, event_id, map_version, name, x, y, deleted, version)
        VALUES (:poiId, :eventId, :mapVersion, :name, :x, :y, :deleted, :version)
        ON CONFLICT (poi_id) DO UPDATE
          SET event_id = excluded.event_id, map_version = excluded.map_version, name = excluded.name,
              x = excluded.x, y = excluded.y, deleted = excluded.deleted, version = excluded.version
          WHERE transport_stop_copy.version < excluded.version
            AND transport_stop_copy.event_id = excluded.event_id
        """)
        .param("poiId", stop.poiId())
        .param(EVENT_ID, stop.eventId())
        .param("mapVersion", stop.mapVersion())
        .param("name", stop.name())
        .param("x", stop.x())
        .param("y", stop.y())
        .param("deleted", stop.deleted())
        .param(VERSION, stop.version())
        .update() == 1;
  }

  @Override
  public Set<UUID> liveStopIds(UUID eventId, Collection<UUID> poiIds) {
    if (poiIds.isEmpty()) {
      return Set.of();
    }
    return Set.copyOf(jdbc.sql("""
        SELECT poi_id FROM transport_stop_copy
        WHERE event_id = :eventId AND deleted = false AND poi_id = ANY (:poiIds)
        """)
        .param(EVENT_ID, eventId)
        .param("poiIds", poiIds.toArray(UUID[]::new))
        .query(UUID.class)
        .list());
  }

  @Override
  public List<StopName> liveStops(UUID eventId, Collection<UUID> poiIds) {
    if (poiIds.isEmpty()) {
      return List.of();
    }
    return jdbc.sql("""
        SELECT poi_id, name FROM transport_stop_copy
        WHERE event_id = :eventId AND deleted = false AND poi_id = ANY (:poiIds)
        ORDER BY name, poi_id
        """)
        .param(EVENT_ID, eventId)
        .param("poiIds", poiIds.toArray(UUID[]::new))
        .query((rs, row) -> new StopName(rs.getObject("poi_id", UUID.class), rs.getString("name")))
        .list();
  }

  @Override
  public int deleteMemberships(UUID userId) {
    return jdbc.sql("DELETE FROM membership_copy WHERE user_id = :userId").param("userId", userId).update();
  }

  private static Membership membership(ResultSet rs, int row) throws SQLException {
    return new Membership(
        rs.getObject("event_id", UUID.class),
        rs.getObject("user_id", UUID.class),
        Membership.Role.valueOf(rs.getString("role")),
        Membership.Status.valueOf(rs.getString("status")),
        Set.of((UUID[]) rs.getArray("team_ids").getArray()),
        rs.getLong(VERSION));
  }

  private static Team team(ResultSet rs, int row) throws SQLException {
    Set<Permission> permissions = Arrays.stream((String[]) rs.getArray("permissions").getArray())
        .map(Permission::fromWireName).collect(Collectors.toUnmodifiableSet());
    return new Team(rs.getObject("team_id", UUID.class), rs.getObject("event_id", UUID.class), permissions,
        rs.getBoolean("deleted"), rs.getLong(VERSION));
  }
}
