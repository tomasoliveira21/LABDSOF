package pt.isep.labdsof.reports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jayway.jsonpath.JsonPath;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import pt.isep.labdsof.reports.application.FieldTasks;
import pt.isep.labdsof.reports.application.LocalCopyService;
import pt.isep.labdsof.reports.domain.Category;
import pt.isep.labdsof.reports.domain.Membership;
import pt.isep.labdsof.reports.domain.Membership.Role;
import pt.isep.labdsof.reports.domain.Permission;

/**
 * US-33: the member who accepted a task resolves it over HTTP, on the real database: the request Resolved for the
 * control room and the participant, only by that member, and the security matrix (spec US-33 §5).
 */
class ResolveFieldTaskIT extends IntegrationTest {

  @Autowired LocalCopyService localCopies;
  @Autowired FieldTasks fieldTasks;

  final UUID event = UUID.randomUUID();
  final UUID controlRoom = UUID.randomUUID();
  final UUID nursing = UUID.randomUUID();
  final UUID security = UUID.randomUUID();
  final String participant = UUID.randomUUID().toString();
  final String operator = "operator-" + UUID.randomUUID();
  final String nurse = "nurse-" + UUID.randomUUID();
  final String medic = "medic-" + UUID.randomUUID();
  final String guard = "guard-" + UUID.randomUUID();

  @BeforeEach
  void teams() {
    copies.upsertIfNewer(RouteRequestIT.team(controlRoom, event, "Control room", Category.Other, false, 1,
        Permission.HELP_REQUESTS_TRIAGE));
    copies.upsertIfNewer(RouteRequestIT.team(nursing, event, "Nursing", Category.Health, false, 1,
        Permission.HELP_REQUESTS_RESPOND));
    copies.upsertIfNewer(RouteRequestIT.team(security, event, "Security", Category.Safety, false, 1,
        Permission.HELP_REQUESTS_RESPOND));
    member(event, participant, Role.RegularUser);
    member(event, operator, Role.RegularUser, controlRoom);
    member(event, nurse, Role.RegularUser, nursing);
    member(event, medic, Role.RegularUser, nursing);
    member(event, guard, Role.RegularUser, security);
  }

  String requests() {
    return "/api/v1/events/" + event + "/help-requests";
  }

  /** A request submitted by the participant and routed by the control room to Nursing; returns its ID. */
  String routed() throws Exception {
    var created = post(requests(), JWKS.valid(participant), submitBody(UUID.randomUUID(), "Friend fainted"));
    assertThat(created.statusCode()).isEqualTo(201);
    String id = JsonPath.read(created.body(), "$.id");
    assertThat(route(id, nursing).statusCode()).isEqualTo(200);
    return id;
  }

  /** A request routed to Nursing whose task the nurse accepted; returns the request's ID. */
  String accepted() throws Exception {
    var id = routed();
    assertThat(post(tasks() + "/" + task(id) + "/accept", JWKS.valid(nurse), "").statusCode()).isEqualTo(200);
    return id;
  }

  String tasks() {
    return "/api/v1/events/" + event + "/field-tasks";
  }

  HttpResponse<String> route(String id, UUID teamId) throws Exception {
    return post(requests() + "/" + id + "/route", JWKS.valid(operator), "{\"teamId\":\"" + teamId + "\"}");
  }

  HttpResponse<String> close(String id) throws Exception {
    return post(requests() + "/" + id + "/close", JWKS.valid(operator), "");
  }

  /** The request's live task, or its last one. */
  String task(String requestId) {
    return jdbc.sql("SELECT id::text FROM field_task WHERE help_request_id = :id ORDER BY dispatched_at DESC LIMIT 1")
        .param("id", UUID.fromString(requestId)).query(String.class).single();
  }

  HttpResponse<String> resolve(String taskId, String token) throws Exception {
    return post(tasks() + "/" + taskId + "/resolve", token, "");
  }

