package pt.isep.labdsof.events.adapters.in.messaging;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.slf4j.spi.LoggingEventBuilder;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import pt.isep.labdsof.events.Correlation;
import pt.isep.labdsof.events.application.AccountDeletionService;
import pt.isep.labdsof.events.application.LocalCopyService;
import pt.isep.labdsof.events.application.LocalCopyService.Outcome;
import pt.isep.labdsof.events.domain.AccountDeletion;
import pt.isep.labdsof.events.domain.AccountStatus;
import pt.isep.labdsof.events.domain.AccountStatusChange;
import pt.isep.labdsof.events.domain.GlobalRole;
import pt.isep.labdsof.events.domain.GlobalRoleGrant;
import pt.isep.labdsof.events.domain.Membership;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Consumes the events of Auth &amp; Users into the local copies (spec D2). MembershipChanged keeps who is in
 * which event and team; GlobalRoleChanged keeps who holds a platform role, which is the only thing that makes a
 * caller the FarolAdmin of US-06 and US-07 (US-06 D1); UserStatusChanged keeps each account's status, and UserDeleted
 * deletes the account's copies and keeps its tombstone (spec US-05 D3, D18). The other types are acknowledged and
 * logged until their stories. An invalid message goes straight to the dead-letter queue; other failures are retried
 * first. Each message handled writes one INFO line, with the userId when the type is about an account (US-05 AC-8).
 */
@Component
class LocalCopyListener {

  static final String QUEUE = "events.auth-users-events";
  static final String MEMBERSHIP_CHANGED = "MembershipChanged";
  static final String GLOBAL_ROLE_CHANGED = "GlobalRoleChanged";
  static final String USER_STATUS_CHANGED = "UserStatusChanged";
  static final String USER_DELETED = "UserDeleted";

  private static final Logger log = LoggerFactory.getLogger(LocalCopyListener.class);
  private static final String AUTH_USERS = "auth-users";
  private static final String USER_ID = "userId";
  private static final String VERSION = "version";

  /** The envelope of API outline §7.1. */
  record Envelope(UUID messageId, String type, Integer schemaVersion, Instant occurredAt, String producer,
      UUID eventId, String actorUserId, JsonNode payload) {}

  /** A missing status is read as Active (spec §4), in case #198 drops MembershipStatus. */
  record MembershipPayload(UUID userId, Membership.Role role, Membership.Status status, Set<UUID> teamIds,
      Long version) {}

  /** global-role.changed.schema.json: every field required, so none of them is defaulted here (US-06 D2). */
  record GlobalRolePayload(UUID userId, GlobalRole role, Boolean granted, Long version) {}

  /** UserStatusChanged (spec US-05 D7); the userId is read as text, so that its canonical form can be checked. */
  record UserStatusPayload(String userId, AccountStatus status, Long version) {}

