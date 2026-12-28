package pt.isep.labdsof.events.adapters.in.web;

import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;
import pt.isep.labdsof.events.adapters.in.web.generated.api.AttendanceApi;
import pt.isep.labdsof.events.adapters.in.web.generated.model.VenueCode;
import pt.isep.labdsof.events.application.CheckInService;

@RestController
class AttendanceController implements AttendanceApi {
  private static final Logger log = LoggerFactory.getLogger(AttendanceController.class);
  private final CheckInService service;

  AttendanceController(CheckInService service) {
    this.service = service;
  }

  @Override
  public ResponseEntity<VenueCode> getVenueCode(UUID eventId) {
    var code = service.venueCode(TokenIdentity.currentUserId(), eventId);
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new VenueCode(code));
  }

  @Override
  public ResponseEntity<Void> checkIn(UUID eventId, VenueCode request) {
    var user = TokenIdentity.currentUserId();
    var outcome = service.checkIn(user, eventId, request.venueCode());
    log.atInfo().addKeyValue("userId", user.toString()).addKeyValue("eventId", eventId.toString())
        .addKeyValue("recorded", outcome == CheckInService.Outcome.RECORDED)
        .addKeyValue("outcome", outcome.name()).log("Venue check-in (US-58)");
    return ResponseEntity.noContent().build();
  }
}
