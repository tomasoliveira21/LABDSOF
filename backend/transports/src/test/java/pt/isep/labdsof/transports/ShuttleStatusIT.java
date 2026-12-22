package pt.isep.labdsof.transports;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import pt.isep.labdsof.transports.domain.EventCopy;
import pt.isep.labdsof.transports.domain.EventStatus;
import pt.isep.labdsof.transports.domain.Membership;
import pt.isep.labdsof.transports.domain.Membership.Role;
import pt.isep.labdsof.transports.domain.Membership.Status;
import pt.isep.labdsof.transports.domain.Permission;
import pt.isep.labdsof.transports.domain.Team;

/** Spec US-38 AC-1 to AC-4, D2 to D7: marking a shuttle delayed or cancelled through the API. */
@ExtendWith(OutputCaptureExtension.class)
class ShuttleStatusIT extends IntegrationTest {

  private static final String SHUTTLE = """
      {"mode":"Shuttle","name":"Shuttle Trindade","departures":[\
      {"destination":"Trindade","scheduledAt":"2027-05-08T23:00:00Z"},\
      {"destination":"Boavista","scheduledAt":"2027-05-08T23:30:00Z"}]}""";

  private UUID event(EventStatus status) {
    var eventId = UUID.randomUUID();
    copies.upsertIfNewer(new EventCopy(eventId, status, 1));
    return eventId;
  }

  private UUID member(UUID eventId, Role role, Status status, UUID... teams) {
    var userId = UUID.randomUUID();
    copies.upsertIfNewer(new Membership(eventId, userId, role, status, Set.of(teams), 1));
    return userId;
  }

  private UUID team(UUID eventId, boolean deleted, Permission... permissions) {
    var teamId = UUID.randomUUID();
    copies.upsertIfNewer(new Team(teamId, eventId, Set.of(permissions), deleted, 1));
    return teamId;
  }

  private HttpResponse<String> post(String path, UUID userId, String body, String... headers) {
    var all = new String[headers.length + (body == null ? 0 : 2)];
    if (body != null) {
      all[0] = "Content-Type";
      all[1] = "application/json";
    }
    System.arraycopy(headers, 0, all, all.length - headers.length, headers.length);
    return new ApiClient(port).send("POST", path, "Bearer " + JWKS.valid(userId.toString()), body, all);
  }

  private UUID shuttle(UUID eventId, UUID userId) {
    var created = post("/api/v1/events/" + eventId + "/transport-options", userId, SHUTTLE);
    assertThat(created.statusCode()).isEqualTo(201);
    return UUID.fromString((String) ApiClient.json(created).get("optionId"));
  }

  private HttpResponse<String> delay(UUID eventId, UUID userId, UUID optionId, String body, String... headers) {
    return post("/api/v1/events/" + eventId + "/transport-options/" + optionId + "/delay", userId, body, headers);
  }

  private HttpResponse<String> cancel(UUID eventId, UUID userId, UUID optionId, String... headers) {
    return post("/api/v1/events/" + eventId + "/transport-options/" + optionId + "/cancel", userId, null, headers);
  }

  private static String detail(HttpResponse<String> response) {
    return (String) ApiClient.json(response).get("detail");
  }

  private static Map<String, Object> problem(HttpResponse<String> response) {
    var body = new HashMap<>(ApiClient.json(response));
    body.remove("instance");
    return body;
  }

  @SuppressWarnings("unchecked")
  private static List<Map<String, Object>> departures(HttpResponse<String> response) {
    return (List<Map<String, Object>>) ApiClient.json(response).get("departures");
  }

  @Test
  @DisplayName("US-38 AC-1 a delay is stored with its time and moves every departure's expected time")
  void delayed() {
    var eventId = event(EventStatus.Published);
    var admin = member(eventId, Role.EventAdmin, Status.Active);
    var optionId = shuttle(eventId, admin);

    var response = delay(eventId, admin, optionId, "{\"delayMinutes\":15,\"note\":\"driver on the way\"}");

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(ApiClient.json(response)).containsEntry("status", "Delayed").containsEntry("delayMinutes", 15)
        .containsEntry("note", "driver on the way").containsEntry("version", 1).containsKey("statusChangedAt");
    assertThat(departures(response)).extracting(departure -> departure.get("expectedAt"))
        .containsExactly("2027-05-08T23:15:00Z", "2027-05-08T23:45:00Z");
    assertThat(jdbc.sql("""
        SELECT status || ' ' || delay_minutes || ' ' || status_changed_by
        FROM transport_option WHERE option_id = :id
        """).param("id", optionId).query(String.class).single()).isEqualTo("Delayed 15 " + admin);
    assertThat(jdbc.sql("SELECT count(*) FROM transport_option WHERE option_id = :id AND status_changed_at IS NOT NULL")
        .param("id", optionId).query(Long.class).single()).isOne();
  }

