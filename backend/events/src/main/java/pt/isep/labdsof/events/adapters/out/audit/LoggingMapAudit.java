package pt.isep.labdsof.events.adapters.out.audit;

import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import pt.isep.labdsof.events.application.MapAudit;
import pt.isep.labdsof.events.domain.EntranceStatus;
import pt.isep.labdsof.events.domain.PoiType;
import pt.isep.labdsof.events.domain.MapSourceType;

/**
 * Logs a map upload at INFO with pseudonymous values only (US-19 D11, M-10). The request's correlation id is
 * already in the MDC, so the line carries it. Neither the file name nor the file itself is logged: the event and
 * the version say which map it is, and the content is the one thing that must never reach the log pipeline.
 */
@Component
class LoggingMapAudit implements MapAudit {

  private static final Logger log = LoggerFactory.getLogger(LoggingMapAudit.class);

  @Override
  public void uploaded(UUID userId, UUID eventId, Instant at, int version, MapSourceType sourceType,
      long sourceSizeBytes) {
    log.atInfo()
        .addKeyValue("userId", userId.toString())
        .addKeyValue("eventId", eventId.toString())
        .addKeyValue("at", at.toString())
        .addKeyValue("mapVersion", version)
        .addKeyValue("sourceContentType", sourceType.contentType())
        .addKeyValue("sourceSizeBytes", sourceSizeBytes)
        .log("Uploaded a venue map version (US-19)");
  }

  @Override
  public void pointChanged(UUID userId, UUID eventId, Instant at, int mapVersion, UUID poiId, PoiType type,
      String action) {
    // The type says what kind of place it is; the name never appears, because an EventAdmin writes it freely and
    // it may well name a person or a business (US-20, M-10)
    log.atInfo()
        .addKeyValue("userId", userId.toString())
        .addKeyValue("eventId", eventId.toString())
        .addKeyValue("at", at.toString())
        .addKeyValue("mapVersion", mapVersion)
        .addKeyValue("poiId", poiId.toString())
        .addKeyValue("type", type.name())
        .addKeyValue("action", action)
        .log("Changed a point of interest (US-20)");
  }

  @Override
  public void entranceSet(UUID eventId, int mapVersion, UUID poiId, EntranceStatus status) {
    log.atInfo()
        .addKeyValue("userId", status.updatedBy().toString())
        .addKeyValue("eventId", eventId.toString())
        .addKeyValue("at", status.updatedAt().toString())
        .addKeyValue("mapVersion", mapVersion)
        .addKeyValue("poiId", poiId.toString())
        .addKeyValue("state", status.state().name())
        .log("Set the status of an entrance (US-59)");
  }

  @Override
  public void referencePointsSet(UUID userId, UUID eventId, Instant at, int mapVersion) {
    log.atInfo()
        .addKeyValue("userId", userId.toString())
        .addKeyValue("eventId", eventId.toString())
        .addKeyValue("at", at.toString())
        .addKeyValue("mapVersion", mapVersion)
        .log("Set the reference points of a map version (#251)");
  }
}
