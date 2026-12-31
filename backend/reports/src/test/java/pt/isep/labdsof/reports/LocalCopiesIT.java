package pt.isep.labdsof.reports;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.LoggerFactory;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import pt.isep.labdsof.reports.application.AccountStatuses;
import pt.isep.labdsof.reports.application.LocalCopyService;
import pt.isep.labdsof.reports.domain.AccountStatus;
import pt.isep.labdsof.reports.domain.AccountStatusChange;
import pt.isep.labdsof.reports.domain.Category;
import pt.isep.labdsof.reports.domain.EventState;
import pt.isep.labdsof.reports.domain.Membership;
import pt.isep.labdsof.reports.domain.Permission;
import pt.isep.labdsof.reports.domain.Team;

/** AC-3: MembershipChanged and TeamChanged reach the local copies through the real broker (spec D7, D8). */
class LocalCopiesIT extends IntegrationTest {

  static final Duration WAIT = Duration.ofSeconds(15);

  @org.springframework.beans.factory.annotation.Autowired AccountStatuses accounts;

  final RabbitTemplate admin = Infrastructure.adminTemplate();
  final UUID event = UUID.randomUUID();
  final String user = "user-" + UUID.randomUUID();

  static String envelope(UUID messageId, String type, UUID eventId, String payload) {
    return """
        {"messageId":"%s","type":"%s","schemaVersion":1,"occurredAt":"2027-05-08T23:14:05Z",
         "producer":"test","eventId":%s,"actorUserId":"","payload":%s}
        """.formatted(messageId, type, eventId == null ? "null" : "\"" + eventId + "\"", payload);
  }

  String membership(String role, long version, UUID... teams) {
    var ids = String.join(",", java.util.Arrays.stream(teams).map(t -> "\"" + t + "\"").toList());
    return """
        {"userId":"%s","role":"%s","status":"Active","teamIds":[%s],"version":%d}
        """.formatted(user, role, ids, version);
  }

  static String team(UUID teamId, String name, long version) {
    return """
        {"teamId":"%s","name":"%s","permissions":[{"permission":"HelpRequests.Triage","reportTypes":[]},
         {"permission":"Reports.Review","reportTypes":["Litter","Crowding"]},
         {"permission":"HelpRequests.Respond"}],
         "handledCategories":["Health","LostPerson"],"deleted":false,"version":%d,"futureField":1}
        """.formatted(teamId, name, version);
  }

  void membershipChanged(UUID messageId, String payload) {
    publish("farol.auth-users", "membership.changed", messageId,
        envelope(messageId, "MembershipChanged", event, payload));
  }

  Optional<Membership> copy() {
    return copies.membership(event, user);
  }

  @Test
  @DisplayName("194 AC-3 a MembershipChanged creates and updates the copy")
  void membershipApplied() {
    var team = UUID.randomUUID();
    membershipChanged(UUID.randomUUID(), membership("RegularUser", 1));
    await().atMost(WAIT).until(() -> copy().isPresent());
    membershipChanged(UUID.randomUUID(), membership("EventAdmin", 2, team));
    await().atMost(WAIT).until(() -> copy().orElseThrow().version() == 2);
    assertThat(copy().orElseThrow().role()).isEqualTo(Membership.Role.EventAdmin);
    assertThat(copy().orElseThrow().teamIds()).containsExactly(team);
  }

  @Test
  @DisplayName("194 AC-3 a duplicate event is applied once")
  void duplicate() {
    var messageId = UUID.randomUUID();
    membershipChanged(messageId, membership("RegularUser", 1));
    await().atMost(WAIT).until(() -> processed(messageId) == 1);
    // Redelivery of the same message (e.g. the producer crashed after the broker's confirm)
    membershipChanged(messageId, membership("EventAdmin", 5));
    var marker = UUID.randomUUID();
    membershipChanged(marker, membership("RegularUser", 1)); // stale, but proves the queue moved on
    await().atMost(WAIT).until(() -> processed(marker) == 1);
    assertThat(copy().orElseThrow().role()).isEqualTo(Membership.Role.RegularUser);
    assertThat(copy().orElseThrow().version()).isEqualTo(1);
    assertThat(processed(messageId)).isEqualTo(1);
  }