  @Test
  @DisplayName("US-38 AC-2 a delay of 0 clears the delay and the expected times")
  void cleared() {
    var eventId = event(EventStatus.Published);
    var admin = member(eventId, Role.EventAdmin, Status.Active);
    var optionId = shuttle(eventId, admin);
    delay(eventId, admin, optionId, "{\"delayMinutes\":15}");

    var response = delay(eventId, admin, optionId, "{\"delayMinutes\":0}");

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(ApiClient.json(response)).containsEntry("status", "Scheduled").doesNotContainKey("delayMinutes");
    assertThat(departures(response)).allSatisfy(departure -> assertThat(departure).doesNotContainKey("expectedAt"));
    assertThat(jdbc.sql("SELECT count(*) FROM transport_departure WHERE option_id = :id AND expected_at IS NOT NULL")
        .param("id", optionId).query(Long.class).single()).isZero();
  }

  @Test
  @DisplayName("US-38 AC-1 a cancellation is stored, is idempotent, and refuses a delay until it is cleared")
  void cancelled() {
    var eventId = event(EventStatus.Published);
    var admin = member(eventId, Role.EventAdmin, Status.Active);
    var optionId = shuttle(eventId, admin);
    delay(eventId, admin, optionId, "{\"delayMinutes\":15}");

    var response = cancel(eventId, admin, optionId);

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(ApiClient.json(response)).containsEntry("status", "Cancelled").doesNotContainKey("delayMinutes")
        .doesNotContainKey("note");
    // The expected times stay: nobody waits for a cancelled shuttle (D4)
    assertThat(departures(response)).allSatisfy(departure -> assertThat(departure).containsKey("expectedAt"));
    assertThat(cancel(eventId, admin, optionId).statusCode()).isEqualTo(200);

    var refused = delay(eventId, admin, optionId, "{\"delayMinutes\":15}");
    ApiClient.assertProblem(refused, 409);
    assertThat(detail(refused)).isEqualTo("This shuttle is cancelled; clear it with a delay of 0 first.");

    var back = delay(eventId, admin, optionId, "{\"delayMinutes\":0}");
    assertThat(ApiClient.json(back)).containsEntry("status", "Scheduled");
  }

  @Test
  @DisplayName("US-38 D5 changing a delayed shuttle keeps it delayed and keeps its expected times: the departures "
      + "a PATCH sends carry none of their own")
  void changeOfADelayedShuttle() {
    var eventId = event(EventStatus.Published);
    var admin = member(eventId, Role.EventAdmin, Status.Active);
    var optionId = shuttle(eventId, admin);
    delay(eventId, admin, optionId, "{\"delayMinutes\":15}");

    var changed = new ApiClient(port).send("PATCH",
        "/api/v1/events/" + eventId + "/transport-options/" + optionId,
        "Bearer " + JWKS.valid(admin.toString()),
        "{\"version\":1,\"name\":\"Shuttle Boavista\",\"departures\":"
            + "[{\"destination\":\"Trindade\",\"scheduledAt\":\"2027-05-08T23:00:00Z\"}]}",
        "Content-Type", "application/json");

    assertThat(changed.statusCode()).isEqualTo(200);
    assertThat(ApiClient.json(changed)).containsEntry("status", "Delayed").containsEntry("delayMinutes", 15)
        .containsEntry("name", "Shuttle Boavista").containsEntry("version", 2);
    assertThat(departures(changed)).singleElement()
        .satisfies(departure -> assertThat(departure).containsEntry("expectedAt", "2027-05-08T23:15:00Z"));
  }