  Map<String, Object> taskRow(String taskId) {
    return jdbc.sql("SELECT status, accepted_by, updated_at, version FROM field_task WHERE id = :id")
        .param("id", UUID.fromString(taskId)).query().singleRow();
  }

  String requestStatus(String id) {
    return jdbc.sql("SELECT status FROM help_request WHERE id = :id").param("id", UUID.fromString(id))
        .query(String.class).single();
  }

  /** The request's status as one list sees it, from the control room or the participant (mine=true). */
  String status(String id, String token, String query) throws Exception {
    var list = get(requests() + query, token);
    assertThat(list.statusCode()).as(list.body()).isEqualTo(200);
    List<String> statuses = JsonPath.read(list.body(), "$.items[?(@.id == '" + id + "')].status");
    assertThat(statuses).hasSize(1);
    return statuses.get(0);
  }

  List<Map<String, Object>> statusHistory(String id) throws Exception {
    var history = get(requests() + "/" + id + "/history", JWKS.valid(operator));
    assertThat(history.statusCode()).isEqualTo(200);
    return JsonPath.read(history.body(), "$.items[?(@.field == 'status')]");
  }

  @Test
  @DisplayName("US-33 AC-1 resolving a task shows the request Resolved to the control room and the participant")
  void resolved() throws Exception {
    var id = accepted();
    var taskId = task(id);

    var response = resolve(taskId, JWKS.named(nurse, "Inês Lopes"));

    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    Map<String, Object> body = JsonPath.read(response.body(), "$");
    assertThat(body).containsEntry("id", taskId).containsEntry("purpose", "Assist")
        .containsEntry("status", "Resolved").containsEntry("teamId", nursing.toString())
        .containsEntry("acceptedBy", nurse);
    assertThat(JsonPath.<Map<String, Object>>read(response.body(), "$.target")).containsEntry("kind", "HelpRequest")
        .containsEntry("id", id).containsEntry("description", "Friend fainted");
    var row = taskRow(taskId);
    assertThat(row).containsEntry("status", "Resolved").containsEntry("accepted_by", nurse)
        .containsEntry("version", 3L);
    assertThat(Instant.parse((String) body.get("updatedAt")))
        .isEqualTo(((java.sql.Timestamp) row.get("updated_at")).toInstant());

    assertThat(status(id, JWKS.valid(operator), "")).isEqualTo("Resolved");
    assertThat(status(id, JWKS.valid(participant), "?mine=true")).isEqualTo("Resolved");
    assertThat(statusHistory(id)).hasSize(2).last().satisfies(entry -> assertThat(entry)
        .containsEntry("oldValue", "OnTheWay").containsEntry("newValue", "Resolved")
        .containsEntry("actorUserId", nurse).containsEntry("actorName", "Inês Lopes"));
    // The task ended, so the team's list no longer has it (US-31 D2)
    var list = get(tasks(), JWKS.valid(medic));
    assertThat(JsonPath.<List<String>>read(list.body(), "$.items[*].id")).doesNotContain(taskId);
  }

  @Test
  @DisplayName("US-33 AC-1 a retry of my own resolve answers the same task")
  void retry() throws Exception {
    var id = accepted();
    var taskId = task(id);
    var first = resolve(taskId, JWKS.valid(nurse));

    var again = resolve(taskId, JWKS.valid(nurse));

    assertThat(again.statusCode()).isEqualTo(200);
    assertThat(again.body()).isEqualTo(first.body());
    assertThat(taskRow(taskId)).containsEntry("version", 3L);
    assertThat(statusHistory(id)).hasSize(2);
  }

  @Test
  @DisplayName("US-05 D13 a repeated resolve after the requester's deletion is refused, never an error")
  void repeatAfterDeletion() throws Exception {
    var id = accepted();
    var taskId = task(id);
    assertThat(resolve(taskId, JWKS.valid(nurse)).statusCode()).isEqualTo(200);

    deleteAccount(participant, Instant.now());

    // The request is Closed and anonymised, so the retry no longer answers the task (FieldTask.resolve): the
    // anonymised target is never served by this path
    var again = resolve(taskId, JWKS.valid(nurse));
    assertThat(again.statusCode()).as(again.body()).isEqualTo(409);
    assertThat(JsonPath.<String>read(again.body(), "$.detail")).isEqualTo("The task is no longer open");
  }

