package pt.isep.labdsof.reports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.awaitility.Awaitility.await;

import com.jayway.jsonpath.JsonPath;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.amqp.core.Message;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import pt.isep.labdsof.reports.domain.EventState;
import pt.isep.labdsof.reports.domain.Membership;
import pt.isep.labdsof.reports.domain.Membership.Role;
import pt.isep.labdsof.reports.domain.Permission;
import pt.isep.labdsof.reports.domain.Team;

/**
 * US-50 (#108), US-51 (#109): who reviews a report's type confirms, rejects or unconfirms it, over HTTP on the real
 * database and broker (specs US-50 §5, US-51 §5). Every test uses its own event and accounts.
 */
class ReviewReportIT extends IntegrationTest {

  /** Badges' queue: no service reads it before US-54, so a test finds there what Reports published. */
  static final String BADGES = "badges.reports-events";
  static final List<String> ACTIONS = List.of("confirm", "reject");

  @Autowired DataSource dataSource;

  final UUID event = UUID.randomUUID();
  final UUID security = UUID.randomUUID();
  final UUID logistics = UUID.randomUUID();
  final UUID nursing = UUID.randomUUID();
  final String rita = UUID.randomUUID().toString();
  final String rui = "participant-" + UUID.randomUUID();
  final String guard = "security-" + UUID.randomUUID();
  final String chief = "security-" + UUID.randomUUID();
  final String cleaner = "logistics-" + UUID.randomUUID();
  final String nurse = "nursing-" + UUID.randomUUID();
  final String admin = "admin-" + UUID.randomUUID();

  @BeforeEach
  void event() {
    copies.upsertIfNewer(new EventState(event, EventState.Status.Published, 1));
    team(security, new Team.TeamPermission(Permission.REPORTS_REVIEW, Set.of("QueueAtEntrance", "CrowdedArea")));
    team(logistics, new Team.TeamPermission(Permission.REPORTS_REVIEW, Set.of("WcProblem", "Hazard")));
    team(nursing, new Team.TeamPermission(Permission.HELP_REQUESTS_RESPOND, Set.of()));
    member(event, rita, Role.RegularUser);
    member(event, rui, Role.RegularUser);
    member(event, guard, Role.RegularUser, security);
    member(event, chief, Role.RegularUser, security);
    member(event, cleaner, Role.RegularUser, logistics);
    member(event, nurse, Role.RegularUser, nursing);
    member(event, admin, Role.EventAdmin);
  }

  void team(UUID id, Team.TeamPermission permission) {
    copies.upsertIfNewer(new Team(id, event, "Team", List.of(permission), Set.of(), false, 1));
  }

  static String reports(UUID eventId) {
    return "/api/v1/events/" + eventId + "/reports";
  }

  String report(String user, String type) throws Exception {
    var created = post(reports(event), JWKS.valid(user), """
        {"type":"%s","location":{"mapVersion":3,"x":0.42,"y":0.77},"clientRequestId":"%s"}
        """.formatted(type, UUID.randomUUID()));
    assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
    return JsonPath.read(created.body(), "$.id");
  }

  HttpResponse<String> act(String user, String id, String action) throws Exception {
    return post(reports(event) + "/" + id + "/" + action, JWKS.valid(user), "");
  }

  List<Map<String, Object>> list(String user, Instant since) throws Exception {
    var list = get(reports(event) + (since == null ? "" : "?updatedSince=" + since), JWKS.valid(user));
    assertThat(list.statusCode()).as(list.body()).isEqualTo(200);
    return JsonPath.read(list.body(), "$.items");
  }

  List<String> statuses(String user, Instant since) throws Exception {
    return list(user, since).stream().map(item -> (String) item.get("status")).toList();
  }

  String status(String id) {
    return jdbc.sql("SELECT status FROM community_report WHERE id = :id").param("id", UUID.fromString(id))
        .query(String.class).single();
  }

  void set(String id, String column, Object value) {
    jdbc.sql("UPDATE community_report SET " + column + " = :value WHERE id = :id").param("value", value)
        .param("id", UUID.fromString(id)).update();
  }