  @Test
  @DisplayName("US-38 D3 a float or a string is not an integer, so it cannot un-cancel a shuttle: the contract says "
      + "integer, and Jackson used to truncate 0.5 and read \"0\" as the 0 that D4 makes a clear")
  void coercedDelayDoesNotUnCancel() {
    var eventId = event(EventStatus.Published);
    var admin = member(eventId, Role.EventAdmin, Status.Active);
    var optionId = shuttle(eventId, admin);
    assertThat(cancel(eventId, admin, optionId).statusCode()).isEqualTo(200);

    for (var body : List.of("{\"delayMinutes\":0.5}", "{\"delayMinutes\":\"0\"}", "{\"delayMinutes\":\"15\"}")) {
      ApiClient.assertProblem(delay(eventId, admin, optionId, body), 400);
      assertThat(jdbc.sql("SELECT status FROM transport_option WHERE option_id = :id").param("id", optionId)
          .query(String.class).single()).isEqualTo("Cancelled");
    }
    // Only a real 0 clears it
    assertThat(ApiClient.json(delay(eventId, admin, optionId, "{\"delayMinutes\":0}")))
        .containsEntry("status", "Scheduled");
  }

  @Test
  @DisplayName("US-38 D4 a cancellation keeps the note of the delay that came before it")
  void cancellationKeepsTheNote() {
    var eventId = event(EventStatus.Published);
    var admin = member(eventId, Role.EventAdmin, Status.Active);
    var optionId = shuttle(eventId, admin);
    delay(eventId, admin, optionId, "{\"delayMinutes\":15,\"note\":\"driver stuck\"}");

    var response = cancel(eventId, admin, optionId);

    assertThat(ApiClient.json(response)).containsEntry("status", "Cancelled")
        .containsEntry("note", "driver stuck").doesNotContainKey("delayMinutes");
  }

  @Test
  @DisplayName("US-38 D2 a bus route is neither delayed nor cancelled")
  void busRoute() {
    var eventId = event(EventStatus.Published);
    var admin = member(eventId, Role.EventAdmin, Status.Active);
    var created = post("/api/v1/events/" + eventId + "/transport-options", admin,
        "{\"mode\":\"ExternalBus\",\"externalRoute\":\"500\"}");
    var optionId = UUID.fromString((String) ApiClient.json(created).get("optionId"));

    var delayed = delay(eventId, admin, optionId, "{\"delayMinutes\":15}");
    ApiClient.assertProblem(delayed, 400);
    assertThat(detail(delayed)).isEqualTo("Only a shuttle can be delayed or cancelled (US-38).");
    ApiClient.assertProblem(cancel(eventId, admin, optionId), 400);
  }

  @Test
  @DisplayName("US-38 AC-3 an outsider, a removed member, an unknown event, a suspended event and another event's "
      + "option get the same 404")
  void sameNotFound() {
    var eventId = event(EventStatus.Published);
    var suspended = event(EventStatus.Suspended);
    var other = event(EventStatus.Published);
    var admin = member(eventId, Role.EventAdmin, Status.Active);
    var otherAdmin = member(other, Role.EventAdmin, Status.Active);
    var removed = member(eventId, Role.EventAdmin, Status.Removed);
    var suspendedAdmin = member(suspended, Role.EventAdmin, Status.Active);
    var optionId = shuttle(eventId, admin);

    var answers = List.of(delay(eventId, UUID.randomUUID(), optionId, "{\"delayMinutes\":15}"),
        delay(eventId, removed, optionId, "{\"delayMinutes\":15}"),
        delay(UUID.randomUUID(), removed, optionId, "{\"delayMinutes\":15}"),
        delay(suspended, suspendedAdmin, optionId, "{\"delayMinutes\":15}"),
        cancel(eventId, UUID.randomUUID(), optionId));

    answers.forEach(response -> ApiClient.assertProblem(response, 404));
    assertThat(answers.stream().map(ShuttleStatusIT::problem).distinct()).hasSize(1);
    assertThat(detail(answers.getFirst())).isEqualTo("Event not found.");

    // The option belongs to another event, so it is not this one's to change
    var elsewhere = delay(other, otherAdmin, optionId, "{\"delayMinutes\":15}");
    ApiClient.assertProblem(elsewhere, 404);
    assertThat(detail(elsewhere)).isEqualTo("Transport option not found.");
    assertThat(cancel(other, otherAdmin, UUID.randomUUID()).statusCode()).isEqualTo(404);
  }

