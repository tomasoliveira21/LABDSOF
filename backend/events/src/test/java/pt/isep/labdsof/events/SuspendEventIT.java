package pt.isep.labdsof.events;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import pt.isep.labdsof.events.domain.Membership.Role;
import pt.isep.labdsof.events.domain.Membership.Status;

/**
 * POST /api/v1/events/{eventId}/suspend and .../reactivate over HTTP with signed tokens (US-09). Both are the
 * FarolAdmin's, so the role comes from the local copy of GlobalRoleChanged, never from the token (US-06 D1).
 */
@ExtendWith(OutputCaptureExtension.class)
class SuspendEventIT extends IntegrationTest {

  private ApiClient api() {
    return new ApiClient(port);
  }

  private static String suspend(Object eventId) {
    return "/api/v1/events/" + eventId + "/suspend";
  }

  private static String reactivate(Object eventId) {
    return "/api/v1/events/" + eventId + "/reactivate";
  }

  /** The FarolAdmin, as Events knows them: a row in the grant copy, with no membership anywhere (US-06 D1, D3). */
  private UUID farolAdmin() {
    var daniel = UUID.randomUUID();
    jdbc.sql("""
        INSERT INTO global_role_copy (user_id, role, granted, version)
        VALUES (:user, 'FarolAdmin', true, 1)
        ON CONFLICT (user_id, role) DO UPDATE SET granted = excluded.granted, version = excluded.version
        """).param("user", daniel).update();
    return daniel;
  }

  private HttpResponse<String> post(String path, UUID user) {
    return api().send("POST", path, "Bearer " + JWKS.valid(user.toString()));
  }

  private HttpResponse<String> get(UUID eventId, UUID user) {
    return api().get("/api/v1/events/" + eventId, JWKS.valid(user.toString()));
  }

  /** The EventChanged payloads the outbox holds for the event, oldest first. */
  @SuppressWarnings("unchecked")
  private List<Map<String, Object>> changes(UUID eventId) {
    return jdbc.sql("SELECT body::text FROM outbox WHERE type = 'EventChanged' AND body->>'eventId' = :event "
        + "ORDER BY id").param("event", eventId.toString()).query(String.class).list().stream()
        .map(body -> (Map<String, Object>) ApiClient.readJson(body).get("payload")).toList();
  }

  private String storedStatusAndPrevious(UUID eventId) {
    return jdbc.sql("SELECT status || ' ' || coalesce(previous_status, '-') FROM event WHERE event_id = :id")
        .param("id", eventId).query(String.class).single();
  }

  private long storedVersion(UUID eventId) {
    return jdbc.sql("SELECT version FROM event WHERE event_id = :id").param("id", eventId)
        .query(Long.class).single();
  }

  @ParameterizedTest(name = "[{index}] from {0}")
  @CsvSource({"Draft", "Published"})
  @DisplayName("US-09 AC-1 the FarolAdmin suspends a draft or a published event, which remembers where it came "
      + "from")
  void farolAdminSuspendsAnEvent(String from) {
    var joinCode = "Published".equals(from) ? "su-" + UUID.randomUUID() : null;
    var event = insertEvent(from, null, joinCode);
    var daniel = farolAdmin();

    var response = post(suspend(event), daniel);

    assertThat(response.statusCode()).isEqualTo(200);
    var body = ApiClient.json(response);
    assertThat(body).containsEntry("status", "Suspended").containsEntry("eventId", event.toString())
        .containsEntry("name", "Queima das Fitas 2027");
    // No join link while it is suspended, whatever the row still holds (D5)
    assertThat(body).doesNotContainKey("joinLink");
    assertThat(storedStatusAndPrevious(event)).isEqualTo("Suspended " + from);
    assertThat(storedVersion(event)).isEqualTo(2);
    assertThat(jdbc.sql("SELECT updated_by FROM event WHERE event_id = :id").param("id", event)
        .query(UUID.class).single()).isEqualTo(daniel);
    assertThat(changes(event)).singleElement().satisfies(payload -> {
      assertThat(payload).containsEntry("status", "Suspended").containsEntry("version", 2);
      assertThat(payload).doesNotContainKeys("joinCode", "previousStatus", "description");
    });
  }

  @Test
  @DisplayName("#335 the FarolAdmin corrects the organiser's name of a closed event, and nobody else does")
  void theFarolAdminCorrectsTheOrganiserOfAClosedEvent() {
    var event = insertEvent("Closed", null, "su-" + UUID.randomUUID());
    var sofia = UUID.randomUUID();
    member(event, sofia, Role.EventAdmin, Status.Active, 1);
    var path = "/api/v1/events/" + event + "/organiser";
    var body = "{\"organiserName\":\"AAUP\"}";

    ApiClient.assertProblem(put(path, sofia, body), 403);
    var daniel = farolAdmin();
    ApiClient.assertProblem(put(path, daniel, "{\"organiserName\":\" \"}"), 400);
    ApiClient.assertProblem(put("/api/v1/events/" + UUID.randomUUID() + "/organiser", daniel, body), 404);
    var response = put(path, daniel, body);

    assertThat(response.statusCode()).isEqualTo(204);
    assertThat(response.body()).isEmpty();
    assertThat(ApiClient.json(get(event, sofia))).containsEntry("organiserName", "AAUP")
        .containsEntry("status", "Closed");
    assertThat(changes(event)).singleElement().satisfies(payload ->
        assertThat(payload).containsEntry("organiserName", "AAUP").containsEntry("version", 2));
  }

