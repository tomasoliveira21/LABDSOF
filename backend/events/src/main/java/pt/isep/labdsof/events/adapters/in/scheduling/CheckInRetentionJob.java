package pt.isep.labdsof.events.adapters.in.scheduling;

import java.time.Clock;
import java.time.LocalDate;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import pt.isep.labdsof.events.Correlation;
import pt.isep.labdsof.events.application.CheckInRetention;

@Component
class CheckInRetentionJob {
  private static final Logger log = LoggerFactory.getLogger(CheckInRetentionJob.class);
  private final CheckInRetention retention;
  private final Clock clock;

  CheckInRetentionJob(CheckInRetention retention, Clock clock) {
    this.retention = retention;
    this.clock = clock;
  }

  @Scheduled(cron = "${farol.check-in.retention-cron}", zone = "UTC")
  void run() {
    var deleted = retention.deleteEndedBefore(
        LocalDate.ofInstant(clock.instant(), CheckInRetention.ZONE).minusDays(CheckInRetention.DAYS));
    if (deleted.attendances() > 0 || deleted.messages() > 0) {
      log.atInfo().addKeyValue(Correlation.MDC_KEY, UUID.randomUUID().toString())
          .addKeyValue("attendances", deleted.attendances()).addKeyValue("messages", deleted.messages())
          .log("Expired venue check-ins (NFR-19)");
    }
  }
}
