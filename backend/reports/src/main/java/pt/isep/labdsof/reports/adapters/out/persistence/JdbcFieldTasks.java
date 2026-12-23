package pt.isep.labdsof.reports.adapters.out.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pt.isep.labdsof.reports.application.FieldTasks;
import pt.isep.labdsof.reports.domain.FieldTask;

/**
 * The field tasks (spec US-29 D4), a team's list of them (US-31 D2), their acceptance (US-32 D2, D4) and resolve
 * (US-33 D2, D4). Every statement is filtered by event (ADR-003 decision 3), but for {@link #acceptedBy}:
 * account-wide, a deliberate exception, run only by the {@code UserDeleted} handler (decision 5), never from a
 * member's request.
 */
@Repository
class JdbcFieldTasks implements FieldTasks {

  private static final String EVENT_ID = "eventId";
  private static final String TASK_ID = "taskId";
  private static final String USER_ID = "userId";

  /** A help-request task joined to its request, as {@link JdbcHelpRequests#map} reads it; the WHERE follows. */
  private static final String TASKS = "SELECT " + JdbcHelpRequests.COLUMNS + """
         , f.id AS task_id, f.team_id AS task_team_id, f.status AS task_status, f.accepted_by AS task_accepted_by,
           f.dispatched_at AS task_dispatched_at, f.updated_at AS task_updated_at
      FROM field_task f
      JOIN help_request r ON r.id = f.help_request_id AND r.event_id = f.event_id
      JOIN triage_suggestion t ON t.request_id = r.id
      WHERE f.purpose = 'Assist'
      """;

  /** The event's tasks, as every read but the account's own (ADR-003 decision 3). */
  private static final String SELECT = TASKS + "  AND f.event_id = :eventId\n";

  private final JdbcClient jdbc;

  JdbcFieldTasks(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public void dispatch(UUID taskId, UUID eventId, UUID requestId, UUID teamId, Instant at) {
    jdbc.sql("""
        INSERT INTO field_task (id, event_id, help_request_id, team_id, purpose, status, dispatched_at, updated_at,
            version)
        VALUES (:id, :eventId, :requestId, :teamId, 'Assist', 'Open', :at, :at, 1)
        """)
        .param("id", taskId)
        .param(EVENT_ID, eventId)
        .param("requestId", requestId)
        .param("teamId", teamId)
        .param("at", Timestamp.from(at))
        .update();
  }

  @Override
  public void cancelLive(UUID eventId, UUID requestId, Instant at) {
    jdbc.sql("""
        UPDATE field_task SET status = 'Cancelled', updated_at = :at, version = version + 1
        WHERE event_id = :eventId AND help_request_id = :requestId AND status IN ('Open', 'Accepted')
        """)
        .param(EVENT_ID, eventId)
        .param("requestId", requestId)
        .param("at", Timestamp.from(at))
        .update();
  }

  @Override
  public List<FieldTask> live(UUID eventId, Collection<UUID> teamIds) {
    if (teamIds.isEmpty()) {
      return List.of(); // IN () is not SQL
    }
    return jdbc.sql(SELECT + """
          AND f.team_id IN (:teamIds) AND f.status IN ('Open', 'Accepted')
        ORDER BY f.dispatched_at, f.id
        """)
        .param(EVENT_ID, eventId)
        .param("teamIds", teamIds)
        .query(JdbcFieldTasks::map)
        .list();
  }

  @Override
  public Optional<FieldTask> findTask(UUID eventId, UUID taskId) {
    return jdbc.sql(SELECT + "  AND f.id = :taskId")
        .param(EVENT_ID, eventId)
        .param(TASK_ID, taskId)
        .query(JdbcFieldTasks::map)
        .optional();
  }

  @Override
  public void accept(UUID eventId, UUID taskId, String userId, Instant at) {
    var updated = jdbc.sql("""
        UPDATE field_task SET status = 'Accepted', accepted_by = :userId, updated_at = :at, version = version + 1
        WHERE event_id = :eventId AND id = :taskId AND status = 'Open' AND purpose = 'Assist'
        """)
        .param(EVENT_ID, eventId)
        .param(TASK_ID, taskId)
        .param(USER_ID, userId)
        .param("at", Timestamp.from(at))
        .update();
    if (updated != 1) {
      // Under the request's lock the task was read Open: anything else is a writer that skipped that lock
      throw new IllegalStateException("field task " + taskId + " is not open");
    }
  }

  @Override
  public void resolve(UUID eventId, UUID taskId, String userId, Instant at) {
    var updated = jdbc.sql("""
        UPDATE field_task SET status = 'Resolved', updated_at = :at, version = version + 1
        WHERE event_id = :eventId AND id = :taskId AND status = 'Accepted' AND accepted_by = :userId
          AND purpose = 'Assist'
        """)
        .param(EVENT_ID, eventId)
        .param(TASK_ID, taskId)
        .param(USER_ID, userId)
        .param("at", Timestamp.from(at))
        .update();
    if (updated != 1) {
      // Under the request's lock the task was read Accepted by this member: anything else skipped that lock
      throw new IllegalStateException("field task " + taskId + " is not accepted by this member");
    }
  }

  @Override
  public List<FieldTask> acceptedBy(UUID eventId, String userId) {
    return jdbc.sql(SELECT + """
          AND f.status = 'Accepted' AND f.accepted_by = :userId
        ORDER BY f.help_request_id
        """)
        .param(EVENT_ID, eventId)
        .param(USER_ID, userId)
        .query(JdbcFieldTasks::map)
        .list();
  }

  @Override
  public List<FieldTask> acceptedBy(String userId) {
    // In every event: the account is deleted everywhere (spec US-05 D14 step 3)
    return jdbc.sql(TASKS + "  AND f.status = 'Accepted' AND f.accepted_by = :userId ORDER BY r.id")
        .param(USER_ID, userId)
        .query(JdbcFieldTasks::map)
        .list();
  }

  private static FieldTask map(ResultSet rs, int row) throws SQLException {
    return new FieldTask(
        rs.getObject("task_id", UUID.class),
        rs.getObject("task_team_id", UUID.class),
        FieldTask.Status.valueOf(rs.getString("task_status")),
        rs.getString("task_accepted_by"),
        rs.getTimestamp("task_dispatched_at").toInstant(),
        rs.getTimestamp("task_updated_at").toInstant(),
        JdbcHelpRequests.map(rs, row));
  }
}
