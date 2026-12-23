package pt.isep.labdsof.badges.adapters.in.messaging;

import java.time.Instant;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import pt.isep.labdsof.badges.application.ReportHistory;
import pt.isep.labdsof.badges.domain.ReportCredit;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.json.JsonMapper;

@Component
class ReportListener {

  private static final Logger log = LoggerFactory.getLogger(ReportListener.class);
  private static final Pattern CORRELATION = Pattern.compile("[A-Za-z0-9-]{8,64}");
  private final ReportHistory history;
  private final DeadLetters deadLetters;
  private final JsonMapper json;

  record Envelope(UUID messageId, String type, Integer schemaVersion, Instant occurredAt, String producer,
      UUID eventId, String actorUserId, Payload payload) {}

  record Payload(UUID reportId, String reporterUserId, String type, Boolean confirmed,
      Instant confirmedAt, Instant revokedAt, Long version) {}

  ReportListener(ReportHistory history, DeadLetters deadLetters, JsonMapper json) {
    this.history = history;
    this.deadLetters = deadLetters;
    this.json = json.rebuild()
        .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, DeserializationFeature.ACCEPT_FLOAT_AS_INT)
        .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS).build();
  }

  @RabbitListener(queues = "badges.reports-events")
  void receive(Message message) {
    try (var ignored = MDC.putCloseable("correlationId", correlationId(message))) {
      Envelope event;
      ReportCredit credit;
      try {
        event = json.readValue(message.getBody(), Envelope.class);
        credit = readCredit(event);
      } catch (JacksonException | IllegalArgumentException invalid) {
        // Parser exceptions may contain the reporter's identity. Never log or forward their text.
        deadLetters.invalid(message, invalid);
        return;
      }
      if (credit == null) {
        log.info("Ignored report without an eligible reporter");
        return;
      }
      var decision = event.payload();
      var outcome = history.apply(event.messageId(), credit,
          credit.confirmed() ? decision.confirmedAt() : decision.revokedAt());
      log.info("Report history {} for {}", outcome, event.type());
    }
  }

  /** The message's correlation id, or a new one when it has none or an unsafe one. */
  static String correlationId(Message message) {
    var id = message.getMessageProperties().getCorrelationId();
    return id != null && CORRELATION.matcher(id).matches() ? id : UUID.randomUUID().toString();
  }

  private static ReportCredit readCredit(Envelope event) {
    if (event == null || event.messageId() == null || event.eventId() == null || event.occurredAt() == null
        || event.actorUserId() == null || !"reports".equals(event.producer())
        || !Integer.valueOf(1).equals(event.schemaVersion())) {
      throw new IllegalArgumentException("Invalid report envelope");
    }
    var p = event.payload();
    if (p == null || p.reportId() == null || p.reporterUserId() == null || p.type() == null || p.type().isBlank()
        || p.version() == null || p.version() < 1 || p.confirmed() == null) {
      throw new IllegalArgumentException("Incomplete report state");
    }
    // A manual replay through the default exchange uses the queue name as the routing key.
    boolean valid = p.confirmed()
        ? "ReportConfirmed".equals(event.type()) && p.confirmedAt() != null
        : "ReportUnconfirmed".equals(event.type()) && p.revokedAt() != null;
    if (!valid) {
      throw new IllegalArgumentException("Inconsistent report decision");
    }
    if (p.reporterUserId().isEmpty() || (p.confirmed() && p.reporterUserId().equals(event.actorUserId()))) {
      return null;
    }
    var user = UUID.fromString(p.reporterUserId());
    if (!user.toString().equals(p.reporterUserId())) {
      throw new IllegalArgumentException("Invalid reporter");
    }
    return new ReportCredit(p.reportId(), user, event.eventId(), p.version(), p.confirmed());
  }
}
