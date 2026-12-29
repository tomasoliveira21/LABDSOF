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
 * US-32: a field-team member accepts a task over HTTP, on the real database: the request on the way for the control
 * room and the participant, one acceptance per task, and the security matrix (spec US-32 §5).
 */
class AcceptFieldTaskIT extends IntegrationTest {

  @Autowired LocalCopyService localCopies;
  @Autowired FieldTasks fieldTasks;

  final UUID event = UUID.randomUUID();
  final UUID controlRoom = UUID.randomUUID();
  final UUID nursing = UUID.randomUUID();
  final UUID security = UUID.randomUUID();
  final String participant = "participant-" + UUID.randomUUID();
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

  /** A request submitted by the participant and routed by the control room to {@code teamId}. */
  String routed(UUID teamId) throws Exception {
    var created = post(requests(), JWKS.valid(participant), submitBody(UUID.randomUUID(), "Friend fainted"));
    assertThat(created.statusCode()).isEqualTo(201);
    String id = JsonPath.read(created.body(), "$.id");
    assertThat(route(id, teamId).statusCode()).isEqualTo(200);
    return id;
  }

  HttpResponse<String> route(String id, UUID teamId) throws Exception {
    return post(requests() + "/" + id + "/route", JWKS.valid(operator), "{\"teamId\":\"" + teamId + "\"}");
  }

  /** The request's live task, or its last one. */
  String task(String requestId) {
    return jdbc.sql("SELECT id::text FROM field_task WHERE help_request_id = :id ORDER BY dispatched_at DESC LIMIT 1")
        .param("id", UUID.fromString(requestId)).query(String.class).single();
  }

  HttpResponse<String> accept(String taskId, String token) throws Exception {
    return post("/api/v1/events/" + event + "/field-tasks/" + taskId + "/accept", token, "");
  }

