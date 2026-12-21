package pt.isep.labdsof.events.adapters.out.persistence;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pt.isep.labdsof.events.application.Announcements;
import pt.isep.labdsof.events.domain.Announcement;

@Repository
class JdbcAnnouncements implements Announcements {

  private final JdbcClient jdbc;

  JdbcAnnouncements(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  // Readers can poll together. A publisher holds the exclusive lock from timestamp allocation
  // through commit. Sample the database clock AFTER waiting, never the transaction start time.
  @Override
  public Instant readBoundary(UUID eventId) {
    jdbc.sql("SELECT pg_advisory_xact_lock_shared(hashtextextended(?, 44))")
        .param(eventId.toString()).query().singleRow();
    return now();
  }

  @Override
  public Instant publicationTime(UUID eventId) {
    jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(?, 44))")
        .param(eventId.toString()).query().singleRow();
    return now();
  }

  private Instant now() {
    return jdbc.sql("SELECT clock_timestamp()").query(OffsetDateTime.class).single().toInstant();
  }

  @Override
  public void insert(UUID eventId, Announcement notice) {
    jdbc.sql("""
        INSERT INTO announcement (announcement_id, event_id, message, published_at, expires_at)
        VALUES (?, ?, ?, ?, ?)
        """).params(notice.announcementId(), eventId, notice.message(), utc(notice.publishedAt()),
            utc(notice.expiresAt())).update();
  }

  @Override
  public List<Announcement> active(UUID eventId, Instant since, Instant before) {
    // Half-open intervals also cover a publication at exactly the previous poll's boundary.
    return jdbc.sql("""
        SELECT announcement_id, message, published_at, expires_at FROM announcement
        WHERE event_id = :event AND published_at >= coalesce(:since, '-infinity'::timestamptz)
          AND published_at < :before AND (expires_at IS NULL OR expires_at > :before)
        ORDER BY published_at DESC, announcement_id
        """).param("event", eventId).param("since", utc(since)).param("before", utc(before))
        .query((rs, n) -> {
          var expiry = rs.getObject("expires_at", OffsetDateTime.class);
          return new Announcement(rs.getObject("announcement_id", UUID.class), rs.getString("message"),
              rs.getTimestamp("published_at").toInstant(), expiry == null ? null : expiry.toInstant());
        }).list();
  }

  private static OffsetDateTime utc(Instant time) {
    return time == null ? null : time.atOffset(ZoneOffset.UTC);
  }
}
