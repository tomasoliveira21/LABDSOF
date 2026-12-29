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
 * POST /api/v1/events/{eventId}/close over HTTP with signed tokens (US-13). Unlike the suspend, this one is the
 * event's own EventAdmin's, so it goes through the membership copy and the visibility rule of #192 D5 (D3).
 */
@ExtendWith(OutputCaptureExtension.class)
class CloseEventIT extends IntegrationTest {

  private ApiClient api() {
    return new ApiClient(port);
  }

  private static String close(Object eventId) {
    return "/api/v1/events/" + eventId + "/close";
  }

  private HttpResponse<String> post(String path, UUID user) {
    return api().send("POST", path, "Bearer " + JWKS.valid(user.toString()));
  }

  private HttpResponse<String> get(UUID eventId, UUID user) {
    return api().get("/api/v1/events/" + eventId, JWKS.valid(user.toString()));
  }

  /** A published event with an EventAdmin who may close it. */
  private UUID publishedEvent(UUID admin) {
    var event = insertEvent("Published", null, "cl-" + UUID.randomUUID());
    member(event, admin, Role.EventAdmin, Status.Active, 1);
    return event;
  }

  /** The EventChanged payloads the outbox holds for the event, oldest first. */
  @SuppressWarnings("unchecked")
  private List<Map<String, Object>> changes(UUID eventId) {
    return jdbc.sql("SELECT body::text FROM outbox WHERE type = 'EventChanged' AND body->>'eventId' = :event "
        + "ORDER BY id").param("event", eventId.toString()).query(String.class).list().stream()
        .map(body -> (Map<String, Object>) ApiClient.readJson(body).get("payload")).toList();
  }

  private String storedStatus(UUID eventId) {
    return jdbc.sql("SELECT status FROM event WHERE event_id = :id").param("id", eventId)
        .query(String.class).single();
  }

  private long storedVersion(UUID eventId) {
    return jdbc.sql("SELECT version FROM event WHERE event_id = :id").param("id", eventId)
        .query(Long.class).single();
  }

  @Test
  @DisplayName("US-13 AC-1 the EventAdmin closes a published event")
  void eventAdminClosesAPublishedEvent() {
    var sofia = UUID.randomUUID();
    var event = publishedEvent(sofia);

    var response = post(close(event), sofia);

    assertThat(response.statusCode()).isEqualTo(200);
    var body = ApiClient.json(response);
    assertThat(body).containsEntry("status", "Closed").containsEntry("eventId", event.toString())
        .containsEntry("name", "Queima das Fitas 2027").containsEntry("version", 2);
    // The row keeps the join code, because the table requires a closed event to, and the body never answers it
    assertThat(body).doesNotContainKey("joinLink");
    assertThat(jdbc.sql("SELECT join_code FROM event WHERE event_id = :id").param("id", event)
        .query(String.class).single()).startsWith("cl-");
    assertThat(storedStatus(event)).isEqualTo("Closed");
    assertThat(storedVersion(event)).isEqualTo(2);
    assertThat(jdbc.sql("SELECT updated_by FROM event WHERE event_id = :id").param("id", event)
        .query(UUID.class).single()).isEqualTo(sofia);
    assertThat(changes(event)).singleElement().satisfies(payload -> {
      assertThat(payload).containsEntry("status", "Closed").containsEntry("version", 2);
      assertThat(payload).doesNotContainKeys("joinCode", "previousStatus", "description");
    });
  }

  @Test
  @DisplayName("US-13 AC-1 a closed event is still readable by its participants, who see that it is closed")
  void participantsKeepAClosedEventAndSeeThatItIsClosed() {
    var sofia = UUID.randomUUID();
    var rita = UUID.randomUUID();
    var event = publishedEvent(sofia);
    member(event, rita, Role.RegularUser, Status.Active, 1);
    assertThat(get(event, rita).statusCode()).isEqualTo(200);

    assertThat(post(close(event), sofia).statusCode()).isEqualTo(200);

    // Unlike a suspension, closing does not hide the event: a closed event is one participants may see (#192 D5)
    var participant = get(event, rita);
    assertThat(participant.statusCode()).isEqualTo(200);
    assertThat(ApiClient.json(participant)).containsEntry("status", "Closed");
    // And its join link is gone, which is what stops new participants arriving (D5, US-12)
    assertThat(ApiClient.json(participant)).doesNotContainKey("joinLink");
    assertThat(ApiClient.json(get(event, sofia))).containsEntry("status", "Closed");
  }

  @Test
  @DisplayName("US-13 AC-1 closing an event leaves its map readable to participants")
  void closingLeavesTheMapReadable() {
    var sofia = UUID.randomUUID();
    var rita = UUID.randomUUID();
    var event = publishedEvent(sofia);
    member(event, rita, Role.RegularUser, Status.Active, 1);
    jdbc.sql("""
        INSERT INTO venue_map_version (event_id, version, image_file, source_content_type, source_size_bytes,
                                       uploaded_at, uploaded_by)
        VALUES (:event, 1, 'map.png', 'image/png', 10, now(), :user)
        """).param("event", event).param("user", sofia).update();

    assertThat(post(close(event), sofia).statusCode()).isEqualTo(200);

    // US-21 keeps a closed event's map readable on purpose: its help requests and reports still name it (D9)
    var map = api().get("/api/v1/events/" + event + "/map-versions/current", JWKS.valid(rita.toString()));
    assertThat(map.statusCode()).isEqualTo(200);
    assertThat(ApiClient.json(map)).containsEntry("version", 1);
  }

