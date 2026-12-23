package pt.isep.labdsof.reports.adapters.out.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import pt.isep.labdsof.reports.application.HelpRequests;
import pt.isep.labdsof.reports.domain.Actor;
import pt.isep.labdsof.reports.domain.ActorKind;
import pt.isep.labdsof.reports.domain.Category;
import pt.isep.labdsof.reports.domain.HelpRequest;
import pt.isep.labdsof.reports.domain.HelpRequestChange;
import pt.isep.labdsof.reports.domain.HelpRequestStatus;
import pt.isep.labdsof.reports.domain.HistoryEntry;
import pt.isep.labdsof.reports.domain.Location;
import pt.isep.labdsof.reports.domain.LocationSource;
import pt.isep.labdsof.reports.domain.NotTriagedReason;
import pt.isep.labdsof.reports.domain.Priority;
import pt.isep.labdsof.reports.domain.TriageState;
import pt.isep.labdsof.reports.domain.TriageSuggestion;

@Repository
class JdbcHelpRequests implements HelpRequests {

  /** The columns {@link #map} reads, of help_request r joined to triage_suggestion t; also read by JdbcFieldTasks. */
  static final String COLUMNS = """
      r.*, t.state, t.suggested_category, t.suggested_priority, t.suggested_reason, t.not_triaged_reason
      """;

  private static final String SELECT = "SELECT " + COLUMNS + """
      FROM help_request r JOIN triage_suggestion t ON t.request_id = r.id
      """;

  private static final String ARRIVAL_ORDER = " ORDER BY r.submitted_at, r.id";
  private static final String EVENT_ID = "eventId";
  private static final String REQUESTER_ID = "requesterId";
  private static final String CATEGORY = "category";
  private static final String PRIORITY = "priority";
  private static final String TRIAGE = "triage";
  private static final String STATUS = "status";
  private static final String ROUTED_TEAM_ID = "routedTeamId";

  private final JdbcClient jdbc;

  JdbcHelpRequests(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public boolean insertIfNew(HelpRequest r) {
    // ON CONFLICT waits for a concurrent insert of the same clientRequestId to commit, then does nothing.
    int inserted = jdbc.sql("""
        INSERT INTO help_request (id, event_id, requester_id, client_request_id, description, map_version,
            x, y, location_source, location_accuracy_metres, category, priority, status, default_team_id,
            routed_team_id, submitted_at, updated_at, version)
        VALUES (:id, :eventId, :requesterId, :clientRequestId, :description, :mapVersion, :x, :y,
            :locationSource, :locationAccuracyMetres, :category, :priority, :status, :defaultTeamId,
            :routedTeamId, :submittedAt, :updatedAt, :version)
        ON CONFLICT ON CONSTRAINT help_request_client_request DO NOTHING
        """)
        .param("id", r.id())
        .param(EVENT_ID, r.eventId())
        .param(REQUESTER_ID, r.requesterId())
        .param("clientRequestId", r.clientRequestId())
        .param("description", r.description())
        .param("mapVersion", r.location().mapVersion())
        .param("x", r.location().x())
        .param("y", r.location().y())
        .param("locationSource", r.location().source().name())
        .param("locationAccuracyMetres", r.location().accuracyMetres())
        .param(CATEGORY, name(r.category()))
        .param(PRIORITY, name(r.priority()))
        .param(STATUS, r.status().name())
        .param("defaultTeamId", r.defaultTeamId())
        .param(ROUTED_TEAM_ID, r.routedTeamId())
        .param("submittedAt", Timestamp.from(r.submittedAt()))
        .param("updatedAt", Timestamp.from(r.updatedAt()))
        .param("version", r.version())
        .update();
    if (inserted == 0) {
      return false;
    }
    var t = r.triage();
    jdbc.sql("""
        INSERT INTO triage_suggestion (request_id, event_id, state, suggested_category, suggested_priority,
            suggested_reason, not_triaged_reason, updated_at)
        VALUES (:id, :eventId, :state, :category, :priority, :reason, :notTriagedReason, :updatedAt)
        """)
        .param("id", r.id())
        .param(EVENT_ID, r.eventId())
        .param("state", t.state().name())
        .param(CATEGORY, name(t.suggestedCategory()))
        .param(PRIORITY, name(t.suggestedPriority()))
        .param("reason", t.suggestedReason())
        .param("notTriagedReason", name(t.notTriagedReason()))
        .param("updatedAt", Timestamp.from(r.updatedAt()))
        .update();
    return true;
  }

  @Override
  public Optional<HelpRequest> find(UUID eventId, UUID requestId) {
    return jdbc.sql(SELECT + " WHERE r.event_id = :eventId AND r.id = :id")
        .param(EVENT_ID, eventId)
        .param("id", requestId)
        .query(JdbcHelpRequests::map)
        .optional();
  }

  @Override
  public void lockRequester(String requesterId) {
    // A lock per account, released at the end of the submit transaction (spec US-23 D5)
    jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(:requesterId, 0))").param(REQUESTER_ID, requesterId)
        .query().singleRow();
  }

