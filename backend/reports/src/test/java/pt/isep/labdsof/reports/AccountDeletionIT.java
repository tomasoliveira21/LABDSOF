package pt.isep.labdsof.reports;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.jayway.jsonpath.JsonPath;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.http.HttpResponse;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.beans.factory.annotation.Autowired;
import pt.isep.labdsof.reports.adapters.out.ai.OllamaTriageModel;
import pt.isep.labdsof.reports.application.AccountDeletionService;
import pt.isep.labdsof.reports.application.TriageService;
import pt.isep.labdsof.reports.domain.Category;
import pt.isep.labdsof.reports.domain.EventState;
import pt.isep.labdsof.reports.domain.Membership;
import pt.isep.labdsof.reports.domain.Membership.Role;
import pt.isep.labdsof.reports.domain.Permission;
import pt.isep.labdsof.reports.domain.Team;

/**
 * US-05 (#88), part A: a UserDeleted from Auth & Users, through the real broker, applies the eight steps of spec D14 on
 * the real database. Requests, reports and tasks are made through the API; every test has its own event and accounts.
 * The anonymised rows are read with SQL: the views that answer them are Task 4's.
 */
class AccountDeletionIT extends IntegrationTest {

  final UUID event = UUID.randomUUID();
  final UUID controlRoom = UUID.randomUUID();
  final UUID nursing = UUID.randomUUID();
  final UUID security = UUID.randomUUID();
  /** The account Auth & Users deletes: a participant, a responder of Nursing and a reviewer of Security. */
  final String deleted = UUID.randomUUID().toString();
  final String other = UUID.randomUUID().toString();
  final String operator = UUID.randomUUID().toString();
  final String nurse = UUID.randomUUID().toString();
  final String reviewer = UUID.randomUUID().toString();
  final Instant deletedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);

  @BeforeEach
  void event() {
    copies.upsertIfNewer(new EventState(event, EventState.Status.Published, 1));
    copies.upsertIfNewer(RouteRequestIT.team(controlRoom, event, "Control room", Category.Other, false, 1,
        Permission.HELP_REQUESTS_TRIAGE));
    copies.upsertIfNewer(RouteRequestIT.team(nursing, event, "Nursing", Category.Health, false, 1,
        Permission.HELP_REQUESTS_RESPOND));
    copies.upsertIfNewer(new Team(security, event, "Security", List.of(new Team.TeamPermission(
        Permission.REPORTS_REVIEW, Set.of("QueueAtEntrance", "CrowdedArea"))), Set.of(), false, 1));
    member(event, deleted, Role.RegularUser, nursing, security);
    member(event, other, Role.RegularUser);
    member(event, operator, Role.RegularUser, controlRoom);
    member(event, nurse, Role.RegularUser, nursing);
    member(event, reviewer, Role.RegularUser, security);
  }

  // ---- The API, as the members use it

  String requests() {
    return "/api/v1/events/" + event + "/help-requests";
  }

  UUID submit(String user, String description) throws Exception {
    var created = post(requests(), JWKS.valid(user), submitBody(UUID.randomUUID(), description));
    assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
    return UUID.fromString(JsonPath.read(created.body(), "$.id"));
  }

  void control(UUID request, String action, String body) throws Exception {
    var path = requests() + "/" + request + (action.isEmpty() ? "" : "/" + action);
    var token = JWKS.named(operator, "Rui Operador");
    var response = action.isEmpty() ? patch(path, token, body) : post(path, token, body);
    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
  }

  /** The request routed by the control room to Nursing, and its task accepted by {@code responder}. */
  UUID onTheWay(UUID request, String responder, String name) throws Exception {
    control(request, "route", "{\"teamId\":\"" + nursing + "\"}");
    var task = task(request);
    var accepted = post("/api/v1/events/" + event + "/field-tasks/" + task + "/accept", JWKS.named(responder, name),
        "");
    assertThat(accepted.statusCode()).as(accepted.body()).isEqualTo(200);
    return task;
  }

  UUID task(UUID request) {
    return jdbc.sql("SELECT id FROM field_task WHERE help_request_id = :id ORDER BY dispatched_at DESC LIMIT 1")
        .param("id", request).query(UUID.class).single();
  }

  UUID report(String user, String type) throws Exception {
    var created = post("/api/v1/events/" + event + "/reports", JWKS.valid(user), """
        {"type":"%s","location":{"mapVersion":3,"x":0.42,"y":0.77},"clientRequestId":"%s"}
        """.formatted(type, UUID.randomUUID()));
    assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
    return UUID.fromString(JsonPath.read(created.body(), "$.id"));
  }

  void review(String user, String name, UUID report, String action) throws Exception {
    var response = post("/api/v1/events/" + event + "/reports/" + report + "/" + action, JWKS.named(user, name), "");
    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
  }

  // ---- The broker, as Auth & Users and Reports' own outbox use it

  /** A UserDeleted as Auth & Users sends it (spec US-05 D9): the user is the actor. */
  void publishDeletion(UUID messageId, String user) {
    publishDeletion(messageId, user, deletedAt);
  }

  UUID deleteAccount(String user) {
    return deleteAccount(user, deletedAt);
  }

  /** The dead letter with this messageId, skipping (and dropping) any other one left by earlier tests. */
  Optional<Message> deadLetter(UUID messageId) {
    Message message;
    while ((message = broker.receive("reports.auth-users-events.dlq", 200)) != null) {
      if (messageId.toString().equals(message.getMessageProperties().getMessageId())) {
        return Optional.of(message);
      }
    }
    return Optional.empty();
  }

  // ---- The database

  Map<String, Object> request(UUID id) {
    return jdbc.sql("""
        SELECT r.*, t.state, t.suggested_category, t.suggested_reason, t.not_triaged_reason
        FROM help_request r JOIN triage_suggestion t ON t.request_id = r.id WHERE r.id = :id
        """).param("id", id).query().singleRow();
  }

  Map<String, Object> communityReport(UUID id) {
    return jdbc.sql("SELECT * FROM community_report WHERE id = :id").param("id", id).query().singleRow();
  }

  String taskStatus(UUID task) {
    return jdbc.sql("SELECT status FROM field_task WHERE id = :id").param("id", task).query(String.class).single();
  }

  /** The request's history rows, oldest first: field, old and new value, actor and their name. */
  List<List<Object>> history(UUID request) {
    return jdbc.sql("""
        SELECT field, old_value, new_value, actor_user_id, actor_name FROM help_request_change
        WHERE request_id = :id ORDER BY id
        """).param("id", request).query((rs, row) -> Arrays.<Object>asList(rs.getString(1),
            rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5))).list();
  }

  /** Every row of a query, as JSON text: what "unchanged" compares. */
  List<String> rows(String sql) {
    return jdbc.sql(sql).param("event", event).param("deleted", deleted).param("other", other)
        .query(String.class).list();
  }

  static Instant at(Object timestamp) {
    return ((Timestamp) timestamp).toInstant();
  }

  /** The content columns of D12 are all gone, and the deletion time is set. */
  void assertAnonymisedRequest(Map<String, Object> row) {
    assertThat(row).containsEntry("requester_id", null).containsEntry("description", null)
        .containsEntry("map_version", null).containsEntry("x", null).containsEntry("y", null)
        .containsEntry("client_request_id", null).containsEntry("suggested_reason", null)
        .containsEntry("status", "Closed").containsEntry("event_id", event);
    assertThat(at(row.get("requester_deleted_at"))).isEqualTo(deletedAt);
  }

  /** The statistics a request keeps (spec US-05 D12): its category, priority, team and submission time. */
  static void assertKeptStatistics(Map<String, Object> before, Map<String, Object> after) {
    for (var column : List.of("category", "priority", "routed_team_id", "submitted_at", "suggested_category")) {
      assertThat(after.get(column)).as(column).isEqualTo(before.get(column));
    }
  }

  List<String> deletionLog(ListAppender<ILoggingEvent> appender, UUID messageId) {
    return appender.list.stream()
        .filter(e -> ("corr-" + messageId).equals(e.getMDCPropertyMap().get("correlationId")))
        .map(ILoggingEvent::getFormattedMessage).toList();
  }

  <T> T withDeletionLog(Function<ListAppender<ILoggingEvent>, T> body) {
    var logger = (Logger) LoggerFactory.getLogger(AccountDeletionService.class);
    var appender = new ListAppender<ILoggingEvent>();
    appender.start();
    logger.addAppender(appender);
    try {
      return body.apply(appender);
    } finally {
      logger.detachAppender(appender);
      appender.stop();
    }
  }

  // ---- The acceptance criteria

  @Test
  @DisplayName("US-05 AC-1 a deleted requester's requests keep only their statistics")
  void requestsKeepStatistics() throws Exception {
    var submitted = submit(deleted, "Friend fainted");
    control(submitted, "", "{\"category\":\"Health\",\"priority\":\"High\"}");
    var onTheWay = submit(deleted, "Lost my child");
    jdbc.sql("""
        UPDATE triage_suggestion SET state = 'Suggested', suggested_category = 'LostPerson',
            suggested_priority = 'Critical', suggested_reason = 'A missing child near the stage' WHERE request_id = :id
        """).param("id", onTheWay).update();
    var task = onTheWay(onTheWay, nurse, "Inês Lopes");
    var closed = submit(deleted, "Too loud");
    control(closed, "close", "");
    var before = List.of(request(submitted), request(onTheWay), request(closed));

    deleteAccount(deleted);

    var after = List.of(request(submitted), request(onTheWay), request(closed));
    for (var i = 0; i < 3; i++) {
      assertAnonymisedRequest(after.get(i));
      assertKeptStatistics(before.get(i), after.get(i));
    }
    assertThat(after.get(0)).containsEntry("category", "Health").containsEntry("priority", "High");
    assertThat(after.get(1)).containsEntry("routed_team_id", nursing).containsEntry("suggested_category", "LostPerson");
    // Closed by the system: one history entry each, with no actor and no name (D14 step 2)
    assertThat(history(submitted)).filteredOn(r -> "Closed".equals(r.get(2)))
        .containsExactly(Arrays.asList("status", "Submitted", "Closed", "", null));
    assertThat(history(onTheWay)).filteredOn(r -> "Closed".equals(r.get(2)))
        .containsExactly(Arrays.asList("status", "OnTheWay", "Closed", "", null));
    for (var i = 0; i < 2; i++) {
      assertThat((Long) after.get(i).get("version")).isEqualTo((Long) before.get(i).get("version") + 1);
      assertThat(at(after.get(i).get("updated_at"))).isAfter(at(before.get(i).get("updated_at")));
    }
    assertThat(taskStatus(task)).isEqualTo("Cancelled");
    // Already closed by the control room: only anonymised, its history and its times as they were
    assertThat(history(closed)).filteredOn(r -> "Closed".equals(r.get(2))).singleElement()
        .satisfies(r -> assertThat(r.get(3)).isEqualTo(operator));
    assertThat(after.get(2).get("updated_at")).isEqualTo(before.get(2).get("updated_at"));
    assertThat(after.get(2).get("version")).isEqualTo(before.get(2).get("version"));
  }

  @Test
  @DisplayName("US-05 AC-1 a deleted reporter's reports keep only their statistics")
  void reportsKeepStatistics() throws Exception {
    var pending = report(deleted, "QueueAtEntrance");
    var confirmed = report(deleted, "CrowdedArea");
    review(reviewer, "Rita Costa", confirmed, "confirm");
    var rejected = report(deleted, "QueueAtEntrance");
    review(reviewer, "Rita Costa", rejected, "reject");
    var before = List.of(communityReport(pending), communityReport(confirmed), communityReport(rejected));
    var applying = Instant.now().truncatedTo(ChronoUnit.MICROS);

    deleteAccount(deleted);

    var after = List.of(communityReport(pending), communityReport(confirmed), communityReport(rejected));
    assertThat(after).extracting(r -> r.get("status")).containsExactly("Expired", "Expired", "Rejected");
    for (var i = 0; i < 3; i++) {
      assertThat(after.get(i)).containsEntry("reporter_id", null).containsEntry("client_request_id", null)
          .containsEntry("map_version", null).containsEntry("x", null).containsEntry("y", null)
          .containsEntry("type", before.get(i).get("type")).containsEntry("event_id", event)
          .containsEntry("submitted_at", before.get(i).get("submitted_at"))
          .containsEntry("expires_at", before.get(i).get("expires_at"));
      assertThat(at(after.get(i).get("reporter_deleted_at"))).isEqualTo(deletedAt);
    }
    // D16: a Pending or Confirmed report leaves the reviewers' list as an expired one does, changed when Reports
    // applied the deletion (R10)
    for (var i = 0; i < 2; i++) {
      assertThat(at(after.get(i).get("updated_at"))).isAfterOrEqualTo(applying);
      assertThat((Long) after.get(i).get("version")).isEqualTo((Long) before.get(i).get("version") + 1);
    }
    assertThat(after.get(2)).containsEntry("updated_at", before.get(2).get("updated_at"))
        .containsEntry("version", before.get(2).get("version"));
  }

  @Test
  @DisplayName("US-05 D16 a late UserDeleted still reaches the reviewers' next poll")
  void lateDeletion() throws Exception {
    var pending = report(deleted, "QueueAtEntrance");
    var anHourAgo = Instant.now().minus(1, ChronoUnit.HOURS).truncatedTo(ChronoUnit.MICROS);
    // A reviewer who polled by now asks next with a since before this instant, and gets every report that left
    // Pending and changed after it (ReportService.list)
    var before = Instant.now().truncatedTo(ChronoUnit.MICROS);

    deleteAccount(deleted, anHourAgo); // a backlog, or Reports down for an hour

    var after = communityReport(pending);
    assertThat(after).containsEntry("status", "Expired").containsEntry("reporter_id", null);
    assertThat(at(after.get("updated_at"))).isAfterOrEqualTo(before).isAfter(anHourAgo);
    assertThat(at(after.get("reporter_deleted_at"))).isEqualTo(anHourAgo);
  }

  @Test
  @DisplayName("US-05 AC-1 the field task a deleted responder accepted goes back to the queue")
  void acceptedTask() throws Exception {
    var request = submit(other, "Friend fainted");
    var task = onTheWay(request, deleted, "Ana Silva");
    var before = request(request);

    deleteAccount(deleted);

    assertThat(taskStatus(task)).isEqualTo("Cancelled");
    var after = request(request);
    assertThat(after).containsEntry("status", "Seen").containsEntry("routed_team_id", null)
        .containsEntry("requester_deleted_at", null);
    assertThat((Long) after.get("version")).isEqualTo((Long) before.get("version") + 1);
    for (var column : List.of("requester_id", "description", "map_version", "x", "y", "client_request_id",
        "submitted_at", "category", "priority")) {
      assertThat(after.get(column)).as(column).isEqualTo(before.get(column));
    }
    assertThat(after).containsEntry("requester_id", other).containsEntry("description", "Friend fainted");
  }

  @Test
  @DisplayName("US-05 AC-1 the deleted user's name leaves the history")
  void nameLeavesHistory() throws Exception {
    var request = submit(other, "Friend fainted");
    onTheWay(request, deleted, "Ana Silva");
    var confirmed = report(other, "QueueAtEntrance");
    review(deleted, "Ana Silva", confirmed, "confirm");
    var rejected = report(other, "CrowdedArea");
    review(reviewer, "Rita Costa", rejected, "reject");

    deleteAccount(deleted);

    assertThat(history(request)).extracting(r -> r.get(3) + " " + r.get(4))
        .containsExactly(operator + " Rui Operador", deleted + " null");
    assertThat(jdbc.sql("""
        SELECT actor_user_id || ' ' || coalesce(actor_name, 'null') FROM community_report_change
        WHERE event_id = :event ORDER BY id
        """).param("event", event).query(String.class).list())
        .containsExactly(deleted + " null", reviewer + " Rita Costa");
  }

  @Test
  @DisplayName("US-05 AC-iso another member's requests, reports, copies and history are untouched")
  void isolation() throws Exception {
    // The deleted user's own data, closed and anonymised by the deletion
    var own = submit(deleted, "Too loud");
    control(own, "route", "{\"teamId\":\"" + nursing + "\"}");
    review(reviewer, "Rita Costa", report(deleted, "QueueAtEntrance"), "confirm");
    // Another member's, which must stay as it is
    submit(other, "Friend fainted");
    onTheWay(submit(other, "Lost my child"), nurse, "Inês Lopes");
    control(submit(other, "Lost keys"), "close", "");
    report(other, "QueueAtEntrance");
    review(reviewer, "Rita Costa", report(other, "CrowdedArea"), "confirm");
    Supplier<List<List<String>>> snapshot = () -> List.of(
        rows("SELECT to_jsonb(r)::text FROM help_request r WHERE event_id = :event AND requester_id = :other "
            + "ORDER BY id"),
        rows("SELECT to_jsonb(t)::text FROM triage_suggestion t JOIN help_request r ON r.id = t.request_id "
            + "WHERE r.event_id = :event AND r.requester_id = :other ORDER BY t.request_id"),
        rows("SELECT to_jsonb(f)::text FROM field_task f JOIN help_request r ON r.id = f.help_request_id "
            + "WHERE r.event_id = :event AND r.requester_id = :other ORDER BY f.id"),
        rows("SELECT to_jsonb(c)::text FROM help_request_change c WHERE event_id = :event "
            + "AND actor_user_id NOT IN (:deleted, '') ORDER BY id"),
        rows("SELECT to_jsonb(r)::text FROM community_report r WHERE event_id = :event AND reporter_id = :other "
            + "ORDER BY id"),
        rows("SELECT to_jsonb(c)::text FROM community_report_change c WHERE event_id = :event "
            + "AND actor_user_id <> :deleted ORDER BY id"),
        rows("SELECT to_jsonb(m)::text FROM membership_copy m WHERE event_id = :event AND user_id <> :deleted "
            + "ORDER BY user_id"),
        rows("SELECT body::text FROM outbox WHERE body->'payload'->>'reporterUserId' = :other ORDER BY id"));
    var before = snapshot.get();
    // The operator's routes and close and the nurse's accept; the reviewer's two confirmations; four other members
    assertThat(before).extracting(List::size).containsExactly(3, 3, 1, 4, 2, 2, 4, 1);

    deleteAccount(deleted);

    assertThat(snapshot.get()).isEqualTo(before);
    assertThat(request(own)).containsEntry("requester_id", null);
  }

  @Test
  @DisplayName("US-05 D14 the deleted user's membership copies are deleted")
  void memberships() {
    var otherEvent = UUID.randomUUID();
    member(otherEvent, deleted, Role.EventAdmin);
    member(otherEvent, other, Role.RegularUser);

    deleteAccount(deleted);

    assertThat(jdbc.sql("SELECT count(*) FROM membership_copy WHERE user_id = :id").param("id", deleted)
        .query(Long.class).single()).isZero();
    assertThat(copies.membership(event, other)).isPresent();
    assertThat(copies.membership(otherEvent, other)).map(Membership::role).contains(Role.RegularUser);
  }

  String outboxBody(UUID report) {
    return jdbc.sql("SELECT body::text FROM outbox WHERE body->'payload'->>'reportId' = :id")
        .param("id", report.toString()).query(String.class).single();
  }

  @Test
  @DisplayName("US-05 D14 an unpublished ReportConfirmed loses the reporter")
  void outbox() throws Exception {
    var unpublished = report(deleted, "QueueAtEntrance");
    review(reviewer, "Rita Costa", unpublished, "confirm");
    var published = report(deleted, "CrowdedArea");
    review(reviewer, "Rita Costa", published, "confirm");
    // Marked as the publisher would leave it, but still with the field, to show the deletion leaves it alone
    jdbc.sql("UPDATE outbox SET published_at = now() WHERE body->'payload'->>'reportId' = :id")
        .param("id", published.toString()).update();
    var othersReport = report(other, "QueueAtEntrance");
    review(reviewer, "Rita Costa", othersReport, "confirm");
    var before = Map.of(unpublished, outboxBody(unpublished), published, outboxBody(published), othersReport,
        outboxBody(othersReport));

    deleteAccount(deleted);

    var forgotten = JsonPath.parse(outboxBody(unpublished));
    assertThat(forgotten.<String>read("$.payload.reporterUserId")).isEmpty();
    assertThat(forgotten.<String>read("$.payload.reportId")).isEqualTo(unpublished.toString());
    assertThat(forgotten.<String>read("$.type")).isEqualTo("ReportConfirmed");
    assertThat(outboxBody(published)).isEqualTo(before.get(published)).contains(deleted);
    assertThat(outboxBody(othersReport)).isEqualTo(before.get(othersReport));
  }

  // ---- Review focus 2 to 5

  @Test
  @DisplayName("US-05 D14 a user Reports never saw is tombstoned")
  void neverSeen() {
    var stranger = UUID.randomUUID().toString();
    var logged = withDeletionLog(appender -> {
      var messageId = deleteAccount(stranger);
      return await().atMost(WAIT).until(() -> deletionLog(appender, messageId), lines -> !lines.isEmpty());
    });

    assertThat(jdbc.sql("SELECT status, version, changed_at FROM account_status_copy WHERE user_id = :id")
        .param("id", stranger).query().singleRow())
        .containsEntry("status", "Deleted").containsEntry("version", 4L)
        .containsEntry("changed_at", Timestamp.from(deletedAt));
    // D6: the userId and the counts, with the message's correlation id (the filter of deletionLog)
    assertThat(logged).containsExactly("Deleted account " + stranger
        + ": 0 requests closed, 0 tasks returned, 0 requests and 0 reports anonymised, 0 history names removed,"
        + " 0 membership copies deleted, 0 queued events scrubbed");
  }

  @Test
  @DisplayName("US-05 D14 a user who accepted the task of their own request")
  void ownTask() throws Exception {
    var request = submit(deleted, "Friend fainted");
    var task = onTheWay(request, deleted, "Ana Silva");

    var logged = withDeletionLog(appender -> {
      var messageId = deleteAccount(deleted);
      return await().atMost(WAIT).until(() -> deletionLog(appender, messageId), lines -> !lines.isEmpty());
    });

    // Step 2 closed it and cancelled its task, so step 3 found nothing to return
    assertThat(logged).containsExactly("Deleted account " + deleted
        + ": 1 requests closed, 0 tasks returned, 1 requests and 0 reports anonymised, 1 history names removed,"
        + " 1 membership copies deleted, 0 queued events scrubbed");
    assertThat(taskStatus(task)).isEqualTo("Cancelled");
    var row = request(request);
    assertAnonymisedRequest(row);
    assertThat(row).containsEntry("routed_team_id", nursing);
    assertThat(history(request)).filteredOn(r -> "".equals(r.get(3)))
        .containsExactly(Arrays.asList("status", "OnTheWay", "Closed", "", null));
  }

  @Test
  @DisplayName("US-05 D14 a queued triage message for an anonymised request never calls the model")
  void queuedTriage() throws Exception {
    var calls = new CopyOnWriteArrayList<String>();
    var ai = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    ai.createContext("/api/chat", exchange -> {
      calls.add(new String(exchange.getRequestBody().readAllBytes(), UTF_8));
      exchange.sendResponseHeaders(500, -1);
      exchange.close();
    });
    ai.start();
    // A triage consumer with an AI, started first: the model is called only within 7 s of the submission
    try (var triage = Infrastructure.startReports(Map.of("farol.triage.enabled", "true",
        "farol.ai.url", "http://127.0.0.1:" + ai.getAddress().getPort()))) {
      var logger = (Logger) LoggerFactory.getLogger(TriageService.class);
      var appender = new ListAppender<ILoggingEvent>();
      appender.start();
      logger.addAppender(appender);
      try {
        var request = submit(deleted, "Friend fainted");
        deleteAccount(deleted);
        // The HelpRequestSubmitted the outbox would have sent, still queued when the deletion was applied
        var messageId = UUID.randomUUID();
        publish("farol.reports", "help-request.submitted", messageId, """
            {"messageId":"%s","type":"HelpRequestSubmitted","schemaVersion":1,"occurredAt":"%s",
             "producer":"reports","eventId":"%s","actorUserId":"%s","payload":{"requestId":"%s"}}
            """.formatted(messageId, Instant.now(), event, deleted, request));

        await().atMost(WAIT).until(() -> appender.list.stream().anyMatch(e -> e.getFormattedMessage()
            .startsWith("Triage of request " + request + ": ALREADY_TRIAGED")));
        assertThat(calls).filteredOn(call -> !call.contains(OllamaTriageModel.WARM_UP_TEXT)).isEmpty();
        assertThat(request(request)).containsEntry("state", "Pending").containsEntry("not_triaged_reason", null);
      } finally {
        logger.detachAppender(appender);
        appender.stop();
      }
    } finally {
      ai.stop(0);
    }
  }

  @Test
  @DisplayName("US-05 D6 a failure in the middle of the deletion leaves nothing applied, and the retry applies it all")
  void rolledBack() throws Exception {
    var request = submit(deleted, "Friend fainted");
    var pending = report(deleted, "QueueAtEntrance");
    var name = "fail_" + UUID.randomUUID().toString().replace("-", "");
    // Step 5 (the reports) fails for this account, on every attempt, until the trigger is dropped
    jdbc.sql("CREATE FUNCTION " + name + "() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN "
        + "RAISE EXCEPTION 'step 5 fails'; END $$").update();
    jdbc.sql("CREATE TRIGGER " + name + " BEFORE UPDATE ON community_report FOR EACH ROW WHEN (OLD.reporter_id = '"
        + deleted + "') EXECUTE FUNCTION " + name + "()").update();
    var messageId = UUID.randomUUID();
    try {
      publishDeletion(messageId, deleted);
      assertThat(await().atMost(WAIT).until(() -> deadLetter(messageId), Optional::isPresent)).isPresent();

      assertThat(processed(messageId)).isZero();
      assertThat(jdbc.sql("SELECT count(*) FROM account_status_copy WHERE user_id = :id").param("id", deleted)
          .query(Long.class).single()).isZero();
      assertThat(request(request)).containsEntry("status", "Submitted").containsEntry("requester_id", deleted)
          .containsEntry("description", "Friend fainted");
      assertThat(history(request)).isEmpty();
      assertThat(communityReport(pending)).containsEntry("status", "Pending").containsEntry("reporter_id", deleted);
      assertThat(copies.membership(event, deleted)).isPresent();
    } finally {
      jdbc.sql("DROP TRIGGER " + name + " ON community_report").update();
      jdbc.sql("DROP FUNCTION " + name + "()").update();
    }

    // The redelivery finds no processed_message row and applies every step, not the rest of them
    publishDeletion(messageId, deleted);
    await().atMost(WAIT).until(() -> processed(messageId) == 1);
    assertAnonymisedRequest(request(request));
    assertThat(history(request)).containsExactly(Arrays.asList("status", "Submitted", "Closed", "", null));
    assertThat(communityReport(pending)).containsEntry("status", "Expired").containsEntry("reporter_id", null);
    assertThat(copies.membership(event, deleted)).isEmpty();
  }

  @Test
  @DisplayName("US-05 D6 a second UserDeleted changes nothing")
  void secondDeletion() throws Exception {
    var request = submit(deleted, "Friend fainted");
    onTheWay(submit(other, "Lost my child"), deleted, "Ana Silva");
    review(reviewer, "Rita Costa", report(deleted, "QueueAtEntrance"), "confirm");
    var first = deleteAccount(deleted);
    Supplier<List<List<String>>> snapshot = () -> List.of(
        rows("SELECT to_jsonb(r)::text FROM help_request r WHERE event_id = :event ORDER BY id"),
        rows("SELECT to_jsonb(t)::text FROM triage_suggestion t WHERE event_id = :event ORDER BY request_id"),
        rows("SELECT to_jsonb(f)::text FROM field_task f WHERE event_id = :event ORDER BY id"),
        rows("SELECT to_jsonb(c)::text FROM help_request_change c WHERE event_id = :event ORDER BY id"),
        rows("SELECT to_jsonb(r)::text FROM community_report r WHERE event_id = :event ORDER BY id"),
        rows("SELECT to_jsonb(c)::text FROM community_report_change c WHERE event_id = :event ORDER BY id"),
        rows("SELECT body::text FROM outbox WHERE body->>'eventId' = CAST(:event AS text) ORDER BY id"),
        rows("SELECT to_jsonb(a)::text FROM account_status_copy a WHERE user_id = :deleted"));
    var before = snapshot.get();
    assertThat(request(request)).containsEntry("requester_id", null);

    var logged = withDeletionLog(appender -> {
      publishDeletion(first, deleted); // the same message again: a duplicate
      var second = deleteAccount(deleted); // a new message about the same account
      return await().atMost(WAIT).until(() -> deletionLog(appender, second), lines -> !lines.isEmpty());
    });

    assertThat(logged).containsExactly("Deleted account " + deleted
        + ": 0 requests closed, 0 tasks returned, 0 requests and 0 reports anonymised, 0 history names removed,"
        + " 0 membership copies deleted, 0 queued events scrubbed");
    assertThat(snapshot.get()).isEqualTo(before);
    assertThat(processed(first)).isEqualTo(1);
  }

  // ---- A write of the deleted user while the deletion runs (review of #310)

  @Autowired DataSource dataSource;

  /** How many other sessions wait for a lock in a statement that matches {@code pattern}. */
  long waiting(String pattern) {
    return jdbc.sql("""
        SELECT count(*) FROM pg_stat_activity
        WHERE wait_event_type = 'Lock' AND query ILIKE :pattern AND pid <> pg_backend_pid()
        """).param("pattern", pattern).query(Long.class).single();
  }

  /** The call, on another thread. */
  static CompletableFuture<HttpResponse<String>> async(Callable<HttpResponse<String>> call) {
    return CompletableFuture.supplyAsync(() -> {
      try {
        return call.call();
      } catch (Exception e) {
        throw new CompletionException(e);
      }
    });
  }

  @Test
  @DisplayName("US-05 AC-1 a write of the deleted user during the deletion waits for it, then finds no membership")
  void writeDuringDeletion() throws Exception {
    var pending = report(deleted, "QueueAtEntrance");
    var othersReport = report(other, "CrowdedArea");
    var messageId = UUID.randomUUID();
    HttpResponse<String> submitted;
    HttpResponse<String> confirmed;
    try (var hold = dataSource.getConnection()) {
      // The user's report, locked here: the deletion stops at step 5, after the requests of steps 2 to 4
      hold.setAutoCommit(false);
      try (var lock = hold.prepareStatement("SELECT 1 FROM community_report WHERE id = ? FOR UPDATE")) {
        lock.setObject(1, pending);
        lock.executeQuery();
      }
      publishDeletion(messageId, deleted);
      await().atMost(WAIT).until(() -> waiting("%UPDATE community_report%") == 1);
      // The filter still lets the user in: the tombstone is not committed yet
      var submit = async(() -> post(requests(), JWKS.valid(deleted), submitBody(UUID.randomUUID(), "Lost my bag")));
      var confirm = async(() -> post("/api/v1/events/" + event + "/reports/" + othersReport + "/confirm",
          JWKS.named(deleted, "Ana Silva"), ""));
      await().atMost(WAIT).until(() -> submit.isDone() && confirm.isDone()
          || waiting("%membership_copy%FOR SHARE%") == 2);
      hold.rollback();
      submitted = submit.get(WAIT.toSeconds(), TimeUnit.SECONDS);
      confirmed = confirm.get(WAIT.toSeconds(), TimeUnit.SECONDS);
    }
    await().atMost(WAIT).until(() -> processed(messageId) == 1);

    assertThat(submitted.statusCode()).as(submitted.body()).isEqualTo(404);
    assertThat(confirmed.statusCode()).as(confirmed.body()).isEqualTo(404);
    assertThat(jdbc.sql("SELECT count(*) FROM help_request WHERE requester_id = :id").param("id", deleted)
        .query(Long.class).single()).isZero();
    assertThat(communityReport(othersReport)).containsEntry("status", "Pending");
    assertThat(jdbc.sql("SELECT count(*) FROM community_report_change WHERE actor_user_id = :id").param("id", deleted)
        .query(Long.class).single()).isZero();
  }

  @Test
  @DisplayName("US-05 AC-1 a submit already under way when the deletion comes is anonymised with the rest")
  void submitBeforeDeletion() throws Exception {
    var messageId = UUID.randomUUID();
    CompletableFuture<HttpResponse<String>> submit;
    try (var hold = dataSource.getConnection()) {
      // The account's submit lock (US-23 D5), held here: the submit waits after it has read the membership
      try (var lock = hold.prepareStatement("SELECT pg_advisory_lock(hashtextextended(?, 0))")) {
        lock.setString(1, deleted);
        lock.executeQuery();
      }
      try {
        submit = async(() -> post(requests(), JWKS.valid(deleted), submitBody(UUID.randomUUID(), "Lost my bag")));
        await().atMost(WAIT).until(() -> waiting("%pg_advisory_xact_lock%") == 1);
        publishDeletion(messageId, deleted);
        await().atMost(WAIT).until(() -> processed(messageId) == 1 || waiting("%membership_copy%FOR UPDATE%") == 1);
      } finally {
        try (var unlock = hold.prepareStatement("SELECT pg_advisory_unlock(hashtextextended(?, 0))")) {
          unlock.setString(1, deleted);
          unlock.executeQuery();
        }
      }
    }
    var submitted = submit.get(WAIT.toSeconds(), TimeUnit.SECONDS);
    await().atMost(WAIT).until(() -> processed(messageId) == 1);

    assertThat(submitted.statusCode()).as(submitted.body()).isEqualTo(201);
    var request = UUID.fromString(JsonPath.read(submitted.body(), "$.id"));
    assertAnonymisedRequest(request(request));
    assertThat(history(request)).containsExactly(Arrays.asList("status", "Submitted", "Closed", "", null));
  }
}
