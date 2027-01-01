package pt.isep.labdsof.reports;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import pt.isep.labdsof.reports.application.LocalCopyService;
import pt.isep.labdsof.reports.application.ReportService;
import pt.isep.labdsof.reports.domain.Category;
import pt.isep.labdsof.reports.domain.EventState;
import pt.isep.labdsof.reports.domain.Membership;
import pt.isep.labdsof.reports.domain.Membership.Role;
import pt.isep.labdsof.reports.domain.Permission;
import pt.isep.labdsof.reports.domain.Team;

/**
 * US-53 (#111): a confirmed report is sent to a field team, whose member fixes it and marks it resolved, over HTTP on
 * the real database (spec US-53 §5). Every test uses its own event and accounts.
 */
class ReportFixIT extends IntegrationTest {

  @Autowired ReportService reportService;
  @Autowired LocalCopyService localCopies;

  final UUID event = UUID.randomUUID();
  final UUID security = UUID.randomUUID();
  final UUID cleaning = UUID.randomUUID();
  final UUID logistics = UUID.randomUUID();
  final UUID nursing = UUID.randomUUID();
  final String rita = UUID.randomUUID().toString();
  final String guard = "security-" + UUID.randomUUID();
  final String ines = UUID.randomUUID().toString();
  final String rui = "cleaning-" + UUID.randomUUID();
  final String driver = "logistics-" + UUID.randomUUID();
  final String nurse = "nursing-" + UUID.randomUUID();

  @BeforeEach
  void event() {
    copies.upsertIfNewer(new EventState(event, EventState.Status.Published, 1));
    copies.upsertIfNewer(new Team(security, event, "Security", List.of(new Team.TeamPermission(
        Permission.REPORTS_REVIEW, Set.of("WcProblem"))), Set.of(), false, 1));
    copies.upsertIfNewer(fieldTeam(cleaning, false, 1));
    copies.upsertIfNewer(fieldTeam(logistics, false, 1));
    copies.upsertIfNewer(RouteRequestIT.team(nursing, event, "Nursing", Category.Health, false, 1,
        Permission.HELP_REQUESTS_RESPOND));
    member(event, rita, Role.RegularUser);
    member(event, guard, Role.RegularUser, security);
    member(event, ines, Role.RegularUser, cleaning);
    member(event, rui, Role.RegularUser, cleaning);
    member(event, driver, Role.RegularUser, logistics);
    member(event, nurse, Role.RegularUser, nursing);
  }

  Team fieldTeam(UUID id, boolean deleted, long version) {
    return new Team(id, event, "Field", List.of(new Team.TeamPermission(Permission.REPORTS_RESPOND, Set.of())),
        Set.of(), deleted, version);
  }

  String reports() {
    return ReviewReportIT.reports(event);
  }

  String tasksPath() {
    return "/api/v1/events/" + event + "/field-tasks";
  }

  /** A new pending WcProblem of Rita's. */
  String pending() throws Exception {
    var created = post(reports(), JWKS.valid(rita), """
        {"type":"WcProblem","location":{"mapVersion":3,"x":0.42,"y":0.77},"clientRequestId":"%s"}
        """.formatted(UUID.randomUUID()));
    assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
    return JsonPath.read(created.body(), "$.id");
  }

  HttpResponse<String> review(String report, String action) throws Exception {
    return post(reports() + "/" + report + "/" + action, JWKS.valid(guard), "");
  }

  String confirmed() throws Exception {
    var id = pending();
    assertThat(review(id, "confirm").statusCode()).isEqualTo(200);
    return id;
  }

  static String body(UUID team, String purpose) {
    return "{\"teamId\":\"" + team + "\",\"purpose\":\"" + purpose + "\"}";
  }

  HttpResponse<String> dispatch(String user, String report, UUID team) throws Exception {
    return post(reports() + "/" + report + "/dispatch", JWKS.valid(user), body(team, "Fix"));
  }

  HttpResponse<String> act(String user, String task, String action) throws Exception {
    return post(tasksPath() + "/" + task + "/" + action, JWKS.valid(user), "");
  }

  /** The report sent to the cleaning team to be fixed; the ID of its task. */
  String sent(String report) throws Exception {
    var response = dispatch(guard, report, cleaning);
    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    return JsonPath.read(response.body(), "$.fix.taskId");
  }

  String acceptedByInes(String report) throws Exception {
    var task = sent(report);
    assertThat(act(ines, task, "accept").statusCode()).isEqualTo(200);
    return task;
  }

  List<Map<String, Object>> items(String path, String user) throws Exception {
    var response = get(path, JWKS.valid(user));
    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    return JsonPath.read(response.body(), "$.items");
  }

