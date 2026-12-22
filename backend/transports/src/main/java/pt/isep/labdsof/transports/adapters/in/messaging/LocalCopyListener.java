package pt.isep.labdsof.transports.adapters.in.messaging;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.slf4j.spi.LoggingEventBuilder;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import pt.isep.labdsof.transports.Correlation;
import pt.isep.labdsof.transports.application.AccountDeletionService;
import pt.isep.labdsof.transports.application.LocalCopyService;
import pt.isep.labdsof.transports.application.LocalCopyService.Outcome;
import pt.isep.labdsof.transports.domain.AccountDeletion;
import pt.isep.labdsof.transports.domain.AccountStatus;
import pt.isep.labdsof.transports.domain.AccountStatusChange;
import pt.isep.labdsof.transports.domain.EventCopy;
import pt.isep.labdsof.transports.domain.EventStatus;
import pt.isep.labdsof.transports.domain.Membership;
import pt.isep.labdsof.transports.domain.Permission;
import pt.isep.labdsof.transports.domain.Team;
import pt.isep.labdsof.transports.domain.TransportStop;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Consumes Transports' two queues into the local copies (spec #193 D3): MembershipChanged, EventChanged,
 * TeamChanged and the transport stops of PointOfInterestChanged (US-37 D2) are stored; UserStatusChanged keeps each
 * account's status, and UserDeleted deletes the account's membership copies and keeps its tombstone (spec US-05 D3,
 * D19). The other types are acknowledged and logged until their stories. An invalid message goes straight to the
 * dead-letter queue; other failures are retried first. Each message handled writes one line, with the userId when the
 * type is about an account (US-05 AC-8).
 */
@Component
class LocalCopyListener {

  static final String QUEUE_AUTH_USERS = "transports.auth-users-events";
  static final String QUEUE_EVENTS = "transports.events-events";
  static final String MEMBERSHIP_CHANGED = "MembershipChanged";
  static final String EVENT_CHANGED = "EventChanged";
  static final String TEAM_CHANGED = "TeamChanged";
  static final String USER_STATUS_CHANGED = "UserStatusChanged";
  static final String USER_DELETED = "UserDeleted";
  static final String POINT_OF_INTEREST_CHANGED = "PointOfInterestChanged";
  static final String TRANSPORT_STOP = "TransportStop";

  private static final Logger log = LoggerFactory.getLogger(LocalCopyListener.class);
  private static final String MESSAGE_ID = "messageId";
  private static final String TYPE = "type";
  private static final String AUTH_USERS = "auth-users";
  private static final String USER_ID = "userId";
  private static final String VERSION = "version";

  /** The envelope of API outline 7.1. */
  record Envelope(UUID messageId, String type, Integer schemaVersion, Instant occurredAt, String producer,
      UUID eventId, String actorUserId, JsonNode payload) {}

  /** A missing status is read as Active (spec D3), in case #198 drops MembershipStatus. */
  record MembershipPayload(UUID userId, Membership.Role role, Membership.Status status, Set<UUID> teamIds,
      Long version) {}

  record EventPayload(EventStatus status, Long version) {}

  record TeamPayload(UUID teamId, List<TeamPermission> permissions, Boolean deleted, Long version) {}

  record TeamPermission(String permission) {}

  /** UserStatusChanged (spec US-05 D7); the userId is read as text, so that its canonical form can be checked. */
  record UserStatusPayload(String userId, AccountStatus status, Long version) {}

  /** UserDeleted (spec US-05 D7), as {@link UserStatusPayload}. */
  record UserDeletedPayload(String userId, Instant deletedAt, Long version) {}

  /** PointOfInterestChanged (API outline 7.4); only {@code TransportStop} is kept (US-37 D2). */
  record PointPayload(UUID poiId, Integer mapVersion, String type, String name, Position position, Boolean deleted,
      Long version) {}

  record Position(Double x, Double y) {}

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

  // One consumer: UserDeleted is ordered against the other messages about the account on this queue (spec US-05 D4)
  @RabbitListener(queues = QUEUE_AUTH_USERS, concurrency = "1")
  void onAuthUsersEvent(Message message) {
    withCorrelationId(message);
  }

  @RabbitListener(queues = QUEUE_EVENTS)
  void onEventsEvent(Message message) {
    withCorrelationId(message);
  }

