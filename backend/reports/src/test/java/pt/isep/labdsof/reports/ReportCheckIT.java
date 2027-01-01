package pt.isep.labdsof.reports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.jayway.jsonpath.JsonPath;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.support.TransactionTemplate;
import pt.isep.labdsof.reports.application.LocalCopyService;
import pt.isep.labdsof.reports.application.ReportService;
import pt.isep.labdsof.reports.domain.AccountStatus;
import pt.isep.labdsof.reports.domain.AccountStatusChange;
import pt.isep.labdsof.reports.domain.Category;
import pt.isep.labdsof.reports.domain.EventState;
import pt.isep.labdsof.reports.domain.Membership;
import pt.isep.labdsof.reports.domain.Membership.Role;
import pt.isep.labdsof.reports.domain.Permission;
import pt.isep.labdsof.reports.domain.Team;

/**
 * US-52 (#110): a reviewer sends a report to a field team, whose member checks it on site, over HTTP on the real
 * database (spec US-52 §5). Every test uses its own event and accounts.
 */
class ReportCheckIT extends IntegrationTest {

  @Autowired DataSource dataSource;
  @Autowired ReportService reportService;
  @Autowired LocalCopyService localCopies;
  @Autowired TransactionTemplate transactions;

  final UUID event = UUID.randomUUID();
  final UUID security = UUID.randomUUID();
  final UUID stewards = UUID.randomUUID();
  final UUID logistics = UUID.randomUUID();
  final UUID nursing = UUID.randomUUID();
  final String rita = UUID.randomUUID().toString();
  final String guard = "security-" + UUID.randomUUID();
  final String chief = "security-" + UUID.randomUUID();
  final String ines = UUID.randomUUID().toString();
  final String rui = "steward-" + UUID.randomUUID();
  final String cleaner = "logistics-" + UUID.randomUUID();
  final String nurse = "nursing-" + UUID.randomUUID();
  final String admin = "admin-" + UUID.randomUUID();

  @BeforeEach
  void event() {
    copies.upsertIfNewer(new EventState(event, EventState.Status.Published, 1));
    copies.upsertIfNewer(new Team(security, event, "Security", List.of(new Team.TeamPermission(
        Permission.REPORTS_REVIEW, Set.of("QueueAtEntrance", "CrowdedArea"))), Set.of(), false, 1));
    copies.upsertIfNewer(new Team(logistics, event, "Logistics", List.of(new Team.TeamPermission(
        Permission.REPORTS_REVIEW, Set.of("WcProblem")), new Team.TeamPermission(Permission.REPORTS_RESPOND, Set.of())),
        Set.of(), false, 1));
    copies.upsertIfNewer(stewards(false, 1));
    copies.upsertIfNewer(RouteRequestIT.team(nursing, event, "Nursing", Category.Health, false, 1,
        Permission.HELP_REQUESTS_RESPOND));
    member(event, rita, Role.RegularUser);
    member(event, guard, Role.RegularUser, security);
    member(event, chief, Role.RegularUser, security);
    member(event, ines, Role.RegularUser, stewards);
    member(event, rui, Role.RegularUser, stewards);
    member(event, cleaner, Role.RegularUser, logistics);
    member(event, nurse, Role.RegularUser, nursing);
    member(event, admin, Role.EventAdmin);
  }

  Team stewards(boolean deleted, long version) {
    return new Team(stewards, event, "Stewards", List.of(new Team.TeamPermission(Permission.REPORTS_RESPOND, Set.of())),
        Set.of(), deleted, version);
  }

  String reports() {
    return ReviewReportIT.reports(event);
  }

  String tasksPath() {
    return "/api/v1/events/" + event + "/field-tasks";
  }

  String report(String type) throws Exception {
    var created = post(reports(), JWKS.valid(rita), """
        {"type":"%s","location":{"mapVersion":3,"x":0.42,"y":0.77},"clientRequestId":"%s"}
        """.formatted(type, UUID.randomUUID()));
    assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
    return JsonPath.read(created.body(), "$.id");
  }

  static String body(UUID team) {
    return "{\"teamId\":\"" + team + "\",\"purpose\":\"Verify\"}";
  }

  HttpResponse<String> dispatch(String user, String report, UUID team) throws Exception {
    return post(reports() + "/" + report + "/dispatch", JWKS.valid(user), body(team));
  }