  /** The recorded decisions of a report, oldest first: who, from, to. */
  List<String> decisions(String id) {
    return jdbc.sql("SELECT actor_user_id || ' ' || old_status || ' ' || new_status FROM community_report_change "
        + "WHERE report_id = :id AND event_id = :event ORDER BY id").param("id", UUID.fromString(id))
        .param("event", event).query(String.class).list();
  }

  /** What the outbox holds about a report, published or not. */
  List<String> outbox(String id) {
    return jdbc.sql("SELECT type FROM outbox WHERE body->'payload'->>'reportId' = :id").param("id", id)
        .query(String.class).list();
  }

  @Test
  @DisplayName("US-50 AC-1 a reviewer confirms a pending report and Badges gets one ReportConfirmed for the reporter")
  void confirmed() throws Exception {
    var id = report(rita, "QueueAtEntrance");
    var before = list(guard, null).getFirst();
    var since = Instant.now().minusSeconds(1);

    var response = act(guard, id, "confirm");

    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    Map<String, Object> confirmed = JsonPath.read(response.body(), "$");
    assertThat(confirmed).containsOnlyKeys("id", "type", "location", "status", "submittedAt", "updatedAt", "expiresAt")
        .containsEntry("status", "Confirmed");
    // Only the status and its time change
    assertThat(before).containsEntry("status", "Pending");
    before.put("status", "Confirmed");
    before.put("updatedAt", confirmed.get("updatedAt"));
    assertThat(confirmed).isEqualTo(before);
    assertThat(Instant.parse((String) confirmed.get("updatedAt"))).isAfter(since);
    assertThat(decisions(id)).containsExactly(guard + " Pending Confirmed");

    // The broker: one message, in the queue Badges will read (US-54)
    publishOutbox();
    var messages = received(id);
    assertThat(messages).hasSize(1);
    assertThat(outbox(id)).containsExactly("ReportConfirmed");
    var message = messages.getFirst();
    assertThat(JsonPath.<String>read(message, "$.type")).isEqualTo("ReportConfirmed");
    assertThat(JsonPath.<String>read(message, "$.eventId")).isEqualTo(event.toString());
    assertThat(JsonPath.<String>read(message, "$.actorUserId")).isEqualTo(guard);
    assertThat(JsonPath.<Map<String, Object>>read(message, "$.payload")).isEqualTo(Map.of("reportId", id,
        "reporterUserId", rita, "type", "QueueAtEntrance", "confirmed", true,
        "confirmedAt", confirmed.get("updatedAt"), "version", 2));
    // Once sent, the outbox forgets who reported it, so deleting the report or the account leaves no copy (D6)
    assertThat(jdbc.sql("SELECT body::text FROM outbox WHERE body->'payload'->>'reportId' = :id").param("id", id)
        .query(String.class).single()).doesNotContain(rita).contains("ReportConfirmed");
  }

  @Test
  @DisplayName("US-50 AC-1 a confirmed report leaves the reviewers' list and its reporter sees it Confirmed")
  void confirmedInTheLists() throws Exception {
    var id = report(rita, "QueueAtEntrance");
    var since = Instant.now().minusSeconds(1);
    Map<String, Object> confirmed = JsonPath.read(act(guard, id, "confirm").body(), "$");

    // The reporter sees it Confirmed; the reviewers get it once more, to drop it; the map of the others is US-49
    assertThat(list(rita, null)).containsExactly(confirmed);
    assertThat(list(chief, since)).containsExactly(confirmed);
    assertThat(list(chief, null)).isEmpty();
    assertThat(list(chief, Instant.now().plusSeconds(60))).isEmpty();
    assertThat(list(rui, since)).isEmpty();
  }

  @Test
  @DisplayName("US-05 D16 the reviewers' list drops an anonymised report")
  void anonymisedReport() throws Exception {
    var pending = report(rita, "QueueAtEntrance");
    var confirmed = report(rita, "CrowdedArea");
    assertThat(act(guard, confirmed, "confirm").statusCode()).isEqualTo(200);
    var since = Instant.now().minusSeconds(1);
    assertThat(statuses(guard, since)).containsExactlyInAnyOrder("Pending", "Confirmed");

    deleteAccount(rita, Instant.now());

    // Once, as Expired and without its point: the page drops it
    var polled = list(guard, since);
    assertThat(polled).extracting(item -> item.get("id")).containsExactlyInAnyOrder(pending, confirmed);
    assertThat(polled).allSatisfy(item -> assertThat(item).containsEntry("status", "Expired")
        .containsEntry("location", null).containsKeys("type", "submittedAt", "updatedAt", "expiresAt"));
    // The next poll, after the deletion, does not list it; neither does the first load
    assertThat(list(guard, Instant.now())).isEmpty();
    assertThat(list(guard, null)).isEmpty();
  }

