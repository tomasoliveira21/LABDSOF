package pt.isep.labdsof.events.adapters.in.web;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;
import pt.isep.labdsof.events.adapters.in.web.generated.api.AnnouncementsApi;
import pt.isep.labdsof.events.adapters.in.web.generated.model.Announcement;
import pt.isep.labdsof.events.adapters.in.web.generated.model.AnnouncementChange;
import pt.isep.labdsof.events.adapters.in.web.generated.model.AnnouncementFeed;
import pt.isep.labdsof.events.adapters.in.web.generated.model.EditAnnouncement;
import pt.isep.labdsof.events.adapters.in.web.generated.model.NewAnnouncement;
import pt.isep.labdsof.events.application.AnnouncementService;
import pt.isep.labdsof.events.application.Announcements;

@RestController
class AnnouncementsController implements AnnouncementsApi {

  private static final Logger log = LoggerFactory.getLogger(AnnouncementsController.class);
  private final AnnouncementService service;

  AnnouncementsController(AnnouncementService service) {
    this.service = service;
  }

  @Override
  public ResponseEntity<AnnouncementFeed> listAnnouncements(UUID eventId, Long after) {
    var feed = service.list(TokenIdentity.currentUserId(), eventId, after);
    return ResponseEntity.ok(new AnnouncementFeed(utc(feed.serverTime()), Long.toString(feed.cursor()), feed.canPublish(),
        feed.items().stream().map(AnnouncementsController::change).toList()));
  }

  @Override
  public ResponseEntity<Announcement> publishAnnouncement(UUID eventId, NewAnnouncement request) {
    var user = TokenIdentity.currentUserId();
    var posted = service.publish(user, eventId, request.message(), instant(request.expiresAt()));
    audit(user, eventId, posted.announcementId(), posted.publishedAt(), "Published an announcement (US-44)");
    return ResponseEntity.status(HttpStatus.CREATED).body(response(posted));
  }

  @Override
  public ResponseEntity<Announcement> editAnnouncement(UUID eventId, UUID announcementId, EditAnnouncement request) {
    var user = TokenIdentity.currentUserId();
    var edited = service.edit(user, eventId, announcementId, request.message(), instant(request.expiresAt()),
        Boolean.TRUE.equals(request.clearExpiry()));
    audit(user, eventId, announcementId, edited.editedAt(), "Edited an announcement (US-45)");
    return ResponseEntity.ok(response(edited));
  }

  @Override
  public ResponseEntity<Void> removeAnnouncement(UUID eventId, UUID announcementId) {
    var user = TokenIdentity.currentUserId();
    var removedAt = service.remove(user, eventId, announcementId);
    audit(user, eventId, announcementId, removedAt, "Removed an announcement (US-45)");
    return ResponseEntity.noContent().build();
  }

  private static void audit(UUID user, UUID event, UUID id, Instant at, String action) {
    log.atInfo().addKeyValue("userId", user.toString()).addKeyValue("eventId", event.toString())
        .addKeyValue("announcementId", id.toString()).addKeyValue("at", at.toString()).log(action);
  }

  private static AnnouncementChange change(Announcements.Change change) {
    var item = change.notice();
    if (item == null) {
      return new AnnouncementChange(change.announcementId(), null, null, null, null, true);
    }
    return new AnnouncementChange(item.announcementId(), item.message(), utc(item.publishedAt()),
        utc(item.expiresAt()), utc(item.editedAt()), null);
  }

  private static Announcement response(pt.isep.labdsof.events.domain.Announcement item) {
    return new Announcement(item.announcementId(), item.message(), utc(item.publishedAt()),
        utc(item.expiresAt()), utc(item.editedAt()));
  }

  private static OffsetDateTime utc(Instant value) {
    return value == null ? null : value.atOffset(ZoneOffset.UTC);
  }

  private static Instant instant(OffsetDateTime value) {
    return value == null ? null : value.toInstant();
  }
}