  HttpResponse<String> accept(String user, String task) throws Exception {
    return post(tasksPath() + "/" + task + "/accept", JWKS.valid(user), "");
  }

  HttpResponse<String> answer(String user, String task, boolean found) throws Exception {
    return post(tasksPath() + "/" + task + "/answer", JWKS.valid(user), "{\"found\":" + found + "}");
  }

  /** A new report sent to the stewards; the ID of its task. */
  String sent(String report) throws Exception {
    var response = dispatch(guard, report, stewards);
    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    return JsonPath.read(response.body(), "$.check.taskId");
  }

  List<Map<String, Object>> tasks(String user) throws Exception {
    var response = get(tasksPath(), JWKS.valid(user));
    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    return JsonPath.read(response.body(), "$.items");
  }

  Map<String, Object> listed(String user, String report) throws Exception {
    var response = get(reports(), JWKS.valid(user));
    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    return JsonPath.<List<Map<String, Object>>>read(response.body(), "$.items").stream()
        .filter(r -> report.equals(r.get("id"))).findFirst().orElseThrow();
  }

  /** The tasks of a report, oldest first. */
  List<Map<String, Object>> rows(String report) {
    return jdbc.sql("SELECT * FROM field_task WHERE report_id = :id ORDER BY dispatched_at")
        .param("id", UUID.fromString(report)).query().listOfRows();
  }

  static String detail(HttpResponse<String> response) {
    return JsonPath.read(response.body(), "$.detail");
  }

  /** Both calls at once; their answers. */
  static List<HttpResponse<String>> atOnce(Callable<HttpResponse<String>> one, Callable<HttpResponse<String>> two)
      throws Exception {
    var start = new CountDownLatch(1);
    try (var pool = Executors.newFixedThreadPool(2)) {
      var calls = List.of(one, two).stream().map(call -> pool.submit(() -> {
        start.await();
        return call.call();
      })).toList();
      start.countDown();
      return List.of(calls.get(0).get(), calls.get(1).get());
    }
  }

  @Test
  @DisplayName("US-52 AC-1 the team gets the report on its phone with its type and point, never the reporter")
  void onThePhone() throws Exception {
    var id = report("QueueAtEntrance");
    assertThat(tasks(ines)).isEmpty();

    var response = dispatch(guard, id, stewards);

    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    assertThat(JsonPath.<String>read(response.body(), "$.status")).isEqualTo("Pending");
    var row = rows(id).getFirst();
    var at = ((java.sql.Timestamp) row.get("dispatched_at")).toInstant().toString();
    var taskId = row.get("id").toString();
    assertThat(row).containsEntry("purpose", "Verify").containsEntry("dispatched_by", guard)
        .containsEntry("help_request_id", null).containsEntry("version", 1L);
    Map<String, Object> check = JsonPath.read(response.body(), "$.check");
    assertThat(check).containsOnlyKeys("taskId", "teamId", "status", "found", "dispatchedAt", "updatedAt")
        .containsEntry("taskId", taskId).containsEntry("teamId", stewards.toString()).containsEntry("status", "Open")
        .containsEntry("found", null);
    for (var member : List.of(ines, rui)) {
      assertThat(tasks(member)).singleElement().satisfies(task -> {
        assertThat(task).containsOnlyKeys("id", "purpose", "status", "teamId", "target", "acceptedBy", "dispatchedAt",
            "updatedAt").containsEntry("id", taskId).containsEntry("purpose", "Verify").containsEntry("status", "Open")
            .containsEntry("acceptedBy", null)
            .containsEntry("target", Map.of("kind", "CommunityReport", "id", id, "type", "QueueAtEntrance",
                "location", Map.of("mapVersion", 3, "x", 0.42, "y", 0.77)));
        assertThat(Instant.parse((String) task.get("dispatchedAt"))).isEqualTo(Instant.parse(at));
      });
    }
    for (var other : List.of(cleaner, nurse, admin)) {
      assertThat(tasks(other)).isEmpty();
    }
  }

