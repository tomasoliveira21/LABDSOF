package pt.isep.labdsof.transports;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static pt.isep.labdsof.transports.Fixtures.envelope;
import static pt.isep.labdsof.transports.Fixtures.eventChanged;
import static pt.isep.labdsof.transports.Fixtures.eventPayload;
import static pt.isep.labdsof.transports.Fixtures.membershipChanged;
import static pt.isep.labdsof.transports.Fixtures.membershipPayload;
import static pt.isep.labdsof.transports.Fixtures.pointChanged;
import static pt.isep.labdsof.transports.Fixtures.pointPayload;
import static pt.isep.labdsof.transports.Fixtures.teamChanged;
import static pt.isep.labdsof.transports.Fixtures.teamPayload;
import static pt.isep.labdsof.transports.Fixtures.userDeleted;
import static pt.isep.labdsof.transports.Fixtures.userDeletedPayload;
import static pt.isep.labdsof.transports.Fixtures.userStatusChanged;
import static pt.isep.labdsof.transports.Fixtures.userStatusPayload;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import pt.isep.labdsof.transports.domain.EventStatus;
import pt.isep.labdsof.transports.domain.Membership;
import pt.isep.labdsof.transports.domain.Permission;

/**
 * The three copies are fed from Transports' two queues through the real broker as the transports user (spec D3), and
 * the account status copy and tombstone from UserStatusChanged and UserDeleted (spec US-05 D3, D19).
 */
@ExtendWith(OutputCaptureExtension.class)
class LocalCopiesIT extends IntegrationTest {

  static final String AUTH_USERS = "farol.auth-users";
  static final String EVENTS = "farol.events";
  static final String AUTH_USERS_DLQ = "transports.auth-users-events.dlq";
  static final String EVENTS_DLQ = "transports.events-events.dlq";

  final RabbitTemplate admin = Infrastructure.adminTemplate();
  final UUID event = UUID.randomUUID();
  final UUID user = UUID.randomUUID();
  final UUID team = UUID.randomUUID();

  void publish(String exchange, String routingKey, UUID messageId, String body, String correlationId) {
    var properties = new MessageProperties();
    properties.setMessageId(messageId.toString());
    properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
    properties.setCorrelationId(correlationId);
    admin.send(exchange, routingKey, new Message(body.getBytes(UTF_8), properties));
  }

  void publish(String exchange, String routingKey, UUID messageId, String body) {
    publish(exchange, routingKey, messageId, body, null);
  }

  UUID membership(String role, String status, long version, UUID... teams) {
    var messageId = UUID.randomUUID();
    publish(AUTH_USERS, "membership.changed", messageId,
        membershipChanged(messageId, event, membershipPayload(user, role, status, version, teams)));
    return messageId;
  }

  UUID eventStatus(String status, long version) {
    var messageId = UUID.randomUUID();
    publish(EVENTS, "event.changed", messageId, eventChanged(messageId, event, eventPayload(status, version)));
    return messageId;
  }

  UUID teamOf(UUID eventId, boolean deleted, long version, String... permissions) {
    var messageId = UUID.randomUUID();
    publish(EVENTS, "team.changed", messageId,
        teamChanged(messageId, eventId, teamPayload(team, deleted, version, permissions)));
    return messageId;
  }

  UUID point(UUID poiId, String type, String name, boolean deleted, long version) {
    return pointOf(event, poiId, type, name, deleted, version);
  }

  UUID pointOf(UUID eventId, UUID poiId, String type, String name, boolean deleted, long version) {
    var messageId = UUID.randomUUID();
    publish(EVENTS, "point-of-interest.changed", messageId,
        pointChanged(messageId, eventId, pointPayload(poiId, type, name, deleted, version)));
    return messageId;
  }

  String stopName(UUID poiId) {
    return jdbc.sql("SELECT name FROM transport_stop_copy WHERE poi_id = :id").param("id", poiId)
        .query(String.class).single();
  }

  /** The dead letter with this messageId, skipping (and dropping) any other one left by earlier tests. */
  Optional<Message> receive(String queue, UUID messageId) {
    Message message;
    while ((message = admin.receive(queue, 200)) != null) {
      if (messageId.toString().equals(message.getMessageProperties().getMessageId())) {
        return Optional.of(message);
      }
    }
    return Optional.empty();
  }

