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
import pt.isep.labdsof.events.adapters.in.web.generated.model.AnnouncementFeed;
import pt.isep.labdsof.events.adapters.in.web.generated.model.NewAnnouncement;
import pt.isep.labdsof.events.application.AnnouncementService;

@RestController
class AnnouncementsController implements AnnouncementsApi {

  private static final Logger log = LoggerFactory.getLogger(AnnouncementsController.class);
  private final AnnouncementService service;

  AnnouncementsController(AnnouncementService service) {
    this.service = service;
  }

  @Override
  public ResponseEntity<AnnouncementFeed> listAnnouncements(UUID eventId, Long after) {
    var feed = service.list(TokenIdentity.currentUserId(), eventId, after == null ? 0 : after);
    return ResponseEntity.ok(new AnnouncementFeed(utc(feed.serverTime()), Long.toString(feed.cursor()), feed.canPublish(),
        feed.items().stream().map(AnnouncementsController::response).toList()));
  }

  @Override
  public ResponseEntity<Announcement> publishAnnouncement(UUID eventId, NewAnnouncement request) {
    var user = TokenIdentity.currentUserId();
    var posted = service.publish(user, eventId, request.message(), instant(request.expiresAt()));
    log.atInfo().addKeyValue("userId", user.toString()).addKeyValue("eventId", eventId.toString())
        .addKeyValue("announcementId", posted.announcementId().toString())
        .addKeyValue("at", posted.publishedAt().toString()).log("Published an announcement (US-44)");
    return ResponseEntity.status(HttpStatus.CREATED).body(response(posted));
  }

  private static Announcement response(pt.isep.labdsof.events.domain.Announcement item) {
    return new Announcement(item.announcementId(), item.message(), utc(item.publishedAt()), utc(item.expiresAt()));
  }

  private static OffsetDateTime utc(Instant value) {
    return value == null ? null : value.atOffset(ZoneOffset.UTC);
  }

  private static Instant instant(OffsetDateTime value) {
    return value == null ? null : value.toInstant();
  }
}