  @Test
  @DisplayName("US-52 AC-2 the answer reaches the reviewer, who confirms or rejects the report")
  void answerReachesTheReviewer() throws Exception {
    for (var found : List.of(true, false)) {
      var id = report("QueueAtEntrance");
      var task = sent(id);
      var accepted = accept(ines, task);
      assertThat(accepted.statusCode()).as(accepted.body()).isEqualTo(200);
      assertThat(JsonPath.<String>read(accepted.body(), "$.status")).isEqualTo("Accepted");
      assertThat(JsonPath.<String>read(accepted.body(), "$.acceptedBy")).isEqualTo(ines);
      assertThat(listed(guard, id)).extracting("check").extracting("status").isEqualTo("Accepted");

      var answered = answer(ines, task, found);
      assertThat(answered.statusCode()).as(answered.body()).isEqualTo(200);
      assertThat(JsonPath.<String>read(answered.body(), "$.status")).isEqualTo("Answered");
      assertThat(tasks(ines)).isEmpty();
      assertThat(rows(id)).singleElement().satisfies(row -> assertThat(row).containsEntry("found", found)
          .containsEntry("accepted_by", ines).containsEntry("version", 3L));

      // The next poll of who reviews the type has it; the report still waits for them
      for (var reviewer : List.of(guard, chief, admin)) {
        assertThat(listed(reviewer, id)).containsEntry("status", "Pending");
        assertThat(listed(reviewer, id)).extracting("check").extracting("status", "found")
            .containsExactly("Answered", found);
      }
      assertThat(listed(rita, id)).doesNotContainKey("check");

      var decided = post(reports() + "/" + id + "/" + (found ? "confirm" : "reject"), JWKS.valid(guard), "");
      assertThat(decided.statusCode()).isEqualTo(200);
      assertThat(JsonPath.<Boolean>read(decided.body(), "$.check.found")).isEqualTo(found);
      if (found) {
        // On everyone's map, still without the check
        assertThat(listed(nurse, id)).containsEntry("status", "Confirmed").doesNotContainKey("check");
      }
    }
  }

  @Test
  @DisplayName("US-52 AC-2 a check is answered once, by who accepted it")
  void answeredOnce() throws Exception {
    for (var found : List.of(true, false)) {
      var id = report("QueueAtEntrance");
      var task = sent(id);
      assertThat(accept(ines, task).statusCode()).isEqualTo(200);
      var answered = answer(ines, task, found);
      assertThat(answered.statusCode()).as(answered.body()).isEqualTo(200);
      // The team reads the point only while the check is live (US-53 D10)
      assertThat(JsonPath.<Map<String, Object>>read(answered.body(), "$.target")).containsEntry("location", null);
      assertThat(answer(ines, task, found).body()).isEqualTo(answered.body());
      assertThat(detail(answer(ines, task, !found))).isEqualTo("You already answered this task");
      assertThat(detail(answer(rui, task, found))).isEqualTo("Another member accepted this task");
      assertThat(rows(id)).singleElement().satisfies(row -> assertThat(row).containsEntry("version", 3L));

      assertThat(post(reports() + "/" + id + "/" + (found ? "confirm" : "reject"), JWKS.valid(guard), "")
          .statusCode()).isEqualTo(200);
      assertThat(detail(answer(ines, task, found))).startsWith("The report is already ");
    }
  }

  @Test
  @DisplayName("US-52 AC-1 a member with both permissions gets requests and checks in one list")
  void bothPermissions() throws Exception {
    var controlRoom = UUID.randomUUID();
    copies.upsertIfNewer(RouteRequestIT.team(controlRoom, event, "Control room", Category.Other, false, 1,
        Permission.HELP_REQUESTS_TRIAGE));
    member(event, "operator", Role.RegularUser, controlRoom);
    var both = "both-" + UUID.randomUUID();
    member(event, both, Role.RegularUser, stewards, nursing);
    var first = sent(report("QueueAtEntrance"));
    var requests = "/api/v1/events/" + event + "/help-requests";
    String request = JsonPath.read(post(requests, JWKS.valid(rita), submitBody(UUID.randomUUID(), "Friend fainted"))
        .body(), "$.id");
    assertThat(post(requests + "/" + request + "/route", JWKS.valid("operator"), "{\"teamId\":\"" + nursing + "\"}")
        .statusCode()).isEqualTo(200);
    var last = sent(report("CrowdedArea"));

    var list = tasks(both);
    assertThat(list).extracting(t -> t.get("purpose")).containsExactly("Verify", "Assist", "Verify");
    assertThat(list).extracting(t -> t.get("id")).startsWith(first).endsWith(last);

    var assist = (String) list.get(1).get("id");
    for (var task : List.of(first, assist)) {
      assertThat(accept(both, task).statusCode()).isEqualTo(200);
    }
    // Each ends in its own way: a request is not answered, a check is not resolved
    assertThat(answer(both, assist, true).statusCode()).isEqualTo(404);
    assertThat(post(tasksPath() + "/" + first + "/resolve", JWKS.valid(both), "").statusCode()).isEqualTo(404);
    assertThat(answer(both, first, true).statusCode()).isEqualTo(200);
    assertThat(post(tasksPath() + "/" + assist + "/resolve", JWKS.valid(both), "").statusCode()).isEqualTo(200);
  }