  private void withCorrelationId(Message message) {
    var correlationId = message.getMessageProperties().getCorrelationId();
    if (correlationId != null) {
      MDC.put(Correlation.MDC_KEY, correlationId);
    }
    try {
      handle(message);
    } finally {
      MDC.remove(Correlation.MDC_KEY);
    }
  }

  private void handle(Message message) {
    Envelope envelope;
    Runnable apply;
    try {
      envelope = required(json.readValue(message.getBody(), Envelope.class), "the message");
      if (envelope.messageId() == null || envelope.type() == null || envelope.occurredAt() == null
          || envelope.producer() == null || envelope.actorUserId() == null) {
        throw new IllegalArgumentException("messageId, type, occurredAt, producer and actorUserId are required");
      }
      if (!Integer.valueOf(1).equals(envelope.schemaVersion())) {
        throw new IllegalArgumentException("schemaVersion " + envelope.schemaVersion() + " is not supported");
      }
      apply = switch (envelope.type()) {
        case MEMBERSHIP_CHANGED -> membershipChanged(envelope, membership(envelope));
        case EVENT_CHANGED -> {
          var event = event(envelope);
          yield () -> applied(envelope, copies.apply(envelope.messageId(), event));
        }
        case TEAM_CHANGED -> {
          var team = team(envelope);
          yield () -> applied(envelope, copies.apply(envelope.messageId(), team));
        }
        case USER_STATUS_CHANGED -> userStatusChanged(envelope, userStatus(envelope));
        case USER_DELETED -> userDeleted(envelope, deletion(envelope));
        case POINT_OF_INTEREST_CHANGED -> {
          var stop = stop(envelope); // null: a point of another type, which Transports keeps nothing of (US-37 D2)
          yield () -> applied(envelope, stop == null ? copies.ignorePoint(envelope.messageId())
              : copies.apply(envelope.messageId(), stop));
        }
        default -> null;
      };
    } catch (JacksonException | IllegalArgumentException | NullPointerException e) {
      log.atWarn()
          .addKeyValue(MESSAGE_ID, String.valueOf(message.getMessageProperties().getMessageId()))
          .addKeyValue("reason", DeadLetters.describe(e))
          .log("Invalid message sent to the dead-letter queue");
      deadLetters.recover(message, e); // invalid: retrying cannot help (spec D3)
      return;
    }
    if (apply == null) {
      log.atInfo()
          .addKeyValue(MESSAGE_ID, envelope.messageId().toString())
          .addKeyValue(TYPE, envelope.type())
          .log("Event type not handled by Transports yet; acknowledged"); // spec D3
      return;
    }
    // A database failure propagates: retried, then dead-lettered
    apply.run();
  }

  private static void applied(Envelope envelope, Outcome outcome) {
    line(outcome == Outcome.OTHER_EVENT ? log.atWarn() : log.atInfo(), envelope, outcome)
        .log(switch (outcome) {
          // #214 D7, US-37 D2: a producer bug, for a team or for a transport stop
          case OTHER_EVENT -> "Event for a copy stored under another event; ignored";
          // US-37 D2: only a transport stop is kept
          case NOT_A_STOP -> "Point of interest of another type; nothing kept";
          default -> "Event applied to the local copy";
        });
  }

  private Runnable membershipChanged(Envelope envelope, Membership membership) {
    return () -> {
      var outcome = copies.apply(envelope.messageId(), membership);
      if (outcome == Outcome.DELETED_ACCOUNT) {
        dropped(envelope, membership.userId(), membership.version());
      } else {
        applied(envelope, outcome);
      }
    };
  }

  private Runnable userStatusChanged(Envelope envelope, AccountStatusChange change) {
    return () -> {
      var outcome = copies.apply(envelope.messageId(), change);
      if (outcome == Outcome.DELETED_ACCOUNT) {
        dropped(envelope, change.userId(), change.version());
      } else {
        line(log.atInfo(), envelope, outcome)
            .addKeyValue(USER_ID, change.userId().toString())
            .addKeyValue("status", change.status().name())
            .addKeyValue(VERSION, change.version())
            .log("UserStatusChanged applied to the account status copy");
      }
    };
  }

  /** Spec US-05 D6: the one line of the deletion, with the userId and the count of what it deleted. */
  private Runnable userDeleted(Envelope envelope, AccountDeletion deletion) {
    return () -> {
      var result = deletions.apply(envelope.messageId(), deletion);
      line(log.atInfo(), envelope, result.outcome())
          .addKeyValue(USER_ID, deletion.userId().toString())
          .addKeyValue("membershipCopies", result.membershipCopies())
          .log("UserDeleted applied to the local copies");
    };
  }