  /** Runs a Reports process with its publisher until the outbox is empty, as production does. */
  void publishOutbox() {
    // The help requests other test classes left unpublished are not this test's concern (as OutboxIT)
    jdbc.sql("UPDATE outbox SET published_at = now() WHERE published_at IS NULL "
        + "AND type NOT IN ('ReportConfirmed', 'ReportUnconfirmed')").update();
    try (var reports = Infrastructure.startReports(Map.of("farol.outbox.enabled", "true"))) {
      assertThat(reports.isRunning()).isTrue();
      await().atMost(Duration.ofSeconds(20)).until(() -> jdbc.sql("SELECT count(*) FROM outbox "
          + "WHERE published_at IS NULL").query(Long.class).single() == 0);
    }
  }

  /** The messages about the report that waited in Badges' queue. */
  List<String> received(String id) {
    var messages = new ArrayList<String>();
    Message message;
    while ((message = broker.receive(BADGES, 500)) != null) {
      var body = new String(message.getBody(), StandardCharsets.UTF_8);
      if (body.contains(id)) {
        var unconfirmed = "ReportUnconfirmed".equals(JsonPath.read(body, "$.type"));
        assertThat(message.getMessageProperties().getReceivedRoutingKey())
            .isEqualTo(unconfirmed ? "report.unconfirmed" : "report.confirmed");
        messages.add(body);
      }
    }
    return messages;
  }

  @Test
  @DisplayName("US-50 AC-2 a rejected report never reaches other participants and is not published")
  void rejected() throws Exception {
    var id = report(rita, "QueueAtEntrance");
    var since = Instant.now().minusSeconds(1);

    // A body is not read: it cannot set the status or the reporter (D1)
    var response = post(reports(event) + "/" + id + "/reject", JWKS.valid(guard),
        "{\"status\":\"Confirmed\",\"reporterId\":\"" + rui + "\"}");

    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    assertThat(JsonPath.<String>read(response.body(), "$.status")).isEqualTo("Rejected");
    for (var other : List.of(rui, cleaner, nurse)) {
      assertThat(list(other, null)).isEmpty();
      assertThat(list(other, since)).isEmpty();
    }
    assertThat(statuses(rita, null)).containsExactly("Rejected");
    assertThat(statuses(chief, since)).containsExactly("Rejected");
    assertThat(list(chief, null)).isEmpty();
    assertThat(decisions(id)).containsExactly(guard + " Pending Rejected");
    assertThat(outbox(id)).isEmpty();
  }

  @Test
  @DisplayName("US-50 AC-1 a repeated decision answers the same report and is not published again")
  void repeated() throws Exception {
    for (var action : ACTIONS) {
      var id = report(rita, "QueueAtEntrance");
      var first = act(guard, id, action);
      // The time of its type passes: a late retry still gets its answer (D4)
      set(id, "expires_at", java.sql.Timestamp.from(Instant.now().minusSeconds(60)));
      var retry = act(guard, id, action);
      var colleague = act(chief, id, action);

      assertThat(List.of(first.statusCode(), retry.statusCode(), colleague.statusCode())).containsOnly(200);
      for (var answer : List.of(retry, colleague)) {
        assertThat(JsonPath.<String>read(answer.body(), "$.updatedAt"))
            .isEqualTo(JsonPath.read(first.body(), "$.updatedAt"));
        assertThat(JsonPath.<String>read(answer.body(), "$.status"))
            .isEqualTo(JsonPath.read(first.body(), "$.status"));
      }
      assertThat(decisions(id)).hasSize(1);
      assertThat(outbox(id)).hasSize(action.equals("confirm") ? 1 : 0);
    }
  }

