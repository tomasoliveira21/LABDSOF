package pt.isep.labdsof.transports.adapters.in.web;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;
import pt.isep.labdsof.transports.adapters.in.web.generated.api.TransportSourceApi;
import pt.isep.labdsof.transports.adapters.in.web.generated.model.TransportSourceStatus;
import pt.isep.labdsof.transports.application.SourceStatusService;

/** Whether the bus source is available, for the team's warning (spec US-43 AC-1 to AC-3, D2 to D4). */
@RestController
class TransportSourceController implements TransportSourceApi {

  private final SourceStatusService service;

  TransportSourceController(SourceStatusService service) {
    this.service = service;
  }

  @Override
  public ResponseEntity<TransportSourceStatus> getTransportSourceStatus(UUID eventId) {
    var status = service.status(eventId, TokenIdentity.userId());
    // Left out before the first valid import, never null (WebConfiguration's mix-in)
    var lastValidImportAt = status.lastValidImportAt().map(at -> OffsetDateTime.ofInstant(at, ZoneOffset.UTC))
        .orElse(null);
    return ResponseEntity.ok(new TransportSourceStatus(status.available(), lastValidImportAt,
        status.busRouteCount()));
  }
}