  /** A valid message on each queue, awaited in processed_message: everything sent before them has been handled. */
  void awaitQueuesMovedOn() {
    var onAuthUsers = UUID.randomUUID();
    publish(AUTH_USERS, "membership.changed", onAuthUsers, membershipChanged(onAuthUsers, UUID.randomUUID(),
        membershipPayload(UUID.randomUUID(), "RegularUser", "Active", 1)));
    var onEvents = UUID.randomUUID();
    publish(EVENTS, "event.changed", onEvents, eventChanged(onEvents, UUID.randomUUID(), eventPayload("Draft", 1)));
    await().atMost(WAIT).until(() -> processed(onAuthUsers) == 1 && processed(onEvents) == 1);
  }

  @Test
  @DisplayName("193 AC-5 a MembershipChanged creates the membership copy, an older one is ignored")
  void membershipApplied() {
    var teamId = UUID.randomUUID();
    var second = membership("EventAdmin", "Active", 2, teamId);
    await().atMost(WAIT).until(() -> processed(second) == 1);
    var older = membership("RegularUser", "Removed", 1);
    await().atMost(WAIT).until(() -> processed(older) == 1);

    assertThat(copies.membership(event, user)).hasValueSatisfying(m -> {
      assertThat(m.role()).isEqualTo(Membership.Role.EventAdmin);
      assertThat(m.status()).isEqualTo(Membership.Status.Active);
      assertThat(m.teamIds()).containsExactly(teamId);
      assertThat(m.version()).isEqualTo(2);
    });
  }

  @Test
  @DisplayName("193 AC-5 a MembershipChanged without status is stored as Active")
  void missingStatusIsActive() {
    var messageId = membership("RegularUser", null, 1);
    await().atMost(WAIT).until(() -> processed(messageId) == 1);
    assertThat(copies.membership(event, user)).hasValueSatisfying(m -> assertThat(m.isActive()).isTrue());
  }

  @Test
  @DisplayName("193 AC-5 an EventChanged creates the event copy, an older one is ignored")
  void eventApplied() {
    var suspended = eventStatus("Suspended", 3);
    await().atMost(WAIT).until(() -> processed(suspended) == 1);
    var older = eventStatus("Published", 2);
    await().atMost(WAIT).until(() -> processed(older) == 1);

    assertThat(copies.event(event)).hasValueSatisfying(e -> {
      assertThat(e.status()).isEqualTo(EventStatus.Suspended);
      assertThat(e.version()).isEqualTo(3);
    });
  }

  @Test
  @DisplayName("193 AC-5 a TeamChanged creates the team copy with its permissions, an older one is ignored")
  void teamApplied() {
    var second = teamOf(event, false, 2, "Transport.Edit", "Map.Edit");
    await().atMost(WAIT).until(() -> processed(second) == 1);
    var older = teamOf(event, true, 1);
    await().atMost(WAIT).until(() -> processed(older) == 1);

    assertThat(copies.team(team)).hasValueSatisfying(t -> {
      assertThat(t.eventId()).isEqualTo(event);
      assertThat(t.permissions()).containsExactlyInAnyOrder(Permission.TRANSPORT_EDIT, Permission.MAP_EDIT);
      assertThat(t.deleted()).isFalse();
      assertThat(t.version()).isEqualTo(2);
    });
  }

  @Test
  @DisplayName("US-37 AC-2 a transport stop is kept, moved, renamed and then read as gone; an older one is ignored")
  void transportStopApplied() {
    var poiId = UUID.randomUUID();
    var placed = point(poiId, "TransportStop", "Paragem Trindade", false, 1);
    await().atMost(WAIT).until(() -> processed(placed) == 1);
    assertThat(copies.liveStopIds(event, Set.of(poiId))).containsExactly(poiId);

    var renamed = point(poiId, "TransportStop", "Paragem <b>Boavista</b>", false, 2);
    await().atMost(WAIT).until(() -> processed(renamed) == 1);
    assertThat(stopName(poiId)).isEqualTo("Paragem <b>Boavista</b>");

    var older = point(poiId, "TransportStop", "Paragem Trindade", false, 1);
    await().atMost(WAIT).until(() -> processed(older) == 1);
    assertThat(stopName(poiId)).isEqualTo("Paragem <b>Boavista</b>");

    var removed = point(poiId, "TransportStop", "Paragem <b>Boavista</b>", true, 3);
    await().atMost(WAIT).until(() -> processed(removed) == 1);
    assertThat(copies.liveStopIds(event, Set.of(poiId))).isEmpty();
    assertThat(stopName(poiId)).isEqualTo("Paragem <b>Boavista</b>");
  }

