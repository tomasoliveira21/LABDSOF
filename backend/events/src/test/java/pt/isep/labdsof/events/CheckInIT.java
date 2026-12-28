package pt.isep.labdsof.events;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import pt.isep.labdsof.events.application.AccountDeletionService;
import pt.isep.labdsof.events.domain.AccountDeletion;
import pt.isep.labdsof.events.domain.Membership.Role;
import pt.isep.labdsof.events.domain.Membership.Status;

class CheckInIT extends IntegrationTest {
  @Autowired AccountDeletionService deletion;
  private final UUID user = UUID.randomUUID();
  private final UUID admin = UUID.randomUUID();

  private UUID event() {
    var id = insertEvent("Published", null, UUID.randomUUID().toString());
    jdbc.sql("UPDATE event SET start_date = current_date - 2, end_date = current_date + 2 WHERE event_id = ?")
        .param(id).update();
    member(id, user, Role.RegularUser, Status.Active, 1);
    member(id, admin, Role.EventAdmin, Status.Active, 1);
    return id;
  }

  private String path(UUID event) {
    return "/api/v1/events/" + event + "/check-ins/";
  }

  private String token(UUID id) {
    return JWKS.valid(id.toString());
  }

  private String code(UUID event) {
    var response = new ApiClient(port).get(path(event) + "venue-code", token(admin));
    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.headers().firstValue("Cache-Control")).hasValueSatisfying(value ->
        assertThat(value).contains("no-store"));
    return ApiClient.json(response).get("venueCode").toString();
  }

  private HttpResponse<String> scan(UUID event, String code) {
    return scanAs(user, event, code);
  }

  private HttpResponse<String> scanAs(UUID account, UUID event, String code) {
    return new ApiClient(port).send("POST", path(event) + "me", "Bearer " + token(account),
        "{\"venueCode\":\"" + code + "\"}");
  }

  private int count(UUID event) {
    return jdbc.sql("SELECT count(*) FROM attendance_check_in WHERE event_id = ? AND user_id = ?")
        .params(event, user).query(Integer.class).single();
  }

  @Test
  @ExtendWith(OutputCaptureExtension.class)
  @DisplayName("US-58 AC-1 the logged-in member checks in with the venue QR, independently of the invitation")
  void checkIn(CapturedOutput output) {
    var event = event();
    var code = code(event);
    assertThat(code(event)).isEqualTo(code);
    var api = new ApiClient(port);
    var details = api.get("/api/v1/events/" + event, token(user));
    assertThat(details.body()).doesNotContain(code);
    assertThat(count(event)).isZero();
    var correlation = UUID.randomUUID().toString();
    var result = api.send("POST", path(event) + "me", "Bearer " + token(user),
        "{\"venueCode\":\"" + code + "\"}", "X-Correlation-Id", correlation);
    assertThat(result.statusCode()).isEqualTo(204);
    assertThat(count(event)).isOne();
    assertThat(jdbc.sql("SELECT correlation_id FROM outbox WHERE type = 'CheckInRecorded' AND body->>'eventId' = ?")
        .param(event.toString()).query(String.class).single()).isEqualTo(correlation);
    assertThat(logLines(output)).anySatisfy(line -> assertThat(line)
        .containsEntry("correlationId", correlation).containsEntry("userId", user.toString())
        .containsEntry("eventId", event.toString()).containsEntry("recorded", true)
        .containsEntry("outcome", "RECORDED"));
    assertThat(output.getOut()).doesNotContain(code);
  }

  @Test
  @ExtendWith(OutputCaptureExtension.class)
  @DisplayName("US-58 AC-2 parallel scans and retries create one attendance and one message per event")
  void repeat(CapturedOutput output) throws Exception {
    var event = event();
    var code = code(event);
    try (var pool = Executors.newFixedThreadPool(2)) {
      var first = pool.submit(() -> scan(event, code));
      var second = pool.submit(() -> scan(event, code));
      assertThat(first.get().statusCode()).isEqualTo(204);
      assertThat(second.get().statusCode()).isEqualTo(204);
    }
    var sql = "SELECT checked_in_at FROM attendance_check_in WHERE event_id = ? AND user_id = ?";
    var at = jdbc.sql(sql).params(event, user).query(java.time.OffsetDateTime.class).single();
    assertThat(scan(event, code).statusCode()).isEqualTo(204);
    jdbc.sql("UPDATE event SET status = 'Closed' WHERE event_id = ?").param(event).update();
    assertThat(scan(event, code).statusCode()).isEqualTo(204);
    ApiClient.assertProblem(scan(event, UUID.randomUUID().toString()), 403);
    for (var outcome : List.of("REPEAT", "REPEAT_OUTSIDE_WINDOW")) {
      assertThat(logLines(output)).anySatisfy(line -> assertThat(line)
          .containsEntry("eventId", event.toString()).containsEntry("recorded", false)
          .containsEntry("outcome", outcome));
    }
    assertThat(jdbc.sql(sql).params(event, user).query(java.time.OffsetDateTime.class).single()).isEqualTo(at);
    assertThat(jdbc.sql("SELECT count(*) FROM outbox WHERE type = 'CheckInRecorded' AND body->>'eventId' = ?")
        .param(event.toString()).query(Integer.class).single()).isOne();
  }

  @Test
  @DisplayName("US-09 and US-58 suspension hides existing attendance from participants until reactivation")
  void suspended() {
    var event = event();
    var code = code(event);
    assertThat(scan(event, code).statusCode()).isEqualTo(204);
    assertThat(scanAs(admin, event, code).statusCode()).isEqualTo(204);

    jdbc.sql("UPDATE event SET previous_status = status, status = 'Suspended' WHERE event_id = ?")
        .param(event).update();
    ApiClient.assertProblem(scan(event, code), 404);
    assertThat(scanAs(admin, event, code).statusCode()).isEqualTo(204);
    assertThat(messages(admin)).isOne();

    jdbc.sql("UPDATE event SET status = previous_status, previous_status = NULL WHERE event_id = ?")
        .param(event).update();
    assertThat(scan(event, code).statusCode()).isEqualTo(204);
    assertThat(count(event)).isOne();
    assertThat(messages(user)).isOne();
  }

  private int messages(UUID account) {
    return jdbc.sql("SELECT count(*) FROM outbox WHERE type = 'CheckInRecorded' AND body->'payload'->>'userId' = ?")
        .param(account.toString()).query(Integer.class).single();
  }

  @Test
  void deletionErasesPublishedAndPendingCheckInsAcrossEventsForThisUserOnly() {
    var event = event();
    var code = code(event);
    assertThat(scan(event, code).statusCode()).isEqualTo(204);
    jdbc.sql("UPDATE outbox SET published_at = now() WHERE type = 'CheckInRecorded' AND body->>'eventId' = ?")
        .param(event.toString()).update();
    var other = event();
    assertThat(scan(other, code(other)).statusCode()).isEqualTo(204);
    assertThat(scanAs(admin, event, code).statusCode()).isEqualTo(204);
    assertThat(messages(user)).isEqualTo(2);
    assertThat(count(other)).isOne();
    deletion.apply(UUID.randomUUID(), new AccountDeletion(user, Instant.now(), 2));
    assertThat(count(event)).isZero();
    assertThat(count(other)).isZero();
    assertThat(messages(user)).isZero();
    assertThat(messages(admin)).isOne();
  }

  @Test
  @DisplayName("US-58 AC-3 before, after or closed, the event still opens without attendance")
  void outside() {
    var event = event();
    var code = code(event);
    for (int days : List.of(-5, 5, 0)) {
      jdbc.sql("UPDATE event SET start_date = current_date + ?, end_date = current_date + ?, status = ? WHERE event_id = ?")
          .params(days, days, days == 0 ? "Closed" : "Published", event).update();
      ApiClient.assertProblem(scan(event, code), 422);
      assertThat(new ApiClient(port).get("/api/v1/events/" + event, token(user)).statusCode()).isEqualTo(200);
      assertThat(count(event)).isZero();
    }
    ApiClient.assertProblem(new ApiClient(port).get(path(event) + "venue-code", token(admin)), 409);
  }

  @Test
  void accessAndInput() {
    var api = new ApiClient(port);
    var event = event();
    var invitation = jdbc.sql("SELECT join_code FROM event WHERE event_id = ?").param(event).query(String.class).single();
    ApiClient.assertProblem(api.get(path(event) + "venue-code", token(user)), 403);
    ApiClient.assertProblem(scan(event, invitation), 403);
    ApiClient.assertProblem(scan(event, code(event())), 403);
    ApiClient.assertProblem(scan(UUID.randomUUID(), code(event)), 404);
    for (var body : List.of("{}", "{\"venueCode\":null}", "{\"venueCode\":\"invalid\"}",
        "{\"venueCode\":\"" + code(event) + "\",\"userId\":\"" + admin + "\"}")) {
      ApiClient.assertProblem(api.send("POST", path(event) + "me", "Bearer " + token(user), body), 400);
    }
    member(event, user, Role.RegularUser, Status.Removed, 2);
    ApiClient.assertProblem(scan(event, code(event)), 404);
    assertThat(count(event)).isZero();
  }
}
