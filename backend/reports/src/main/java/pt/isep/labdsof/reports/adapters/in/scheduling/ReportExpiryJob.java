package pt.isep.labdsof.reports.adapters.in.scheduling;

import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import pt.isep.labdsof.reports.application.ReportService;

/** Stores Expired for the reports whose time has passed, every interval (spec US-49 D3). */
@Component
class ReportExpiryJob {

  private final ReportService reports;

  ReportExpiryJob(ReportService reports) {
    this.reports = reports;
  }

  /** One run, with a correlation ID of its own for its log line. */
  @Scheduled(fixedDelayString = "${farol.reports.expiry-interval}",
      initialDelayString = "${farol.reports.expiry-interval}")
  void run() {
    MDC.put("correlationId", UUID.randomUUID().toString());
    try {
      reports.expireDue();
    } finally {
      MDC.remove("correlationId");
    }
  }
}