  @Test
  @DisplayName("US-37 D2 a point of another type is acknowledged and nothing is stored")
  void otherPointTypeIsNotStored(CapturedOutput output) {
    var poiId = UUID.randomUUID();

    var messageId = point(poiId, "Stage", "Palco Principal", false, 1);

    await().atMost(WAIT).until(() -> processed(messageId) == 1);
    assertThat(copies.liveStopIds(event, Set.of(poiId))).isEmpty();
    assertThat(jdbc.sql("SELECT count(*) FROM transport_stop_copy WHERE poi_id = :id").param("id", poiId)
        .query(Long.class).single()).isZero();
    await().atMost(WAIT).untilAsserted(() -> assertThat(logLines(output)).anyMatch(line ->
        messageId.toString().equals(line.get("messageId")) && "NOT_A_STOP".equals(line.get("outcome"))));
    assertThat(output.getAll()).doesNotContain("Palco Principal");
  }

  @Test
  @DisplayName("US-37 D2 a stop message that is not valid goes to the dead-letter queue")
  void invalidStop() {
    var messageId = UUID.randomUUID();
    var body = pointChanged(messageId, event,
        pointPayload(UUID.randomUUID(), "TransportStop", "Paragem", false, 1).replace("\"x\":0.25", "\"x\":7"));
    publish(EVENTS, "point-of-interest.changed", messageId, body);

    var deadLetter = await().atMost(WAIT).until(() -> receive(EVENTS_DLQ, messageId), Optional::isPresent)
        .orElseThrow();
    assertThat(deadLetter.getMessageProperties().<String>getHeader("x-farol-error")).contains("normalised");
    assertThat(processed(messageId)).isZero();
  }

  @Test
  @DisplayName("193 AC-5 a duplicate event is applied once")
  void duplicate() {
    var messageId = UUID.randomUUID();
    publish(EVENTS, "event.changed", messageId, eventChanged(messageId, event, eventPayload("Draft", 1)));
    await().atMost(WAIT).until(() -> processed(messageId) == 1);
    // Redelivery of the same message (the producer crashed after the broker's confirm)
    publish(EVENTS, "event.changed", messageId, eventChanged(messageId, event, eventPayload("Published", 5)));
    awaitQueuesMovedOn();

    assertThat(copies.event(event)).hasValueSatisfying(e -> assertThat(e.version()).isEqualTo(1));
    assertThat(processed(messageId)).isEqualTo(1);
  }

  @Test
  @DisplayName("193 AC-5 a team copy never moves to another event, and the attempt is logged as a warning")
  void teamNeverMovesToAnotherEvent(CapturedOutput output) {
    var first = teamOf(event, false, 1);
    await().atMost(WAIT).until(() -> processed(first) == 1);
    var elsewhere = teamOf(UUID.randomUUID(), false, 2, "Transport.Edit");
    await().atMost(WAIT).until(() -> processed(elsewhere) == 1);

    assertThat(copies.team(team)).hasValueSatisfying(t -> {
      assertThat(t.eventId()).isEqualTo(event);
      assertThat(t.permissions()).isEmpty();
    });
    await().atMost(WAIT).untilAsserted(() -> assertThat(logLines(output)).anyMatch(line ->
        elsewhere.toString().equals(line.get("messageId")) && "WARN".equals(line.get("level"))));
  }

  @Test
  @DisplayName("US-37 D2 a stop copy never moves to another event either, and the attempt is logged as a warning")
  void stopNeverMovesToAnotherEvent(CapturedOutput output) {
    var poiId = UUID.randomUUID();
    var first = point(poiId, "TransportStop", "Paragem Trindade", false, 1);
    await().atMost(WAIT).until(() -> processed(first) == 1);
    var otherEvent = UUID.randomUUID();

    var elsewhere = pointOf(otherEvent, poiId, "TransportStop", "Paragem Boavista", false, 2);

    await().atMost(WAIT).until(() -> processed(elsewhere) == 1);
    assertThat(stopName(poiId)).isEqualTo("Paragem Trindade");
    assertThat(copies.liveStopIds(event, Set.of(poiId))).containsExactly(poiId);
    assertThat(copies.liveStopIds(otherEvent, Set.of(poiId))).isEmpty();
    await().atMost(WAIT).untilAsserted(() -> assertThat(logLines(output)).anyMatch(line ->
        elsewhere.toString().equals(line.get("messageId")) && "WARN".equals(line.get("level"))));
  }