  Map<String, Object> listed(String user, String report) throws Exception {
    return items(reports(), user).stream().filter(r -> report.equals(r.get("id"))).findFirst().orElseThrow();
  }

  /** The statuses of a report's tasks, oldest first. */
  List<String> taskStatuses(String report) {
    return jdbc.sql("SELECT status FROM field_task WHERE report_id = :id ORDER BY dispatched_at")
        .param("id", UUID.fromString(report)).query(String.class).list();
  }

  @Test
  @DisplayName("US-53 AC-1 the resolved report leaves the map and keeps its badge credit")
  void resolved() throws Exception {
    // Checked on site first, so the answer of the check stays beside the fix
    var id = pending();
    var asked = post(reports() + "/" + id + "/dispatch", JWKS.valid(guard), body(cleaning, "Verify"));
    String check = JsonPath.read(asked.body(), "$.check.taskId");
    assertThat(act(rui, check, "accept").statusCode()).isEqualTo(200);
    assertThat(post(tasksPath() + "/" + check + "/answer", JWKS.valid(rui), "{\"found\":true}").statusCode())
        .isEqualTo(200);
    assertThat(ReportCheckIT.detail(dispatch(guard, id, cleaning))).isEqualTo("The report is not confirmed");
    assertThat(review(id, "confirm").statusCode()).isEqualTo(200);
    assertThat(listed(nurse, id)).containsEntry("status", "Confirmed");

    var sent = dispatch(guard, id, cleaning);
    assertThat(sent.statusCode()).as(sent.body()).isEqualTo(200);
    assertThat(JsonPath.<String>read(sent.body(), "$.status")).isEqualTo("Confirmed");
    assertThat(JsonPath.<Map<String, Object>>read(sent.body(), "$.fix"))
        .containsOnlyKeys("taskId", "teamId", "status", "dispatchedAt", "updatedAt").containsEntry("status", "Open");
    assertThat(JsonPath.<Boolean>read(sent.body(), "$.check.found")).isTrue();
    var task = JsonPath.<String>read(sent.body(), "$.fix.taskId");
    assertThat(items(tasksPath(), ines)).singleElement().satisfies(t -> assertThat(t).containsEntry("id", task)
        .containsEntry("purpose", "Fix").containsEntry("status", "Open")
        .containsEntry("target", Map.of("kind", "CommunityReport", "id", id, "type", "WcProblem",
            "location", Map.of("mapVersion", 3, "x", 0.42, "y", 0.77))));
    assertThat(items(tasksPath(), driver)).isEmpty();
    assertThat(items(tasksPath(), nurse)).isEmpty();

    assertThat(ReportCheckIT.detail(act(ines, task, "resolve"))).isEqualTo("Accept the task first");
    assertThat(act(ines, task, "accept").statusCode()).isEqualTo(200);
    assertThat(listed(guard, id)).extracting("fix").extracting("status").isEqualTo("Accepted");
    assertThat(ReportCheckIT.detail(dispatch(guard, id, logistics)))
        .isEqualTo("A member of another team already accepted the fix");
    assertThat(ReportCheckIT.detail(act(rui, task, "resolve"))).isEqualTo("Another member accepted this task");
    var before = Instant.now();

    var resolved = post(tasksPath() + "/" + task + "/resolve", JWKS.named(ines, "Inês Rocha"), "");

    assertThat(resolved.statusCode()).as(resolved.body()).isEqualTo(200);
    assertThat(JsonPath.<String>read(resolved.body(), "$.status")).isEqualTo("Resolved");
    assertThat(JsonPath.<String>read(resolved.body(), "$.purpose")).isEqualTo("Fix");
    // The work is over: the team no longer reads the point, not even by repeating the resolve
    assertThat(JsonPath.<Map<String, Object>>read(resolved.body(), "$.target")).containsEntry("type", "WcProblem")
        .containsEntry("location", null);
    assertThat(items(tasksPath(), ines)).isEmpty();
    // Off the map of every participant; its reporter, and its reviewers once more, read it Resolved
    assertThat(items(reports(), nurse)).isEmpty();
    assertThat(listed(rita, id)).containsEntry("status", "Resolved").doesNotContainKeys("check", "fix");
    assertThat(items(reports(), guard)).isEmpty();
    assertThat(items(reports() + "?updatedSince=" + before.minusSeconds(5), guard)).singleElement()
        .satisfies(r -> assertThat(r).containsEntry("status", "Resolved").extracting("fix").extracting("status")
            .isEqualTo("Resolved"));

    // Its credit stays: only the confirm was published, and it can no longer be withdrawn
    assertThat(jdbc.sql("SELECT type FROM outbox WHERE body->'payload'->>'reportId' = :id").param("id", id)
        .query(String.class).list()).containsExactly("ReportConfirmed");
    assertThat(jdbc.sql("""
        SELECT old_status || '->' || new_status || ' ' || actor_name FROM community_report_change
        WHERE report_id = :id AND actor_user_id = :ines
        """).param("id", UUID.fromString(id)).param("ines", ines).query(String.class).list())
        .containsExactly("Confirmed->Resolved Inês Rocha");
    assertThat(ReportCheckIT.detail(review(id, "unconfirm"))).isEqualTo("The report is already Resolved");
    assertThat(ReportCheckIT.detail(dispatch(guard, id, cleaning))).isEqualTo("The report is already Resolved");

    // A retry changes nothing
    assertThat(act(ines, task, "resolve").body()).isEqualTo(resolved.body());
    assertThat(jdbc.sql("SELECT version FROM community_report WHERE id = :id").param("id", UUID.fromString(id))
        .query(Long.class).single()).isEqualTo(3L);
    deleteAccount(rita, Instant.now());
    assertThat(act(ines, task, "resolve").body()).isEqualTo(resolved.body());
  }

