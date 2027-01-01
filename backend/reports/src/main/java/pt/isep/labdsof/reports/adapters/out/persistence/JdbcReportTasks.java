package pt.isep.labdsof.reports.adapters.out.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pt.isep.labdsof.reports.application.ReportTasks;
import pt.isep.labdsof.reports.domain.ReportTask;

/**
 * The report tasks of {@code field_task} (specs US-52 D12, US-53 D8), beside the help requests' of
 * {@link JdbcFieldTasks}.
 */
@Repository
class JdbcReportTasks implements ReportTasks {

  private static final String EVENT_ID = "eventId";
  private static final String USER_ID = "userId";

  private static final String COLUMNS = """
      r.*, f.id AS task_id, f.purpose AS task_purpose, f.team_id AS task_team_id, f.status AS task_status,
          f.accepted_by AS task_accepted_by, f.found AS task_found, f.dispatched_at AS task_dispatched_at, f.updated_at AS task_updated_at
      FROM field_task f JOIN community_report r ON r.id = f.report_id AND r.event_id = f.event_id
      WHERE f.event_id = :eventId
      """;

  /** An accepted fix goes on when its report expires, until the report is anonymised (US-53 D4). */
  private static final String FIX_GOES_ON = "(f.purpose = 'Fix' AND f.status = 'Accepted' "
      + "AND r.status IN ('Confirmed', 'Expired') AND r.reporter_id IS NOT NULL)";

  /** Whether the report's status still needs the task (US-52 D9, US-53 D4). */
  private static final String NEEDED =
      "(r.status = CASE f.purpose WHEN 'Verify' THEN 'Pending' ELSE 'Confirmed' END OR " + FIX_GOES_ON + ")";

  /** Ends live report tasks, followed by which ones and {@link #IN_ORDER}. */
  private static final String CANCEL = "UPDATE field_task SET status = 'Cancelled', updated_at = :at, "
      + "version = version + 1 WHERE id IN (SELECT f.id FROM field_task f "
      + "WHERE f.report_id IS NOT NULL AND f.status IN ('Open', 'Accepted') AND ";
  /** Locks the rows by id, so two cancels at once never wait for each other (D10). */
  private static final String IN_ORDER = " ORDER BY f.id FOR UPDATE)";

  private final JdbcClient jdbc;

