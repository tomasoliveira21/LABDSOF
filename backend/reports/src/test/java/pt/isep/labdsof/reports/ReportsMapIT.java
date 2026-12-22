package pt.isep.labdsof.reports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.jayway.jsonpath.JsonPath;
import java.net.http.HttpResponse;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import pt.isep.labdsof.reports.application.ReportService;
import pt.isep.labdsof.reports.domain.EventState;
import pt.isep.labdsof.reports.domain.Membership.Role;
import pt.isep.labdsof.reports.domain.Permission;
import pt.isep.labdsof.reports.domain.Team;

/**
 * US-49 (#107): the confirmed reports on every member's map, and their expiry, over HTTP on the real database and
 * broker (spec US-49 §5). Every test uses its own event and accounts.
 */
class ReportsMapIT extends IntegrationTest {

  @Autowired ReportService service;
  @Autowired DataSource dataSource;

  final UUID event = UUID.randomUUID();
  final UUID security = UUID.randomUUID();
  final String rita = "participant-" + UUID.randomUUID();
  final String rui = "participant-" + UUID.randomUUID();
  final String guard = "security-" + UUID.randomUUID();
  final String admin = "admin-" + UUID.randomUUID();

  @BeforeEach
  void event() {
    copies.upsertIfNewer(new EventState(event, EventState.Status.Published, 1));
    copies.upsertIfNewer(new Team(security, event, "Security", List.of(new Team.TeamPermission(
        Permission.REPORTS_REVIEW, Set.of("QueueAtEntrance")) ), Set.of(), false, 1));
    member(event, rita, Role.RegularUser);
    member(event, rui, Role.RegularUser);
    member(event, guard, Role.RegularUser, security);
    member(event, admin, Role.EventAdmin);
  }

  static String reports(UUID eventId) {
    return "/api/v1/events/" + eventId + "/reports";
  }

  String report(UUID eventId, String user, String type) throws Exception {
    var created = post(reports(eventId), JWKS.valid(user), """
        {"type":"%s","location":{"mapVersion":3,"x":0.42,"y":0.77},"clientRequestId":"%s"}
        """.formatted(type, UUID.randomUUID()));
    assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
    return JsonPath.read(created.body(), "$.id");
  }

  HttpResponse<String> act(String user, String id, String action) throws Exception {
    return post(reports(event) + "/" + id + "/" + action, JWKS.valid(user), "");
  }

  /** A report of rita's, confirmed by the EventAdmin. */
  String confirmed(String type) throws Exception {
    var id = report(event, rita, type);
    assertThat(act(admin, id, "confirm").statusCode()).isEqualTo(200);
    return id;
  }

  List<Map<String, Object>> list(String user, Instant since) throws Exception {
    var list = get(reports(event) + (since == null ? "" : "?updatedSince=" + since), JWKS.valid(user));
    assertThat(list.statusCode()).as(list.body()).isEqualTo(200);
    return JsonPath.read(list.body(), "$.items");
  }

  List<String> ids(String user, Instant since) throws Exception {
    return list(user, since).stream().map(item -> (String) item.get("id")).toList();
  }

  Map<String, Object> row(String id) {
    return jdbc.sql("SELECT status, updated_at, version FROM community_report WHERE id = :id")
        .param("id", UUID.fromString(id)).query().singleRow();
  }

  void set(String id, String column, Object value) {
    jdbc.sql("UPDATE community_report SET " + column + " = :value WHERE id = :id").param("value", value)
        .param("id", UUID.fromString(id)).update();
  }

  /** The report's time is up. */
  void due(String id) {
    set(id, "expires_at", Timestamp.from(Instant.now().minusSeconds(1)));
  }

  /** Who changed the report, under which name and to what, oldest first. */
  List<String> changes(String id) {
    return jdbc.sql("SELECT '[' || actor_user_id || '] ' || coalesce(actor_name, '-') || ' ' || old_status || ' '"
        + " || new_status FROM community_report_change WHERE report_id = :id AND event_id = :event ORDER BY id")
        .param("id", UUID.fromString(id)).param("event", event).query(String.class).list();
  }

  List<String> outbox(String id) {
    return jdbc.sql("SELECT type FROM outbox WHERE body->'payload'->>'reportId' = :id ORDER BY id").param("id", id)
        .query(String.class).list();
  }