  @Test
  @DisplayName("US-53 AC-1 a resolve and an unconfirm at once: one wins")
  void atOnce() throws Exception {
    for (var i = 0; i < 5; i++) {
      var id = confirmed();
      var task = acceptedByInes(id);
      var codes = ReportCheckIT.atOnce(() -> act(ines, task, "resolve"), () -> review(id, "unconfirm")).stream()
          .map(HttpResponse::statusCode).toList();
      assertThat(codes).containsExactlyInAnyOrder(200, 409);
      var resolved = codes.getFirst() == 200;
      assertThat(jdbc.sql("SELECT status FROM community_report WHERE id = :id").param("id", UUID.fromString(id))
          .query(String.class).single()).isEqualTo(resolved ? "Resolved" : "Unconfirmed");
      assertThat(taskStatuses(id)).containsExactly(resolved ? "Resolved" : "Cancelled");
      jdbc.sql("DELETE FROM community_report WHERE id = :id").param("id", UUID.fromString(id)).update(); // the limit
    }
  }

  @Test
  @DisplayName("US-53 AC-1 a fix that can no longer be done leaves the phones")
  void noLongerNeeded() throws Exception {
    var unconfirmed = confirmed();
    var expired = confirmed();
    var left = confirmed();
    var unconfirmedTask = sent(unconfirmed);
    var expiredTask = sent(expired);
    acceptedByInes(left);
    assertThat(items(tasksPath(), rui)).hasSize(3);

    assertThat(review(unconfirmed, "unconfirm").statusCode()).isEqualTo(200);
    assertThat(ReportCheckIT.detail(act(ines, unconfirmedTask, "accept"))).isEqualTo("The task is no longer open");
    // Past its time: off the phones and refused at once, Cancelled when the job runs
    jdbc.sql("UPDATE community_report SET expires_at = now() WHERE id = :id").param("id", UUID.fromString(expired))
        .update();
    assertThat(items(tasksPath(), rui)).hasSize(1);
    assertThat(ReportCheckIT.detail(act(ines, expiredTask, "accept"))).isEqualTo("The report has expired");
    reportService.expireDue();
    assertThat(taskStatuses(expired)).containsExactly("Cancelled");
    assertThat(taskStatuses(left)).containsExactly("Accepted");

    // Who accepted it leaves the team, then a deleted account, then the team is deleted: sent again each time
    localCopies.apply(UUID.randomUUID(), new Membership(event, ines, Role.RegularUser, Membership.Status.Active,
        Set.of(logistics), 2));
    assertThat(listed(guard, left)).containsEntry("status", "Confirmed").extracting("fix").extracting("status")
        .isEqualTo("Cancelled");
    var gone = UUID.randomUUID().toString();
    member(event, gone, Role.RegularUser, cleaning);
    assertThat(act(gone, sent(left), "accept").statusCode()).isEqualTo(200);
    deleteAccount(gone, Instant.now());
    sent(left);
    localCopies.apply(UUID.randomUUID(), fieldTeam(cleaning, true, 2));
    assertThat(taskStatuses(left)).containsExactly("Cancelled", "Cancelled", "Cancelled");
    assertThat(dispatch(guard, left, logistics).statusCode()).isEqualTo(200);
    assertThat(items(tasksPath(), driver)).hasSize(1);

    // The reporter's account is deleted: the point is gone
    deleteAccount(rita, Instant.now());
    assertThat(items(tasksPath(), driver)).isEmpty();
    assertThat(taskStatuses(left)).containsOnly("Cancelled").hasSize(4);
  }