  @Override
  public List<Instant> submittedSince(String requesterId, Instant from) {
    // ponytail: no index on requester_id, a scan of the help requests; add one if the k6 runs (#43) show it
    return jdbc.sql("SELECT submitted_at FROM help_request WHERE requester_id = :requesterId AND submitted_at > :from")
        .param(REQUESTER_ID, requesterId)
        .param("from", Timestamp.from(from))
        .query((rs, row) -> rs.getTimestamp(1).toInstant())
        .list();
  }

  @Override
  public Optional<HelpRequest> findByClientRequestId(UUID eventId, String requesterId,
      UUID clientRequestId) {
    return jdbc.sql(SELECT + """
         WHERE r.event_id = :eventId AND r.requester_id = :requesterId
           AND r.client_request_id = :clientRequestId
        """)
        .param(EVENT_ID, eventId)
        .param(REQUESTER_ID, requesterId)
        .param("clientRequestId", clientRequestId)
        .query(JdbcHelpRequests::map)
        .optional();
  }

  @Override
  public List<HelpRequest> open(UUID eventId) {
    return jdbc.sql(SELECT + " WHERE r.event_id = :eventId AND r.status <> 'Closed'" + ARRIVAL_ORDER)
        .param(EVENT_ID, eventId)
        .query(JdbcHelpRequests::map)
        .list();
  }

  @Override
  public List<HelpRequest> ofRequester(UUID eventId, String requesterId) {
    // Served by the unique index (event_id, requester_id, client_request_id)
    return jdbc.sql(SELECT + " WHERE r.event_id = :eventId AND r.requester_id = :requesterId" + ARRIVAL_ORDER)
        .param(EVENT_ID, eventId)
        .param(REQUESTER_ID, requesterId)
        .query(JdbcHelpRequests::map)
        .list();
  }

  @Override
  public List<HelpRequest> candidatesSince(UUID eventId, Instant since) {
    // Truncated down to the database's microsecond, so rounding can only widen the superset
    var from = since.truncatedTo(ChronoUnit.MICROS);
    return jdbc.sql(SELECT + """
         WHERE r.event_id = :eventId AND (r.updated_at > :since OR r.submitted_at > :submittedAfter)
        """ + ARRIVAL_ORDER)
        .param(EVENT_ID, eventId)
        .param("since", Timestamp.from(from))
        .param("submittedAfter", Timestamp.from(from.minus(TriageSuggestion.TRIAGE_DEADLINE)))
        .query(JdbcHelpRequests::map)
        .list();
  }

  @Override
  @Transactional
  public boolean saveTriage(HelpRequest r) {
    // The members' locks first, in their order, and the status read after them: a request closed while the model
    // answered takes no result. A condition in the UPDATE alone would read the status as it was before it waited on
    // the close (spec US-30 G8 review)
    var current = findForUpdate(r.eventId(), r.id());
    if (current.isEmpty() || current.get().status() == HelpRequestStatus.Closed) {
      return false;
    }
    // The triage is written only while it still awaits the model, and only then does the request's updated_at move,
    // so the live list shows it (spec US-34 D6, D8; US-26 D5)
    var t = r.triage();
    return jdbc.sql("""
        WITH saved AS (
            UPDATE triage_suggestion SET state = :state, suggested_category = :category,
                suggested_priority = :priority, suggested_reason = :reason, not_triaged_reason = :notTriagedReason,
                updated_at = :updatedAt,
                suggestion_stored_at = CASE WHEN :state = 'Suggested' THEN clock_timestamp() ELSE NULL END
            WHERE request_id = :id AND event_id = :eventId AND state = 'Pending' AND not_triaged_reason IS NULL
              AND clock_timestamp() <= :deadline
            RETURNING request_id)
        UPDATE help_request SET updated_at = :updatedAt WHERE id IN (SELECT request_id FROM saved)
        """)
        .param("id", r.id())
        .param(EVENT_ID, r.eventId())
        .param("state", t.state().name())
        .param(CATEGORY, name(t.suggestedCategory()))
        .param(PRIORITY, name(t.suggestedPriority()))
        .param("reason", t.suggestedReason())
        .param("notTriagedReason", name(t.notTriagedReason()))
        .param("updatedAt", Timestamp.from(r.updatedAt()))
        // A result written after the deadline would turn a NotTriaged/Timeout the operator saw into a suggestion
        .param("deadline", Timestamp.from(r.submittedAt().plus(TriageSuggestion.TRIAGE_DEADLINE)))
        .update() == 1;
  }

