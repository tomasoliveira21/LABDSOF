package pt.isep.labdsof.reports.adapters.out.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pt.isep.labdsof.reports.application.CommunityReports;
import pt.isep.labdsof.reports.domain.Actor;
import pt.isep.labdsof.reports.domain.CommunityReport;
import pt.isep.labdsof.reports.domain.Location;
import pt.isep.labdsof.reports.domain.ReportStatus;
import pt.isep.labdsof.reports.domain.ReportType;

@Repository
class JdbcCommunityReports implements CommunityReports {

  private static final String EVENT_ID = "eventId";
  private static final String STATUS = "status";
  private static final String VERSION = "version";
  private static final String REPORTER_ID = "reporterId";

  private final JdbcClient jdbc;

  JdbcCommunityReports(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public boolean insertIfNew(CommunityReport r) {
    // ON CONFLICT waits for a concurrent insert of the same clientRequestId to commit, then does nothing (D7)
    return jdbc.sql("""
        INSERT INTO community_report (id, event_id, reporter_id, client_request_id, type, map_version, x, y, status,
            submitted_at, updated_at, expires_at, version)
        VALUES (:id, :eventId, :reporterId, :clientRequestId, :type, :mapVersion, :x, :y, :status, :submittedAt,
            :updatedAt, :expiresAt, :version)
        ON CONFLICT ON CONSTRAINT community_report_client_request DO NOTHING
        """)
        .param("id", r.id())
        .param(EVENT_ID, r.eventId())
        .param(REPORTER_ID, r.reporterId())
        .param("clientRequestId", r.clientRequestId())
        .param("type", r.type().name())
        .param("mapVersion", r.location().mapVersion())
        .param("x", r.location().x())
        .param("y", r.location().y())
        .param(STATUS, r.status().name())
        .param("submittedAt", Timestamp.from(r.submittedAt()))
        .param("updatedAt", Timestamp.from(r.updatedAt()))
        .param("expiresAt", r.expiresAt() == null ? null : Timestamp.from(r.expiresAt()))
        .param(VERSION, r.version())
        .update() == 1;
  }

  @Override
  public Optional<CommunityReport> findReport(UUID eventId, String reporterId, UUID clientRequestId) {
    return jdbc.sql("""
        SELECT * FROM community_report
        WHERE event_id = :eventId AND reporter_id = :reporterId AND client_request_id = :clientRequestId
        """)
        .param(EVENT_ID, eventId)
        .param(REPORTER_ID, reporterId)
        .param("clientRequestId", clientRequestId)
        .query(JdbcCommunityReports::map)
        .optional();
  }

  @Override
  public Optional<CommunityReport> findReportForUpdate(UUID eventId, UUID reportId) {
    return jdbc.sql("SELECT * FROM community_report WHERE event_id = :eventId AND id = :id FOR UPDATE")
        .param(EVENT_ID, eventId)
        .param("id", reportId)
        .query(JdbcCommunityReports::map)
        .optional();
  }

  @Override
  public void saveReview(CommunityReport decided, ReportStatus from, Actor reviewer) {
    var at = Timestamp.from(decided.updatedAt());
    int updated = jdbc.sql("""
        UPDATE community_report SET status = :status, updated_at = :updatedAt, version = :version
        WHERE id = :id AND event_id = :eventId AND version = :version - 1
        """)
        .param("id", decided.id())
        .param(EVENT_ID, decided.eventId())
        .param(STATUS, decided.status().name())
        .param("updatedAt", at)
        .param(VERSION, decided.version())
        .update();
    if (updated != 1) {
      // The row is locked by findReportForUpdate, so this is a caller that skipped it
      throw new IllegalStateException("report changed without its lock");
    }
    jdbc.sql("""
        INSERT INTO community_report_change (report_id, event_id, actor_user_id, actor_name, changed_at, old_status,
            new_status)
        VALUES (:id, :eventId, :actor, :actorName, :changedAt, :oldStatus, :newStatus)
        """)
        .param("id", decided.id())
        .param(EVENT_ID, decided.eventId())
        .param("actor", reviewer.userId())
        .param("actorName", reviewer.name())
        .param("changedAt", at)
        .param("oldStatus", from.name())
        .param("newStatus", decided.status().name())
        .update();
  }

  @Override
  public void lockReporter(UUID eventId, String reporterId) {
    // A lock per account and event, released at the end of the submit transaction (spec US-48 D6)
    jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(:key, 0))").param("key", eventId + "/" + reporterId)
        .query().singleRow();
  }

  @Override
  public List<Instant> reportedSince(UUID eventId, String reporterId, Instant from) {
    // The unique key (event_id, reporter_id, client_request_id) serves this read
    return jdbc.sql("""
        SELECT submitted_at FROM community_report
        WHERE event_id = :eventId AND reporter_id = :reporterId AND submitted_at > :from
        """)
        .param(EVENT_ID, eventId)
        .param(REPORTER_ID, reporterId)
        .param("from", Timestamp.from(from))
        .query((rs, row) -> rs.getTimestamp(1).toInstant())
        .list();
  }

