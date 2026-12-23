package pt.isep.labdsof.events.adapters.out.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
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
  public Instant lockForChange(UUID eventId) {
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
  public Optional<Announcement> findActive(UUID eventId, UUID id, Instant now) {
    return jdbc.sql("""
        SELECT announcement_id, message, published_at, expires_at, edited_at, version FROM announcement
        WHERE event_id = ? AND announcement_id = ? AND removed_at IS NULL
          AND (expires_at IS NULL OR expires_at > ?)
        """).params(eventId, id, utc(now)).query((rs, n) -> notice(rs)).optional();
  }

  @Override
  public void update(UUID eventId, Announcement notice) {
    jdbc.sql("""
        UPDATE announcement SET message = :message, version = :version, edited_at = :edited, expires_at = :expiry,
          publication_position = coalesce(publication_position, feed_position),
          feed_position = (SELECT max(feed_position) + 1 FROM announcement WHERE event_id = :event)
        WHERE event_id = :event AND announcement_id = :id
        """).param("event", eventId).param("id", notice.announcementId()).param("message", notice.message())
        .param("version", notice.version()).param("edited", utc(notice.editedAt())).param("expiry", utc(notice.expiresAt())).update();
  }

  @Override
  public void remove(UUID eventId, UUID id, Instant now) {
    jdbc.sql("""
        UPDATE announcement SET message = '[removed]', removed_at = :now,
          expires_at = greatest(:now, published_at + interval '1 microsecond'),
          publication_position = coalesce(publication_position, feed_position),
          feed_position = (SELECT max(feed_position) + 1 FROM announcement WHERE event_id = :event)
        WHERE event_id = :event AND announcement_id = :id
        """).param("event", eventId).param("id", id).param("now", utc(now)).update();
  }

  @Override
  public List<Change> changes(UUID eventId, Long after, Boundary boundary) {
    // A shortened expiry may already have passed when a client next polls with the old deadline.
    return jdbc.sql("""
        SELECT announcement_id, message, published_at, expires_at, edited_at, version,
               removed_at IS NOT NULL OR expires_at <= :now AS removed
        FROM announcement
        WHERE event_id = :event AND feed_position > :after AND feed_position <= :cursor
          AND (:delta OR (removed_at IS NULL AND (expires_at IS NULL OR expires_at > :now)))
        ORDER BY coalesce(publication_position, feed_position) DESC
        """).param("event", eventId).param("after", after == null ? 0L : after).param("delta", after != null)
        .param("cursor", boundary.position()).param("now", utc(boundary.serverTime()))
        .query((rs, n) -> new Change(rs.getObject("announcement_id", UUID.class),
            rs.getBoolean("removed") ? null : notice(rs))).list();
  }

  private static Announcement notice(ResultSet rs) throws SQLException {
    var expiry = rs.getTimestamp("expires_at");
    var edited = rs.getTimestamp("edited_at");
    return new Announcement(rs.getObject("announcement_id", UUID.class), rs.getString("message"),
        rs.getTimestamp("published_at").toInstant(), expiry == null ? null : expiry.toInstant(),
        edited == null ? null : edited.toInstant(), rs.getInt("version"));
  }

  private static OffsetDateTime utc(Instant time) {
    return time == null ? null : time.atOffset(ZoneOffset.UTC);
  }
}
