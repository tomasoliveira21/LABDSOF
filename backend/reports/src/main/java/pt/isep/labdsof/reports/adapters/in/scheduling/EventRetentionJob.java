package pt.isep.labdsof.reports.adapters.in.scheduling;

import java.time.Clock;
import java.time.LocalDate;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import pt.isep.labdsof.reports.application.EventRetention;

/** Deletes what Reports keeps of an event 30 days after its end date (NFR-19, spec 346). */
@Component
class EventRetentionJob {

  private static final Logger log = LoggerFactory.getLogger(EventRetentionJob.class);

  private final EventRetention retention;
  private final Clock clock;

  EventRetentionJob(EventRetention retention, Clock clock) {
    this.retention = retention;
    this.clock = clock;
  }

  /** One run: totals and a correlation ID of its own in the log, never a person or an event (D12). */
  @Scheduled(cron = "${farol.retention.cron}", zone = "UTC")
  void run() {
    var now = clock.instant();
    var deleted = retention.deleteEndedBefore(
        LocalDate.ofInstant(now, EventRetention.ZONE).minusDays(EventRetention.DAYS), now);
    if (deleted.helpRequests() + deleted.reports() + deleted.messages() > 0) {
      MDC.put("correlationId", UUID.randomUUID().toString());
      try {
        log.info("Retention after the event (NFR-19): {} help requests anonymised, {} reports and {} messages deleted",
            deleted.helpRequests(), deleted.reports(), deleted.messages());
      } finally {
        MDC.remove("correlationId");
      }
    }
  }
}