  @Override
  public List<CommunityReport> visible(UUID eventId, String userId, Set<ReportType> types, Instant since,
      Instant now) {
    return jdbc.sql("""
        SELECT * FROM community_report
        WHERE event_id = :eventId
          AND (reporter_id = :userId
               OR (status = 'Confirmed' AND (expires_at IS NULL OR expires_at > :now))
               OR (type = ANY (:types)
                   AND ((status = 'Pending' AND (expires_at IS NULL OR expires_at > :now))
                        OR (status <> 'Pending' AND updated_at > CAST(:since AS timestamptz)))))
        ORDER BY submitted_at, id
        """)
        .param(EVENT_ID, eventId)
        .param("userId", userId)
        .param("types", types.stream().map(Enum::name).toArray(String[]::new))
        .param("since", since == null ? null : Timestamp.from(since))
        .param("now", Timestamp.from(now))
        .query(JdbcCommunityReports::map)
        .list();
  }

  @Override
  public int expireDue(Instant now) {
    // The service's job, not a member's read: across events, as the outbox publisher (spec US-49 D3). A row a decision
    // holds is skipped and expires at the next run; each expired report gets one change by the system (empty actor).
    return jdbc.sql("""
        WITH due AS (
          SELECT id, event_id, status FROM community_report
          WHERE status IN ('Pending', 'Confirmed') AND expires_at <= :now
          FOR UPDATE SKIP LOCKED
        ), expired AS (
          UPDATE community_report r SET status = 'Expired', updated_at = :now, version = r.version + 1
          FROM due WHERE r.id = due.id
          RETURNING r.id
        )
        INSERT INTO community_report_change (report_id, event_id, actor_user_id, actor_name, changed_at, old_status,
            new_status)
        SELECT due.id, due.event_id, '', NULL, :now, due.status, 'Expired' FROM due JOIN expired ON expired.id = due.id
        """)
        .param("now", Timestamp.from(now))
        .update();
  }

  @Override
  public int anonymiseReporter(String reporterId, Instant deletedAt, Instant now) {
    // One statement, so the whole-or-anonymised check (V12) sees every content column go at once; each CASE reads the
    // status as it was (D16)
    return jdbc.sql("""
        UPDATE community_report SET
            status = CASE WHEN status IN ('Pending', 'Confirmed') THEN 'Expired' ELSE status END,
            updated_at = CASE WHEN status IN ('Pending', 'Confirmed') THEN :now ELSE updated_at END,
            version = CASE WHEN status IN ('Pending', 'Confirmed') THEN version + 1 ELSE version END,
            reporter_id = NULL, client_request_id = NULL, map_version = NULL, x = NULL, y = NULL,
            reporter_deleted_at = :deletedAt
        WHERE reporter_id = :reporterId
        """)
        .param(REPORTER_ID, reporterId)
        .param("deletedAt", Timestamp.from(deletedAt))
        .param("now", Timestamp.from(now))
        .update();
  }

  @Override
  public boolean wasConfirmed(UUID eventId, UUID reportId) {
    return jdbc.sql("""
        SELECT EXISTS (SELECT 1 FROM community_report_change
                       WHERE event_id = :eventId AND report_id = :id AND new_status = 'Confirmed')
        """)
        .param(EVENT_ID, eventId)
        .param("id", reportId)
        .query(Boolean.class)
        .single();
  }

  @Override
  public int forgetActorName(String userId) {
    return jdbc.sql("""
        UPDATE community_report_change SET actor_name = NULL WHERE actor_user_id = :userId AND actor_name IS NOT NULL
        """)
        .param("userId", userId)
        .update();
  }

  /** A report from its own columns, also joined to its task (US-52). */
  static CommunityReport map(ResultSet rs, int row) throws SQLException {
    var expiresAt = rs.getTimestamp("expires_at");
    return new CommunityReport(
        rs.getObject("id", UUID.class),
        rs.getObject("event_id", UUID.class),
        rs.getString("reporter_id"),
        rs.getObject("client_request_id", UUID.class),
        ReportType.valueOf(rs.getString("type")),
        location(rs),
        ReportStatus.valueOf(rs.getString(STATUS)),
        rs.getTimestamp("submitted_at").toInstant(),
        rs.getTimestamp("updated_at").toInstant(),
        expiresAt == null ? null : expiresAt.toInstant(),
        rs.getLong(VERSION));
  }

  /** Null when the account was deleted: the point went with it (spec US-05 D12). */
  private static Location location(ResultSet rs) throws SQLException {
    var mapVersion = rs.getObject("map_version", Integer.class);
    return mapVersion == null ? null : new Location(mapVersion, rs.getDouble("x"), rs.getDouble("y"));
  }
}