  @Test
  @DisplayName("US-50 AC-1 a report that is no longer pending or past its expiry gets 409")
  void conflict() throws Exception {
    var id = report(rita, "QueueAtEntrance");
    for (var status : List.of("Confirmed", "Rejected", "Expired", "Resolved", "Unconfirmed")) {
      set(id, "status", status);
      for (var action : ACTIONS) {
        if (!status.equals(action.equals("confirm") ? "Confirmed" : "Rejected")) {
          var refused = act(guard, id, action);
          assertThat(refused.statusCode()).as(action + " " + status).isEqualTo(409);
          assertThat(JsonPath.<String>read(refused.body(), "$.detail")).isEqualTo("The report is already " + status);
        }
      }
      assertThat(status(id)).isEqualTo(status);
    }
    set(id, "status", "Pending");
    set(id, "expires_at", java.sql.Timestamp.from(Instant.now()));
    for (var action : ACTIONS) {
      var refused = act(guard, id, action);
      assertThat(refused.statusCode()).isEqualTo(409);
      assertThat(JsonPath.<String>read(refused.body(), "$.detail")).isEqualTo("The report has expired");
    }
    assertThat(status(id)).isEqualTo("Pending");
    assertThat(decisions(id)).isEmpty();
    assertThat(outbox(id)).isEmpty();
  }

  @Test
  @DisplayName("US-50 AC-1 two reviewers deciding at once keep one decision")
  void atOnce() throws Exception {
    for (var actions : List.of(List.of("confirm", "reject"), List.of("confirm", "confirm"))) {
      var id = report(rita, "CrowdedArea");
      var start = new CountDownLatch(1);
      var answers = new ArrayList<HttpResponse<String>>();
      try (var pool = Executors.newFixedThreadPool(2)) {
        var one = pool.submit(() -> {
          start.await();
          return act(guard, id, actions.get(0));
        });
        var two = pool.submit(() -> {
          start.await();
          return act(chief, id, actions.get(1));
        });
        start.countDown();
        answers.add(one.get());
        answers.add(two.get());
      }
      var agree = actions.get(0).equals(actions.get(1));
      assertThat(answers).extracting(HttpResponse::statusCode).containsExactlyInAnyOrder(200, agree ? 200 : 409);
      var kept = status(id);
      assertThat(answers).filteredOn(a -> a.statusCode() == 200)
          .allSatisfy(a -> assertThat(JsonPath.<String>read(a.body(), "$.status")).isEqualTo(kept));
      assertThat(decisions(id)).singleElement().asString().endsWith(" Pending " + kept);
      assertThat(outbox(id)).hasSize(kept.equals("Confirmed") ? 1 : 0);
    }
  }

  @Test
  @DisplayName("US-50 AC-1 the second decision waits for the first one's transaction")
  void waits() throws Exception {
    var id = report(rita, "CrowdedArea");
    try (var connection = dataSource.getConnection(); var pool = Executors.newSingleThreadExecutor()) {
      connection.setAutoCommit(false);
      try (var lock = connection.prepareStatement("UPDATE community_report SET status = 'Rejected', version = 2 "
          + "WHERE id = ?")) {
        lock.setObject(1, UUID.fromString(id));
        lock.executeUpdate();
      }
      var second = pool.submit(() -> act(guard, id, "confirm"));
      await().atMost(Duration.ofSeconds(5)).until(() -> jdbc.sql("SELECT count(*) FROM pg_stat_activity "
          + "WHERE wait_event_type = 'Lock' AND query LIKE '%community_report%FOR UPDATE%'").query(Long.class)
          .single() == 1);
      connection.commit();
      assertThat(second.get().statusCode()).isEqualTo(409);
    }
    assertThat(status(id)).isEqualTo("Rejected");
    assertThat(outbox(id)).isEmpty();
  }

  @Test
  @DisplayName("US-50 AC-3 a member who does not review the type cannot decide, an EventAdmin can")
  void whoDecides() throws Exception {
    for (var action : ACTIONS) {
      var id = report(rita, "QueueAtEntrance");
      for (var user : List.of(rita, rui, nurse)) {
        assertThat(act(user, id, action).statusCode()).as(action).isEqualTo(403);
        // The same for a report that does not exist: the 403 says nothing about the ID
        assertThat(act(user, UUID.randomUUID().toString(), action).statusCode()).isEqualTo(403);
      }
      assertThat(act(cleaner, id, action).statusCode()).isEqualTo(404);
      assertThat(status(id)).isEqualTo("Pending");
      assertThat(decisions(id)).isEmpty();
      assertThat(outbox(id)).isEmpty();

      assertThat(act(admin, id, action).statusCode()).isEqualTo(200);
      assertThat(decisions(id)).hasSize(1);
    }
    // The permission taken away: at the next action (§1.5)
    var id = report(rita, "QueueAtEntrance");
    copies.upsertIfNewer(new Team(security, event, "Team",
        List.of(new Team.TeamPermission(Permission.REPORTS_REVIEW, Set.of("CrowdedArea"))), Set.of(), false, 2));
    assertThat(act(guard, id, "confirm").statusCode()).isEqualTo(404);
    assertThat(status(id)).isEqualTo("Pending");
  }

