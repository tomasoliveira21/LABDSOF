package pt.isep.labdsof.authusers.adapters.out.audit;

import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import pt.isep.labdsof.authusers.application.AccountAudit;

/**
 * Logs the terms, the name changes and each step of a deletion, never with the e-mail or the name (US-03 D8,
 * US-04 AC-3, US-05 AC-8, M-10). A deletion that has to be tried again is a WARN, everything else an INFO.
 */
@Component
class LoggingAccountAudit implements AccountAudit {

  private static final Logger log = LoggerFactory.getLogger(LoggingAccountAudit.class);

  @Override
  public void termsRecorded(UUID userId, String termsVersion, Instant acceptedAt) {
    log.atInfo()
        .addKeyValue("userId", userId.toString())
        .addKeyValue("termsVersion", termsVersion)
        .addKeyValue("acceptedAt", acceptedAt.toString())
        .log("Recorded the accepted terms (US-03)");
  }

  @Override
  public void displayNameChanged(UUID userId, long version) {
    log.atInfo()
        .addKeyValue("userId", userId.toString())
        .addKeyValue("version", version)
        .log("Followed the name in the token (US-04)");
  }

  @Override
  public void deletionRefused(UUID userId, DeletionRefusal refusal, int events) {
    log.atInfo()
        .addKeyValue("userId", userId.toString())
        .addKeyValue("refusal", refusal.name())
        .addKeyValue("events", events)
        .log("Refused to delete the account (US-05)");
  }

  @Override
  public void deletionRequested(UUID userId, long version) {
    log.atInfo()
        .addKeyValue("userId", userId.toString())
        .addKeyValue("version", version)
        .log("Account deletion requested (US-05)");
  }

  @Override
  public void identityDeleted(UUID userId, boolean alreadyGone) {
    log.atInfo()
        .addKeyValue("userId", userId.toString())
        .addKeyValue("alreadyGone", alreadyGone)
        .log("Deleted the user in Keycloak (US-05)");
  }

  @Override
  public void deletionPostponed(UUID userId, int attempts, Instant nextAttemptAt, String reason) {
    log.atWarn()
        .addKeyValue("userId", userId.toString())
        .addKeyValue("attempts", attempts)
        .addKeyValue("nextAttemptAt", nextAttemptAt.toString())
        .addKeyValue("reason", reason)
        .log("Account deletion not finished, it will be tried again (US-05)");
  }

  @Override
  public void deletionFinished(UUID userId, long version) {
    log.atInfo()
        .addKeyValue("userId", userId.toString())
        .addKeyValue("version", version)
        .log("Account deleted (US-05)");
  }
}