  @Test
  @DisplayName("US-53 AC-1 a fix accepted in time is resolved after the report expired")
  void acceptedInTime() throws Exception {
    var id = confirmed();
    var orphan = confirmed();
    var task = acceptedByInes(id);
    acceptedByInes(orphan);
    jdbc.sql("UPDATE community_report SET expires_at = now() WHERE event_id = :event").param("event", event).update();
    // Before the job and after it: off everyone's map, still on the team's phones with its point
    assertThat(items(tasksPath(), rui)).hasSize(2);
    reportService.expireDue();
    assertThat(items(reports(), nurse)).isEmpty();
    assertThat(listed(rita, id)).containsEntry("status", "Expired");
    assertThat(items(tasksPath(), ines)).filteredOn(t -> task.equals(t.get("id"))).singleElement()
        .extracting("target").extracting("location").isNotNull();
    assertThat(act(ines, task, "accept").statusCode()).isEqualTo(200);

    var resolved = act(ines, task, "resolve");

    assertThat(resolved.statusCode()).as(resolved.body()).isEqualTo(200);
    assertThat(listed(rita, id)).containsEntry("status", "Resolved");
    assertThat(taskStatuses(id)).containsExactly("Resolved");
    assertThat(jdbc.sql("""
        SELECT old_status || '->' || new_status FROM community_report_change WHERE report_id = :id AND actor_user_id = :ines
        """).param("id", UUID.fromString(id)).param("ines", ines).query(String.class).list())
        .containsExactly("Expired->Resolved");
    assertThat(jdbc.sql("SELECT type FROM outbox WHERE body->'payload'->>'reportId' = :id").param("id", id)
        .query(String.class).list()).containsExactly("ReportConfirmed");
    // The reporter's account is deleted: the point is gone, so the other fix ends although it was accepted
    deleteAccount(rita, Instant.now());
    assertThat(items(tasksPath(), ines)).isEmpty();
    assertThat(taskStatuses(orphan)).containsExactly("Cancelled");
  }

  @Test
  @DisplayName("US-53 AC-1 an expired report whose fix is accepted can still be unconfirmed")
  void unconfirmedAfterExpiry() throws Exception {
    var id = confirmed();
    var task = acceptedByInes(id);
    jdbc.sql("UPDATE community_report SET expires_at = now() WHERE id = :id").param("id", UUID.fromString(id)).update();
    reportService.expireDue();
    assertThat(review(id, "unconfirm").statusCode()).isEqualTo(200);
    assertThat(taskStatuses(id)).containsExactly("Cancelled");
    assertThat(ReportCheckIT.detail(act(ines, task, "resolve"))).isEqualTo("The task is no longer open");
  }

  @Test
  @DisplayName("US-53 AC-1 every bad token gets 401")
  void badTokens() throws Exception {
    var id = confirmed();
    var task = acceptedByInes(id);
    for (var token : ChangeHistoryIT.badTokens().toList()) {
      assertThat(post(reports() + "/" + id + "/dispatch", token, body(cleaning, "Fix")).statusCode()).isEqualTo(401);
      assertThat(post(tasksPath() + "/" + task + "/accept", token, "").statusCode()).isEqualTo(401);
      assertThat(post(tasksPath() + "/" + task + "/resolve", token, "").statusCode()).isEqualTo(401);
    }
    assertThat(taskStatuses(id)).containsExactly("Accepted");
  }

