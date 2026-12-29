package pt.isep.labdsof.badges.adapters.out.persistence;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pt.isep.labdsof.badges.application.AccountService;
import pt.isep.labdsof.badges.application.EventAttendance;
import pt.isep.labdsof.badges.application.ReportHistory;
import pt.isep.labdsof.badges.domain.BadgeProgress;
import pt.isep.labdsof.badges.domain.BadgeProgress.Tier;
import pt.isep.labdsof.badges.domain.BadgeProgress.Track;
import pt.isep.labdsof.badges.domain.BadgeSettings;
import pt.isep.labdsof.badges.domain.BadgeSettings.Visibility;
import pt.isep.labdsof.badges.domain.ReportCredit;

@Repository
public class JdbcBadgeProgress implements ReportHistory.Store, EventAttendance.Store, AccountService.Store {

  private final JdbcClient jdbc;

  public JdbcBadgeProgress(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  public List<BadgeProgress> findForAccount(UUID userId) {
    return jdbc.sql("""
        SELECT track, event_id, qualifying_count, tier
        FROM badge_progress
        WHERE user_id = :userId
          AND NOT EXISTS (SELECT 1 FROM badge_preferences WHERE user_id = :userId AND visibility = 'Hidden')
        ORDER BY track, event_id
        """)
        .param("userId", userId)
        .query((row, number) -> new BadgeProgress(
            Track.valueOf(row.getString("track")), row.getObject("event_id", UUID.class),
            row.getInt("qualifying_count"), Tier.valueOf(row.getString("tier"))))
        .list();
  }

  @Override
  public BadgeSettings settings(UUID userId) {
    return jdbc.sql("SELECT earning_since, visibility FROM badge_preferences WHERE user_id = ?")
        .param(userId).query((rs, n) -> {
          var since = rs.getObject("earning_since", OffsetDateTime.class);
          return new BadgeSettings(since == null ? null : since.toInstant(), Visibility.valueOf(rs.getString("visibility")));
        }).optional().orElse(BadgeSettings.DEFAULT);
  }

  @Override
  public void saveSettings(UUID userId, boolean enabled, Visibility visibility) {
    // Keep the original opt-in boundary across visibility changes and repeated PUTs.
    jdbc.sql("""
        INSERT INTO badge_preferences (user_id, earning_since, visibility)
        VALUES (:user, CASE WHEN :enabled THEN clock_timestamp() END, :visibility)
        ON CONFLICT (user_id) DO UPDATE SET visibility = excluded.visibility,
          earning_since = CASE WHEN :enabled THEN coalesce(badge_preferences.earning_since, excluded.earning_since) END
        """).param("user", userId).param("enabled", enabled).param("visibility", visibility.name()).update();
  }

  @Override
  public boolean withdrawExisting(ReportCredit credit) {
    return jdbc.sql("""
        UPDATE report_credit SET confirmed = false, version = :version
        WHERE report_id = :report AND event_id = :event AND user_id = :user AND version < :version
        """).param("version", credit.version()).param("report", credit.reportId())
        .param("event", credit.eventId()).param("user", credit.userId()).update() == 1;
  }

  @Override
  public boolean recordMessage(UUID messageId) {
    return jdbc.sql("INSERT INTO processed_message (message_id) VALUES (?) ON CONFLICT DO NOTHING")
        .param(messageId).update() == 1;
  }

  @Override
  public void lockAccount(UUID userId) {
    jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))")
        .param(userId.toString()).query().singleRow();
  }

  @Override
  public boolean creditAttendance(UUID userId, UUID eventId) {
    // Scope the fingerprint to the account so two people at the same event have different keys.
    return jdbc.sql("""
        INSERT INTO attendance_credit (user_id, event_key)
        VALUES (:user, sha256(uuid_send(:user) || uuid_send(:event)))
        ON CONFLICT DO NOTHING
        """).param("user", userId).param("event", eventId).update() == 1;
  }

  @Override
  public int attendanceCount(UUID userId) {
    return jdbc.sql("SELECT count(*) FROM attendance_credit WHERE user_id = ?")
        .param(userId).query(Integer.class).single();
  }

  @Override
  public boolean applyIfNewer(ReportCredit credit) {
    return jdbc.sql("""
        INSERT INTO report_credit (report_id, user_id, event_id, version, confirmed)
        VALUES (?, ?, ?, ?, ?)
        ON CONFLICT (report_id) DO UPDATE SET version = excluded.version, confirmed = excluded.confirmed
        WHERE report_credit.version < excluded.version
          AND report_credit.user_id = excluded.user_id AND report_credit.event_id = excluded.event_id
        """).params(credit.reportId(), credit.userId(), credit.eventId(), credit.version(), credit.confirmed())
        .update() == 1;
  }

  @Override
  public ReportHistory.Counts confirmedCounts(UUID userId, UUID eventId) {
    return jdbc.sql("""
        SELECT count(*) AS total, count(*) FILTER (WHERE event_id = ?) AS in_event
        FROM report_credit WHERE user_id = ? AND confirmed
        """).params(eventId, userId)
        .query((row, number) -> new ReportHistory.Counts(row.getInt("total"), row.getInt("in_event")))
        .single();
  }

  @Override
  public void saveProgress(UUID userId, Track track, UUID eventId, int count, Tier tier) {
    jdbc.sql("""
        INSERT INTO badge_progress (user_id, track, event_id, qualifying_count, tier)
        VALUES (?, ?, ?, ?, ?)
        ON CONFLICT ON CONSTRAINT badge_progress_key DO UPDATE
        SET qualifying_count = excluded.qualifying_count, tier = excluded.tier
        """).params(userId, track.name(), eventId, count, tier.name()).update();
  }

  @Override
  public void removeProgress(UUID userId, Track track, UUID eventId) {
    jdbc.sql("""
        DELETE FROM badge_progress
        WHERE user_id = ? AND track = ? AND event_id IS NOT DISTINCT FROM ?
        """).params(userId, track.name(), eventId).update();
  }

  @Override
  public int deleteProgress(UUID userId) {
    return jdbc.sql("DELETE FROM badge_progress WHERE user_id = ?").param(userId).update();
  }

  @Override
  public int deleteCredits(UUID userId) {
    return jdbc.sql("DELETE FROM report_credit WHERE user_id = ?").param(userId).update();
  }

  @Override
  public int deletePreferences(UUID userId) {
    return jdbc.sql("DELETE FROM badge_preferences WHERE user_id = ?").param(userId).update();
  }
}