  private static Stream<Arguments> invalidMessages() {
    var id = "11111111-2222-3333-4444-555555555555";
    var good = membershipPayload(UUID.fromString(id), "RegularUser", "Active", 1);
    return Stream.of(
        Arguments.of("bad JSON", AUTH_USERS, "membership.changed", AUTH_USERS_DLQ, "not json"),
        Arguments.of("null", AUTH_USERS, "membership.changed", AUTH_USERS_DLQ, "null"),
        Arguments.of("no eventId", AUTH_USERS, "membership.changed", AUTH_USERS_DLQ,
            "{\"messageId\":\"%1$s\",\"type\":\"MembershipChanged\",\"schemaVersion\":1,"
                + "\"occurredAt\":\"2027-05-08T23:14:05Z\",\"producer\":\"auth-users\",\"actorUserId\":\"\","
                + "\"payload\":" + good + "}"),
        Arguments.of("schemaVersion 2", AUTH_USERS, "membership.changed", AUTH_USERS_DLQ,
            membershipTemplate(good).replace("\"schemaVersion\":1", "\"schemaVersion\":2")),
        Arguments.of("no messageId", AUTH_USERS, "membership.changed", AUTH_USERS_DLQ,
            membershipTemplate(good).replace("\"messageId\":\"%1$s\",", "")),
        Arguments.of("no type", AUTH_USERS, "membership.changed", AUTH_USERS_DLQ,
            membershipTemplate(good).replace("\"type\":\"MembershipChanged\",", "")),
        Arguments.of("no occurredAt", EVENTS, "event.changed", EVENTS_DLQ,
            eventTemplate("EventChanged", eventPayload("Draft", 1))
                .replace("\"occurredAt\":\"2027-05-08T23:14:05Z\",", "")),
        Arguments.of("no producer", EVENTS, "event.changed", EVENTS_DLQ,
            eventTemplate("EventChanged", eventPayload("Draft", 1)).replace("\"producer\":\"events\",", "")),
        Arguments.of("no actorUserId", EVENTS, "team.changed", EVENTS_DLQ,
            eventTemplate("TeamChanged", teamPayload(UUID.fromString(id), false, 1))
                .replace("\"actorUserId\":\"\",", "")),
        Arguments.of("unknown role", AUTH_USERS, "membership.changed", AUTH_USERS_DLQ,
            membershipTemplate(good.replace("RegularUser", "Owner"))),
        Arguments.of("a null team id", AUTH_USERS, "membership.changed", AUTH_USERS_DLQ,
            membershipTemplate(good.replace("\"teamIds\":[]", "\"teamIds\":[null]"))),
        Arguments.of("no membership version", AUTH_USERS, "membership.changed", AUTH_USERS_DLQ,
            membershipTemplate(good.replace(",\"version\":1", ""))),
        Arguments.of("unknown event status", EVENTS, "event.changed", EVENTS_DLQ,
            eventTemplate("EventChanged", eventPayload("Open", 1))),
        Arguments.of("no event version", EVENTS, "event.changed", EVENTS_DLQ,
            eventTemplate("EventChanged", eventPayload("Draft", 1).replace(",\"version\":1", ""))),
        Arguments.of("unknown permission", EVENTS, "team.changed", EVENTS_DLQ,
            eventTemplate("TeamChanged", teamPayload(UUID.fromString(id), false, 1, "Bus.Drive"))),
        Arguments.of("no teamId", EVENTS, "team.changed", EVENTS_DLQ,
            eventTemplate("TeamChanged", teamPayload(UUID.fromString(id), false, 1)
                .replace("\"teamId\":\"" + id + "\",", ""))),
        Arguments.of("a null permission", EVENTS, "team.changed", EVENTS_DLQ,
            eventTemplate("TeamChanged", teamPayload(UUID.fromString(id), false, 1)
                .replace("\"permissions\":[]", "\"permissions\":[null]"))),
        Arguments.of("no deleted", EVENTS, "team.changed", EVENTS_DLQ,
            eventTemplate("TeamChanged", teamPayload(UUID.fromString(id), false, 1)
                .replace("\"deleted\":false,", ""))));
  }

  /** An envelope whose messageId and eventId are filled with {@code formatted(messageId, event)}. */
  private static String membershipTemplate(String payload) {
    return template("MembershipChanged", "auth-users", payload);
  }

  private static String eventTemplate(String type, String payload) {
    return template(type, "events", payload);
  }