  @Test
  @DisplayName("194 AC-3 an older MembershipChanged is ignored")
  void olderMembership() {
    var newer = UUID.randomUUID();
    membershipChanged(newer, membership("EventAdmin", 2));
    await().atMost(WAIT).until(() -> processed(newer) == 1);
    var older = UUID.randomUUID();
    membershipChanged(older, membership("RegularUser", 1));
    await().atMost(WAIT).until(() -> processed(older) == 1);
    assertThat(copy().orElseThrow().role()).isEqualTo(Membership.Role.EventAdmin);
    assertThat(copy().orElseThrow().version()).isEqualTo(2);
  }

  @Test
  @DisplayName("194 AC-3 a TeamChanged creates the copy, an older TeamChanged is ignored")
  void olderTeam() {
    var teamId = UUID.randomUUID();
    var newer = UUID.randomUUID();
    publish("farol.events", "team.changed", newer, envelope(newer, "TeamChanged", event,
        team(teamId, "Control room", 3)));
    await().atMost(WAIT).until(() -> processed(newer) == 1);
    var older = UUID.randomUUID();
    publish("farol.events", "team.changed", older, envelope(older, "TeamChanged", event,
        team(teamId, "Old name", 2)));
    await().atMost(WAIT).until(() -> processed(older) == 1);

    var copy = copies.teams(event, Set.of(teamId));
    assertThat(copy).singleElement().satisfies(t -> {
      assertThat(t.name()).isEqualTo("Control room");
      assertThat(t.version()).isEqualTo(3);
      assertThat(t.handledCategories()).containsExactlyInAnyOrder(Category.Health, Category.LostPerson);
      assertThat(t.grants(Permission.HELP_REQUESTS_TRIAGE)).isTrue();
      assertThat(t.permissions()).contains(new Team.TeamPermission(Permission.REPORTS_REVIEW,
          Set.of("Litter", "Crowding")), new Team.TeamPermission(Permission.HELP_REQUESTS_RESPOND, Set.of()));
    });
  }