  @Test
  @DisplayName("US-52 AC-1 a team that cannot check the report gets 422 and nothing is saved")
  void ineligibleTeam() throws Exception {
    var id = report("QueueAtEntrance");
    var elsewhere = UUID.randomUUID();
    copies.upsertIfNewer(new Team(elsewhere, UUID.randomUUID(), "Elsewhere", stewards(false, 1).permissions(),
        Set.of(), false, 1));
    var gone = UUID.randomUUID();
    copies.upsertIfNewer(new Team(gone, event, "Gone", stewards(false, 1).permissions(), Set.of(), true, 1));
    for (var team : List.of(UUID.randomUUID(), elsewhere, gone, security, nursing)) {
      var response = dispatch(guard, id, team);
      assertThat(response.statusCode()).isEqualTo(422);
      assertThat(detail(response)).isEqualTo("The team cannot check reports");
    }
    assertThat(rows(id)).isEmpty();
    assertThat(listed(guard, id)).doesNotContainKey("check");

    // Both rules broken: the report's comes first (D3)
    var decided = report("QueueAtEntrance");
    assertThat(post(reports() + "/" + decided + "/confirm", JWKS.valid(guard), "").statusCode()).isEqualTo(200);
    assertThat(dispatch(guard, decided, elsewhere).statusCode()).isEqualTo(409);
  }

  @Test
  @DisplayName("US-52 AC-1 two reviewers sending at once leave one live check")
  void sentAtOnce() throws Exception {
    var id = report("QueueAtEntrance");
    var answers = atOnce(() -> dispatch(guard, id, stewards), () -> dispatch(chief, id, logistics));
    assertThat(answers).extracting(HttpResponse::statusCode).containsOnly(200);
    assertThat(rows(id)).extracting(r -> r.get("status")).containsExactlyInAnyOrder("Cancelled", "Open");

    var same = report("QueueAtEntrance");
    assertThat(atOnce(() -> dispatch(guard, same, stewards), () -> dispatch(chief, same, stewards)))
        .extracting(HttpResponse::statusCode).containsOnly(200);
    assertThat(rows(same)).hasSize(1);
  }

  @Test
  @DisplayName("US-52 AC-1 two members accepting at once: one gets the check")
  void acceptedAtOnce() throws Exception {
    var id = report("QueueAtEntrance");
    var task = sent(id);
    assertThat(atOnce(() -> accept(ines, task), () -> accept(rui, task))).extracting(HttpResponse::statusCode)
        .containsExactlyInAnyOrder(200, 409);
    // Someone is on the way: the check does not move to another team
    var moved = dispatch(guard, id, logistics);
    assertThat(moved.statusCode()).isEqualTo(409);
    assertThat(detail(moved)).isEqualTo("A member of another team already accepted the check");
    assertThat(rows(id)).singleElement().satisfies(row -> assertThat(row).containsEntry("status", "Accepted"));
  }

  @Test
  @DisplayName("US-52 AC-1 a check that can no longer be useful leaves the phones")
  void noLongerUseful() throws Exception {
    var decided = report("QueueAtEntrance");
    var expired = report("CrowdedArea");
    var decidedTask = sent(decided);
    var expiredTask = sent(expired);
    var live = sent(report("QueueAtEntrance"));
    assertThat(tasks(rui)).hasSize(3);

    assertThat(post(reports() + "/" + decided + "/confirm", JWKS.valid(guard), "").statusCode()).isEqualTo(200);
    assertThat(detail(accept(ines, decidedTask))).isEqualTo("The task is no longer open");

    // Past its time: off the phones and refused at once, Cancelled when the job runs
    jdbc.sql("UPDATE community_report SET expires_at = now() WHERE id = :id").param("id", UUID.fromString(expired))
        .update();
    assertThat(tasks(rui)).extracting(t -> t.get("id")).containsExactly(live);
    assertThat(detail(accept(ines, expiredTask))).isEqualTo("The report has expired");
    reportService.expireDue();
    assertThat(rows(expired)).extracting(r -> r.get("status")).containsExactly("Cancelled");
    assertThat(tasks(rui)).extracting(t -> t.get("id")).containsExactly(live);
  }