  @Test
  @DisplayName("US-49 AC-1 a confirmed report reaches every member's list without the reporter")
  void everyone() throws Exception {
    var id = confirmed("CrowdedArea");
    var other = "participant-" + UUID.randomUUID();
    member(event, other, Role.RegularUser);

    for (var user : List.of(rita, rui, guard, admin, other)) {
      var answer = get(reports(event), JWKS.valid(user));
      assertThat(answer.statusCode()).isEqualTo(200);
      assertThat(JsonPath.<List<String>>read(answer.body(), "$.items[*].id")).as(user).containsExactly(id);
      // Its type, point and times, and nothing about who made it (US-47 D4)
      assertThat(JsonPath.<Map<String, Object>>read(answer.body(), "$.items[0]")).containsOnlyKeys("id", "type",
          "location", "status", "submittedAt", "updatedAt", "expiresAt").containsEntry("type", "CrowdedArea")
          .containsEntry("status", "Confirmed");
      assertThat(answer.body()).doesNotContain(rita).doesNotContain(admin);
    }
  }

  @Test
  @DisplayName("US-49 AC-1 a participant gets no report that is not confirmed")
  void onlyConfirmed() throws Exception {
    var pending = report(event, rita, "QueueAtEntrance");
    var rejected = report(event, rita, "QueueAtEntrance");
    assertThat(act(guard, rejected, "reject").statusCode()).isEqualTo(200);
    var unconfirmed = confirmed("QueueAtEntrance");
    assertThat(act(guard, unconfirmed, "unconfirm").statusCode()).isEqualTo(200);
    var expired = confirmed("QueueAtEntrance");
    set(expired, "status", "Expired");

    assertThat(list(rui, null)).isEmpty();
    assertThat(list(rui, Instant.now().minusSeconds(60))).isEmpty();
    assertThat(ids(rita, null)).containsExactlyInAnyOrder(pending, rejected, unconfirmed, expired);
  }

  @Test
  @DisplayName("US-49 AC-1 another event's confirmed reports are never listed")
  void otherEvent() throws Exception {
    var id = confirmed("Hazard");
    var otherEvent = UUID.randomUUID();
    copies.upsertIfNewer(new EventState(otherEvent, EventState.Status.Published, 1));
    var stranger = "participant-" + UUID.randomUUID();
    member(otherEvent, stranger, Role.EventAdmin);
    var theirs = report(otherEvent, stranger, "Hazard");

    var own = get(reports(otherEvent), JWKS.valid(stranger));
    assertThat(JsonPath.<List<String>>read(own.body(), "$.items[*].id")).containsExactly(theirs);
    var refused = get(reports(event), JWKS.valid(stranger));
    assertThat(refused.statusCode()).isEqualTo(404);
    assertThat(refused.body()).doesNotContain(id);
    assertThat(get(reports(event), JWKS.valid("participant-" + UUID.randomUUID())).statusCode()).isEqualTo(404);
  }

  @Test
  @DisplayName("US-49 AC-2 a confirmed report leaves the map at its expiry")
  void leavesAtExpiry() throws Exception {
    var queue = confirmed("QueueAtEntrance");
    var hazard = confirmed("Hazard");
    assertThat(ids(rui, null)).containsExactlyInAnyOrder(queue, hazard);

    due(queue);
    // Gone before the job runs: the list reads the time itself (D1)
    assertThat(ids(rui, null)).containsExactly(hazard);
    assertThat(row(queue)).containsEntry("status", "Confirmed");
  }

  @Test
  @DisplayName("US-49 AC-2 before the job, the reporter and a polling reviewer get the report as Expired")
  void expiredBeforeTheJob() throws Exception {
    var since = Instant.now().minusSeconds(60);
    var id = confirmed("QueueAtEntrance");
    due(id);

    for (var items : List.of(list(rita, null), list(guard, since))) {
      assertThat(items).singleElement().satisfies(item -> assertThat(item).containsEntry("id", id)
          .containsEntry("status", "Expired"));
    }
    assertThat(row(id)).containsEntry("status", "Confirmed");
  }

  @Test
  @DisplayName("US-49 AC-2 confirming again after the job answers 200 and publishes nothing more")
  void repeatedConfirmAfterTheJob() throws Exception {
    var id = confirmed("QueueAtEntrance");
    due(id);
    service.expireDue();

    for (var reviewer : List.of(admin, guard)) {
      var retry = act(reviewer, id, "confirm");
      assertThat(retry.statusCode()).as(retry.body()).isEqualTo(200);
      assertThat(JsonPath.<String>read(retry.body(), "$.status")).isEqualTo("Expired");
    }
    assertThat(changes(id)).hasSize(2);
    assertThat(outbox(id)).containsExactly("ReportConfirmed");
  }

