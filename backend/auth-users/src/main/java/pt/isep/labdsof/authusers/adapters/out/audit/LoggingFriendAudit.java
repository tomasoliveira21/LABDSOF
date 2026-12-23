package pt.isep.labdsof.authusers.adapters.out.audit;

import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.spi.LoggingEventBuilder;
import org.springframework.stereotype.Component;
import pt.isep.labdsof.authusers.application.FriendAudit;

/**
 * Logs what is done about friends at INFO and every refusal at WARN, with the actor and the time only (US-61 D17,
 * M-10). The request's correlation id is already in the MDC, so each line carries it.
 */
@Component
class LoggingFriendAudit implements FriendAudit {

  private static final Logger log = LoggerFactory.getLogger(LoggingFriendAudit.class);

  @Override
  public void linkCreated(UUID actorUserId, Instant at) {
    by(log.atInfo(), actorUserId, at).log("Created a friend link (US-61)");
  }

  @Override
  public void requestSent(UUID actorUserId, Instant at) {
    by(log.atInfo(), actorUserId, at).log("Sent a friend request (US-61)");
  }

  @Override
  public void accepted(UUID actorUserId, Instant at) {
    by(log.atInfo(), actorUserId, at).log("Accepted a friend request (US-61)");
  }

  @Override
  public void declined(UUID actorUserId, Instant at) {
    by(log.atInfo(), actorUserId, at).log("Declined a friend request (US-61)");
  }

  @Override
  public void removed(UUID actorUserId, Instant at) {
    by(log.atInfo(), actorUserId, at).log("Removed a friend (US-62)");
  }

  @Override
  public void refused(UUID actorUserId, Refusal refusal, Instant at) {
    by(log.atWarn(), actorUserId, at)
        .addKeyValue("refusal", refusal.name())
        .log("Refused a call about friends (US-61)");
  }

  private static LoggingEventBuilder by(LoggingEventBuilder line, UUID actorUserId, Instant at) {
    return line
        .addKeyValue("actorUserId", actorUserId.toString())
        .addKeyValue("at", at.toString());
  }
}