  @Test
  @DisplayName("US-33 AC-1 a task not accepted, or accepted by another member, cannot be resolved")
  void notMine() throws Exception {
    var open = task(routed());
    var taken = task(accepted());

    var notAccepted = resolve(open, JWKS.valid(nurse));
    assertThat(notAccepted.statusCode()).isEqualTo(409);
    assertThat(JsonPath.<String>read(notAccepted.body(), "$.detail")).isEqualTo("Accept the task first");
    var another = resolve(taken, JWKS.valid(medic));
    assertThat(another.statusCode()).isEqualTo(409);
    assertThat(JsonPath.<String>read(another.body(), "$.detail")).isEqualTo("Another member accepted this task");
    assertThat(taskRow(open)).containsEntry("status", "Open").containsEntry("version", 1L);
    assertThat(taskRow(taken)).containsEntry("status", "Accepted").containsEntry("version", 2L);

    // The adapter never resolves a task that is not Accepted by that member, whoever calls it (D4)
    for (var call : List.<Runnable>of(() -> fieldTasks.resolve(event, UUID.fromString(open), nurse, Instant.now()),
        () -> fieldTasks.resolve(event, UUID.fromString(taken), medic, Instant.now()))) {
      assertThatThrownBy(call::run).isInstanceOf(IllegalStateException.class);
    }
    // Nor a task of another purpose (US-52), which the endpoint never finds
    var closed = routed();
    assertThat(close(closed).statusCode()).isEqualTo(200);
    var verify = UUID.randomUUID();
    var report = UUID.randomUUID();
    jdbc.sql("""
        INSERT INTO community_report (id, event_id, reporter_id, client_request_id, type, map_version, x, y, status,
            submitted_at, updated_at)
        VALUES (:id, :event, :reporter, :id, 'Hazard', 3, 0.5, 0.5, 'Pending', now(), now())
        """).param("id", report).param("event", event).param("reporter", participant).update();
    jdbc.sql("""
        INSERT INTO field_task (id, event_id, report_id, team_id, purpose, status, accepted_by, dispatched_at,
            updated_at, version)
        VALUES (:id, :event, :report, :team, 'Verify', 'Accepted', :nurse, now(), now(), 2)
        """).param("id", verify).param("event", event).param("report", report)
        .param("team", nursing).param("nurse", nurse).update();
    assertThat(resolve(verify.toString(), JWKS.valid(nurse)).statusCode()).isEqualTo(404);
    var now = Instant.now();
    assertThatThrownBy(() -> fieldTasks.resolve(event, verify, nurse, now))
        .isInstanceOf(IllegalStateException.class);
    assertThat(taskRow(verify.toString())).containsEntry("status", "Accepted");
  }

  @Test
  @DisplayName("US-33 AC-1 a task closed or taken from a deleted team cannot be resolved")
  void ended() throws Exception {
    var closed = accepted();
    var deleted = accepted();
    assertThat(close(closed).statusCode()).isEqualTo(200);

    var response = resolve(task(closed), JWKS.valid(nurse));
    assertThat(response.statusCode()).isEqualTo(409);
    assertThat(JsonPath.<String>read(response.body(), "$.detail")).isEqualTo("The task is no longer open");
    assertThat(taskRow(task(closed))).containsEntry("status", "Cancelled");
    assertThat(requestStatus(closed)).isEqualTo("Closed");

    // A deleted team: the request is back in the queue, and the nurse, in no responding team now, lost the permission
    localCopies.apply(UUID.randomUUID(), RouteRequestIT.team(nursing, event, "Nursing", Category.Health, true, 2,
        Permission.HELP_REQUESTS_RESPOND));
    assertThat(resolve(task(deleted), JWKS.valid(nurse)).statusCode()).isEqualTo(403);
    assertThat(taskRow(task(deleted))).containsEntry("status", "Cancelled");
    assertThat(requestStatus(deleted)).isEqualTo("Seen");
    for (var id : List.of(closed, deleted)) {
      assertThat(statusHistory(id)).noneMatch(e -> "Resolved".equals(e.get("newValue")));
    }
  }