  @Test
  @DisplayName("US-52 AC-1 a check nobody can answer any more can be sent again")
  void nobodyLeftToAnswer() throws Exception {
    var left = report("QueueAtEntrance");
    var other = report("QueueAtEntrance");
    assertThat(accept(ines, sent(left)).statusCode()).isEqualTo(200);
    sent(other);
    assertThat(tasks(rui)).hasSize(2);

    // Who accepted it leaves the team: the reviewer sees it Cancelled and sends the report again
    localCopies.apply(UUID.randomUUID(), new Membership(event, ines, Role.RegularUser, Membership.Status.Active,
        Set.of(security), 2));
    assertThat(listed(guard, left)).extracting("check").extracting("status").isEqualTo("Cancelled");
    var again = sent(left);

    // The account of who accepted it is deleted
    var gone = UUID.randomUUID().toString();
    member(event, gone, Role.RegularUser, stewards);
    assertThat(accept(gone, again).statusCode()).isEqualTo(200);
    deleteAccount(gone, Instant.now());
    assertThat(rows(left)).extracting(r -> r.get("status")).containsExactly("Cancelled", "Cancelled");
    sent(left);
    assertThat(tasks(rui)).hasSize(2);

    // The team is deleted, then another team's report loses its reporter
    localCopies.apply(UUID.randomUUID(), stewards(true, 2));
    assertThat(rows(other)).extracting(r -> r.get("status")).containsExactly("Cancelled");
    assertThat(dispatch(guard, other, logistics).statusCode()).isEqualTo(200);
    assertThat(tasks(cleaner)).hasSize(1);
    deleteAccount(rita, Instant.now());
    assertThat(tasks(cleaner)).isEmpty();
    assertThat(rows(other)).extracting(r -> r.get("status")).containsOnly("Cancelled");
  }

  @Test
  @DisplayName("US-52 AC-1 every bad token gets 401")
  void badTokens() throws Exception {
    var id = report("QueueAtEntrance");
    var task = sent(id);
    for (var token : ChangeHistoryIT.badTokens().toList()) {
      assertThat(post(reports() + "/" + id + "/dispatch", token, body(logistics)).statusCode()).isEqualTo(401);
      assertThat(post(tasksPath() + "/" + task + "/answer", token, "{\"found\":true}").statusCode()).isEqualTo(401);
      assertThat(post(tasksPath() + "/" + task + "/accept", token, "").statusCode()).isEqualTo(401);
    }
    for (var token : java.util.Arrays.asList(null, "not-a-jwt")) {
      assertThat(get(tasksPath(), token).statusCode()).isEqualTo(401);
    }
    assertThat(rows(id)).singleElement().satisfies(row -> assertThat(row).containsEntry("status", "Open"));
  }

  @Test
  @DisplayName("US-52 AC-1 who cannot send, accept or answer gets 403 or 404")
  void refused() throws Exception {
    var id = report("QueueAtEntrance");
    var task = sent(id);
    for (var user : List.of(rita, nurse, ines)) {
      assertThat(dispatch(user, id, stewards).statusCode()).isEqualTo(403);
    }
    assertThat(accept(rita, task).statusCode()).isEqualTo(403);
    assertThat(accept(guard, task).statusCode()).isEqualTo(403);
    assertThat(get(tasksPath(), JWKS.valid(guard)).statusCode()).isEqualTo(403);
    assertThat(answer(nurse, task, true).statusCode()).isEqualTo(403);

    var other = UUID.randomUUID();
    var elsewhere = "elsewhere-" + UUID.randomUUID();
    member(other, elsewhere, Role.EventAdmin);
    var there = "/api/v1/events/" + other;
    var found = "{\"found\":true}";
    var notFound = new ArrayList<HttpResponse<String>>();
    for (var token : List.of(JWKS.valid("nobody"), JWKS.valid(elsewhere), JWKS.withoutSubject())) {
      notFound.add(post(reports() + "/" + id + "/dispatch", token, body(stewards)));
      notFound.add(post(tasksPath() + "/" + task + "/accept", token, ""));
      notFound.add(post(tasksPath() + "/" + task + "/answer", token, found));
    }
    notFound.add(post(there + "/reports/" + id + "/dispatch", JWKS.valid(elsewhere), body(stewards)));
    notFound.add(post(there + "/field-tasks/" + task + "/accept", JWKS.valid(elsewhere), ""));
    notFound.add(post(there + "/field-tasks/" + task + "/answer", JWKS.valid(elsewhere), found));
    // Another type, another team, no such report or task
    notFound.add(dispatch(cleaner, id, stewards));
    notFound.add(dispatch(admin, UUID.randomUUID().toString(), stewards));
    for (var user : List.of(cleaner, nurse, admin)) {
      notFound.add(accept(user, task));
    }
    notFound.add(answer(cleaner, task, true));
    notFound.add(answer(ines, UUID.randomUUID().toString(), true));
    assertThat(notFound).extracting(HttpResponse::statusCode).containsOnly(404);
    assertThat(notFound.stream().map(r -> r.body().replaceAll(ReportsIT.INSTANCE, "")).distinct()).hasSize(1);
    assertThat(rows(id)).singleElement().satisfies(row -> assertThat(row).containsEntry("status", "Open"));
  }

