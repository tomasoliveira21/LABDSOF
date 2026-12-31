package pt.isep.labdsof.reports.adapters.in.messaging;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import pt.isep.labdsof.reports.application.AccountDeletionService;
import pt.isep.labdsof.reports.application.LocalCopyService;
import pt.isep.labdsof.reports.domain.AccountDeletion;
import pt.isep.labdsof.reports.domain.AccountStatus;
import pt.isep.labdsof.reports.domain.AccountStatusChange;
import pt.isep.labdsof.reports.domain.Category;
import pt.isep.labdsof.reports.domain.EventState;
import pt.isep.labdsof.reports.domain.Membership;
import pt.isep.labdsof.reports.domain.Permission;
import pt.isep.labdsof.reports.domain.Team;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Consumes MembershipChanged and UserStatusChanged (Auth & Users), TeamChanged and EventChanged (Events) into the
 * local copies (spec D7, spec US-05 D7, spec US-47 D6), and UserDeleted (Auth & Users) into the account's deletion
 * (spec US-05 D14).
 * An invalid message goes straight to the dead-letter queue (spec D8); other failures are retried first.
 */
@Component
class LocalCopyListener {

  private static final Logger log = LoggerFactory.getLogger(LocalCopyListener.class);
  private static final String EVENT_ID = "eventId";
  private static final String STATUS = "status";
  private static final String VERSION = "version";

  /** The envelope of API outline §7.1. */
  record Envelope(UUID messageId, String type, Integer schemaVersion, Instant occurredAt, String producer,
      UUID eventId, String actorUserId, JsonNode payload) {}

  record MembershipPayload(String userId, Membership.Role role, Membership.Status status,
      Set<UUID> teamIds, Long version) {}

  record TeamPayload(UUID teamId, String name, List<PermissionPayload> permissions,
      Set<Category> handledCategories, Boolean deleted, Long version) {}

  record PermissionPayload(String permission, Set<String> reportTypes) {}

  /** UserStatusChanged (spec US-05 D7): the account and its new status, by version. */
  record UserStatusPayload(String userId, AccountStatus status, Long version) {}

  /** UserDeleted (spec US-05 D7), validated here and applied by the deletion (spec US-05 D14). */
  record UserDeletedPayload(String userId, Instant deletedAt, Long version) {}

  /** Only what Reports keeps of EventChanged: the status (spec US-47 D6) and the end date (spec 346 D5). */
  record EventPayload(EventState.Status status, DatesPayload dates, Long version) {}

  record DatesPayload(LocalDate end) {}

  private final LocalCopyService copies;
  private final AccountDeletionService deletions;
  private final DeadLetters deadLetters;
  private final JsonMapper json;

  LocalCopyListener(LocalCopyService copies, AccountDeletionService deletions, DeadLetters deadLetters,
      JsonMapper json) {
    this.copies = copies;
    this.deletions = deletions;
    this.deadLetters = deadLetters;
    // Producers may add fields (contracts evolve by adding): tolerate unknown ones, unlike the REST API.
    this.json = json.rebuild().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
  }

  // One consumer: UserDeleted is ordered against MembershipChanged and UserStatusChanged on this queue (spec US-05 D4)
  @RabbitListener(queues = "reports.auth-users-events", concurrency = "1")
  void onAuthUsersEvent(Message message) {
    handle(message);
  }

  @RabbitListener(queues = "reports.events-events")
  void onEventsEvent(Message message) {
    handle(message);
  }

  /** #148: the producer's AMQP correlation id, when it sent one, is in every log line of this message. */
  private void handle(Message message) {
    var correlationId = message.getMessageProperties().getCorrelationId();
    if (correlationId != null) {
      MDC.put("correlationId", correlationId);
    }
    try {
      apply(message);
    } finally {
      MDC.remove("correlationId");
    }
  }

  private void apply(Message message) {
    Envelope envelope;
    Object copy;
    try {
      envelope = envelope(json, message);
      copy = switch (envelope.type()) {
        case "MembershipChanged" -> membership(envelope);
        case "TeamChanged" -> team(envelope);
        case "EventChanged" -> event(envelope);
        case "UserStatusChanged" -> userStatus(envelope);
        case "UserDeleted" -> userDeleted(envelope);
        default -> null;
      };
    } catch (JacksonException | IllegalArgumentException e) {
      deadLetters.recover(message, e); // invalid: retrying cannot help; a bug in our code (NPE…) is retried
      return;
    }
    if (copy == null) {
      log.info("Event {} of type {} is not handled by Reports yet; acknowledged",
          envelope.messageId(), envelope.type());
      return;
    }
    var outcome = switch (copy) {
      case Membership m -> copies.apply(envelope.messageId(), m);
      case EventState e -> copies.apply(envelope.messageId(), e);
      case AccountStatusChange c -> copies.apply(envelope.messageId(), c);
      case AccountDeletion d -> deletions.apply(envelope.messageId(), d);
      default -> copies.apply(envelope.messageId(), (Team) copy);
    };
    log.debug("Event {} ({}): {}", envelope.messageId(), envelope.type(), outcome);
  }