  /** UserDeleted (spec US-05 D7), as {@link UserStatusPayload}. */
  record UserDeletedPayload(String userId, Instant deletedAt, Long version) {}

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
  @RabbitListener(queues = QUEUE, concurrency = "1")
  void onAuthUsersEvent(Message message) {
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
      envelope = json.readValue(message.getBody(), Envelope.class);
      if (envelope.messageId() == null || envelope.type() == null || envelope.occurredAt() == null
          || envelope.producer() == null || envelope.actorUserId() == null) {
        throw new IllegalArgumentException("messageId, type, occurredAt, producer and actorUserId are required");
      }
      if (!Integer.valueOf(1).equals(envelope.schemaVersion())) {
        throw new IllegalArgumentException("schemaVersion " + envelope.schemaVersion() + " is not supported");
      }
      apply = switch (envelope.type()) {
        case MEMBERSHIP_CHANGED -> membershipChanged(envelope, membership(envelope));
        case GLOBAL_ROLE_CHANGED -> globalRoleChanged(envelope, grant(envelope));
        case USER_STATUS_CHANGED -> userStatusChanged(envelope, userStatus(envelope));
        case USER_DELETED -> userDeleted(envelope, deletion(envelope));
        default -> null;
      };
    } catch (JacksonException | IllegalArgumentException | NullPointerException e) {
      log.atWarn()
          .addKeyValue("messageId", String.valueOf(message.getMessageProperties().getMessageId()))
          .addKeyValue("reason", DeadLetters.describe(e))
          .log("Invalid message sent to the dead-letter queue");
      deadLetters.recover(message, e); // invalid: retrying cannot help (spec D2)
      return;
    }
    if (apply == null) {
      log.atInfo()
          .addKeyValue("messageId", envelope.messageId().toString())
          .addKeyValue("type", envelope.type())
          .log("Event type not handled by Events yet; acknowledged"); // spec D2
      return;
    }
    // A database failure propagates: retried, then dead-lettered
    apply.run();
  }

  private Runnable membershipChanged(Envelope envelope, Membership membership) {
    return () -> {
      var outcome = copies.apply(envelope.messageId(), membership);
      if (outcome == Outcome.DELETED_ACCOUNT) {
        dropped(envelope, membership.userId(), membership.version());
      } else {
        line(envelope, outcome).log("MembershipChanged applied to the membership copy");
      }
    };
  }

  private Runnable globalRoleChanged(Envelope envelope, GlobalRoleGrant grant) {
    return () -> {
      var outcome = copies.apply(envelope.messageId(), grant);
      if (outcome == Outcome.DELETED_ACCOUNT) {
        dropped(envelope, grant.userId(), grant.version());
      } else {
        line(envelope, outcome).log("GlobalRoleChanged applied to the global role copy");
      }
    };
  }

  private Runnable userStatusChanged(Envelope envelope, AccountStatusChange change) {
    return () -> {
      var outcome = copies.apply(envelope.messageId(), change);
      if (outcome == Outcome.DELETED_ACCOUNT) {
        dropped(envelope, change.userId(), change.version());
      } else {
        line(envelope, outcome)
            .addKeyValue(USER_ID, change.userId().toString())
            .addKeyValue("status", change.status().name())
            .addKeyValue(VERSION, change.version())
            .log("UserStatusChanged applied to the account status copy");
      }
    };
  }

  /** Spec US-05 D6: the one line of the deletion, with the userId and the counts of what it deleted. */
  private Runnable userDeleted(Envelope envelope, AccountDeletion deletion) {
    return () -> {
      var result = deletions.apply(envelope.messageId(), deletion);
      line(envelope, result.outcome())
          .addKeyValue(USER_ID, deletion.userId().toString())
          .addKeyValue("membershipCopies", result.membershipCopies())
          .addKeyValue("globalRoleCopies", result.globalRoleCopies())
          .log("UserDeleted applied to the local copies");
    };
  }

  /** Spec US-05 D4: the one line of a late message about a deleted account: its type, userId and version. */
  private static void dropped(Envelope envelope, UUID userId, long version) {
    line(envelope, Outcome.DELETED_ACCOUNT)
        .addKeyValue(USER_ID, userId.toString())
        .addKeyValue(VERSION, version)
        .log("Message about a deleted account dropped");
  }

  private static LoggingEventBuilder line(Envelope envelope, Outcome outcome) {
    return log.atInfo()
        .addKeyValue("messageId", envelope.messageId().toString())
        .addKeyValue("type", envelope.type())
        .addKeyValue("outcome", outcome.name());
  }

  /**
   * The grant {@code GlobalRoleChanged} carries. {@code eventId} is null on this type — it is a platform fact,
   * not an event's — so nothing requires it here, unlike {@link #membership}.
   */
  private GlobalRoleGrant grant(Envelope envelope) {
    var p = json.treeToValue(required(envelope.payload(), "payload"), GlobalRolePayload.class);
    return new GlobalRoleGrant(p.userId(), required(p.role(), "role"), required(p.granted(), "granted"),
        required(p.version(), VERSION));
  }

  private Membership membership(Envelope envelope) {
    var p = json.treeToValue(required(envelope.payload(), "payload"), MembershipPayload.class);
    var status = p.status() == null ? Membership.Status.Active : p.status();
    return new Membership(required(envelope.eventId(), "eventId"), p.userId(), p.role(), status,
        required(p.teamIds(), "teamIds"), required(p.version(), VERSION));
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

  private static <T> T required(T value, String name) {
    if (value == null) {
      throw new IllegalArgumentException(name + " is required");
    }
    return value;
  }
}