  private HttpResponse<String> put(String path, UUID user, String body) {
    return api().send("PUT", path, "Bearer " + JWKS.valid(user.toString()), body);
  }

  @Test
  @DisplayName("US-09 AC-1 a suspended event is no longer open to participants, and its EventAdmins see that it "
      + "is suspended")
  void participantsLoseASuspendedEventAndAdminsSeeIt() {
    var event = insertEvent("Published", null, "su-" + UUID.randomUUID());
    var sofia = UUID.randomUUID();
    var rita = UUID.randomUUID();
    member(event, sofia, Role.EventAdmin, Status.Active, 1);
    member(event, rita, Role.RegularUser, Status.Active, 1);
    assertThat(get(event, rita).statusCode()).isEqualTo(200);

    assertThat(post(suspend(event), farolAdmin()).statusCode()).isEqualTo(200);

    // The participant can no longer open it: a suspended event is not one they may see (US-14's 404)
    ApiClient.assertProblem(get(event, rita), 404);
    assertThat(ApiClient.json(get(event, rita)).get("detail")).isEqualTo("Event not found.");
    var admin = get(event, sofia);
    assertThat(admin.statusCode()).isEqualTo(200);
    assertThat(ApiClient.json(admin)).containsEntry("status", "Suspended");
  }

  @ParameterizedTest(name = "[{index}] back to {0}")
  @CsvSource({"Draft", "Published"})
  @DisplayName("US-09 AC-2 a reactivated event returns to the status it had before")
  void reactivatedEventReturnsToItsPreviousStatus(String previous) {
    var joinCode = "Published".equals(previous) ? "su-" + UUID.randomUUID() : null;
    var event = insertEvent("Suspended", previous, joinCode);

    var response = post(reactivate(event), farolAdmin());

    assertThat(response.statusCode()).isEqualTo(200);
    var body = ApiClient.json(response);
    assertThat(body).containsEntry("status", previous);
    // A published event gets its link back exactly as it was, so the QR codes already printed still work (D5)
    if (joinCode == null) {
      assertThat(body).doesNotContainKey("joinLink");
    } else {
      assertThat(body).containsEntry("joinLink", "/join/" + event + "?code=" + joinCode);
    }
    assertThat(storedStatusAndPrevious(event)).isEqualTo(previous + " -");
    assertThat(storedVersion(event)).isEqualTo(2);
    assertThat(changes(event)).singleElement()
        .satisfies(payload -> assertThat(payload).containsEntry("status", previous).containsEntry("version", 2));
  }

  @Test
  @DisplayName("US-09 AC-2 suspending and reactivating a published event gives its participants it back, with "
      + "the same link")
  void suspendAndReactivateGivesTheEventBack() {
    var joinCode = "su-" + UUID.randomUUID();
    var event = insertEvent("Published", null, joinCode);
    var daniel = farolAdmin();
    var rita = UUID.randomUUID();
    member(event, rita, Role.RegularUser, Status.Active, 1);

    assertThat(post(suspend(event), daniel).statusCode()).isEqualTo(200);
    ApiClient.assertProblem(get(event, rita), 404);
    assertThat(post(reactivate(event), daniel).statusCode()).isEqualTo(200);

    var back = get(event, rita);
    assertThat(back.statusCode()).isEqualTo(200);
    assertThat(ApiClient.json(back)).containsEntry("status", "Published")
        .containsEntry("joinLink", "/join/" + event + "?code=" + joinCode);
    assertThat(storedVersion(event)).isEqualTo(3);
    assertThat(changes(event)).hasSize(2);
  }

