package pt.isep.labdsof.badges.adapters.in.messaging;

import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.slf4j.spi.LoggingEventBuilder;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import pt.isep.labdsof.badges.application.AccountService;
import pt.isep.labdsof.badges.application.AccountService.Outcome;
import pt.isep.labdsof.badges.domain.AccountDeletion;
import pt.isep.labdsof.badges.domain.AccountStatus;
import pt.isep.labdsof.badges.domain.AccountStatusChange;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Consumes what Auth &amp; Users says about an account (spec US-05 D20): UserStatusChanged keeps its status and
 * UserDeleted deletes its badges, report credits and preferences and keeps the tombstone. Other types are
 * acknowledged and logged. Each message handled writes one INFO line with the userId, the opaque sub, and nothing else
 * about the user (AC-8).
 */
@Component
class AccountListener {

  static final String QUEUE = "badges.auth-users-events";

  private static final Logger log = LoggerFactory.getLogger(AccountListener.class);

  private final AccountService accounts;
  private final DeadLetters deadLetters;
  private final JsonMapper json;

  record Envelope(UUID messageId, String type, Integer schemaVersion, Instant occurredAt, String producer,
      String actorUserId, JsonNode payload) {}

  /** The userId is read as text, so that its canonical form can be checked (spec US-05 D7). */
  record StatusPayload(String userId, AccountStatus status, Long version) {}

  record DeletedPayload(String userId, Instant deletedAt, Long version) {}

  AccountListener(AccountService accounts, DeadLetters deadLetters, JsonMapper json) {
    this.accounts = accounts;
    this.deadLetters = deadLetters;
    this.json = json.rebuild()
        .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, DeserializationFeature.ACCEPT_FLOAT_AS_INT)
        .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS).build();
  }

  // One consumer: UserDeleted is ordered against the other messages about the account on this queue (spec US-05 D4)
  @RabbitListener(queues = QUEUE, concurrency = "1")
  void receive(Message message) {
    try (var ignored = MDC.putCloseable("correlationId", ReportListener.correlationId(message))) {
      Runnable apply;
      try {
        apply = read(message);
      } catch (JacksonException | IllegalArgumentException invalid) {
        // Parser exceptions may contain the user's identity. Never log or forward their text.
        deadLetters.invalid(message, invalid);
        return;
      }
      // A database failure propagates: retried, then dead-lettered
      apply.run();
    }
  }

  private Runnable read(Message message) {
    var event = json.readValue(message.getBody(), Envelope.class);
    if (event == null || event.messageId() == null || event.type() == null || event.occurredAt() == null
        || event.actorUserId() == null || !"auth-users".equals(event.producer())
        || !Integer.valueOf(1).equals(event.schemaVersion())) {
      throw new IllegalArgumentException("Invalid account envelope");
    }
    return switch (event.type()) {
      case "UserStatusChanged" -> {
        var p = payload(event, StatusPayload.class);
        var change = new AccountStatusChange(canonical(p.userId()), p.status(), required(p.version()));
        yield () -> changeStatus(event, change);
      }
      case "UserDeleted" -> {
        var p = payload(event, DeletedPayload.class);
        var deletion = new AccountDeletion(canonical(p.userId()), required(p.deletedAt()), required(p.version()));
        yield () -> delete(event, deletion);
      }
      default -> () -> log.atInfo()
          .addKeyValue("messageId", event.messageId().toString())
          .addKeyValue("type", event.type())
          .log("Event type not handled by Badges; acknowledged");
    };
  }

  private void changeStatus(Envelope event, AccountStatusChange change) {
    var outcome = accounts.apply(event.messageId(), change);
    line(event, outcome, change.userId())
        .addKeyValue("status", change.status().name())
        .addKeyValue("version", change.version())
        .log(outcome == Outcome.DELETED_ACCOUNT
            ? "Message about a deleted account dropped"
            : "UserStatusChanged applied to the account status copy");
  }

  private void delete(Envelope event, AccountDeletion deletion) {
    var result = accounts.apply(event.messageId(), deletion);
    line(event, result.outcome(), deletion.userId())
        .addKeyValue("badges", result.badges())
        .addKeyValue("reportCredits", result.credits())
        .addKeyValue("preferences", result.preferences())
        .log("UserDeleted applied to the account's badges");
  }

  private static LoggingEventBuilder line(Envelope event, Outcome outcome, UUID userId) {
    return log.atInfo()
        .addKeyValue("messageId", event.messageId().toString())
        .addKeyValue("type", event.type())
        .addKeyValue("outcome", outcome.name())
        .addKeyValue("userId", userId.toString());
  }

  private <T> T payload(Envelope event, Class<T> type) {
    return required(json.treeToValue(required(event.payload()), type));
  }

  /** {@code UUID.fromString} alone also accepts upper case, which would name another account than the token's sub. */
  private static UUID canonical(String userId) {
    var parsed = UUID.fromString(required(userId));
    if (!parsed.toString().equals(userId)) {
      throw new IllegalArgumentException("Invalid user");
    }
    return parsed;
  }

  private static <T> T required(T value) {
    if (value == null) {
      throw new IllegalArgumentException("Incomplete account event");
    }
    return value;
  }
}