  @Test
  @DisplayName("US-50 AC-3 another event's member or report gets 404 without revealing it")
  void notFound() throws Exception {
    notFound(ACTIONS);
  }

  void notFound(List<String> actions) throws Exception {
    var id = report(rita, "QueueAtEntrance");
    var removed = "removed-" + UUID.randomUUID();
    copies.upsertIfNewer(new Membership(event, removed, Role.EventAdmin, Membership.Status.Removed, Set.of(), 1));
    var other = UUID.randomUUID();
    var elsewhere = "elsewhere-" + UUID.randomUUID();
    member(other, elsewhere, Role.EventAdmin);
    var bodies = new ArrayList<String>();
    for (var action : actions) {
      var paths = new ArrayList<HttpResponse<String>>();
      for (var token : List.of(JWKS.valid("nobody-" + UUID.randomUUID()), JWKS.valid(removed), JWKS.valid(elsewhere),
          JWKS.withoutSubject())) {
        paths.add(post(reports(event) + "/" + id + "/" + action, token, ""));
      }
      // The report asked for through the caller's own event, one that does not exist, and one of another type
      paths.add(post(reports(other) + "/" + id + "/" + action, JWKS.valid(elsewhere), ""));
      paths.add(act(admin, UUID.randomUUID().toString(), action));
      paths.add(act(cleaner, id, action));
      for (var response : paths) {
        assertThat(response.statusCode()).isEqualTo(404);
        bodies.add(response.body().replaceAll(ReportsIT.INSTANCE, ""));
      }
    }
    assertThat(Set.copyOf(bodies)).hasSize(1);
    assertThat(status(id)).isEqualTo("Pending");
    assertThat(outbox(id)).isEmpty();
  }

  @Test
  @DisplayName("US-50 AC-3 every bad token gets 401")
  void badTokens() throws Exception {
    badTokens(ACTIONS);
  }

  void badTokens(List<String> actions) throws Exception {
    var id = report(rita, "QueueAtEntrance");
    for (var token : Arrays.asList(null, JWKS.expired(guard), JWKS.wrongSignature(guard), JWKS.wrongIssuer(guard),
        JWKS.wrongAudience(guard), "not-a-jwt")) {
      for (var action : actions) {
        assertThat(post(reports(event) + "/" + id + "/" + action, token, "").statusCode())
            .as(String.valueOf(token)).isEqualTo(401);
      }
    }
    assertThat(status(id)).isEqualTo("Pending");
  }

  @Test
  @DisplayName("US-50 AC-3 a malformed event or report ID is rejected")
  void malformed() throws Exception {
    malformed(ACTIONS);
  }

  void malformed(List<String> actions) throws Exception {
    for (var action : actions) {
      assertThat(post("/api/v1/events/not-a-uuid/reports/" + UUID.randomUUID() + "/" + action, JWKS.valid(guard), "")
          .statusCode()).isEqualTo(400);
      assertThat(act(guard, "not-a-uuid", action).statusCode()).isEqualTo(400);
      assertThat(act(guard, "'%20OR%20'1'='1", action).statusCode()).isEqualTo(400);
    }
  }

