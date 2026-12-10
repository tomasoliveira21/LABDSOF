package pt.isep.labdsof.reports.adapters.out.metrics;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import pt.isep.labdsof.reports.domain.TriageSuggestion;

@Component
public class TriageCohortMetrics {

  private static final Logger log = LoggerFactory.getLogger(TriageCohortMetrics.class);
  private static final Duration WINDOW = Duration.ofHours(1);
  private static final Duration DEADLINE = TriageSuggestion.TRIAGE_DEADLINE;
  private static final Counts UNAVAILABLE = new Counts(Double.NaN, Double.NaN);

  private final JdbcClient jdbc;
  private final Clock clock;
  private volatile Counts counts = UNAVAILABLE;

  public TriageCohortMetrics(JdbcClient jdbc, Clock clock) {
    this.jdbc = jdbc;
    this.clock = clock;
  }

  @Scheduled(fixedDelayString = "${farol.triage.cohort.refresh:15s}")
  void refresh() {
    try {
      counts = measure(clock.instant());
    } catch (DataAccessException failure) {
      counts = UNAVAILABLE;
      log.warn("Could not measure the mature AI triage cohort", failure);
    }
  }

  Counts measure(Instant now) {
    var matureBefore = now.minus(DEADLINE);
    return jdbc.sql("""
        SELECT count(*) AS eligible,
               count(*) FILTER (WHERE t.suggestion_stored_at >= r.submitted_at
                 AND t.suggestion_stored_at <= r.submitted_at + make_interval(secs => :deadlineSeconds))
                 AS valid_on_time
        FROM help_request r LEFT JOIN triage_suggestion t ON t.request_id = r.id AND t.event_id = r.event_id
        WHERE r.submitted_at >= :windowStart AND r.submitted_at < :matureBefore
        """)
        .param("deadlineSeconds", (double) DEADLINE.toSeconds())
        .param("windowStart", Timestamp.from(matureBefore.minus(WINDOW)))
        .param("matureBefore", Timestamp.from(matureBefore))
        .query((row, number) -> new Counts(row.getLong("eligible"), row.getLong("valid_on_time")))
        .single();
  }

  public double eligible() {
    return counts.eligible();
  }

  public double validOnTime() {
    return counts.validOnTime();
  }

  record Counts(double eligible, double validOnTime) {}
}