  /** Spec US-05 D4: the one line of a late message about a deleted account: its type, userId and version. */
  private static void dropped(Envelope envelope, UUID userId, long version) {
    line(log.atInfo(), envelope, Outcome.DELETED_ACCOUNT)
        .addKeyValue(USER_ID, userId.toString())
        .addKeyValue(VERSION, version)
        .log("Message about a deleted account dropped");
  }

  private static LoggingEventBuilder line(LoggingEventBuilder builder, Envelope envelope, Outcome outcome) {
    return builder
        .addKeyValue(MESSAGE_ID, envelope.messageId().toString())
        .addKeyValue(TYPE, envelope.type())
        .addKeyValue("outcome", outcome.name());
  }

  private Membership membership(Envelope envelope) {
    var p = json.treeToValue(required(envelope.payload(), "payload"), MembershipPayload.class);
    var status = p.status() == null ? Membership.Status.Active : p.status();
    return new Membership(required(envelope.eventId(), "eventId"), p.userId(), p.role(), status,
        required(p.teamIds(), "teamIds"), required(p.version(), VERSION));
  }

  private EventCopy event(Envelope envelope) {
    var p = json.treeToValue(required(envelope.payload(), "payload"), EventPayload.class);
    return new EventCopy(required(envelope.eventId(), "eventId"), p.status(), required(p.version(), VERSION));
  }

  private Team team(Envelope envelope) {
    var p = json.treeToValue(required(envelope.payload(), "payload"), TeamPayload.class);
    var permissions = required(p.permissions(), "permissions").stream()
        .map(entry -> Permission.fromWireName(required(entry, "permissions[]").permission()))
        .collect(Collectors.toSet());
    return new Team(p.teamId(), required(envelope.eventId(), "eventId"), permissions,
        required(p.deleted(), "deleted"), required(p.version(), VERSION));
  }

  /** Spec US-05 D7: from Auth &amp; Users only; the status Active or Disabled and the version at least 1. */
  private AccountStatusChange userStatus(Envelope envelope) {
    requireAuthUsers(envelope);
    var p = json.treeToValue(required(envelope.payload(), "payload"), UserStatusPayload.class);
    return new AccountStatusChange(canonicalUserId(p.userId()), p.status(), required(p.version(), VERSION));
  }

  /** Spec US-05 D7: from Auth &amp; Users only; deletedAt an instant and the version at least 1. */
  private AccountDeletion deletion(Envelope envelope) {
    requireAuthUsers(envelope);
    var p = json.treeToValue(required(envelope.payload(), "payload"), UserDeletedPayload.class);
    return new AccountDeletion(canonicalUserId(p.userId()), p.deletedAt(), required(p.version(), VERSION));
  }

  private static void requireAuthUsers(Envelope envelope) {
    if (!AUTH_USERS.equals(envelope.producer())) {
      throw new IllegalArgumentException("producer must be " + AUTH_USERS);
    }
  }

  /**
   * Spec US-05 D7: the userId is a canonical UUID, so that it names the same account as the copies, which are keyed
   * by the token's sub in that form ({@code UUID.fromString} alone also accepts upper case).
   */
  private static UUID canonicalUserId(String userId) {
    var parsed = UUID.fromString(required(userId, USER_ID));
    if (!parsed.toString().equals(userId)) {
      throw new IllegalArgumentException("userId must be a canonical UUID");
    }
    return parsed;
  }

  /**
   * The stop of a PointOfInterestChanged, or null when the point is of another type (US-37 D2). A payload that is
   * missing a field, or carries a position outside the map, raises and is dead-lettered, like every other type:
   * retrying it could not help, and the database's own constraint would otherwise fail on every redelivery.
   */
  private TransportStop stop(Envelope envelope) {
    var p = json.treeToValue(required(envelope.payload(), "payload"), PointPayload.class);
    if (!TRANSPORT_STOP.equals(required(p.type(), "type"))) {
      return null;
    }
    var position = required(p.position(), "position");
    return new TransportStop(p.poiId(), required(envelope.eventId(), "eventId"),
        required(p.mapVersion(), "mapVersion"), p.name(), required(position.x(), "position.x"),
        required(position.y(), "position.y"), required(p.deleted(), "deleted"), required(p.version(), VERSION));
  }

  private static <T> T required(T value, String name) {
    if (value == null) {
      throw new IllegalArgumentException(name + " is required");
    }
    return value;
  }
}