  @Test
  @DisplayName("US-53 AC-1 who cannot send, accept or resolve gets 403 or 404")
  void refused() throws Exception {
    var id = confirmed();
    var task = acceptedByInes(id);
    for (var user : List.of(rita, nurse, ines)) {
      assertThat(dispatch(user, id, cleaning).statusCode()).isEqualTo(403);
    }
    for (var user : List.of(rita, guard)) {
      assertThat(act(user, task, "accept").statusCode()).isEqualTo(403);
      assertThat(act(user, task, "resolve").statusCode()).isEqualTo(403);
    }

    var other = UUID.randomUUID();
    var elsewhere = "elsewhere-" + UUID.randomUUID();
    member(other, elsewhere, Role.EventAdmin);
    var there = "/api/v1/events/" + other;
    var notFound = new ArrayList<HttpResponse<String>>();
    for (var token : List.of(JWKS.valid("nobody"), JWKS.valid(elsewhere), JWKS.withoutSubject())) {
      notFound.add(post(reports() + "/" + id + "/dispatch", token, body(cleaning, "Fix")));
      notFound.add(post(tasksPath() + "/" + task + "/resolve", token, ""));
    }
    notFound.add(post(there + "/reports/" + id + "/dispatch", JWKS.valid(elsewhere), body(cleaning, "Fix")));
    notFound.add(post(there + "/field-tasks/" + task + "/resolve", JWKS.valid(elsewhere), ""));
    // Another team's, of reports or of requests, and no such task: one answer for both kinds of field team
    for (var user : List.of(driver, nurse)) {
      notFound.add(act(user, task, "accept"));
      notFound.add(act(user, task, "resolve"));
      notFound.add(act(user, UUID.randomUUID().toString(), "resolve"));
    }
    // A fix is not answered, and a check is not resolved
    notFound.add(post(tasksPath() + "/" + task + "/answer", JWKS.valid(ines), "{\"found\":true}"));
    var checked = post(reports() + "/" + pending() + "/dispatch", JWKS.valid(guard), body(cleaning, "Verify"));
    String check = JsonPath.read(checked.body(), "$.check.taskId");
    assertThat(act(ines, check, "accept").statusCode()).isEqualTo(200);
    notFound.add(act(ines, check, "resolve"));
    assertThat(notFound).extracting(HttpResponse::statusCode).containsOnly(404);
    assertThat(notFound.stream().map(r -> r.body().replaceAll(ReportsIT.INSTANCE, "")).distinct()).hasSize(1);

    var ineligible = dispatch(guard, confirmed(), nursing);
    assertThat(ineligible.statusCode()).isEqualTo(422);
    assertThat(ReportCheckIT.detail(ineligible)).isEqualTo("The team cannot fix reports");
    assertThat(taskStatuses(id)).containsExactly("Accepted");
  }

  @Test
  @DisplayName("US-53 AC-1 a malformed purpose or ID is rejected")
  void malformed() throws Exception {
    var id = confirmed();
    var fix = body(cleaning, "Fix");
    for (var body : Arrays.asList("{\"teamId\":\"" + cleaning + "\"}", fix.replace("\"Fix\"", "null"),
        fix.replace("Fix", "fix"), fix.replace("Fix", "Assist"), fix.replace("Fix", ""), fix.replace("\"Fix\"", "1"),
        fix.replace("}", ",\"status\":\"Resolved\"}"))) {
      assertThat(post(reports() + "/" + id + "/dispatch", JWKS.valid(guard), body).statusCode()).as(body)
          .isEqualTo(400);
    }
    assertThat(taskStatuses(id)).isEmpty();
    // The rule is the service's, so it holds for every code
    assertThat(post(reports(), JWKS.valid(rita), """
        {"type":0,"location":{"mapVersion":3,"x":0.42,"y":0.77},"clientRequestId":"%s"}
        """.formatted(UUID.randomUUID())).statusCode()).isEqualTo(400);
    assertThat(act(ines, "not-a-uuid", "resolve").statusCode()).isEqualTo(400);
  }

  @Test
  @ExtendWith(OutputCaptureExtension.class)
  @DisplayName("US-53 AC-1 no answer or log line names the people of a fix")
  void nobodyNamed(CapturedOutput output) throws Exception {
    var id = confirmed();
    var sent = post(reports() + "/" + id + "/dispatch", JWKS.named(guard, "Miguel Sousa"), body(cleaning, "Fix"));
    String task = JsonPath.read(sent.body(), "$.fix.taskId");
    var list = get(tasksPath(), JWKS.valid(ines)).body();
    var accepted = post(tasksPath() + "/" + task + "/accept", JWKS.named(ines, "Inês Rocha"), "").body();
    var reviewers = get(reports(), JWKS.valid(guard)).body();
    var resolved = post(tasksPath() + "/" + task + "/resolve", JWKS.named(ines, "Inês Rocha"), "").body();
    var own = get(reports(), JWKS.valid(rita)).body();

    assertThat(List.of(sent.body(), list, accepted, resolved, reviewers, own)).noneMatch(b -> b.contains(rita)
        || b.contains(guard) || b.contains("Miguel") || b.contains("Rocha"));
    assertThat(List.of(reviewers, own)).noneMatch(b -> b.contains(ines));
    assertThat(output.getAll()).contains("Report " + id + " sent to team " + cleaning + ": Fix task " + task)
        .contains("Fix task " + task + " of report " + id + ": Accepted -> Resolved")
        .doesNotContain(rita).doesNotContain(guard).doesNotContain(ines);
  }
}