  @Test
  @ExtendWith(OutputCaptureExtension.class)
  @DisplayName("US-50 AC-1 no answer or log line names the reporter or the reviewer")
  void nobodyNamed(CapturedOutput output) throws Exception {
    var confirmed = report(rita, "QueueAtEntrance");
    var rejected = report(rita, "QueueAtEntrance");
    var answers = List.of(act(guard, confirmed, "confirm").body(), act(guard, rejected, "reject").body(),
        act(guard, confirmed, "reject").body(), act(guard, rejected, "reject").body(),
        get(reports(event) + "?updatedSince=" + Instant.now().minusSeconds(60), JWKS.valid(admin)).body());
    publishOutbox();

    assertThat(answers).noneMatch(answer -> answer.contains(rita) || answer.contains(guard));
    assertThat(output.getAll()).contains("Report " + confirmed + " reviewed: Pending -> Confirmed")
        .contains("Report " + rejected + " reviewed: Pending -> Rejected").contains("(ReportConfirmed) published")
        .doesNotContain(rita).doesNotContain(guard);
  }

  static final List<String> UNCONFIRM = List.of("unconfirm");

  /** A report of rita's, confirmed by the EventAdmin. */
  String confirmed(String type) throws Exception {
    var id = report(rita, type);
    assertThat(act(admin, id, "confirm").statusCode()).isEqualTo(200);
    return id;
  }

  /** Who changed the report, under which name, when and to what, oldest first. */
  List<Map<String, Object>> record(String id) {
    return jdbc.sql("SELECT actor_user_id, actor_name, changed_at, new_status FROM community_report_change "
        + "WHERE report_id = :id AND event_id = :event ORDER BY id").param("id", UUID.fromString(id))
        .param("event", event).query().listOfRows();
  }

  @Test
  @DisplayName("US-51 AC-1 a reviewer unconfirms a confirmed report and Badges gets ReportUnconfirmed after ReportConfirmed")
  void unconfirmed() throws Exception {
    var id = confirmed("QueueAtEntrance");
    Map<String, Object> before = list(rita, null).getFirst();

    var response = post(reports(event) + "/" + id + "/unconfirm", JWKS.named(guard, "Miguel Sousa"), "");

    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    Map<String, Object> unconfirmed = JsonPath.read(response.body(), "$");
    assertThat(unconfirmed).containsOnlyKeys("id", "type", "location", "status", "submittedAt", "updatedAt",
        "expiresAt");
    // Only the status and its time change
    before.put("status", "Unconfirmed");
    before.put("updatedAt", unconfirmed.get("updatedAt"));
    assertThat(unconfirmed).isEqualTo(before);
    assertThat(decisions(id)).containsExactly(admin + " Pending Confirmed", guard + " Confirmed Unconfirmed");

    // Badges' queue: the confirmation, then the unconfirmation one version later, so it stops counting
    publishOutbox();
    var messages = received(id);
    assertThat(messages).extracting(m -> JsonPath.<String>read(m, "$.type"))
        .containsExactly("ReportConfirmed", "ReportUnconfirmed");
    var message = messages.getLast();
    assertThat(JsonPath.<String>read(message, "$.eventId")).isEqualTo(event.toString());
    assertThat(JsonPath.<String>read(message, "$.actorUserId")).isEqualTo(guard);
    assertThat(JsonPath.<Map<String, Object>>read(message, "$.payload")).isEqualTo(Map.of("reportId", id,
        "reporterUserId", rita, "type", "QueueAtEntrance", "confirmed", false,
        "revokedAt", unconfirmed.get("updatedAt"), "version", 3));
    // Once sent, the outbox forgets who reported it (D7)
    assertThat(jdbc.sql("SELECT body::text FROM outbox WHERE body->'payload'->>'reportId' = :id").param("id", id)
        .query(String.class).list()).hasSize(2).noneMatch(body -> body.contains(rita));
  }

  @Test
  @DisplayName("US-51 AC-1 every decision is recorded with the reviewer's name and the time")
  void recordedWithName() throws Exception {
    var unconfirmed = report(rita, "QueueAtEntrance");
    var rejected = report(rita, "QueueAtEntrance");
    var confirm = post(reports(event) + "/" + unconfirmed + "/confirm", JWKS.named(guard, "Miguel Sousa"), "");
    var reject = post(reports(event) + "/" + rejected + "/reject", JWKS.named(chief, "Ana Costa"), "");
    // A token without a name records none
    var unconfirm = act(admin, unconfirmed, "unconfirm");

    var rows = new ArrayList<>(record(unconfirmed));
    rows.addAll(record(rejected));
    assertThat(rows).extracting(row -> row.get("actor_user_id"), row -> row.get("actor_name"),
        row -> row.get("new_status")).containsExactly(
            tuple(guard, "Miguel Sousa", "Confirmed"),
            tuple(admin, null, "Unconfirmed"),
            tuple(chief, "Ana Costa", "Rejected"));
    var answers = List.of(confirm, unconfirm, reject);
    for (int i = 0; i < rows.size(); i++) {
      assertThat(((java.sql.Timestamp) rows.get(i).get("changed_at")).toInstant())
          .isEqualTo(Instant.parse(JsonPath.read(answers.get(i).body(), "$.updatedAt")));
    }
  }