  @Test
  @DisplayName("US-33 AC-1 once resolved, a route is refused, a close is allowed and ends the retry, and the team's deletion changes nothing")
  void afterResolve() throws Exception {
    var closed = accepted();
    var kept = accepted();
    for (var id : List.of(closed, kept)) {
      assertThat(resolve(task(id), JWKS.valid(nurse)).statusCode()).isEqualTo(200);
    }

    assertThat(route(closed, security).statusCode()).isEqualTo(409);
    assertThat(close(closed).statusCode()).isEqualTo(200);
    assertThat(requestStatus(closed)).isEqualTo("Closed");
    assertThat(taskRow(task(closed))).containsEntry("status", "Resolved");
    assertThat(statusHistory(closed)).last().satisfies(e -> assertThat(e).containsEntry("oldValue", "Resolved")
        .containsEntry("newValue", "Closed"));
    // A retry once closed no longer answers the description and the point (review of PR #265, privacy)
    var retry = resolve(task(closed), JWKS.valid(nurse));
    assertThat(retry.statusCode()).isEqualTo(409);
    assertThat(JsonPath.<String>read(retry.body(), "$.detail")).isEqualTo("The task is no longer open");
    assertThat(retry.body()).doesNotContain("description", "location");

    localCopies.apply(UUID.randomUUID(), RouteRequestIT.team(nursing, event, "Nursing", Category.Health, true, 2,
        Permission.HELP_REQUESTS_RESPOND));
    var request = jdbc.sql("SELECT status, routed_team_id FROM help_request WHERE id = :id")
        .param("id", UUID.fromString(kept)).query().singleRow();
    assertThat(request).containsEntry("status", "Resolved").containsEntry("routed_team_id", nursing);
    assertThat(taskRow(task(kept))).containsEntry("status", "Resolved");
  }

  @Test
  @DisplayName("US-33 AC-1 a resolve and a close at once: one order wins")
  void atOnce() throws Exception {
    var id = accepted();
    var taskId = task(id);
    var start = new CountDownLatch(1);
    var codes = new ArrayList<Integer>();
    try (var pool = Executors.newFixedThreadPool(2)) {
      var calls = new ArrayList<Future<HttpResponse<String>>>();
      for (Callable<HttpResponse<String>> call : List.<Callable<HttpResponse<String>>>of(
          () -> resolve(taskId, JWKS.valid(nurse)), () -> close(id))) {
        calls.add(pool.submit(() -> {
          start.await(10, TimeUnit.SECONDS);
          return call.call();
        }));
      }
      start.countDown();
      for (var call : calls) {
        codes.add(call.get(20, TimeUnit.SECONDS).statusCode());
      }
    }

    assertThat(requestStatus(id)).isEqualTo("Closed");
    var changes = statusHistory(id).stream().map(e -> e.get("oldValue") + "->" + e.get("newValue")).toList();
    if (codes.get(0) == 200) {
      assertThat(taskRow(taskId)).containsEntry("status", "Resolved");
      assertThat(changes).containsExactly("Submitted->OnTheWay", "OnTheWay->Resolved", "Resolved->Closed");
    } else {
      assertThat(codes.get(0)).isEqualTo(409);
      assertThat(taskRow(taskId)).containsEntry("status", "Cancelled");
      assertThat(changes).containsExactly("Submitted->OnTheWay", "OnTheWay->Closed");
    }
    assertThat(codes.get(1)).isEqualTo(200);
  }