  /**
   * The envelope of API outline §7.1, checked; an invalid one throws (and goes to the dead-letter queue). Shared with
   * the triage consumer (US-34).
   */
  static Envelope envelope(JsonMapper json, Message message) {
    var envelope = json.readValue(message.getBody(), Envelope.class);
    if (envelope == null || envelope.messageId() == null || envelope.type() == null
        || envelope.occurredAt() == null
        || envelope.producer() == null || envelope.actorUserId() == null) {
      throw new IllegalArgumentException("messageId, type, occurredAt, producer and actorUserId are required");
    }
    if (!Integer.valueOf(1).equals(envelope.schemaVersion())) {
      throw new IllegalArgumentException("schemaVersion " + envelope.schemaVersion() + " is not supported");
    }
    return envelope;
  }

  private Membership membership(Envelope envelope) {
    var p = payload(envelope, MembershipPayload.class);
    return new Membership(required(envelope.eventId(), EVENT_ID), p.userId(), required(p.role(), "role"),
        required(p.status(), STATUS), items(p.teamIds(), "teamIds"),
        required(p.version(), VERSION));
  }

  private AccountStatusChange userStatus(Envelope envelope) {
    requireProducer(envelope, "auth-users");
    var p = payload(envelope, UserStatusPayload.class);
    var status = required(p.status(), STATUS);
    if (status == AccountStatus.Deleted) {
      throw new IllegalArgumentException("status must be Active or Disabled");
    }
    return new AccountStatusChange(canonicalUserId(p.userId()), status, atLeastOne(p.version()));
  }

  private AccountDeletion userDeleted(Envelope envelope) {
    requireProducer(envelope, "auth-users");
    var p = payload(envelope, UserDeletedPayload.class);
    return new AccountDeletion(canonicalUserId(p.userId()), required(p.deletedAt(), "deletedAt"),
        atLeastOne(p.version()));
  }

  private static void requireProducer(Envelope envelope, String producer) {
    if (!producer.equals(envelope.producer())) {
      throw new IllegalArgumentException("producer must be " + producer);
    }
  }

  /** A user id is a canonical UUID (spec US-05 D7). */
  private static String canonicalUserId(String userId) {
    if (!required(userId, "userId").equals(UUID.fromString(userId).toString())) {
      throw new IllegalArgumentException("userId must be a canonical UUID");
    }
    return userId;
  }

  private static long atLeastOne(Long version) {
    if (required(version, VERSION) < 1) {
      throw new IllegalArgumentException("version must be at least 1");
    }
    return version;
  }

  /** Closed is terminal, so the message that says it is the closure's own, and its time is the closure's (spec 346 D5). */
  private EventState event(Envelope envelope) {
    var p = payload(envelope, EventPayload.class);
    return new EventState(required(envelope.eventId(), EVENT_ID), required(p.status(), STATUS),
        p.dates() == null ? null : p.dates().end(),
        p.status() == EventState.Status.Closed ? envelope.occurredAt() : null, required(p.version(), VERSION));
  }

  private Team team(Envelope envelope) {
    var p = payload(envelope, TeamPayload.class);
    var permissions = items(p.permissions(), "permissions").stream()
        .map(permission -> new Team.TeamPermission(
            Permission.fromWireName(required(permission.permission(), "permission")),
            permission.reportTypes() == null ? Set.of() : items(permission.reportTypes(), "reportTypes")))
        .toList();
    return new Team(required(p.teamId(), "teamId"), required(envelope.eventId(), EVENT_ID), p.name(),
        permissions, items(p.handledCategories(), "handledCategories"),
        required(p.deleted(), "deleted"), required(p.version(), VERSION));
  }

  private static <T> T required(T value, String name) {
    if (value == null) {
      throw new IllegalArgumentException(name + " is required");
    }
    return value;
  }

  private <T> T payload(Envelope envelope, Class<T> type) {
    return required(json.treeToValue(required(envelope.payload(), "payload"), type), "payload");
  }

  /** A required JSON array without null items (Jackson builds mutable collections). */
  private static <C extends Collection<?>> C items(C value, String name) {
    if (required(value, name).contains(null)) {
      throw new IllegalArgumentException(name + " must not contain null");
    }
    return value;
  }
}
