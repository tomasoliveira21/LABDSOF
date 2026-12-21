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

  // The committed high-water mark bounds the next SELECT, including when a publication
  // commits between the two statements. Polls never need to lock one another or a writer.
  @Override
  public Boundary readBoundary(UUID eventId) {
    return jdbc.sql("""
        SELECT clock_timestamp(), coalesce(max(feed_position), 0) FROM announcement WHERE event_id = ?
        """).param(eventId).query((rs, n) -> new Boundary(rs.getTimestamp(1).toInstant(), rs.getLong(2))).single();
  }

  // Serialise position assignment through commit for this event only. A later position
  // cannot become visible before an earlier one, even across service instances.
  @Override
  public Instant publicationTime(UUID eventId) {
    jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(?, 44))")
        .param(eventId.toString()).query().singleRow();
    return jdbc.sql("SELECT clock_timestamp()").query(OffsetDateTime.class).single().toInstant();
  }

  @Override
  public void insert(UUID eventId, Announcement notice) {
    jdbc.sql("""
        INSERT INTO announcement (announcement_id, event_id, message, published_at, expires_at, feed_position)
        SELECT :id, :event, :message, :published, :expiry, coalesce(max(feed_position), 0) + 1
        FROM announcement WHERE event_id = :event
        """).param("id", notice.announcementId()).param("event", eventId).param("message", notice.message())
        .param("published", utc(notice.publishedAt())).param("expiry", utc(notice.expiresAt())).update();
  }

  @Override
  public List<Announcement> active(UUID eventId, long after, Boundary boundary) {
    return jdbc.sql("""
        SELECT announcement_id, message, published_at, expires_at FROM announcement
        WHERE event_id = :event AND feed_position > :after AND feed_position <= :cursor
          AND (expires_at IS NULL OR expires_at > :now)
        ORDER BY feed_position DESC
        """).param("event", eventId).param("after", after).param("cursor", boundary.position())
        .param("now", utc(boundary.serverTime()))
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
