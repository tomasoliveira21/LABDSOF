package pt.isep.labdsof.authusers.adapters.out.audit;

import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import pt.isep.labdsof.authusers.application.AccountAudit;

/** Logs the record of the accepted terms at INFO, never with the e-mail or the name (US-03 D8, M-10). */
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
}
