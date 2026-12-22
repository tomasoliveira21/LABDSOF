package pt.isep.labdsof.events.application;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.isep.labdsof.events.domain.Announcement;
import pt.isep.labdsof.events.domain.EventStatus;
import pt.isep.labdsof.events.domain.Permission;

@Service
public class AnnouncementService {

  public record Feed(Instant serverTime, long cursor, boolean canPublish, List<Announcement> items) {}

  private final EventReader reader;
  private final Announcements announcements;

  AnnouncementService(EventReader reader, Announcements announcements) {
    this.reader = reader;
    this.announcements = announcements;
  }

  @Transactional(readOnly = true)
  public Feed list(UUID user, UUID event, long after) {
    var member = reader.of(user, event);
    boolean canPublish = member.event().status() == EventStatus.Published
        && reader.hasPermission(member.membership(), Permission.ANNOUNCEMENTS_PUBLISH);
    var boundary = announcements.readBoundary(event);
    return new Feed(boundary.serverTime(), boundary.position(), canPublish, announcements.active(event, after, boundary));
  }

  @Transactional
  public Announcement publish(UUID user, UUID event, String message, Instant expiresAt) {
    if (reader.with(user, event, Permission.ANNOUNCEMENTS_PUBLISH).event().status() != EventStatus.Published) {
      throw new EventNotOpenException();
    }
    var notice = new Announcement(UUID.randomUUID(), message, announcements.publicationTime(event),
        expiresAt == null ? null : expiresAt.truncatedTo(ChronoUnit.MICROS));
    announcements.insert(event, notice);
    return notice;
  }
}