  @Test
  @DisplayName("US-51 AC-1 an unconfirmed report leaves the lists and its reporter sees it Unconfirmed")
  void unconfirmedInTheLists() throws Exception {
    var id = confirmed("QueueAtEntrance");
    var since = Instant.now().minusSeconds(1);
    Map<String, Object> unconfirmed = JsonPath.read(act(guard, id, "unconfirm").body(), "$");

    // The reporter sees what became of it; the reviewers get it once more, to drop it; nobody else ever (D10)
    assertThat(list(rita, null)).containsExactly(unconfirmed);
    assertThat(list(chief, since)).containsExactly(unconfirmed);
    assertThat(list(chief, null)).isEmpty();
    assertThat(list(chief, Instant.now().plusSeconds(60))).isEmpty();
    assertThat(list(rui, since)).isEmpty();
    assertThat(list(rui, null)).isEmpty();
  }

  @Test
  @DisplayName("US-51 AC-1 a repeated unconfirm answers the same report and is not published again")
  void unconfirmRepeated() throws Exception {
    var id = confirmed("QueueAtEntrance");
    var first = act(guard, id, "unconfirm");
    // The time of its type passes: a late retry still gets its answer (D4)
    set(id, "expires_at", java.sql.Timestamp.from(Instant.now().minusSeconds(60)));
    var answers = List.of(first, act(guard, id, "unconfirm"), act(chief, id, "unconfirm"),
        act(admin, id, "unconfirm"));

    assertThat(answers).extracting(HttpResponse::statusCode).containsOnly(200);
    assertThat(answers).extracting(a -> JsonPath.<String>read(a.body(), "$.updatedAt")).containsOnly(
        JsonPath.<String>read(first.body(), "$.updatedAt"));
    assertThat(status(id)).isEqualTo("Unconfirmed");
    assertThat(decisions(id)).hasSize(2);
    assertThat(outbox(id)).containsExactlyInAnyOrder("ReportConfirmed", "ReportUnconfirmed");
  }

  @Test
  @DisplayName("US-51 AC-1 a report that is not confirmed gets 409, a confirmed one past its expiry is unconfirmed")
  void unconfirmConflict() throws Exception {
    var id = report(rita, "QueueAtEntrance");
    var refused = act(guard, id, "unconfirm");
    assertThat(refused.statusCode()).isEqualTo(409);
    assertThat(JsonPath.<String>read(refused.body(), "$.detail")).isEqualTo("The report is not confirmed");
    for (var status : List.of("Rejected", "Expired", "Resolved")) {
      set(id, "status", status);
      refused = act(guard, id, "unconfirm");
      assertThat(refused.statusCode()).as(status).isEqualTo(409);
      assertThat(JsonPath.<String>read(refused.body(), "$.detail")).isEqualTo("The report is already " + status);
    }
    // No way back from Unconfirmed (D5)
    set(id, "status", "Unconfirmed");
    refused = act(guard, id, "confirm");
    assertThat(refused.statusCode()).isEqualTo(409);
    assertThat(JsonPath.<String>read(refused.body(), "$.detail")).isEqualTo("The report is already Unconfirmed");
    assertThat(decisions(id)).isEmpty();
    assertThat(outbox(id)).isEmpty();
    // Confirmed, and its time is up: still unconfirmed, so it stops counting (D3)
    set(id, "status", "Confirmed");
    set(id, "expires_at", java.sql.Timestamp.from(Instant.now()));
    assertThat(act(guard, id, "unconfirm").statusCode()).isEqualTo(200);
    assertThat(status(id)).isEqualTo("Unconfirmed");
    assertThat(decisions(id)).hasSize(1);
    assertThat(outbox(id)).hasSize(1);
  }

