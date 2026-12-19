package pt.isep.labdsof.reports;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.binder.MeterBinder;
import java.time.Clock;
import java.time.Duration;
import org.springframework.amqp.rabbit.config.ContainerCustomizer;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.scheduling.annotation.EnableScheduling;
import pt.isep.labdsof.reports.adapters.out.metrics.TriageCohortMetrics;
import pt.isep.labdsof.reports.adapters.out.persistence.JdbcOutbox;
import pt.isep.labdsof.reports.domain.SubmitLimit;

@Configuration
@EnableScheduling
class ReportsConfiguration {

  @Bean
  Clock clock() {
    return Clock.systemUTC();
  }

  /** L-2 of ADR-013, in Reports since 24 November 2026: settings, tuned with the k6 results (spec US-23 D6). */
  @Bean
  @Primary
  SubmitLimit submitLimit(@Value("${farol.help-requests.limit:5}") int limit,
      @Value("${farol.help-requests.limit-window:10m}") Duration window) {
    return new SubmitLimit(limit, window);
  }

  /** L-3 of ADR-013, per account and event: settings, as L-2 (spec US-48 D7). */
  @Bean
  SubmitLimit reportLimit(@Value("${farol.reports.limit:5}") int limit,
      @Value("${farol.reports.limit-window:10m}") Duration window) {
    return new SubmitLimit(limit, window);
  }

  /** #148: farol_outbox_oldest_pending_seconds, read at each scrape (every 15 s); the outbox alert fires above 60 s. */
  @Bean
  MeterBinder outboxAge(JdbcOutbox outbox) {
    return registry -> Gauge.builder("farol.outbox.oldest.pending", outbox, JdbcOutbox::oldestPendingSeconds)
        .description("Age of the oldest unpublished outbox row; 0 when none is pending")
        .baseUnit("seconds")
        .register(registry);
  }

  @Bean
  MeterBinder usefulTriage(TriageCohortMetrics cohort) {
    return registry -> {
      Gauge.builder("farol.triage.window.eligible", cohort, TriageCohortMetrics::eligible)
          .description("Submitted requests in the mature one-hour triage cohort").register(registry);
      Gauge.builder("farol.triage.window.valid.on.time", cohort, TriageCohortMetrics::validOnTime)
          .description("Cohort requests with a validated suggestion stored within 30 seconds").register(registry);
    };
  }

  /**
   * Compose starts Reports and rabbitmq-setup together, so the broker may refuse the {@code reports} user
   * until setup has created it: keep retrying, as for missing queues, instead of stopping (spec D9).
   */
  @Bean
  ContainerCustomizer<SimpleMessageListenerContainer> retryRefusedLogin() {
    return container -> container.setPossibleAuthenticationFailureFatal(false);
  }
}
