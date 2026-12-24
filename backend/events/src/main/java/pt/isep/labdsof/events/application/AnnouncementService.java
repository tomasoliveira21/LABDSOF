package pt.isep.labdsof.events.application;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import pt.isep.labdsof.events.domain.Announcement;
import pt.isep.labdsof.events.domain.EventStatus;
import pt.isep.labdsof.events.domain.Permission;

@Service
public class AnnouncementService {

  public record Feed(Instant serverTime, long cursor, boolean canPublish, List<Announcements.Change> items) {}

  private final EventReader reader;
  private final Announcements announcements;

  AnnouncementService(EventReader reader, Announcements announcements) {
    this.reader = reader;
    this.announcements = announcements;
  }

  // An edit can move a row beyond the cursor between the boundary and the list query.
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Feed list(UUID user, UUID event, Long after) {
    var member = reader.of(user, event);
    boolean canPublish = member.event().status() == EventStatus.Published
        && reader.hasPermission(member.membership(), Permission.ANNOUNCEMENTS_PUBLISH);
    var boundary = announcements.readBoundary(event);
    return new Feed(boundary.serverTime(), boundary.position(), canPublish, announcements.changes(event, after, boundary));
  }

  @Transactional
  public Announcement publish(UUID user, UUID event, String message, Instant expiresAt) {
    var now = beginChange(user, event);
    var notice = new Announcement(UUID.randomUUID(), message, now, micros(expiresAt));
    announcements.insert(event, notice);
    return notice;
  }

  @Transactional
  public Announcement edit(UUID user, UUID event, UUID id, int version, String message, Instant expiresAt,
                           boolean clearExpiry) {
    var now = beginChange(user, event);
    var existing = current(event, id, now, version);
    var edited = existing.edit(message, micros(expiresAt), clearExpiry, now);
    announcements.update(event, edited);
    return edited;
  }

  @Transactional
  public Instant remove(UUID user, UUID event, UUID id, int version) {
    var now = beginChange(user, event);
    current(event, id, now, version);
    announcements.remove(event, id, now);
    return now;
  }

  // Check under the same event lock as the write, after checking access and visibility.
  private Announcement current(UUID event, UUID id, Instant now, int version) {
    var notice = announcements.findActive(event, id, now).orElseThrow(AnnouncementNotFoundException::new);
    if (notice.version() != version) {
      throw new AnnouncementChangedConcurrentlyException();
    }
    return notice;
  }

  private Instant beginChange(UUID user, UUID event) {
    if (reader.with(user, event, Permission.ANNOUNCEMENTS_PUBLISH).event().status() != EventStatus.Published) {
      throw new EventNotOpenException();
    }
    return announcements.lockForChange(event);
  }

  private static Instant micros(Instant time) {
    return time == null ? null : time.truncatedTo(ChronoUnit.MICROS);
  }
}