  JdbcReportTasks(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public void dispatch(ReportTask task, String dispatchedBy) {
    jdbc.sql("""
        INSERT INTO field_task (id, event_id, report_id, team_id, purpose, status, dispatched_by, dispatched_at,
            updated_at, version)
        VALUES (:id, :eventId, :reportId, :teamId, :purpose, 'Open', :userId, :at, :at, 1)
        """)
        .param("id", task.id())
        .param(EVENT_ID, task.report().eventId())
        .param("reportId", task.report().id())
        .param("teamId", task.teamId())
        .param("purpose", task.purpose().name())
        .param(USER_ID, dispatchedBy)
        .param("at", Timestamp.from(task.dispatchedAt()))
        .update();
  }

  @Override
  public Optional<ReportTask> findTask(UUID eventId, UUID taskId) {
    return jdbc.sql("SELECT " + COLUMNS + "  AND f.id = :id")
        .param(EVENT_ID, eventId)
        .param("id", taskId)
        .query(JdbcReportTasks::map)
        .optional();
  }

  @Override
  public List<ReportTask> liveTasks(UUID eventId, Collection<UUID> teamIds, Instant now) {
    if (teamIds.isEmpty()) {
      return List.of(); // IN () is not SQL
    }
    return jdbc.sql("SELECT " + COLUMNS + """
          AND f.team_id IN (:teamIds) AND f.status IN ('Open', 'Accepted')
          AND (r.expires_at IS NULL OR r.expires_at > :now OR\s""" + FIX_GOES_ON + ") AND " + NEEDED + " ORDER BY f.dispatched_at, f.id")
        .param(EVENT_ID, eventId)
        .param("teamIds", teamIds)
        .param("now", Timestamp.from(now))
        .query(JdbcReportTasks::map)
        .list();
  }

  @Override
  public List<ReportTask> latestTasks(UUID eventId, Collection<UUID> reportIds) {
    if (reportIds.isEmpty()) {
      return List.of(); // IN () is not SQL
    }
    return jdbc.sql("SELECT DISTINCT ON (f.report_id, f.purpose) " + COLUMNS + """
          AND f.report_id IN (:reportIds)
        ORDER BY f.report_id, f.purpose, f.dispatched_at DESC, f.id
        """)
        .param(EVENT_ID, eventId)
        .param("reportIds", reportIds)
        .query(JdbcReportTasks::map)
        .list();
  }

  @Override
  public boolean save(ReportTask changed, ReportTask.Status from) {
    return jdbc.sql("""
        UPDATE field_task SET status = :status, accepted_by = :userId, found = :found, updated_at = :at,
            version = version + 1
        WHERE event_id = :eventId AND id = :id AND report_id IS NOT NULL AND status = :from
        """)
        .param("status", changed.status().name())
        .param(USER_ID, changed.acceptedBy())
        .param("found", changed.found())
        .param("at", Timestamp.from(changed.updatedAt()))
        .param(EVENT_ID, changed.report().eventId())
        .param("id", changed.id())
        .param("from", from.name())
        .update() == 1;
  }

  @Override
  public int cancelOfReport(UUID eventId, UUID reportId, Instant at) {
    return cancel(CANCEL + "f.event_id = :eventId AND f.report_id = :reportId" + IN_ORDER, at,
        Map.of(EVENT_ID, eventId, "reportId", reportId));
  }

  @Override
  public int cancelOfTeam(UUID eventId, UUID teamId, Instant at) {
    return cancel(CANCEL + "f.event_id = :eventId AND f.team_id = :teamId" + IN_ORDER, at,
        Map.of(EVENT_ID, eventId, "teamId", teamId));
  }

  @Override
  public int cancelAcceptedOutside(UUID eventId, String userId, Collection<UUID> teamIds, Instant at) {
    return cancel(CANCEL + "f.event_id = :eventId AND f.accepted_by = :userId AND f.team_id::text <> ALL (:teamIds)"
        + IN_ORDER, at,
        Map.of(EVENT_ID, eventId, USER_ID, userId, "teamIds",
            teamIds.stream().map(UUID::toString).toArray(String[]::new)));
  }

  @Override
  public int cancelAcceptedBy(String userId, Instant at) {
    return cancel(CANCEL + "f.accepted_by = :userId" + IN_ORDER, at, Map.of(USER_ID, userId));
  }

  @Override
  public int cancelOfEndedReports(Instant at) {
    return cancel(CANCEL + "EXISTS (SELECT 1 FROM community_report r WHERE r.id = f.report_id "
        + "AND NOT " + NEEDED + ")" + IN_ORDER, at, Map.of());
  }

  /** {@code sql} is a constant: {@link #CANCEL}, which checks, {@link #IN_ORDER}. Its values go as parameters. */
  private int cancel(String sql, Instant at, Map<String, Object> params) {
    return jdbc.sql(sql)
        .params(params)
        .param("at", Timestamp.from(at))
        .update();
  }

  private static ReportTask map(ResultSet rs, int row) throws SQLException {
    return new ReportTask(
        rs.getObject("task_id", UUID.class),
        ReportTask.Purpose.valueOf(rs.getString("task_purpose")),
        rs.getObject("task_team_id", UUID.class),
        ReportTask.Status.valueOf(rs.getString("task_status")),
        rs.getString("task_accepted_by"),
        rs.getObject("task_found", Boolean.class),
        rs.getTimestamp("task_dispatched_at").toInstant(),
        rs.getTimestamp("task_updated_at").toInstant(),
        JdbcCommunityReports.map(rs, row));
  }
}