  Map<String, Object> taskRow(String taskId) {
    return jdbc.sql("SELECT status, accepted_by, updated_at, version FROM field_task WHERE id = :id")
        .param("id", UUID.fromString(taskId)).query().singleRow();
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
  @DisplayName("US-32 AC-1 accepting a task puts the request on the way for the control room and the participant")
  void accepted() throws Exception {
    var id = routed(nursing);
    var taskId = task(id);

    var response = accept(taskId, JWKS.named(nurse, "Inês Lopes"));

    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    Map<String, Object> body = JsonPath.read(response.body(), "$");
    assertThat(body).containsEntry("id", taskId).containsEntry("purpose", "Assist")
        .containsEntry("status", "Accepted").containsEntry("teamId", nursing.toString())
        .containsEntry("acceptedBy", nurse);
    // No triage ran, so no category; the rest of the target is US-31's
    assertThat(JsonPath.<Map<String, Object>>read(response.body(), "$.target")).containsOnlyKeys("kind", "id",
        "category", "location", "description").containsEntry("kind", "HelpRequest").containsEntry("id", id)
        .containsEntry("category", null).containsEntry("description", "Friend fainted")
        .containsKey("location");
    // #251: marked on the map, so the source is Map and there is no accuracy
    assertThat(JsonPath.<Map<String, Object>>read(response.body(), "$.target.location"))
        .containsAllEntriesOf(Map.of("mapVersion", 3, "x", 0.42, "y", 0.77, "source", "Map"))
        .containsEntry("accuracyMetres", null);
    var row = taskRow(taskId);
    assertThat(row).containsEntry("status", "Accepted").containsEntry("accepted_by", nurse)
        .containsEntry("version", 2L);
    assertThat(Instant.parse((String) body.get("updatedAt")))
        .isEqualTo(((java.sql.Timestamp) row.get("updated_at")).toInstant());

    assertThat(status(id, JWKS.valid(operator), "")).isEqualTo("OnTheWay");
    assertThat(status(id, JWKS.valid(participant), "?mine=true")).isEqualTo("OnTheWay");
    assertThat(statusHistory(id)).singleElement().satisfies(entry -> assertThat(entry)
        .containsEntry("oldValue", "Submitted").containsEntry("newValue", "OnTheWay")
        .containsEntry("actorUserId", nurse).containsEntry("actorName", "Inês Lopes"));
    var list = get("/api/v1/events/" + event + "/field-tasks", JWKS.valid(medic));
    assertThat(JsonPath.<List<String>>read(list.body(), "$.items[*].acceptedBy")).containsExactly(nurse);
  }

  @Test
  @DisplayName("US-32 AC-1 a retry of my own accept answers the same task")
  void retry() throws Exception {
    var id = routed(nursing);
    var taskId = task(id);
    var first = accept(taskId, JWKS.valid(nurse));

    var again = accept(taskId, JWKS.valid(nurse));

    assertThat(again.statusCode()).isEqualTo(200);
    assertThat(again.body()).isEqualTo(first.body());
    assertThat(taskRow(taskId)).containsEntry("version", 2L);
    assertThat(statusHistory(id)).hasSize(1);
  }

  @Test
  @DisplayName("US-32 AC-2 a second member gets 409 and sees who accepted")
  void taken() throws Exception {
    var id = routed(nursing);
    var taskId = task(id);
    assertThat(accept(taskId, JWKS.valid(nurse)).statusCode()).isEqualTo(200);

    var second = accept(taskId, JWKS.valid(medic));

    assertThat(second.statusCode()).isEqualTo(409);
    assertThat(JsonPath.<String>read(second.body(), "$.detail")).isEqualTo("Another member already accepted this task");
    var list = get("/api/v1/events/" + event + "/field-tasks", JWKS.valid(medic));
    assertThat(JsonPath.<List<String>>read(list.body(), "$.items[*].acceptedBy")).containsExactly(nurse);
    assertThat(taskRow(taskId)).containsEntry("accepted_by", nurse).containsEntry("version", 2L);
    assertThat(statusHistory(id)).hasSize(1);
  }

  @Test
  @DisplayName("US-32 AC-2 two members accepting at once: exactly one wins")
  void atOnce() throws Exception {
    var id = routed(nursing);
    var taskId = task(id);
    var start = new CountDownLatch(1);
    var codes = new ArrayList<Integer>();
    try (var pool = Executors.newFixedThreadPool(2)) {
      var calls = new ArrayList<Future<HttpResponse<String>>>();
      for (var user : List.of(nurse, medic)) {
        calls.add(pool.submit(() -> {
          start.await(10, TimeUnit.SECONDS);
          return accept(taskId, JWKS.valid(user));
        }));
      }
      start.countDown();
      for (var call : calls) {
        codes.add(call.get(20, TimeUnit.SECONDS).statusCode());
      }
    }

    assertThat(codes).containsExactlyInAnyOrder(200, 409);
    var winner = codes.get(0) == 200 ? nurse : medic;
    assertThat(taskRow(taskId)).containsEntry("accepted_by", winner).containsEntry("version", 2L);
    assertThat(statusHistory(id)).singleElement().satisfies(e -> assertThat(e).containsEntry("actorUserId", winner));
  }

  @Test
  @DisplayName("US-32 AC-2 a task routed away or closed cannot be accepted")
  void ended() throws Exception {
    var away = routed(nursing);
    var awayTask = task(away);
    assertThat(route(away, security).statusCode()).isEqualTo(200);
    var closed = routed(nursing);
    var closedTask = task(closed);
    assertThat(post(requests() + "/" + closed + "/close", JWKS.valid(operator), "").statusCode()).isEqualTo(200);

    for (var taskId : List.of(awayTask, closedTask)) {
      var response = accept(taskId, JWKS.valid(nurse));
      assertThat(response.statusCode()).isEqualTo(409);
      assertThat(JsonPath.<String>read(response.body(), "$.detail")).isEqualTo("The task is no longer open");
      assertThat(taskRow(taskId)).containsEntry("status", "Cancelled").containsEntry("accepted_by", null);
    }
    assertThat(status(away, JWKS.valid(operator), "")).isEqualTo("Submitted");
    // The adapter never overwrites a task that is not Open, whoever calls it (D4)
    assertThatThrownBy(() -> fieldTasks.accept(event, UUID.fromString(awayTask), nurse, Instant.now()))
        .isInstanceOf(IllegalStateException.class);
    // Nor a task of another purpose (US-52), which the team's list and the accept never show (G8 review)
    var verify = UUID.randomUUID();
    var report = UUID.randomUUID();
    jdbc.sql("""
        INSERT INTO community_report (id, event_id, reporter_id, client_request_id, type, map_version, x, y, status,
            submitted_at, updated_at)
        VALUES (:id, :event, :reporter, :id, 'Hazard', 3, 0.5, 0.5, 'Pending', now(), now())
        """).param("id", report).param("event", event).param("reporter", participant).update();
    jdbc.sql("""
        INSERT INTO field_task (id, event_id, report_id, team_id, purpose, status, dispatched_at, updated_at,
            version)
        VALUES (:id, :event, :report, :team, 'Verify', 'Open', now(), now(), 1)
        """).param("id", verify).param("event", event).param("report", report)
        .param("team", nursing).update();
    assertThat(accept(verify.toString(), JWKS.valid(nurse)).statusCode()).isEqualTo(404);
    assertThatThrownBy(() -> fieldTasks.accept(event, verify, nurse, Instant.now()))
        .isInstanceOf(IllegalStateException.class);
    assertThat(taskRow(verify.toString())).containsEntry("status", "Open");
  }

  @Test
  @DisplayName("US-32 AC-2 once accepted, a route is refused and a close or the team's deletion ends the task")
  void afterAccept() throws Exception {
    var closed = routed(nursing);
    var deleted = routed(nursing);
    for (var id : List.of(closed, deleted)) {
      assertThat(accept(task(id), JWKS.valid(nurse)).statusCode()).isEqualTo(200);
    }

    assertThat(route(closed, security).statusCode()).isEqualTo(409);
    assertThat(post(requests() + "/" + closed + "/close", JWKS.valid(operator), "").statusCode()).isEqualTo(200);
    assertThat(taskRow(task(closed))).containsEntry("status", "Cancelled");

    localCopies.apply(UUID.randomUUID(), RouteRequestIT.team(nursing, event, "Nursing", Category.Health, true, 2,
        Permission.HELP_REQUESTS_RESPOND));
    assertThat(taskRow(task(deleted))).containsEntry("status", "Cancelled");
    var request = jdbc.sql("SELECT status, routed_team_id FROM help_request WHERE id = :id")
        .param("id", UUID.fromString(deleted)).query().singleRow();
    assertThat(request).containsEntry("status", "Seen").containsEntry("routed_team_id", null);
  }

  @Test
  @DisplayName("US-32 AC-2 a member of another team or without HelpRequests.Respond cannot accept")
  void forbidden() throws Exception {
    var taskId = task(routed(nursing));
    var admin = "admin-" + UUID.randomUUID();
    member(event, admin, Role.EventAdmin);

    for (var user : List.of(participant, operator)) {
      assertThat(accept(taskId, JWKS.valid(user)).statusCode()).isEqualTo(403);
    }
    var unknown = accept(UUID.randomUUID().toString(), JWKS.valid(nurse));
    assertThat(unknown.statusCode()).isEqualTo(404);
    var expected = unknown.body().replaceAll(ChangeHistoryIT.INSTANCE, "");
    for (var user : List.of(guard, admin)) {
      var response = accept(taskId, JWKS.valid(user));
      assertThat(response.statusCode()).isEqualTo(404);
      assertThat(response.body().replaceAll(ChangeHistoryIT.INSTANCE, "")).isEqualTo(expected);
    }
    assertThat(taskRow(taskId)).containsEntry("status", "Open").containsEntry("version", 1L);
  }

  @Test
  @DisplayName("US-32 AC-2 another event's member gets 404 without revealing it")
  void notFound() throws Exception {
    var taskId = task(routed(nursing));
    var removed = "removed-" + UUID.randomUUID();
    copies.upsertIfNewer(new Membership(event, removed, Role.RegularUser, Membership.Status.Removed,
        Set.of(nursing), 1));
    var otherEvent = UUID.randomUUID();
    var elsewhere = "elsewhere-" + UUID.randomUUID();
    member(otherEvent, elsewhere, Role.EventAdmin);
    var reference = post("/api/v1/events/" + UUID.randomUUID() + "/field-tasks/" + taskId + "/accept",
        JWKS.valid(nurse), "");
    assertThat(reference.statusCode()).isEqualTo(404);
    var expected = reference.body().replaceAll(ChangeHistoryIT.INSTANCE, "");

    for (var token : List.of(JWKS.valid("nobody-" + UUID.randomUUID()), JWKS.valid(removed), JWKS.valid(elsewhere),
        JWKS.withoutSubject())) {
      var response = accept(taskId, token);
      assertThat(response.statusCode()).isEqualTo(404);
      assertThat(response.body().replaceAll(ChangeHistoryIT.INSTANCE, "")).isEqualTo(expected);
    }
    assertThat(taskRow(taskId)).containsEntry("status", "Open");
  }

  static Stream<String> badTokens() {
    return ChangeHistoryIT.badTokens();
  }

  @ParameterizedTest
  @MethodSource("badTokens")
  @DisplayName("US-32 AC-2 every bad token gets 401")
  void badToken(String token) throws Exception {
    var taskId = task(routed(nursing));
    assertThat(accept(taskId, token).statusCode()).isEqualTo(401);
    assertThat(taskRow(taskId)).containsEntry("status", "Open");
  }

  @Test
  @DisplayName("US-32 AC-2 a malformed event or task ID is rejected")
  void malformed() throws Exception {
    assertThat(post("/api/v1/events/not-a-uuid/field-tasks/" + UUID.randomUUID() + "/accept", JWKS.valid(nurse), "")
        .statusCode()).isEqualTo(400);
    assertThat(accept("not-a-uuid", JWKS.valid(nurse)).statusCode()).isEqualTo(400);
  }
}