  @Test
  @DisplayName("US-51 AC-1 two reviewers unconfirming at once keep one change")
  void unconfirmAtOnce() throws Exception {
    var id = confirmed("CrowdedArea");
    var start = new CountDownLatch(1);
    var answers = new ArrayList<HttpResponse<String>>();
    try (var pool = Executors.newFixedThreadPool(2)) {
      var one = pool.submit(() -> {
        start.await();
        return act(guard, id, "unconfirm");
      });
      var two = pool.submit(() -> {
        start.await();
        return act(chief, id, "unconfirm");
      });
      start.countDown();
      answers.add(one.get());
      answers.add(two.get());
    }
    assertThat(answers).extracting(HttpResponse::statusCode).containsOnly(200);
    // The second one waited for the lock and got the first one's report (D4, D6)
    assertThat(answers.stream().map(a -> JsonPath.<String>read(a.body(), "$.updatedAt")).distinct()).hasSize(1);
    assertThat(status(id)).isEqualTo("Unconfirmed");
    assertThat(decisions(id)).hasSize(2).last().asString().endsWith(" Confirmed Unconfirmed");
    assertThat(outbox(id)).containsExactlyInAnyOrder("ReportConfirmed", "ReportUnconfirmed");
  }

  @Test
  @DisplayName("US-51 AC-1 a member who does not review the type cannot unconfirm, an EventAdmin can")
  void whoUnconfirms() throws Exception {
    var id = confirmed("QueueAtEntrance");
    for (var user : List.of(rita, rui, nurse)) {
      assertThat(act(user, id, "unconfirm").statusCode()).isEqualTo(403);
      assertThat(act(user, UUID.randomUUID().toString(), "unconfirm").statusCode()).isEqualTo(403);
    }
    assertThat(act(cleaner, id, "unconfirm").statusCode()).isEqualTo(404);
    assertThat(status(id)).isEqualTo("Confirmed");
    assertThat(outbox(id)).containsExactly("ReportConfirmed");

    assertThat(act(admin, id, "unconfirm").statusCode()).isEqualTo(200);
    assertThat(status(id)).isEqualTo("Unconfirmed");
  }

  @Test
  @DisplayName("US-51 AC-1 another event's member or report gets 404 without revealing it")
  void unconfirmNotFound() throws Exception {
    notFound(UNCONFIRM);
  }

  @Test
  @DisplayName("US-51 AC-1 every bad token gets 401")
  void unconfirmBadTokens() throws Exception {
    badTokens(UNCONFIRM);
  }

  @Test
  @DisplayName("US-51 AC-1 a malformed event or report ID is rejected")
  void unconfirmMalformed() throws Exception {
    malformed(UNCONFIRM);
    // A body is not read: it cannot set the status (D1)
    var id = confirmed("QueueAtEntrance");
    var response = post(reports(event) + "/" + id + "/unconfirm", JWKS.valid(guard), "{\"status\":\"Confirmed\"}");
    assertThat(JsonPath.<String>read(response.body(), "$.status")).isEqualTo("Unconfirmed");
  }

  @Test
  @ExtendWith(OutputCaptureExtension.class)
  @DisplayName("US-51 AC-1 no answer or log line names the reporter or the reviewer")
  void unconfirmNobodyNamed(CapturedOutput output) throws Exception {
    var id = confirmed("QueueAtEntrance");
    // The reviewer's name is in the token, and only the record keeps it (D8)
    var named = JWKS.named(guard, "Miguel Sousa");
    var answers = List.of(post(reports(event) + "/" + id + "/unconfirm", named, "").body(),
        post(reports(event) + "/" + id + "/unconfirm", named, "").body(),
        post(reports(event) + "/" + id + "/confirm", named, "").body(),
        get(reports(event) + "?updatedSince=" + Instant.now().minusSeconds(60), named).body());
    publishOutbox();

    assertThat(answers).noneMatch(answer -> answer.contains(rita) || answer.contains(guard)
        || answer.contains("Miguel Sousa"));
    assertThat(output.getAll()).contains("Report " + id + " reviewed: Confirmed -> Unconfirmed")
        .contains("(ReportUnconfirmed) published").doesNotContain(rita).doesNotContain(guard)
        .doesNotContain("Miguel Sousa");
  }
}