  @Test
  @DisplayName("US-33 AC-1 a member of another team or without HelpRequests.Respond cannot resolve")
  void forbidden() throws Exception {
    var taskId = task(accepted());
    var admin = "admin-" + UUID.randomUUID();
    member(event, admin, Role.EventAdmin);

    for (var user : List.of(participant, operator)) {
      assertThat(resolve(taskId, JWKS.valid(user)).statusCode()).isEqualTo(403);
    }
    var unknown = resolve(UUID.randomUUID().toString(), JWKS.valid(nurse));
    assertThat(unknown.statusCode()).isEqualTo(404);
    var expected = unknown.body().replaceAll(ChangeHistoryIT.INSTANCE, "");
    // D6: the nurse who accepted it, once out of the team, gets the same 404
    var left = "left-" + UUID.randomUUID();
    member(event, left, Role.RegularUser, nursing);
    var leftTask = task(routed());
    assertThat(post(tasks() + "/" + leftTask + "/accept", JWKS.valid(left), "").statusCode()).isEqualTo(200);
    copies.upsertIfNewer(new Membership(event, left, Role.RegularUser, Membership.Status.Active, Set.of(security), 2));
    for (var call : List.of(List.of(guard, taskId), List.of(admin, taskId), List.of(left, leftTask))) {
      var response = resolve(call.get(1), JWKS.valid(call.get(0)));
      assertThat(response.statusCode()).isEqualTo(404);
      assertThat(response.body().replaceAll(ChangeHistoryIT.INSTANCE, "")).isEqualTo(expected);
    }
    assertThat(taskRow(taskId)).containsEntry("status", "Accepted").containsEntry("version", 2L);
    assertThat(taskRow(leftTask)).containsEntry("status", "Accepted").containsEntry("version", 2L);
  }

  @Test
  @DisplayName("US-33 AC-1 another event's member gets 404 without revealing it")
  void notFound() throws Exception {
    var taskId = task(accepted());
    var removed = "removed-" + UUID.randomUUID();
    copies.upsertIfNewer(new Membership(event, removed, Role.RegularUser, Membership.Status.Removed,
        Set.of(nursing), 1));
    var otherEvent = UUID.randomUUID();
    var elsewhere = "elsewhere-" + UUID.randomUUID();
    member(otherEvent, elsewhere, Role.EventAdmin);
    var reference = post("/api/v1/events/" + UUID.randomUUID() + "/field-tasks/" + taskId + "/resolve",
        JWKS.valid(nurse), "");
    assertThat(reference.statusCode()).isEqualTo(404);
    var expected = reference.body().replaceAll(ChangeHistoryIT.INSTANCE, "");

    for (var token : List.of(JWKS.valid("nobody-" + UUID.randomUUID()), JWKS.valid(removed), JWKS.valid(elsewhere),
        JWKS.withoutSubject())) {
      var response = resolve(taskId, token);
      assertThat(response.statusCode()).isEqualTo(404);
      assertThat(response.body().replaceAll(ChangeHistoryIT.INSTANCE, "")).isEqualTo(expected);
    }
    assertThat(taskRow(taskId)).containsEntry("status", "Accepted");
  }

  static Stream<String> badTokens() {
    return ChangeHistoryIT.badTokens();
  }

  @ParameterizedTest
  @MethodSource("badTokens")
  @DisplayName("US-33 AC-1 every bad token gets 401")
  void badToken(String token) throws Exception {
    var taskId = task(accepted());
    assertThat(resolve(taskId, token).statusCode()).isEqualTo(401);
    assertThat(taskRow(taskId)).containsEntry("status", "Accepted");
  }

  @Test
  @DisplayName("US-33 AC-1 a malformed event or task ID is rejected")
  void malformed() throws Exception {
    assertThat(post("/api/v1/events/not-a-uuid/field-tasks/" + UUID.randomUUID() + "/resolve", JWKS.valid(nurse), "")
        .statusCode()).isEqualTo(400);
    assertThat(resolve("not-a-uuid", JWKS.valid(nurse)).statusCode()).isEqualTo(400);
  }
}