  @Test
  @DisplayName("US-52 AC-1 a malformed ID or body is rejected")
  void malformed() throws Exception {
    var id = report("QueueAtEntrance");
    var task = sent(id);
    assertThat(dispatch(guard, "not-a-uuid", stewards).statusCode()).isEqualTo(400);
    assertThat(dispatch(guard, "'%20OR%20'1'='1", stewards).statusCode()).isEqualTo(400);
    assertThat(answer(ines, "not-a-uuid", true).statusCode()).isEqualTo(400);
    for (var body : List.of("", "{", "{}", "{\"teamId\":\"" + stewards + "\"}", "{\"purpose\":\"Verify\"}",
        body(stewards).replace("Verify", "Assist"), body(stewards).replace(stewards.toString(), "x"),
        body(stewards).replace("}", ",\"status\":\"Confirmed\"}"))) {
      assertThat(post(reports() + "/" + id + "/dispatch", JWKS.valid(guard), body).statusCode()).as(body)
          .isEqualTo(400);
    }
    assertThat(accept(ines, task).statusCode()).isEqualTo(200);
    for (var body : List.of("", "{}", "{\"found\":null}", "{\"found\":\"maybe\"}",
        "{\"found\":true,\"acceptedBy\":\"" + rui + "\"}")) {
      assertThat(post(tasksPath() + "/" + task + "/answer", JWKS.valid(ines), body).statusCode()).as(body)
          .isEqualTo(400);
    }
    assertThat(rows(id)).singleElement().satisfies(row -> assertThat(row).containsEntry("status", "Accepted"));
  }

  @Test
  @ExtendWith(OutputCaptureExtension.class)
  @DisplayName("US-52 AC-2 no answer or log line names the people of a check")
  void nobodyNamed(CapturedOutput output) throws Exception {
    var id = report("QueueAtEntrance");
    var sent = post(reports() + "/" + id + "/dispatch", JWKS.named(guard, "Miguel Sousa"), body(stewards));
    String task = JsonPath.read(sent.body(), "$.check.taskId");
    var list = get(tasksPath(), JWKS.valid(ines)).body();
    var accepted = post(tasksPath() + "/" + task + "/accept", JWKS.named(ines, "Inês Rocha"), "").body();
    var answered = post(tasksPath() + "/" + task + "/answer", JWKS.named(ines, "Inês Rocha"), "{\"found\":true}")
        .body();
    var reviewers = get(reports(), JWKS.valid(guard)).body();

    // The team reads who of them accepted, as for a request (US-32); nobody reads the reporter or the reviewer
    assertThat(List.of(sent.body(), list, accepted, answered, reviewers)).noneMatch(b -> b.contains(rita)
        || b.contains(guard) || b.contains("Miguel") || b.contains("Rocha"));
    assertThat(reviewers).doesNotContain(ines);
    assertThat(output.getAll()).contains("Report " + id + " sent to team " + stewards)
        .contains("Verify task " + task + " of report " + id + ": Accepted -> Answered, found true")
        .doesNotContain(rita).doesNotContain(guard).doesNotContain(ines);
  }