  @Override
  public Optional<HelpRequest> findForUpdate(UUID eventId, UUID requestId) {
    // Locks both rows in the worker's order (saveTriage: triage_suggestion, then help_request), or each would wait
    // on the other: the worker's conditional UPDATE waits, then re-reads the decided triage (spec US-35 D4)
    jdbc.sql("SELECT 1 FROM triage_suggestion WHERE request_id = :id AND event_id = :eventId FOR UPDATE")
        .param(EVENT_ID, eventId)
        .param("id", requestId)
        .query()
        .listOfRows();
    return jdbc.sql(SELECT + " WHERE r.event_id = :eventId AND r.id = :id FOR UPDATE")
        .param(EVENT_ID, eventId)
        .param("id", requestId)
        .query(JdbcHelpRequests::map)
        .optional();
  }

  @Override
  public void saveDecision(HelpRequest r, Actor actor, List<HelpRequestChange> changes) {
    update(r, changes);
    for (var change : changes) {
      insertChange(r, actor.userId(), actor.name(), change);
    }
  }

  @Override
  public void saveSystemDecision(HelpRequest r, List<HelpRequestChange> changes) {
    update(r, changes);
    // No one acted: the empty actor of a system change (API outline §7.1), and no name (spec US-05 D14, D17a)
    for (var change : changes) {
      insertChange(r, "", null, change);
    }
  }

  @Override
  public List<HelpRequest> openOfRequesterForUpdate(String requesterId) {
    // In every event. Each request's two rows locked in findForUpdate's order, every triage row first: a triage
    // worker or a member holding one request's triage row never waits on a request this holds
    jdbc.sql("""
        SELECT 1 FROM triage_suggestion t JOIN help_request r ON r.id = t.request_id
        WHERE r.requester_id = :requesterId AND r.status <> 'Closed' ORDER BY t.request_id FOR UPDATE OF t
        """)
        .param(REQUESTER_ID, requesterId)
        .query()
        .listOfRows();
    return jdbc.sql(SELECT + " WHERE r.requester_id = :requesterId AND r.status <> 'Closed' ORDER BY r.id FOR UPDATE")
        .param(REQUESTER_ID, requesterId)
        .query(JdbcHelpRequests::map)
        .list();
  }

  @Override
  public int anonymiseRequester(String requesterId, Instant at) {
    // The AI's reason first, while the requests still name their requester
    jdbc.sql("""
        UPDATE triage_suggestion SET suggested_reason = NULL
        WHERE request_id IN (SELECT id FROM help_request WHERE requester_id = :requesterId)
        """)
        .param(REQUESTER_ID, requesterId)
        .update();
    // One statement, so the whole-or-anonymised check (V12) sees every content column go at once
    return jdbc.sql("""
        UPDATE help_request SET requester_id = NULL, client_request_id = NULL, description = NULL, map_version = NULL,
            x = NULL, y = NULL, location_source = NULL, location_accuracy_metres = NULL, requester_deleted_at = :at
        WHERE requester_id = :requesterId
        """)
        .param(REQUESTER_ID, requesterId)
        .param("at", Timestamp.from(at))
        .update();
  }

  @Override
  public int forgetActorName(String userId) {
    return jdbc.sql("""
        UPDATE help_request_change SET actor_name = NULL WHERE actor_user_id = :userId AND actor_name IS NOT NULL
        """)
        .param("userId", userId)
        .update();
  }

  /** The decided request's columns, read with its lock; the triage's state too when the decision changed it. */
  private void update(HelpRequest r, List<HelpRequestChange> changes) {
    var at = Timestamp.from(r.updatedAt());
    int updated = jdbc.sql("""
        UPDATE help_request SET category = :category, priority = :priority, status = :status,
            routed_team_id = :routedTeamId, updated_at = :updatedAt, version = :version
        WHERE id = :id AND event_id = :eventId AND version = :version - 1
        """)
        .param("id", r.id())
        .param(EVENT_ID, r.eventId())
        .param(CATEGORY, name(r.category()))
        .param(PRIORITY, name(r.priority()))
        .param(STATUS, r.status().name())
        .param(ROUTED_TEAM_ID, r.routedTeamId())
        .param("updatedAt", at)
        .param("version", r.version())
        .update();
    if (updated != 1) {
      // The row is locked by findForUpdate, so this is a caller that skipped it
      throw new IllegalStateException("help request changed without its lock");
    }
    // A status change (acknowledge) leaves the triage row and its time alone (G8 review of US-28)
    if (changes.stream().anyMatch(change -> TRIAGE.equals(change.field()))) {
      jdbc.sql("""
          UPDATE triage_suggestion SET state = :state, not_triaged_reason = :notTriagedReason, updated_at = :updatedAt
          WHERE request_id = :id AND event_id = :eventId
          """)
          .param("id", r.id())
          .param(EVENT_ID, r.eventId())
          .param("state", r.triage().state().name())
          .param("notTriagedReason", name(r.triage().notTriagedReason()))
          .param("updatedAt", at)
          .update();
    }
  }