  @Test
  @DisplayName("US-38 D6 a member with Transport.Edit may write; one without it gets 403; a closed event is 409")
  void access() {
    var eventId = event(EventStatus.Published);
    var admin = member(eventId, Role.EventAdmin, Status.Active);
    var logistics = member(eventId, Role.RegularUser, Status.Active, team(eventId, false, Permission.TRANSPORT_EDIT));
    var mapper = member(eventId, Role.RegularUser, Status.Active, team(eventId, false, Permission.MAP_EDIT));
    var deleted = member(eventId, Role.RegularUser, Status.Active, team(eventId, true, Permission.TRANSPORT_EDIT));
    var optionId = shuttle(eventId, admin);

    assertThat(delay(eventId, logistics, optionId, "{\"delayMinutes\":10}").statusCode()).isEqualTo(200);
    ApiClient.assertProblem(delay(eventId, mapper, optionId, "{\"delayMinutes\":10}"), 403);
    ApiClient.assertProblem(cancel(eventId, deleted, optionId), 403);

    copies.upsertIfNewer(new EventCopy(eventId, EventStatus.Closed, 2));
    var closed = cancel(eventId, admin, optionId);
    ApiClient.assertProblem(closed, 409);
    assertThat(detail(closed)).isEqualTo("This event is closed.");
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @CsvSource(delimiter = '|', textBlock = """
      no delay       | {} |
      1441 minutes   | {"delayMinutes":1441} |
      negative       | {"delayMinutes":-1} |
      blank note     | {"delayMinutes":15,"note":"  "} | The note is blank.
      201 characters | {"delayMinutes":15,"note":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"} |
      unknown field  | {"delayMinutes":15,"minutes":2} |
      a float        | {"delayMinutes":0.5} |
      a string       | {"delayMinutes":"15"} |
      zero as text   | {"delayMinutes":"0"} |
      """)
  @DisplayName("US-38 D3 a delay outside its bounds, with a blank or too long note, or an unknown field, gets 400")
  void badDelays(String name, String body, String expectedDetail) {
    var eventId = event(EventStatus.Published);
    var admin = member(eventId, Role.EventAdmin, Status.Active);
    var optionId = shuttle(eventId, admin);

    var response = delay(eventId, admin, optionId, body);

    ApiClient.assertProblem(response, 400);
    if (expectedDetail != null) {
      assertThat(detail(response)).isEqualTo(expectedDetail);
    }
    assertThat(jdbc.sql("SELECT status FROM transport_option WHERE option_id = :id").param("id", optionId)
        .query(String.class).single()).isEqualTo("Scheduled");
  }

  @Test
  @DisplayName("US-38 AC-4 each change logs one line with the correlation id, and never the team's note")
  void logged(CapturedOutput output) {
    var eventId = event(EventStatus.Published);
    var admin = member(eventId, Role.EventAdmin, Status.Active);
    var optionId = shuttle(eventId, admin);

    delay(eventId, admin, optionId, "{\"delayMinutes\":15,\"note\":\"Driver-Note-Test\"}",
        "X-Correlation-Id", "us38-delay");
    cancel(eventId, admin, optionId, "X-Correlation-Id", "us38-cancel");

    assertThat(logLines(output)).filteredOn(line -> "us38-delay".equals(line.get("correlationId"))
            && optionId.toString().equals(line.get("optionId")))
        .singleElement()
        .satisfies(line -> assertThat(line).containsEntry("eventId", eventId.toString())
            .containsEntry("status", "Delayed").containsEntry("delayMinutes", "15")
            .containsEntry("userId", admin.toString()).containsEntry("level", "INFO"));
    // A cancel carries no minutes, so the key is left out rather than logged as the string "null"
    assertThat(logLines(output)).filteredOn(line -> "us38-cancel".equals(line.get("correlationId"))
            && "Cancelled".equals(line.get("status")))
        .singleElement()
        .satisfies(line -> assertThat(line).doesNotContainKey("delayMinutes"));
    assertThat(output.getOut()).doesNotContain("Driver-Note-Test").doesNotContain("delayMinutes\":\"null");
  }
}
