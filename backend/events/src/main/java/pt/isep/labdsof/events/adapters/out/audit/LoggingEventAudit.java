package pt.isep.labdsof.events.adapters.out.audit;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import pt.isep.labdsof.events.application.EventAudit;
import pt.isep.labdsof.events.domain.EventStatus;

/**
 * Logs a publish at INFO with pseudonymous values only (US-11 D7, M-10). The request's correlation id is already
 * in the MDC, so the line carries it. The join code is never logged: nothing downstream needs it, and it is the
 * one value of the row that should not spread through the log pipeline.
 */
@Component
class LoggingEventAudit implements EventAudit {

  private static final Logger log = LoggerFactory.getLogger(LoggingEventAudit.class);

  @Override
  public void published(UUID userId, UUID eventId, Instant at, EventStatus status, long version) {
    log.atInfo()
        .addKeyValue("userId", userId.toString())
        .addKeyValue("eventId", eventId.toString())
        .addKeyValue("at", at.toString())
        .addKeyValue("status", status.name())
        .addKeyValue("version", version)
        .log("Published an event (US-11)");
  }

  /** US-09 D7: the status the FarolAdmin moved the event to, which says whether it was suspended or reactivated. */
  @Override
  public void statusChanged(UUID userId, UUID eventId, Instant at, EventStatus status, long version) {
    log.atInfo()
        .addKeyValue("userId", userId.toString())
        .addKeyValue("eventId", eventId.toString())
        .addKeyValue("at", at.toString())
        .addKeyValue("status", status.name())
        .addKeyValue("version", version)
        .log("Changed an event's status (US-09)");
  }

  /** US-10 D7: which details the EventAdmin changed, never what they were changed to or from. */
  @Override
  public void edited(UUID userId, UUID eventId, Instant at, List<String> fields, long version) {
    log.atInfo()
        .addKeyValue("userId", userId.toString())
        .addKeyValue("eventId", eventId.toString())
        .addKeyValue("at", at.toString())
        .addKeyValue("fields", String.join(",", fields))
        .addKeyValue("version", version)
        .log("Edited an event's details (US-10)");
  }

  @Override
  public void created(UUID userId, UUID eventId, Instant at) {
    log.atInfo()
        .addKeyValue("userId", userId.toString())
        .addKeyValue("eventId", eventId.toString())
        .addKeyValue("at", at.toString())
        .log("Created an event as a draft (US-06)");
  }

  @Override
  public void notPlatformAdmin(UUID userId, Instant at, String operation) {
    log.atWarn()
        .addKeyValue("userId", userId.toString())
        .addKeyValue("at", at.toString())
        .addKeyValue("operation", operation)
        .log("Refused a platform operation to a caller who is not the FarolAdmin (US-06, US-07)");
  }
}