  /** One history row of the decided request, at its updatedAt. */
  private void insertChange(HelpRequest r, String actorUserId, String actorName, HelpRequestChange change) {
    jdbc.sql("""
        INSERT INTO help_request_change (request_id, event_id, actor_user_id, actor_name, changed_at, field,
            old_value, new_value)
        VALUES (:id, :eventId, :actor, :actorName, :changedAt, :field, :oldValue, :newValue)
        """)
        .param("id", r.id())
        .param(EVENT_ID, r.eventId())
        .param("actor", actorUserId)
        .param("actorName", actorName)
        .param("changedAt", Timestamp.from(r.updatedAt()))
        .param("field", change.field())
        .param("oldValue", change.oldValue())
        .param("newValue", change.newValue())
        .update();
  }

  @Override
  public List<UUID> routedTo(UUID eventId, UUID teamId) {
    return jdbc.sql("SELECT id FROM help_request WHERE event_id = :eventId AND routed_team_id = :teamId ORDER BY id")
        .param(EVENT_ID, eventId)
        .param("teamId", teamId)
        .query(UUID.class)
        .list();
  }

  @Override
  public List<HistoryEntry> history(UUID eventId, UUID requestId) {
    return jdbc.sql("""
        SELECT c.field, c.old_value, c.new_value, c.actor_user_id, c.actor_name, c.changed_at,
               CASE WHEN c.actor_user_id = '' THEN 'System'
                    WHEN s.status = 'Deleted' THEN 'DeletedMember'
                    ELSE 'Member' END AS actor_kind
        FROM help_request_change c LEFT JOIN account_status_copy s ON s.user_id = c.actor_user_id
        WHERE c.event_id = :eventId AND c.request_id = :id ORDER BY c.id
        """)
        .param(EVENT_ID, eventId)
        .param("id", requestId)
        .query((rs, row) -> new HistoryEntry(rs.getString("field"), rs.getString("old_value"),
            rs.getString("new_value"), rs.getString("actor_user_id"), rs.getString("actor_name"),
            ActorKind.valueOf(rs.getString("actor_kind")), rs.getTimestamp("changed_at").toInstant()))
        .list();
  }

  /** One request of a row with its triage columns; also read by JdbcFieldTasks (US-31). */
  static HelpRequest map(ResultSet rs, int row) throws SQLException {
    var triage = new TriageSuggestion(
        TriageState.valueOf(rs.getString("state")),
        value(Category.class, rs.getString("suggested_category")),
        value(Priority.class, rs.getString("suggested_priority")),
        rs.getString("suggested_reason"),
        value(NotTriagedReason.class, rs.getString("not_triaged_reason")));
    return new HelpRequest(
        rs.getObject("id", UUID.class),
        rs.getObject("event_id", UUID.class),
        rs.getString("requester_id"),
        rs.getObject("client_request_id", UUID.class),
        rs.getString("description"),
        location(rs),
        value(Category.class, rs.getString(CATEGORY)),
        value(Priority.class, rs.getString(PRIORITY)),
        HelpRequestStatus.valueOf(rs.getString(STATUS)),
        rs.getObject("default_team_id", UUID.class),
        rs.getObject("routed_team_id", UUID.class),
        triage,
        rs.getTimestamp("submitted_at").toInstant(),
        rs.getTimestamp("updated_at").toInstant(),
        rs.getLong("version"));
  }

  private static String name(Enum<?> value) {
    return value == null ? null : value.name();
  }

  private static <E extends Enum<E>> E value(Class<E> type, String name) {
    return name == null ? null : Enum.valueOf(type, name);
  }

  /** Null when the account was deleted: the point went with it (spec US-05 D12). */
  private static Location location(ResultSet rs) throws SQLException {
    var mapVersion = rs.getObject("map_version", Integer.class);
    return mapVersion == null ? null : new Location(mapVersion, rs.getDouble("x"), rs.getDouble("y"),
        LocationSource.valueOf(rs.getString("location_source")),
        rs.getObject("location_accuracy_metres", Integer.class));
  }
}