  @Test
  @DisplayName("US-49 AC-2 the job stores Expired with one change by the system and publishes nothing")
  void job() throws Exception {
    var confirmed = confirmed("QueueAtEntrance");
    var pending = report(event, rita, "QueueAtEntrance");
    var notDue = confirmed("QueueAtEntrance");
    var hazard = confirmed("Hazard");
    var rejected = report(event, rita, "QueueAtEntrance");
    assertThat(act(guard, rejected, "reject").statusCode()).isEqualTo(200);
    for (var id : List.of(confirmed, pending, rejected)) {
      due(id);
    }
    var before = Instant.now();

    assertThat(service.expireDue()).isGreaterThanOrEqualTo(2);

    for (var id : List.of(confirmed, pending)) {
      var row = row(id);
      assertThat(row).containsEntry("status", "Expired");
      assertThat(((Timestamp) row.get("updated_at")).toInstant()).isAfterOrEqualTo(before.minusMillis(1));
    }
    assertThat(row(confirmed)).containsEntry("version", 3L);
    assertThat(row(pending)).containsEntry("version", 2L);
    assertThat(changes(confirmed)).containsExactly("[" + admin + "] - Pending Confirmed", "[] - Confirmed Expired");
    assertThat(changes(pending)).containsExactly("[] - Pending Expired");
    for (var id : List.of(notDue, hazard)) {
      assertThat(row(id)).containsEntry("status", "Confirmed");
    }
    assertThat(row(rejected)).containsEntry("status", "Rejected");
    assertThat(outbox(confirmed)).containsExactly("ReportConfirmed");

    // Again: nothing left to change
    service.expireDue();
    assertThat(row(confirmed)).containsEntry("version", 3L);
    assertThat(changes(confirmed)).hasSize(2);
  }

  @Test
  @DisplayName("US-49 AC-2 the scheduled job expires a due report")
  void scheduled() throws Exception {
    var id = confirmed("QueueAtEntrance");
    due(id);
    try (var reports = Infrastructure.startReports(Map.of("farol.reports.expiry-interval", "200ms"))) {
      assertThat(reports.isRunning()).isTrue();
      await().atMost(Duration.ofSeconds(20)).until(() -> "Expired".equals(row(id).get("status")));
    }
  }

  @Test
  @DisplayName("US-49 AC-2 the job skips a report a reviewer has locked")
  void skipsLocked() throws Exception {
    var id = confirmed("QueueAtEntrance");
    due(id);
    try (var connection = dataSource.getConnection()) {
      connection.setAutoCommit(false);
      try (var lock = connection.prepareStatement("SELECT 1 FROM community_report WHERE id = ? FOR UPDATE")) {
        lock.setObject(1, UUID.fromString(id));
        lock.executeQuery().close();
      }
      // A reviewer's decision holds the row: the job does not wait for it. On another thread, so a job that waits
      // fails the test instead of hanging the build: the rollback below frees it (review G8)
      var executor = Executors.newSingleThreadExecutor();
      try {
        executor.submit(service::expireDue).get(5, TimeUnit.SECONDS);
        assertThat(row(id)).containsEntry("status", "Confirmed");
      } finally {
        connection.rollback();
        executor.shutdown();
      }
    }
    service.expireDue();
    assertThat(row(id)).containsEntry("status", "Expired");
  }

  @Test
  @DisplayName("US-49 AC-2 an expired report leaves the lists and its reporter sees it Expired")
  void expiredInTheLists() throws Exception {
    var id = confirmed("QueueAtEntrance");
    var since = Instant.now().minusSeconds(1);
    due(id);
    service.expireDue();

    assertThat(list(rita, null)).singleElement().satisfies(item -> assertThat(item)
        .containsEntry("id", id).containsEntry("status", "Expired"));
    // The reviewers get it once more, so their page drops it; nobody else ever (D5)
    assertThat(list(guard, since)).singleElement().satisfies(item -> assertThat(item).containsEntry("status",
        "Expired"));
    assertThat(list(guard, null)).isEmpty();
    assertThat(list(rui, since)).isEmpty();
    assertThat(list(rui, null)).isEmpty();
  }

  @Test
  @DisplayName("US-49 AC-2 an expired report that was confirmed is unconfirmed and published")
  void unconfirmExpired() throws Exception {
    var id = confirmed("QueueAtEntrance");
    var never = report(event, rita, "QueueAtEntrance");
    due(id);
    due(never);
    service.expireDue();

    var answer = act(guard, id, "unconfirm");
    assertThat(answer.statusCode()).as(answer.body()).isEqualTo(200);
    assertThat(JsonPath.<String>read(answer.body(), "$.status")).isEqualTo("Unconfirmed");
    assertThat(outbox(id)).containsExactly("ReportConfirmed", "ReportUnconfirmed");
    assertThat(changes(id)).last().asString().endsWith("Expired Unconfirmed");

    var refused = act(guard, never, "unconfirm");
    assertThat(refused.statusCode()).isEqualTo(409);
    assertThat(JsonPath.<String>read(refused.body(), "$.detail")).isEqualTo("The report is already Expired");
    assertThat(outbox(never)).isEmpty();
  }
}