  @Test
  @DisplayName("US-52 AC-1 the table refuses a task without one target or an answer without its value")
  void tableRules() throws Exception {
    var id = UUID.fromString(report("QueueAtEntrance"));
    var insert = """
        INSERT INTO field_task (id, event_id, report_id, team_id, purpose, status, found, dispatched_at, updated_at,
            version)
        VALUES (gen_random_uuid(), :event, %s, :team, '%s', '%s', %s, now(), now(), 1)
        """;
    for (var refused : List.of(insert.formatted("NULL", "Verify", "Open", "NULL"),
        insert.formatted("'" + id + "'", "Assist", "Open", "NULL"),
        insert.formatted("'" + id + "'", "Verify", "Answered", "NULL"),
        insert.formatted("'" + id + "'", "Verify", "Open", "true"),
        insert.formatted("'" + id + "'", "Fix", "Answered", "true"))) {
      var statement = jdbc.sql(refused).param("event", event).param("team", stewards);
      assertThatThrownBy(statement::update).as(refused).isInstanceOf(DataIntegrityViolationException.class);
    }
    var open = insert.formatted("'" + id + "'", "Verify", "Open", "NULL");
    assertThat(jdbc.sql(open).param("event", event).param("team", stewards).update()).isEqualTo(1);
    var second = jdbc.sql(open).param("event", event).param("team", logistics);
    assertThatThrownBy(second::update).isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  @DisplayName("US-52 AC-1 an accept that waits for the disable of its account is refused")
  void acceptDuringDisable() throws Exception {
    var id = report("QueueAtEntrance");
    var task = sent(id);
    var accept = new AtomicReference<CompletableFuture<HttpResponse<String>>>();
    transactions.executeWithoutResult(tx -> {
      localCopies.apply(UUID.randomUUID(), new AccountStatusChange(ines, AccountStatus.Disabled, 2));
      // The filter still lets the member in: the disable is not committed yet
      accept.set(AccountDeletionIT.async(() -> accept(ines, task)));
      await().atMost(WAIT).until(() -> jdbc.sql("SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock' "
          + "AND query ILIKE '%membership_copy%FOR SHARE%'").query(Long.class).single() == 1);
    });

    var refused = accept.get().get(WAIT.toSeconds(), TimeUnit.SECONDS);
    assertThat(refused.statusCode()).as(refused.body()).isEqualTo(403);
    assertThat(rows(id)).singleElement().satisfies(row -> assertThat(row).containsEntry("status", "Open"));
    assertThat(accept(rui, task).statusCode()).isEqualTo(200);
  }

  @Test
  @DisplayName("US-52 AC-1 a deleted account and a decision on its report do not block each other")
  void deletionDuringADecision() throws Exception {
    // The reporter also accepted the check of another report, and theirs is being decided
    var own = JsonPath.<String>read(post(reports(), JWKS.valid(ines), """
        {"type":"QueueAtEntrance","location":{"mapVersion":3,"x":0.1,"y":0.2},"clientRequestId":"%s"}
        """.formatted(UUID.randomUUID())).body(), "$.id");
    var ownTask = sent(own);
    assertThat(accept(rui, ownTask).statusCode()).isEqualTo(200);
    var othersTask = sent(report("QueueAtEntrance"));
    assertThat(accept(ines, othersTask).statusCode()).isEqualTo(200);
    var message = UUID.randomUUID();
    try (var connection = dataSource.getConnection()) {
      connection.setAutoCommit(false);
      try (var lock = connection.prepareStatement("SELECT 1 FROM community_report WHERE id = ? FOR UPDATE")) {
        lock.setObject(1, UUID.fromString(own));
        lock.executeQuery().close();
      }
      publishDeletion(message, ines, Instant.now());
      await().atMost(WAIT).until(() -> jdbc.sql("SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock' "
          + "AND query LIKE '%UPDATE community_report%'").query(Long.class).single() == 1);
      // The deletion waits for the report and holds no task yet, so whoever holds the report can end any check
      try (var task = connection.prepareStatement("SELECT 1 FROM field_task WHERE id = ? FOR UPDATE NOWAIT")) {
        task.setObject(1, UUID.fromString(othersTask));
        assertThat(task.executeQuery().next()).isTrue();
      }
      connection.commit();
    }
    await().atMost(WAIT).until(() -> processed(message) == 1);
    assertThat(jdbc.sql("SELECT DISTINCT status FROM field_task WHERE event_id = :event").param("event", event)
        .query(String.class).list()).containsExactly("Cancelled");
  }
}