  @ParameterizedTest(name = "[{index}] {0} after {1}")
  @CsvSource(value = {"Draft,", "Suspended,Draft", "Suspended,Published", "Closed,"})
  @DisplayName("US-13 AC-1 only a published event is closed")
  void onlyAPublishedEventIsClosed(String status, String previous) {
    var hasCode = "Closed".equals(status) || "Published".equals(previous);
    var event = insertEvent(status, previous, hasCode ? "cl-" + UUID.randomUUID() : null);
    var sofia = UUID.randomUUID();
    member(event, sofia, Role.EventAdmin, Status.Active, 1);

    var response = post(close(event), sofia);

    ApiClient.assertProblem(response, 409);
    assertThat(ApiClient.json(response).get("detail")).isEqualTo("Only a published event is closed.");
    assertThat(storedStatus(event)).isEqualTo(status);
    assertThat(storedVersion(event)).isEqualTo(1);
    assertThat(changes(event)).isEmpty();
  }

  @Test
  @DisplayName("US-13 AC-1 a participant of a published event may not close it, and one of a draft does not learn "
      + "it exists")
  void participantsMayNotCloseAnEvent() {
    var published = insertEvent("Published", null, "cl-" + UUID.randomUUID());
    var draft = insertEvent("Draft", null, null);
    var rita = UUID.randomUUID();
    member(published, rita, Role.RegularUser, Status.Active, 1);
    member(draft, rita, Role.RegularUser, Status.Active, 1);

    // Visible but not theirs to close: 403. Not visible at all: the 404 of US-14, so a draft stays a secret (D3)
    var forbidden = post(close(published), rita);
    ApiClient.assertProblem(forbidden, 403);
    var hidden = post(close(draft), rita);
    ApiClient.assertProblem(hidden, 404);
    assertThat(ApiClient.json(hidden).get("detail")).isEqualTo("Event not found.");
    assertThat(storedStatus(published)).isEqualTo("Published");
    assertThat(changes(published)).isEmpty();
  }

  @Test
  @DisplayName("US-13 AC-1 a member of another event, a removed member and the FarolAdmin all get the same 404")
  void outsidersGetTheSame404() {
    var event = insertEvent("Published", null, "cl-" + UUID.randomUUID());
    var other = insertEvent("Published", null, "cl-" + UUID.randomUUID());
    var elsewhere = UUID.randomUUID();
    var removed = UUID.randomUUID();
    var daniel = UUID.randomUUID();
    member(other, elsewhere, Role.EventAdmin, Status.Active, 1);
    member(event, removed, Role.EventAdmin, Status.Removed, 1);
    jdbc.sql("INSERT INTO global_role_copy (user_id, role, granted, version) VALUES (:u, 'FarolAdmin', true, 1)")
        .param("u", daniel).update();

    for (var user : List.of(elsewhere, removed, daniel)) {
      var response = post(close(event), user);

      ApiClient.assertProblem(response, 404);
      assertThat(ApiClient.json(response).get("detail")).isEqualTo("Event not found.");
    }
    assertThat(storedStatus(event)).isEqualTo("Published");
    assertThat(changes(event)).isEmpty();
  }

  @Test
  @DisplayName("US-13 AC-1 an event that is not there is the same 404")
  void anUnknownEventIsTheSame404() {
    var response = post(close(UUID.randomUUID()), UUID.randomUUID());

    ApiClient.assertProblem(response, 404);
    assertThat(ApiClient.json(response).get("detail")).isEqualTo("Event not found.");
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @ValueSource(strings = {"not-a-uuid", "12345", "{uuid}x"})
  @DisplayName("US-13 AC-1 a malformed event id is refused with 400")
  void malformedEventIdIsBadRequest(String id) {
    ApiClient.assertProblem(post(close(id.replace("{uuid}", UUID.randomUUID().toString())), UUID.randomUUID()),
        400);
  }

  @Test
  @DisplayName("US-13 AC-1 a body sent with the close changes nothing")
  void bodySentWithTheCloseChangesNothing() {
    var sofia = UUID.randomUUID();
    var event = publishedEvent(sofia);

    var response = api().send("POST", close(event), "Bearer " + JWKS.valid(sofia.toString()),
        "{\"status\":\"Published\",\"version\":99,\"name\":\"Taken over\"}", "Content-Type", "application/json");

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(storedStatus(event)).isEqualTo("Closed");
    assertThat(storedVersion(event)).isEqualTo(2);
    assertThat(jdbc.sql("SELECT name FROM event WHERE event_id = :id").param("id", event)
        .query(String.class).single()).isEqualTo("Queima das Fitas 2027");
  }

  @Test
  @DisplayName("US-13 AC-1 the close is recorded with who made it and when, and never with a name")
  void theCloseIsRecordedWithWhoAndWhen(CapturedOutput output) {
    var sofia = UUID.randomUUID();
    var event = publishedEvent(sofia);
    var correlation = "close-" + UUID.randomUUID();

    var response = api().send("POST", close(event), "Bearer " + JWKS.valid(sofia.toString()), null,
        "X-Correlation-Id", correlation);

    assertThat(response.statusCode()).isEqualTo(200);
    var row = jdbc.sql("SELECT updated_by, updated_at FROM event WHERE event_id = :id").param("id", event)
        .query().singleRow();
    assertThat(row.get("updated_by")).isEqualTo(sofia);
    assertThat(row.get("updated_at")).isNotNull();
    assertThat(logLines(output)).anySatisfy(line -> {
      assertThat(line).containsEntry("userId", sofia.toString()).containsEntry("eventId", event.toString())
          .containsEntry("status", "Closed").containsEntry("correlationId", correlation);
      assertThat(line).containsKey("at").containsEntry("version", 2);
    });
    assertThat(output.getOut()).doesNotContain("Queima das Fitas 2027").doesNotContain("cl-");
  }
}