  private static String template(String type, String producer, String payload) {
    return """
        {"messageId":"%%1$s","type":"%s","schemaVersion":1,"occurredAt":"2027-05-08T23:14:05Z",\
        "producer":"%s","eventId":"%%2$s","actorUserId":"","payload":%s}""".formatted(type, producer, payload);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("invalidMessages")
  @DisplayName("193 AC-5 an invalid event goes to the dead-letter queue with its reason and is not retried")
  void invalid(String name, String exchange, String routingKey, String dlq, String template) {
    var messageId = UUID.randomUUID();
    var body = template.formatted(messageId, event);
    publish(exchange, routingKey, messageId, body);

    var deadLetter = await().atMost(WAIT).until(() -> receive(dlq, messageId), Optional::isPresent)
        .orElseThrow();
    assertThat(new String(deadLetter.getBody(), UTF_8)).isEqualTo(body);
    assertThat(deadLetter.getMessageProperties().<String>getHeader("x-farol-error")).matches("(?s)^[A-Za-z]+: .*");
    assertThat(deadLetter.getMessageProperties().getReceivedDeliveryMode())
        .isEqualTo(MessageDeliveryMode.PERSISTENT);
    assertThat(processed(messageId)).isZero();

    // Not retried: once the queues have moved on, no second dead letter of this message exists
    awaitQueuesMovedOn();
    assertThat(receive(dlq, messageId)).isEmpty();
  }

  @Test
  @DisplayName("193 AC-5 a database failure is retried four times, then dead-lettered")
  void databaseFailureIsRetriedThenDeadLettered() {
    var n = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    jdbc.sql("CREATE SEQUENCE test_attempts_" + n).update();
    jdbc.sql("CREATE FUNCTION test_fail_" + n + "() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN "
        + "PERFORM nextval('test_attempts_" + n + "'); RAISE EXCEPTION 'test: database unavailable'; END $$")
        .update();
    jdbc.sql("CREATE TRIGGER test_fail_" + n + " BEFORE INSERT OR UPDATE ON membership_copy FOR EACH ROW "
        + "WHEN (NEW.user_id = '" + user + "') EXECUTE FUNCTION test_fail_" + n + "()").update();
    try {
      var messageId = membership("RegularUser", "Active", 1);

      var deadLetter = await().atMost(WAIT).until(() -> receive(AUTH_USERS_DLQ, messageId), Optional::isPresent)
          .orElseThrow();
      assertThat(deadLetter.getMessageProperties().<String>getHeader("x-farol-error"))
          .contains("database unavailable");
      assertThat(jdbc.sql("SELECT last_value FROM test_attempts_" + n).query(Long.class).single()).isEqualTo(4L);
      assertThat(processed(messageId)).isZero();
      assertThat(copies.membership(event, user)).isEmpty();
    } finally {
      jdbc.sql("DROP TRIGGER IF EXISTS test_fail_" + n + " ON membership_copy").update();
      jdbc.sql("DROP FUNCTION IF EXISTS test_fail_" + n + "()").update();
      jdbc.sql("DROP SEQUENCE IF EXISTS test_attempts_" + n).update();
    }
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource({"SomethingElse,farol.events,point-of-interest.changed,events",
      "SomethingNew,farol.events,team.changed,events"})
  @DisplayName("193 AC-5 the event types Transports does not handle yet are acknowledged and not stored "
      + "(UserStatusChanged and UserDeleted are handled since US-05 D8)")
  void otherTypesAreAcknowledged(String type, String exchange, String routingKey, String producer,
      CapturedOutput output) {
    var messageId = UUID.randomUUID();
    publish(exchange, routingKey, messageId, envelope(messageId, type, producer, event,
        "{\"userId\":\"u\",\"name\":\"Ana-Test-Name\"}"));

    await().atMost(WAIT).untilAsserted(() -> assertThat(logLines(output)).anyMatch(line ->
        messageId.toString().equals(line.get("messageId")) && type.equals(line.get("type"))
            && "INFO".equals(line.get("level"))));
    awaitQueuesMovedOn();
    assertThat(processed(messageId)).isZero();
    assertThat(receive(AUTH_USERS_DLQ, messageId)).isEmpty();
    assertThat(receive(EVENTS_DLQ, messageId)).isEmpty();
    assertThat(output.getAll()).doesNotContain("Ana-Test-Name");
  }

  /** Compose starts Transports and rabbitmq-setup together, so the broker may refuse its user at first (D3). */
  @Test
  @DisplayName("193 AC-5 Transports starts before its broker user exists and consumes once it is created")
  void startsBeforeBrokerUser() {
    var late = "transports-" + UUID.randomUUID();
    try (var transports = Infrastructure.startTransports(
        Map.of("spring.rabbitmq.username", late, "spring.rabbitmq.password", "test-only-late"))) {
      assertThat(transports.isRunning()).isTrue();
      Infrastructure.rabbitmqctl("add_user", late, "test-only-late");
      Infrastructure.rabbitmqctl("set_permissions", late, "^$", "^farol\\.dead-letters$", "^transports\\..*");
      await().atMost(Duration.ofSeconds(30)).until(() ->
          Infrastructure.rabbitmqctl("list_channels", "user", "consumer_count")
              .lines().filter(line -> line.startsWith(late + "\t")).anyMatch(line -> !line.endsWith("\t0")));
    }
    // Only after the context has closed its connections: deleting a connected user makes the broker cut them
    Infrastructure.rabbitmqctl("delete_user", late);
  }

  @Test
  @DisplayName("193 AC-5 Transports starts while its queues are missing and consumes once they exist")
  void startsWhileTheQueuesAreMissing() {
    var vhost = "transports-missing-" + UUID.randomUUID();
    Infrastructure.rabbitmqctl("add_vhost", vhost);
    var connection = new CachingConnectionFactory(Infrastructure.RABBIT.getHost(),
        Infrastructure.RABBIT.getAmqpPort());
    try {
      Infrastructure.rabbitmqctl("set_permissions", "-p", vhost, "transports", "^$", "^farol\\.dead-letters$",
          "^transports\\..*");
      Infrastructure.rabbitmqctl("set_permissions", "-p", vhost, Infrastructure.RABBIT.getAdminUsername(),
          ".*", ".*", ".*");
      try (var transports = Infrastructure.startTransports(Map.of("spring.rabbitmq.virtual-host", vhost))) {
        assertThat(transports.isRunning()).isTrue();
        connection.setUsername(Infrastructure.RABBIT.getAdminUsername());
        connection.setPassword(Infrastructure.RABBIT.getAdminPassword());
        connection.setVirtualHost(vhost);
        var declare = new RabbitAdmin(connection);
        for (var queue : Set.of("transports.auth-users-events", "transports.events-events")) {
          declare.declareQueue(new Queue(queue, true));
        }
        await().atMost(Duration.ofSeconds(60)).until(() ->
            Infrastructure.rabbitmqctl("list_queues", "-p", vhost, "name", "consumers").lines()
                .filter(line -> line.startsWith("transports.")).filter(line -> !line.endsWith("\t0")).count() == 2);
      }
    } finally {
      connection.destroy();
      Infrastructure.rabbitmqctl("delete_vhost", vhost);
    }
  }

  @Test
  @DisplayName("193 AC-7 a consumed message's correlationId is in its log line and gone afterwards")
  void correlationIdIsInTheLogsWhileHandling(CapturedOutput output) {
    var correlationId = "corr-193-" + UUID.randomUUID();
    var with = UUID.randomUUID();
    var without = UUID.randomUUID();
    publish(EVENTS, "event.changed", with, eventChanged(with, UUID.randomUUID(), eventPayload("Draft", 1)),
        correlationId);
    publish(EVENTS, "event.changed", without, eventChanged(without, UUID.randomUUID(), eventPayload("Draft", 1)));

    await().atMost(WAIT).untilAsserted(() -> {
      assertThat(logLines(output)).anyMatch(line -> with.toString().equals(line.get("messageId")));
      assertThat(logLines(output)).anyMatch(line -> without.toString().equals(line.get("messageId")));
    });
    var lines = logLines(output);
    assertThat(lines.stream().filter(line -> with.toString().equals(line.get("messageId"))).toList())
        .singleElement().satisfies(line -> assertThat(line.get(Correlation.MDC_KEY)).isEqualTo(correlationId));
    assertThat(lines.stream().filter(line -> without.toString().equals(line.get("messageId"))).toList())
        .singleElement().satisfies(line -> assertThat(line).doesNotContainKey(Correlation.MDC_KEY));
  }

  static List<Map<String, Object>> linesOf(CapturedOutput output, UUID messageId) {
    await().atMost(WAIT).untilAsserted(() -> assertThat(logLines(output))
        .anyMatch(line -> messageId.toString().equals(line.get("messageId"))));
    return logLines(output).stream().filter(line -> messageId.toString().equals(line.get("messageId"))).toList();
  }

  /** The one INFO line of a message (spec US-05 AC-8), with the message's correlation id. */
  static Map<String, Object> oneInfoLine(CapturedOutput output, UUID messageId) {
    var lines = linesOf(output, messageId);
    assertThat(lines).singleElement().satisfies(line -> {
      assertThat(line.get("level")).isEqualTo("INFO");
      assertThat(line.get(Correlation.MDC_KEY)).isEqualTo("corr-" + messageId);
    });
    return lines.getFirst();
  }

  Optional<String> accountStatus(UUID userId) {
    return jdbc.sql("SELECT status FROM account_status_copy WHERE user_id = :id").param("id", userId)
        .query(String.class).optional();
  }

  long membershipCopies(UUID userId) {
    return jdbc.sql("SELECT count(*) FROM membership_copy WHERE user_id = :id").param("id", userId)
        .query(Long.class).single();
  }

  void member(UUID eventId, UUID userId, Membership.Role role) {
    copies.upsertIfNewer(new Membership(eventId, userId, role, Membership.Status.Active, Set.of(), 1));
  }

  @Test
  @DisplayName("US-05 AC-1 a deleted member of two events loses both membership copies, with one INFO line of "
      + "counts; another member's copy is untouched (AC-iso)")
  void aDeletedUserLosesEveryCopy(CapturedOutput output) {
    var second = UUID.randomUUID();
    var other = UUID.randomUUID();
    member(event, user, Membership.Role.EventAdmin);
    member(second, user, Membership.Role.RegularUser);
    member(event, other, Membership.Role.EventAdmin);

    var messageId = deleteAccount(user);

    assertThat(membershipCopies(user)).isZero();
    assertThat(accountStatus(user)).contains("Deleted");
    assertThat(copies.membership(event, other)).isPresent();
    assertThat(accountStatus(other)).isEmpty();
    assertThat(oneInfoLine(output, messageId)).containsEntry("message", "UserDeleted applied to the local copies")
        .containsEntry("type", "UserDeleted").containsEntry("outcome", "APPLIED")
        .containsEntry("userId", user.toString()).containsEntry("membershipCopies", 2);
  }

  @Test
  @DisplayName("US-05 D10 a shuttle last edited and cancelled by the deleted user is kept, with their sub")
  void aShuttleLastEditedByTheUserIsKept() {
    var option = UUID.randomUUID();
    jdbc.sql("""
        INSERT INTO transport_option (option_id, event_id, mode, name, version, last_updated_at, last_updated_by,
                                      status, status_changed_at, status_changed_by)
        VALUES (:option, :event, 'Shuttle', 'Shuttle A', 1, now(), :user, 'Cancelled', now(), :user)
        """).param("option", option).param("event", event).param("user", user).update();

    deleteAccount(user);

    assertThat(jdbc.sql("SELECT status, last_updated_by, status_changed_by FROM transport_option WHERE option_id = :id")
        .param("id", option).query().singleRow()).containsEntry("status", "Cancelled")
        .containsEntry("last_updated_by", user).containsEntry("status_changed_by", user);
  }

  @Test
  @DisplayName("US-05 AC-5 a MembershipChanged after the deletion is dropped, with one INFO line")
  void membershipAfterDeletion(CapturedOutput output) {
    member(event, user, Membership.Role.RegularUser);
    deleteAccount(user);

    var late = UUID.randomUUID(); // a retried or delayed one, with a later version
    publish(AUTH_USERS, "membership.changed", late,
        membershipChanged(late, event, membershipPayload(user, "EventAdmin", "Active", 2)), "corr-" + late);

    var line = oneInfoLine(output, late);
    assertThat(copies.membership(event, user)).isEmpty();
    assertThat(processed(late)).isEqualTo(1);
    assertThat(line).containsEntry("message", "Message about a deleted account dropped")
        .containsEntry("type", "MembershipChanged").containsEntry("outcome", "DELETED_ACCOUNT")
        .containsEntry("userId", user.toString()).containsEntry("version", 2);
  }

  @Test
  @DisplayName("US-05 AC-7 a UserStatusChanged reaches the copy with one INFO line, and an older one changes "
      + "nothing")
  void userStatusReachesTheCopy(CapturedOutput output) {
    var disabled = changeAccountStatus(user, "Disabled", 2);

    assertThat(accountStatus(user)).contains("Disabled");
    assertThat(oneInfoLine(output, disabled))
        .containsEntry("message", "UserStatusChanged applied to the account status copy")
        .containsEntry("type", "UserStatusChanged").containsEntry("outcome", "APPLIED")
        .containsEntry("userId", user.toString()).containsEntry("status", "Disabled").containsEntry("version", 2);

    var older = changeAccountStatus(user, "Active", 1);

    assertThat(accountStatus(user)).contains("Disabled");
    assertThat(oneInfoLine(output, older)).containsEntry("outcome", "STALE");
  }

  @Test
  @DisplayName("US-05 D3 a UserStatusChanged after the deletion is dropped: Deleted stays")
  void userStatusAfterDeletion(CapturedOutput output) {
    deleteAccount(user);

    var late = changeAccountStatus(user, "Active", 9);

    assertThat(accountStatus(user)).contains("Deleted");
    assertThat(oneInfoLine(output, late)).containsEntry("message", "Message about a deleted account dropped")
        .containsEntry("outcome", "DELETED_ACCOUNT").containsEntry("version", 9);
  }

  @Test
  @DisplayName("US-05 D6 a second UserDeleted changes nothing")
  void aSecondUserDeletedChangesNothing(CapturedOutput output) {
    var messageId = deleteAccount(user);
    member(event, user, Membership.Role.RegularUser); // to see that nothing is deleted

    publishAuthUsers("user.deleted", messageId,
        userDeleted(messageId, userDeletedPayload(user, "2027-05-09T10:00:00Z", 5)));
    awaitQueuesMovedOn();

    assertThat(copies.membership(event, user)).isPresent();
    assertThat(processed(messageId)).isEqualTo(1);
    await().atMost(WAIT).untilAsserted(() -> assertThat(linesOf(output, messageId))
        .anyMatch(line -> "DUPLICATE".equals(line.get("outcome"))));
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "{\"userId\":\"not-a-uuid\",\"status\":\"Disabled\",\"version\":2}",
      "{\"userId\":\"%2$s\",\"status\":\"Disabled\",\"version\":2}",
      "{\"userId\":\"%1$s\",\"status\":\"Deleted\",\"version\":2}",
      "{\"userId\":\"%1$s\",\"status\":\"Gone\",\"version\":2}",
      "{\"userId\":\"%1$s\",\"status\":null,\"version\":2}",
      "{\"userId\":\"%1$s\",\"status\":\"Disabled\",\"version\":0}",
      "{\"userId\":\"%1$s\",\"status\":\"Disabled\"}",
      "{\"status\":\"Disabled\",\"version\":2}",
      "null"
  })
  @DisplayName("US-05 D7 an invalid UserStatusChanged is dead-lettered and not retried")
  void invalidUserStatusChanged(String payload) {
    var messageId = UUID.randomUUID();
    // %2$s is the user's UUID in upper case: valid, but not canonical
    var body = userStatusChanged(messageId, payload.formatted(user, user.toString().toUpperCase()));
    publishAuthUsers("user-status.changed", messageId, body);

    assertDeadLettered(messageId, body);
    assertThat(accountStatus(user)).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "{\"userId\":\"not-a-uuid\",\"deletedAt\":\"2027-05-08T23:14:05Z\",\"version\":3}",
      "{\"userId\":\"%2$s\",\"deletedAt\":\"2027-05-08T23:14:05Z\",\"version\":3}",
      "{\"deletedAt\":\"2027-05-08T23:14:05Z\",\"version\":3}",
      "{\"userId\":\"%1$s\",\"deletedAt\":\"yesterday\",\"version\":3}",
      "{\"userId\":\"%1$s\",\"version\":3}",
      "{\"userId\":\"%1$s\",\"deletedAt\":\"2027-05-08T23:14:05Z\",\"version\":0}",
      "{\"userId\":\"%1$s\",\"deletedAt\":\"2027-05-08T23:14:05Z\"}",
      "null"
  })
  @DisplayName("US-05 D7 an invalid UserDeleted is dead-lettered, not retried, and changes nothing")
  void invalidUserDeleted(String payload) {
    member(event, user, Membership.Role.RegularUser);
    var messageId = UUID.randomUUID();
    var body = userDeleted(messageId, payload.formatted(user, user.toString().toUpperCase()));
    publishAuthUsers("user.deleted", messageId, body);

    assertDeadLettered(messageId, body);
    assertThat(accountStatus(user)).isEmpty();
    assertThat(copies.membership(event, user)).isPresent();
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource({"UserStatusChanged,user-status.changed,'{\"userId\":\"%s\",\"status\":\"Disabled\",\"version\":2}'",
      "UserDeleted,user.deleted,'{\"userId\":\"%s\",\"deletedAt\":\"2027-05-08T23:14:05Z\",\"version\":3}'"})
  @DisplayName("US-05 D7 a UserStatusChanged or UserDeleted from another producer is dead-lettered")
  void accountEventOfAnotherProducer(String type, String routingKey, String payload) {
    member(event, user, Membership.Role.RegularUser);
    var messageId = UUID.randomUUID();
    var body = envelope(messageId, type, "events", null, payload.formatted(user));
    publishAuthUsers(routingKey, messageId, body);

    assertDeadLettered(messageId, body);
    assertThat(accountStatus(user)).isEmpty();
    assertThat(copies.membership(event, user)).isPresent();
  }

  void assertDeadLettered(UUID messageId, String body) {
    var deadLetter = await().atMost(WAIT).until(() -> receive(AUTH_USERS_DLQ, messageId), Optional::isPresent)
        .orElseThrow();
    assertThat(new String(deadLetter.getBody(), UTF_8)).isEqualTo(body);
    assertThat(deadLetter.getMessageProperties().<String>getHeader("x-farol-error")).matches("(?s)^[A-Za-z]+: .*");
    assertThat(processed(messageId)).isZero();
    awaitQueuesMovedOn();
    assertThat(receive(AUTH_USERS_DLQ, messageId)).isEmpty();
  }
}