  @Test
  @DisplayName("194 AC-3 a team copy never moves to another event, and the attempt is logged as a warning")
  @ExtendWith(OutputCaptureExtension.class)
  void teamOfAnotherEvent(CapturedOutput output) {
    var teamId = UUID.randomUUID();
    var first = UUID.randomUUID();
    publish("farol.events", "team.changed", first, envelope(first, "TeamChanged", event,
        team(teamId, "Control room", 1)));
    await().atMost(WAIT).until(() -> processed(first) == 1);
    var moved = UUID.randomUUID();
    var otherEvent = UUID.randomUUID();
    publish("farol.events", "team.changed", moved, envelope(moved, "TeamChanged", otherEvent,
        team(teamId, "Hijacked", 2)));
    await().atMost(WAIT).until(() -> processed(moved) == 1);
    assertThat(copies.teams(event, Set.of(teamId))).singleElement()
        .satisfies(t -> assertThat(t.name()).isEqualTo("Control room"));
    assertThat(copies.teams(otherEvent, Set.of(teamId))).isEmpty();
    assertThat(output).contains("WARN").contains("TeamChanged for team " + teamId + " of event " + otherEvent
        + " ignored: the team belongs to event " + event);
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "not json",
      "null",
      "{\"messageId\":\"%1$s\",\"type\":\"MembershipChanged\",\"schemaVersion\":1,\"occurredAt\":\"2027-05-08T23:14:05Z\",\"producer\":\"p\",\"eventId\":\"%2$s\",\"actorUserId\":\"a\",\"payload\":null}",
      "{\"messageId\":\"%1$s\",\"type\":\"MembershipChanged\",\"schemaVersion\":1,\"occurredAt\":\"2027-05-08T23:14:05Z\",\"producer\":\"p\",\"eventId\":\"%2$s\",\"actorUserId\":\"a\",\"payload\":{\"userId\":\"u\",\"role\":null,\"status\":\"Active\",\"teamIds\":[],\"version\":1}}",
      "{\"messageId\":\"%1$s\",\"type\":\"MembershipChanged\",\"schemaVersion\":1,\"occurredAt\":\"2027-05-08T23:14:05Z\",\"producer\":\"p\",\"eventId\":\"%2$s\",\"actorUserId\":\"a\",\"payload\":{\"userId\":\"u\",\"role\":\"RegularUser\",\"status\":\"Active\",\"teamIds\":[null],\"version\":1}}",
      "{\"messageId\":\"%1$s\",\"type\":\"TeamChanged\",\"schemaVersion\":1,\"occurredAt\":\"2027-05-08T23:14:05Z\",\"producer\":\"p\",\"eventId\":\"%2$s\",\"actorUserId\":\"a\",\"payload\":{\"teamId\":\"%2$s\",\"name\":\"T\",\"permissions\":[null],\"handledCategories\":[],\"deleted\":false,\"version\":1}}",
      "{\"messageId\":\"%1$s\",\"type\":\"TeamChanged\",\"schemaVersion\":1,\"occurredAt\":\"2027-05-08T23:14:05Z\",\"producer\":\"p\",\"eventId\":\"%2$s\",\"actorUserId\":\"a\",\"payload\":{\"teamId\":\"%2$s\",\"name\":\"T\",\"permissions\":[{\"permission\":\"Map.Edit\",\"reportTypes\":[null]}],\"handledCategories\":[],\"deleted\":false,\"version\":1}}",
      "{\"messageId\":\"%1$s\",\"type\":\"TeamChanged\",\"schemaVersion\":1,\"occurredAt\":\"2027-05-08T23:14:05Z\",\"producer\":\"p\",\"eventId\":\"%2$s\",\"actorUserId\":\"a\",\"payload\":{\"teamId\":\"%2$s\",\"name\":\"T\",\"permissions\":[],\"handledCategories\":[null],\"deleted\":false,\"version\":1}}",
      "{\"messageId\":\"%1$s\",\"type\":\"TeamChanged\",\"schemaVersion\":1,\"occurredAt\":\"2027-05-08T23:14:05Z\",\"producer\":\"p\",\"eventId\":\"%2$s\",\"actorUserId\":\"a\",\"payload\":{\"name\":\"T\",\"permissions\":[],\"handledCategories\":[],\"deleted\":false,\"version\":1}}",
      "{\"messageId\":\"%1$s\",\"type\":\"MembershipChanged\",\"schemaVersion\":2,\"occurredAt\":\"2027-05-08T23:14:05Z\",\"producer\":\"auth-users\",\"eventId\":\"%2$s\",\"actorUserId\":\"\",\"payload\":{\"userId\":\"u\",\"role\":\"RegularUser\",\"status\":\"Active\",\"teamIds\":[],\"version\":1}}",
      "{\"messageId\":\"%1$s\",\"type\":\"MembershipChanged\",\"schemaVersion\":1,\"occurredAt\":\"2027-05-08T23:14:05Z\",\"eventId\":\"%2$s\",\"actorUserId\":\"\",\"payload\":{\"userId\":\"u\",\"role\":\"RegularUser\",\"status\":\"Active\",\"teamIds\":[],\"version\":1}}",
      "{\"messageId\":\"%1$s\",\"eventId\":\"%2$s\",\"payload\":{}}",
      "{\"type\":\"MembershipChanged\",\"eventId\":\"%2$s\",\"payload\":{}}",
      "{\"messageId\":\"%1$s\",\"type\":\"MembershipChanged\",\"payload\":{\"userId\":\"u\",\"role\":\"RegularUser\",\"status\":\"Active\",\"teamIds\":[],\"version\":1}}",
      "{\"messageId\":\"%1$s\",\"type\":\"MembershipChanged\",\"eventId\":\"%2$s\",\"payload\":{\"userId\":\"u\",\"role\":\"Owner\",\"status\":\"Active\",\"teamIds\":[],\"version\":1}}",
      "{\"messageId\":\"%1$s\",\"type\":\"MembershipChanged\",\"eventId\":\"%2$s\",\"payload\":{\"userId\":\"u\",\"role\":\"RegularUser\",\"status\":\"Active\",\"teamIds\":[]}}",
      "{\"messageId\":\"%1$s\",\"type\":\"MembershipChanged\",\"eventId\":\"%2$s\",\"payload\":{\"userId\":\"u\",\"role\":\"RegularUser\",\"status\":\"Active\",\"version\":1}}",
      "{\"messageId\":\"%1$s\",\"type\":\"MembershipChanged\",\"eventId\":\"%2$s\"}",
      "{\"messageId\":\"%1$s\",\"type\":\"TeamChanged\",\"eventId\":\"%2$s\",\"payload\":{\"teamId\":\"%2$s\",\"name\":\"T\",\"permissions\":[{\"permission\":\"Everything\"}],\"handledCategories\":[],\"deleted\":false,\"version\":1}}",
      "{\"messageId\":\"%1$s\",\"type\":\"TeamChanged\",\"eventId\":\"%2$s\",\"payload\":{\"teamId\":\"%2$s\",\"name\":\"T\",\"permissions\":[],\"handledCategories\":[\"Theft\"],\"deleted\":false,\"version\":1}}",
      "{\"messageId\":\"%1$s\",\"type\":\"TeamChanged\",\"eventId\":\"%2$s\",\"payload\":{\"teamId\":\"%2$s\",\"name\":\"T\",\"handledCategories\":[],\"deleted\":false,\"version\":1}}",
      "{\"messageId\":\"%1$s\",\"type\":\"TeamChanged\",\"eventId\":\"%2$s\",\"payload\":{\"teamId\":\"%2$s\",\"name\":\"T\",\"permissions\":[{}],\"handledCategories\":[],\"deleted\":false,\"version\":1}}",
      "{\"messageId\":\"%1$s\",\"type\":\"TeamChanged\",\"eventId\":\"%2$s\",\"payload\":{\"teamId\":\"%2$s\",\"name\":\"T\",\"permissions\":[],\"deleted\":false,\"version\":1}}",
      "{\"messageId\":\"%1$s\",\"type\":\"TeamChanged\",\"eventId\":\"%2$s\",\"payload\":{\"teamId\":\"%2$s\",\"name\":\"T\",\"permissions\":[],\"handledCategories\":[],\"version\":1}}",
      "{\"messageId\":\"%1$s\",\"type\":\"TeamChanged\",\"eventId\":\"%2$s\",\"payload\":{\"teamId\":\"%2$s\",\"name\":\"T\",\"permissions\":[],\"handledCategories\":[],\"deleted\":false}}",
      "{\"messageId\":\"%1$s\",\"type\":\"TeamChanged\",\"eventId\":\"%2$s\",\"payload\":{\"teamId\":\"%2$s\",\"name\":\"\",\"permissions\":[],\"handledCategories\":[],\"deleted\":false,\"version\":1}}"
  })
  @DisplayName("194 AC-3 an invalid event goes to the dead-letter queue with its reason")
  void invalid(String template) {
    var messageId = UUID.randomUUID();
    var body = template.formatted(messageId, event);
    var routingKey = body.contains("TeamChanged") ? "team.changed" : "membership.changed";
    var exchange = body.contains("TeamChanged") ? "farol.events" : "farol.auth-users";
    var dlq = (body.contains("TeamChanged") ? "reports.events-events" : "reports.auth-users-events") + ".dlq";
    publish(exchange, routingKey, messageId, body);

    var deadLetter = await().atMost(WAIT).until(() -> receive(dlq, messageId), Optional::isPresent)
        .orElseThrow();
    assertThat(new String(deadLetter.getBody(), UTF_8)).isEqualTo(body);
    assertThat((String) deadLetter.getMessageProperties().getHeader("x-farol-error"))
        .isNotBlank();
    assertThat(deadLetter.getMessageProperties().getReceivedDeliveryMode())
        .isEqualTo(org.springframework.amqp.core.MessageDeliveryMode.PERSISTENT);
    assertThat(processed(messageId)).isZero();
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

  @Test
  @DisplayName("US-47 AC-1 EventChanged from the broker sets the event's status, and an invalid one is dead-lettered")
  void eventChanged() {
    var published = UUID.randomUUID();
    publish("farol.events", "event.changed", published, envelope(published, "EventChanged", event, """
        {"name":"Queima","organiserName":"FAP","dates":{"start":"2027-05-01","end":"2027-05-08"},
         "status":"Published","version":2}"""));
    await().atMost(WAIT).until(() -> copies.event(event).isPresent());
    assertThat(copies.event(event).orElseThrow()).isEqualTo(new EventState(event, EventState.Status.Published,
        LocalDate.parse("2027-05-08"), null, 2));
    var older = UUID.randomUUID();
    publish("farol.events", "event.changed", older, envelope(older, "EventChanged", event,
        "{\"status\":\"Draft\",\"version\":1}"));
    await().atMost(WAIT).until(() -> processed(older) == 1);
    assertThat(copies.event(event).orElseThrow().status()).isEqualTo(EventState.Status.Published);

    for (var payload : List.of("{\"status\":\"Cancelled\",\"version\":3}", "{\"version\":3}",
        "{\"status\":\"Closed\"}", "{\"status\":\"Closed\",\"version\":0}")) {
      var invalid = UUID.randomUUID();
      publish("farol.events", "event.changed", invalid, envelope(invalid, "EventChanged", event, payload));
      assertThat(await().atMost(WAIT).until(() -> receive("reports.events-events.dlq", invalid), Optional::isPresent))
          .as(payload).isPresent();
    }
    var noEvent = UUID.randomUUID();
    publish("farol.events", "event.changed", noEvent, envelope(noEvent, "EventChanged", null,
        "{\"status\":\"Closed\",\"version\":3}"));
    assertThat(await().atMost(WAIT).until(() -> receive("reports.events-events.dlq", noEvent), Optional::isPresent))
        .isPresent();
    assertThat(copies.event(event).orElseThrow().version()).isEqualTo(2);
  }

  /** One EventChanged with this payload, applied or dropped as stale. */
  private void eventChanged(String payload) {
    var id = UUID.randomUUID();
    publish("farol.events", "event.changed", id, envelope(id, "EventChanged", event, payload));
    await().atMost(WAIT).until(() -> processed(id) == 1);
  }

  private LocalDate endDate() {
    return copies.event(event).orElseThrow().endDate();
  }

  @Test
  @DisplayName("346 AC-3 EventChanged keeps the event's end date and its closure")
  void eventEndDate() {
    var changed = """
        {"dates":{"start":"2027-05-01","end":"%s"},"status":"Published","version":%d}""";
    eventChanged("{\"status\":\"Draft\",\"version\":1}");
    assertThat(endDate()).isNull();
    eventChanged(changed.formatted("2027-05-08", 2));
    assertThat(endDate()).isEqualTo("2027-05-08");
    eventChanged(changed.formatted("2027-05-10", 3)); // the EventAdmin extends it (US-10)
    assertThat(endDate()).isEqualTo("2027-05-10");
    eventChanged(changed.formatted("2027-05-08", 2)); // stale
    assertThat(endDate()).isEqualTo("2027-05-10");
    eventChanged("{\"status\":\"Closed\",\"version\":4}"); // no dates: the last one known stays; closed when it was sent
    assertThat(copies.event(event)).contains(new EventState(event, EventState.Status.Closed,
        LocalDate.parse("2027-05-10"), Instant.parse("2027-05-08T23:14:05Z"), 4));

    var invalid = UUID.randomUUID();
    publish("farol.events", "event.changed", invalid, envelope(invalid, "EventChanged", event,
        changed.formatted("10/05/2027", 5)));
    assertThat(await().atMost(WAIT).until(() -> receive("reports.events-events.dlq", invalid), Optional::isPresent))
        .isPresent();
    assertThat(copies.event(event).orElseThrow().version()).isEqualTo(4);
  }

  @Test
  @DisplayName("194 AC-3 an event type not handled yet is acknowledged and not stored")
  void unhandledType() {
    var messageId = UUID.randomUUID();
    publish("farol.auth-users", "user-profile.changed", messageId, envelope(messageId,
        "UserProfileChanged", null, "{\"userId\":\"u\",\"displayName\":\"Ana\"}"));
    var marker = UUID.randomUUID();
    membershipChanged(marker, membership("RegularUser", 1));
    await().atMost(WAIT).until(() -> processed(marker) == 1);
    assertThat(processed(messageId)).isZero();
    assertThat(receive("reports.auth-users-events.dlq", messageId)).isEmpty();
  }

  /** Compose starts Reports and rabbitmq-setup together, so the broker may refuse its user at first (D9). */
  @Test
  @DisplayName("194 AC-3 Reports starts before its broker user exists and consumes once it is created")
  void startsBeforeBrokerUser() throws Exception {
    var late = "reports-" + UUID.randomUUID();
    try (var reports = Infrastructure.startReports(
        java.util.Map.of("spring.rabbitmq.username", late, "spring.rabbitmq.password", "test-only-late"))) {
      assertThat(reports.isRunning()).isTrue();
      rabbitmqctl("add_user", late, "test-only-late");
      rabbitmqctl("set_permissions", late, "^$", "^(farol\\.reports|farol\\.dead-letters)$", "^reports\\..*");
      await().atMost(Duration.ofSeconds(30)).until(() -> rabbitmqctl("list_channels", "user", "consumer_count")
          .lines().filter(line -> line.startsWith(late + "\t")).anyMatch(line -> !line.endsWith("\t0")));
    }
    // Only after the context has closed its connections: deleting a connected user makes the broker cut them,
    // and the late channel closes would fail on another test's await.
    rabbitmqctl("delete_user", late);
  }

  static String rabbitmqctl(String... args) throws Exception {
    var command = java.util.stream.Stream.concat(java.util.stream.Stream.of("rabbitmqctl", "-q"),
        java.util.Arrays.stream(args)).toArray(String[]::new);
    var result = Infrastructure.RABBIT.execInContainer(command);
    assertThat(result.getExitCode()).as(result.getStderr()).isZero();
    return result.getStdout();
  }

  @Test
  @DisplayName("148 a consumed message's AMQP correlation id is in the log context while it is handled")
  void correlationIdInLogContext() {
    var logger = (Logger) LoggerFactory.getLogger("pt.isep.labdsof.reports.adapters.in.messaging.LocalCopyListener");
    var appender = new ListAppender<ILoggingEvent>();
    appender.start();
    logger.addAppender(appender);
    try {
      var messageId = UUID.randomUUID();
      var properties = new MessageProperties();
      properties.setMessageId(messageId.toString());
      properties.setCorrelationId("corr-" + messageId);
      properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
      admin.send("farol.events", "team.changed", new Message(
          envelope(messageId, "SomethingNew", event, "{}").getBytes(UTF_8), properties));

      await().atMost(WAIT).until(() -> appender.list.stream()
          .anyMatch(e -> e.getFormattedMessage().contains(messageId.toString())));
      assertThat(appender.list).filteredOn(e -> e.getFormattedMessage().contains(messageId.toString()))
          .allSatisfy(e -> assertThat(e.getMDCPropertyMap()).containsEntry("correlationId", "corr-" + messageId));
    } finally {
      logger.detachAppender(appender);
    }
  }

  static String authUsersEnvelope(UUID messageId, String type, String payload) {
    return """
        {"messageId":"%s","type":"%s","schemaVersion":1,"occurredAt":"2027-05-08T23:14:05Z",
         "producer":"auth-users","eventId":null,"actorUserId":"","payload":%s}
        """.formatted(messageId, type, payload);
  }

  Optional<String> accountStatus(String userId) {
    return jdbc.sql("SELECT status FROM account_status_copy WHERE user_id = :id").param("id", userId)
        .query(String.class).optional();
  }

  /**
   * The INFO lines of {@link LocalCopyService} for the message while {@code action} runs, found by the message's
   * correlation id (US-05 AC-8).
   */
  static List<String> infoLines(UUID messageId, Runnable action) {
    var logger = (Logger) LoggerFactory.getLogger(LocalCopyService.class);
    var appender = new ListAppender<ILoggingEvent>();
    appender.start();
    logger.addAppender(appender);
    try {
      action.run();
      return List.copyOf(appender.list).stream().filter(e -> e.getLevel() == Level.INFO)
          .filter(e -> ("corr-" + messageId).equals(e.getMDCPropertyMap().get("correlationId")))
          .map(ILoggingEvent::getFormattedMessage).toList();
    } finally {
      logger.detachAppender(appender);
      appender.stop();
    }
  }

  @Test
  @DisplayName("US-05 AC-7 a UserStatusChanged reaches the copy")
  void userStatusChanged() {
    var account = UUID.randomUUID().toString();
    var disabled = UUID.randomUUID();
    var applied = infoLines(disabled, () -> {
      publish("farol.auth-users", "user-status.changed", disabled, authUsersEnvelope(disabled, "UserStatusChanged",
          "{\"userId\":\"%s\",\"status\":\"Disabled\",\"version\":2}".formatted(account)));
      await().atMost(WAIT).until(() -> processed(disabled) == 1);
    });
    assertThat(accountStatus(account)).contains("Disabled");
    // AC-8: the message, the userId and the status, with the message's correlation id (the filter of infoLines)
    assertThat(applied).containsExactly(
        "Applied UserStatusChanged " + disabled + ": account " + account + " is Disabled, version 2");

    var older = UUID.randomUUID();
    var stale = infoLines(older, () -> {
      publish("farol.auth-users", "user-status.changed", older, authUsersEnvelope(older, "UserStatusChanged",
          "{\"userId\":\"%s\",\"status\":\"Active\",\"version\":1}".formatted(account)));
      await().atMost(WAIT).until(() -> processed(older) == 1);
    });
    assertThat(accountStatus(account)).contains("Disabled");
    assertThat(stale).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "{\"userId\":\"not-a-uuid\",\"status\":\"Disabled\",\"version\":2}",
      "{\"userId\":\"%1$s\",\"status\":\"Deleted\",\"version\":2}",
      "{\"userId\":\"%1$s\",\"status\":null,\"version\":2}",
      "{\"userId\":\"%1$s\",\"status\":\"Disabled\",\"version\":0}",
      "{\"userId\":\"%1$s\",\"status\":\"Disabled\"}",
      "{\"status\":\"Disabled\",\"version\":2}",
      "{\"userId\":\"%2$s\",\"status\":\"Disabled\",\"version\":2}"
  })
  @DisplayName("US-05 D7 an invalid UserStatusChanged is dead-lettered")
  void invalidUserStatusChanged(String payload) {
    var account = UUID.randomUUID().toString();
    var messageId = UUID.randomUUID();
    // %2$s is a UUID in upper case: valid, but not canonical
    var body = authUsersEnvelope(messageId, "UserStatusChanged", payload.formatted(account, account.toUpperCase()));
    publish("farol.auth-users", "user-status.changed", messageId, body);

    var deadLetter = await().atMost(WAIT).until(() -> receive("reports.auth-users-events.dlq", messageId),
        Optional::isPresent).orElseThrow();
    assertThat(new String(deadLetter.getBody(), UTF_8)).isEqualTo(body);
    assertThat(processed(messageId)).isZero();
    assertThat(accountStatus(account)).isEmpty();
  }

  @Test
  @DisplayName("US-05 D7 a UserStatusChanged from another producer is dead-lettered")
  void userStatusChangedOfAnotherProducer() {
    var account = UUID.randomUUID().toString();
    var messageId = UUID.randomUUID();
    var body = authUsersEnvelope(messageId, "UserStatusChanged",
        "{\"userId\":\"%s\",\"status\":\"Disabled\",\"version\":2}".formatted(account))
        .replace("\"auth-users\"", "\"events\"");
    publish("farol.auth-users", "user-status.changed", messageId, body);

    assertThat(await().atMost(WAIT).until(() -> receive("reports.auth-users-events.dlq", messageId),
        Optional::isPresent)).isPresent();
    assertThat(accountStatus(account)).isEmpty();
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
  @DisplayName("US-05 D7 an invalid UserDeleted is dead-lettered and changes nothing")
  void invalidUserDeleted(String payload) {
    var account = UUID.randomUUID().toString();
    copies.upsertIfNewer(new Membership(event, account, Membership.Role.RegularUser, Membership.Status.Active,
        Set.of(), 1));
    var messageId = UUID.randomUUID();
    // %2$s is a UUID in upper case: valid, but not canonical
    var body = authUsersEnvelope(messageId, "UserDeleted", payload.formatted(account, account.toUpperCase()));
    publish("farol.auth-users", "user.deleted", messageId, body);

    var deadLetter = await().atMost(WAIT).until(() -> receive("reports.auth-users-events.dlq", messageId),
        Optional::isPresent).orElseThrow();
    assertThat(new String(deadLetter.getBody(), UTF_8)).isEqualTo(body);
    assertThat(processed(messageId)).isZero();
    assertThat(accountStatus(account)).isEmpty();
    assertThat(copies.membership(event, account)).isPresent();
  }

  @Test
  @DisplayName("US-05 D7 a UserDeleted from another producer is dead-lettered")
  void userDeletedOfAnotherProducer() {
    var account = UUID.randomUUID().toString();
    var messageId = UUID.randomUUID();
    var body = authUsersEnvelope(messageId, "UserDeleted",
        "{\"userId\":\"%s\",\"deletedAt\":\"2027-05-08T23:14:05Z\",\"version\":3}".formatted(account))
        .replace("\"auth-users\"", "\"events\"");
    publish("farol.auth-users", "user.deleted", messageId, body);

    assertThat(await().atMost(WAIT).until(() -> receive("reports.auth-users-events.dlq", messageId),
        Optional::isPresent)).isPresent();
    assertThat(accountStatus(account)).isEmpty();
  }

  @Test
  @DisplayName("US-05 AC-5 a MembershipChanged after the deletion is dropped")
  void membershipAfterDeletion() {
    var account = UUID.randomUUID().toString();
    copies.upsertIfNewer(new Membership(event, account, Membership.Role.RegularUser, Membership.Status.Active,
        Set.of(), 1));
    deleteAccount(account, Instant.parse("2027-05-08T23:14:05Z"));

    var late = UUID.randomUUID(); // a retried or delayed one, with a later version
    var lines = infoLines(late, () -> {
      membershipChanged(late, """
          {"userId":"%s","role":"EventAdmin","status":"Active","teamIds":[],"version":2}
          """.formatted(account));
      await().atMost(WAIT).until(() -> processed(late) == 1);
    });

    assertThat(jdbc.sql("SELECT count(*) FROM membership_copy WHERE user_id = :id").param("id", account)
        .query(Long.class).single()).isZero();
    // D4: dropped with one INFO line, with the message's correlation id (the filter of infoLines)
    assertThat(lines).containsExactly(
        "Dropped MembershipChanged " + late + " of deleted account " + account + ", version 2");
  }

  long accountVersion(String userId) {
    return jdbc.sql("SELECT version FROM account_status_copy WHERE user_id = :id").param("id", userId)
        .query(Long.class).single();
  }

  @Test
  @DisplayName("US-05 D3 Deleted never goes back in the database")
  void deletedNeverGoesBackInTheDatabase() {
    var account = UUID.randomUUID().toString();
    accounts.markDeleted(account, 3, java.time.Instant.parse("2027-05-08T23:14:05Z"));
    var message = UUID.randomUUID();
    var lines = infoLines(message, () -> {
      publish("farol.auth-users", "user-status.changed", message, authUsersEnvelope(message, "UserStatusChanged",
          "{\"userId\":\"%s\",\"status\":\"Active\",\"version\":9}".formatted(account)));
      await().atMost(WAIT).until(() -> processed(message) == 1);
    });

    // D4: dropped with one INFO line
    assertThat(lines).containsExactly(
        "Dropped UserStatusChanged " + message + " of deleted account " + account + ", version 9");
    assertThat(accountStatus(account)).contains("Deleted");
    assertThat(accountVersion(account)).isEqualTo(3);
    assertThat(accounts.upsertIfNewer(new AccountStatusChange(account, AccountStatus.Active, 10),
        java.time.Instant.now())).isFalse();
    assertThat(accounts.find(account)).contains(AccountStatus.Deleted);
  }

  @Test
  @DisplayName("US-05 D3 markDeleted over an existing row keeps the larger version")
  void markDeletedKeepsTheLargerVersion() {
    var at = java.time.Instant.parse("2027-05-08T23:14:05Z");
    var higherStored = UUID.randomUUID().toString();
    assertThat(accounts.upsertIfNewer(new AccountStatusChange(higherStored, AccountStatus.Disabled, 5), at)).isTrue();
    accounts.markDeleted(higherStored, 2, at);
    assertThat(accounts.find(higherStored)).contains(AccountStatus.Deleted);
    assertThat(accountVersion(higherStored)).isEqualTo(5);

    var higherMessage = UUID.randomUUID().toString();
    assertThat(accounts.upsertIfNewer(new AccountStatusChange(higherMessage, AccountStatus.Active, 2), at)).isTrue();
    accounts.markDeleted(higherMessage, 7, at);
    assertThat(accounts.find(higherMessage)).contains(AccountStatus.Deleted);
    assertThat(accountVersion(higherMessage)).isEqualTo(7);
  }
}