  @ParameterizedTest(name = "[{index}] {0} after {1}")
  @CsvSource(value = {"Suspended,Draft", "Suspended,Published", "Closed,"})
  @DisplayName("US-09 AC-1 only a draft or a published event is suspended")
  void onlyADraftOrAPublishedEventIsSuspended(String status, String previous) {
    var joinCode = "Suspended".equals(status) && "Draft".equals(previous) ? null : "su-" + UUID.randomUUID();
    var event = insertEvent(status, previous, joinCode);

    var response = post(suspend(event), farolAdmin());

    ApiClient.assertProblem(response, 409);
    assertThat(ApiClient.json(response).get("detail"))
        .isEqualTo("Only a draft or a published event is suspended.");
    assertThat(storedStatusAndPrevious(event)).isEqualTo(status + " " + (previous == null ? "-" : previous));
    assertThat(storedVersion(event)).isEqualTo(1);
    assertThat(changes(event)).isEmpty();
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @ValueSource(strings = {"Draft", "Published", "Closed"})
  @DisplayName("US-09 AC-2 only a suspended event is reactivated")
  void onlyASuspendedEventIsReactivated(String status) {
    var event = insertEvent(status, null, "Draft".equals(status) ? null : "su-" + UUID.randomUUID());

    var response = post(reactivate(event), farolAdmin());

    ApiClient.assertProblem(response, 409);
    assertThat(ApiClient.json(response).get("detail")).isEqualTo("This event is not suspended.");
    assertThat(storedStatusAndPrevious(event)).isEqualTo(status + " -");
    assertThat(changes(event)).isEmpty();
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @ValueSource(strings = {"suspend", "reactivate"})
  @DisplayName("US-09 AC-1 a caller who is not the FarolAdmin changes no status, an EventAdmin of the event "
      + "included")
  void aCallerWhoIsNotTheFarolAdminChangesNoStatus(String operation) {
    var event = insertEvent("Suspended", "Published", "su-" + UUID.randomUUID());
    var sofia = UUID.randomUUID();
    member(event, sofia, Role.EventAdmin, Status.Active, 1);
    var path = "suspend".equals(operation) ? suspend(event) : reactivate(event);

    for (var user : List.of(sofia, UUID.randomUUID())) {
      var response = post(path, user);

      ApiClient.assertProblem(response, 403);
      assertThat(ApiClient.json(response).get("detail")).isEqualTo("Only the FarolAdmin may do this.");
    }
    assertThat(storedStatusAndPrevious(event)).isEqualTo("Suspended Published");
    assertThat(storedVersion(event)).isEqualTo(1);
    assertThat(changes(event)).isEmpty();
  }

  @Test
  @DisplayName("US-09 AC-1 an event that is not there is the same 404 for the FarolAdmin")
  void anUnknownEventIsTheSame404() {
    var unknown = UUID.randomUUID();

    for (var path : List.of(suspend(unknown), reactivate(unknown))) {
      var response = post(path, farolAdmin());

      ApiClient.assertProblem(response, 404);
      assertThat(ApiClient.json(response).get("detail")).isEqualTo("Event not found.");
    }
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @ValueSource(strings = {"not-a-uuid", "12345", "{uuid}x"})
  @DisplayName("US-09 AC-1 a malformed event id is refused with 400")
  void malformedEventIdIsBadRequest(String id) {
    var eventId = id.replace("{uuid}", UUID.randomUUID().toString());

    ApiClient.assertProblem(post(suspend(eventId), UUID.randomUUID()), 400);
    ApiClient.assertProblem(post(reactivate(eventId), UUID.randomUUID()), 400);
  }

  @Test
  @DisplayName("US-09 AC-1 a body sent with the suspend changes nothing")
  void bodySentWithTheSuspendChangesNothing() {
    var event = insertEvent("Published", null, "su-" + UUID.randomUUID());

    var response = api().send("POST", suspend(event), "Bearer " + JWKS.valid(farolAdmin().toString()),
        "{\"status\":\"Closed\",\"previousStatus\":\"Closed\",\"version\":99}",
        "Content-Type", "application/json");

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(storedStatusAndPrevious(event)).isEqualTo("Suspended Published");
    assertThat(storedVersion(event)).isEqualTo(2);
  }

  @Test
  @DisplayName("US-09 AC-1 the status change is recorded with who made it and when, and never with a name")
  void statusChangeIsRecordedWithWhoAndWhen(CapturedOutput output) {
    var event = insertEvent("Published", null, "su-" + UUID.randomUUID());
    var daniel = farolAdmin();
    var correlation = "suspend-" + UUID.randomUUID();

    var response = api().send("POST", suspend(event), "Bearer " + JWKS.valid(daniel.toString()), null,
        "X-Correlation-Id", correlation);

    assertThat(response.statusCode()).isEqualTo(200);
    var row = jdbc.sql("SELECT updated_by, updated_at FROM event WHERE event_id = :id").param("id", event)
        .query().singleRow();
    assertThat(row.get("updated_by")).isEqualTo(daniel);
    assertThat(row.get("updated_at")).isNotNull();
    assertThat(logLines(output)).anySatisfy(line -> {
      assertThat(line).containsEntry("userId", daniel.toString()).containsEntry("eventId", event.toString())
          .containsEntry("status", "Suspended").containsEntry("correlationId", correlation);
      assertThat(line).containsKey("at").containsEntry("version", 2);
    });
    assertThat(output.getOut()).doesNotContain("Queima das Fitas 2027");
  }
}
