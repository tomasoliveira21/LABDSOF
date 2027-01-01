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
 * PATCH /api/v1/events/{eventId} over HTTP with signed tokens (US-10). It is the event's own EventAdmin who edits,
 * unlike the suspend and the reactivate of US-09, and it is the one write of this resource that changes no status —
 * so it is also the first one that has to be told which version its caller read (D3).
 */
@ExtendWith(OutputCaptureExtension.class)
class EditEventIT extends IntegrationTest {

  private static final String NEW_NAME = "Queima das Fitas 2028";

  private ApiClient api() {
    return new ApiClient(port);
  }

  private static String edit(Object eventId, Object version) {
    return "/api/v1/events/" + eventId + "?version=" + version;
  }

  private HttpResponse<String> patch(String path, UUID user, String body) {
    return api().send("PATCH", path, "Bearer " + JWKS.valid(user.toString()), body);
  }

  private HttpResponse<String> get(UUID eventId, UUID user) {
    return api().get("/api/v1/events/" + eventId, JWKS.valid(user.toString()));
  }

  /** An event of {@code status} with an EventAdmin of its own, which is who edits it. */
  private UUID eventWithAdmin(String status, UUID admin) {
    var eventId = insertEvent(status, null, "Draft".equals(status) ? null : "CODE-" + UUID.randomUUID());
    member(eventId, admin, Role.EventAdmin, Status.Active, 1);
    return eventId;
  }

  /** The EventChanged payloads the outbox holds for the event, oldest first. */
  @SuppressWarnings("unchecked")
  private List<Map<String, Object>> changes(UUID eventId) {
    return jdbc.sql("SELECT body::text FROM outbox WHERE type = 'EventChanged' AND body->>'eventId' = :event "
        + "ORDER BY id").param("event", eventId.toString()).query(String.class).list().stream()
        .map(body -> (Map<String, Object>) ApiClient.readJson(body).get("payload")).toList();
  }

  private String storedDetails(UUID eventId) {
    return jdbc.sql("SELECT name || '|' || start_date || '|' || end_date || '|' || description || '|' || version "
        + "FROM event WHERE event_id = :id").param("id", eventId).query(String.class).single();
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @CsvSource({"Draft", "Published"})
  @DisplayName("US-10 AC-1 the EventAdmin edits a draft or a published event, and every field it names is saved")
  void theEventAdminEditsADraftOrAPublishedEvent(String status) {
    var admin = UUID.randomUUID();
    var eventId = eventWithAdmin(status, admin);

    var response = patch(edit(eventId, 1), admin, """
        {"name":"%s","dates":{"start":"2028-05-01","end":"2028-05-08"},"description":"Outra semana"}
        """.formatted(NEW_NAME));

    assertThat(response.statusCode()).isEqualTo(200);
    var body = ApiClient.json(response);
    assertThat(body).containsEntry("name", NEW_NAME).containsEntry("description", "Outra semana")
        .containsEntry("status", status).containsEntry("version", 2)
        .containsEntry("dates", Map.of("start", "2028-05-01", "end", "2028-05-08"));
    assertThat(storedDetails(eventId)).isEqualTo(NEW_NAME + "|2028-05-01|2028-05-08|Outra semana|2");
    assertThat(changes(eventId)).singleElement()
        .satisfies(payload -> assertThat(payload).containsEntry("name", NEW_NAME)
            .containsEntry("status", status).containsEntry("version", 2)
            .containsEntry("dates", Map.of("start", "2028-05-01", "end", "2028-05-08")));
  }

  @Test
  @DisplayName("US-10 AC-1 a participant of the published event sees the edited details at once")
  void aParticipantSeesTheEditedDetails() {
    var admin = UUID.randomUUID();
    var participant = UUID.randomUUID();
    var eventId = eventWithAdmin("Published", admin);
    member(eventId, participant, Role.RegularUser, Status.Active, 1);
    assertThat(ApiClient.json(get(eventId, participant))).containsEntry("name", "Queima das Fitas 2027");

    assertThat(patch(edit(eventId, 1), admin, """
        {"name":"%s","dates":{"start":"2028-05-01","end":"2028-05-08"},"description":"Outra semana"}
        """.formatted(NEW_NAME)).statusCode()).isEqualTo(200);

    assertThat(ApiClient.json(get(eventId, participant)))
        .containsEntry("name", NEW_NAME).containsEntry("description", "Outra semana")
        .containsEntry("dates", Map.of("start", "2028-05-01", "end", "2028-05-08"))
        .containsEntry("version", 2);
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @ValueSource(strings = {
      "{\"name\":\"Queima das Fitas 2028\"}",
      "{\"dates\":{\"start\":\"2028-05-01\",\"end\":\"2028-05-08\"}}",
      "{\"description\":\"Outra semana\"}"})
  @DisplayName("US-10 AC-1 each detail is edited on its own, and what the body leaves out is untouched")
  void eachDetailIsEditedOnItsOwn(String body) {
    var admin = UUID.randomUUID();
    var eventId = eventWithAdmin("Published", admin);

    assertThat(patch(edit(eventId, 1), admin, body).statusCode()).isEqualTo(200);

    var stored = storedDetails(eventId);
    assertThat(stored).endsWith("|2");
    // Exactly one of the three parts moved away from what insertEvent wrote
    assertThat(List.of(stored.startsWith("Queima das Fitas 2027|"), stored.contains("|2027-05-02|2027-05-09|"),
        stored.contains("|Semana academica|")).stream().filter(unchanged -> !unchanged).count()).isEqualTo(1);
  }

  @Test
  @DisplayName("US-10 AC-1 an empty description clears it, and the event keeps everything else")
  void anEmptyDescriptionClearsIt() {
    var admin = UUID.randomUUID();
    var eventId = eventWithAdmin("Published", admin);

    assertThat(patch(edit(eventId, 1), admin, "{\"description\":\"\"}").statusCode()).isEqualTo(200);

    assertThat(storedDetails(eventId)).isEqualTo("Queima das Fitas 2027|2027-05-02|2027-05-09||2");
    assertThat(ApiClient.json(get(eventId, admin))).containsEntry("description", "");
  }

  @Test
  @DisplayName("US-10 AC-1 an edit that sets the values the event already has is still a version and an event")
  void anEditThatChangesNothingStillCostsAVersion() {
    var admin = UUID.randomUUID();
    var eventId = eventWithAdmin("Published", admin);

    assertThat(patch(edit(eventId, 1), admin, """
        {"name":"Queima das Fitas 2027","dates":{"start":"2027-05-02","end":"2027-05-09"},
         "description":"Semana academica"}""").statusCode()).isEqualTo(200);

    assertThat(storedDetails(eventId)).endsWith("|2");
    assertThat(changes(eventId)).hasSize(1);
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @ValueSource(strings = {
      "{}",
      "{\"dates\":{\"start\":\"2028-05-01\"}}",
      "{\"dates\":{\"end\":\"2028-05-08\"}}",
      "{\"dates\":{\"start\":\"2028-05-08\",\"end\":\"2028-05-01\"}}",
      "{\"dates\":{\"start\":\"2020-05-01\",\"end\":\"2020-05-08\"}}", // moved back to the past (spec 346 D14)
      "{\"name\":\"\"}",
      "{\"name\":\"   \"}",
      // Names that only look like names: trim() leaves them non-empty, but Auth & Users reads the name with
      // isBlank and would dead-letter every later message for this event, the suspension included, leaving it
      // with a Published copy that goes on accepting joins (review of #337). The backslashes are doubled so the
      // JSON escape itself reaches the server: as a Java unicode escape the compiler would put the character in
      // the body, and a raw NUL is invalid JSON, so the NUL cases would pass on a parse error instead of on the
      // rule they are meant to check
      "{\"name\":\"\\u3000\"}",
      "{\"name\":\"\\u2003\\u2028\"}",
      // PostgreSQL cannot store a NUL in a text column, so these must be 400 from the domain, never 500
      "{\"name\":\"Queima\\u00002028\"}",
      "{\"description\":\"Outra\\u0000semana\"}",
      "{\"organiserName\":\"Outra\"}",
      "{\"status\":\"Closed\"}",
      "{\"version\":9}",
      "{\"joinLink\":\"/join/x\"}"})
  @DisplayName("US-10 AC-1 a body that asks for nothing, for an impossible range or for a field that is not "
      + "editable is refused and costs no version")
  void anInvalidBodyIsRefused(String body) {
    var admin = UUID.randomUUID();
    var eventId = eventWithAdmin("Published", admin);

    assertThat(patch(edit(eventId, 1), admin, body).statusCode()).isEqualTo(400);

    assertThat(storedDetails(eventId)).isEqualTo("Queima das Fitas 2027|2027-05-02|2027-05-09|Semana academica|1");
    assertThat(changes(eventId)).isEmpty();
  }

  @Test
  @DisplayName("US-10 AC-1 a name of 100 characters is taken and one of 101 is refused")
  void theNameKeepsItsBounds() {
    var admin = UUID.randomUUID();
    var eventId = eventWithAdmin("Published", admin);

    assertThat(patch(edit(eventId, 1), admin, "{\"name\":\"%s\"}".formatted("n".repeat(101))).statusCode())
        .isEqualTo(400);
    assertThat(patch(edit(eventId, 1), admin, "{\"name\":\"%s\"}".formatted("n".repeat(100))).statusCode())
        .isEqualTo(200);
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @CsvSource({"Suspended,Published", "Closed,"})
  @DisplayName("US-10 AC-1 a suspended or closed event takes no edit")
  void aSuspendedOrClosedEventTakesNoEdit(String status, String previous) {
    var admin = UUID.randomUUID();
    var eventId = insertEvent(status, previous, "CODE-" + UUID.randomUUID());
    member(eventId, admin, Role.EventAdmin, Status.Active, 1);

    var response = patch(edit(eventId, 1), admin, "{\"name\":\"%s\"}".formatted(NEW_NAME));

    assertThat(response.statusCode()).isEqualTo(409);
    assertThat(response.body()).contains("This event is not open to changes.");
    assertThat(changes(eventId)).isEmpty();
  }

  @Test
  @DisplayName("US-10 AC-1 a stale version is a conflict and changes nothing, and the version read works")
  void aStaleVersionIsAConflict() {
    var admin = UUID.randomUUID();
    var eventId = eventWithAdmin("Published", admin);
    assertThat(patch(edit(eventId, 1), admin, "{\"name\":\"%s\"}".formatted(NEW_NAME)).statusCode()).isEqualTo(200);

    var stale = patch(edit(eventId, 1), admin, "{\"description\":\"Outra semana\"}");

    assertThat(stale.statusCode()).isEqualTo(409);
    assertThat(stale.body()).contains("This event changed meanwhile; read it again.");
    assertThat(storedDetails(eventId)).isEqualTo(NEW_NAME + "|2027-05-02|2027-05-09|Semana academica|2");
    assertThat(changes(eventId)).hasSize(1);
    // The version the read answers is the one the next edit needs (D3)
    var current = ApiClient.json(get(eventId, admin)).get("version");
    assertThat(patch(edit(eventId, current), admin, "{\"description\":\"Outra semana\"}").statusCode())
        .isEqualTo(200);
  }

  @ParameterizedTest(name = "[{index}] version \"{0}\"")
  @ValueSource(strings = {"", "0", "abc", "1.5"})
  @DisplayName("US-10 AC-1 a missing or malformed version is refused before anything is written")
  void aMissingOrMalformedVersionIsRefused(String version) {
    var admin = UUID.randomUUID();
    var eventId = eventWithAdmin("Published", admin);
    var path = version.isEmpty() ? "/api/v1/events/" + eventId : edit(eventId, version);

    assertThat(patch(path, admin, "{\"name\":\"%s\"}".formatted(NEW_NAME)).statusCode()).isEqualTo(400);

    assertThat(changes(eventId)).isEmpty();
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @CsvSource({"Draft,404", "Published,403"})
  @DisplayName("US-10 AC-2 a participant of a published event is refused, and one of a draft is not even told it "
      + "exists")
  void aParticipantIsRefused(String status, int expected) {
    var participant = UUID.randomUUID();
    var eventId = insertEvent(status, null, "Draft".equals(status) ? null : "CODE-1");
    member(eventId, participant, Role.RegularUser, Status.Active, 1);

    var response = patch(edit(eventId, 1), participant, "{\"name\":\"%s\"}".formatted(NEW_NAME));

    assertThat(response.statusCode()).isEqualTo(expected);
    assertThat(changes(eventId)).isEmpty();
    assertThat(storedDetails(eventId)).startsWith("Queima das Fitas 2027|");
  }

  @Test
  @DisplayName("US-10 AC-2 a non-member, an EventAdmin of another event and a removed member are all 404")
  void outsidersAreAllTheSameNotFound() {
    var eventId = eventWithAdmin("Published", UUID.randomUUID());
    var otherEvent = eventWithAdmin("Published", UUID.randomUUID());
    var stranger = UUID.randomUUID();
    var otherAdmin = UUID.randomUUID();
    member(otherEvent, otherAdmin, Role.EventAdmin, Status.Active, 1);
    var removed = UUID.randomUUID();
    member(eventId, removed, Role.EventAdmin, Status.Removed, 1);

    for (var user : List.of(stranger, otherAdmin, removed)) {
      assertThat(patch(edit(eventId, 1), user, "{\"name\":\"%s\"}".formatted(NEW_NAME)).statusCode())
          .isEqualTo(404);
    }
    assertThat(changes(eventId)).isEmpty();
  }

  @Test
  @DisplayName("US-10 AC-2 an event that is not there is 404, and a malformed id is 400")
  void anUnknownEventIsNotFoundAndAMalformedIdIsBadRequest() {
    var admin = UUID.randomUUID();

    assertThat(patch(edit(UUID.randomUUID(), 1), admin, "{\"name\":\"%s\"}".formatted(NEW_NAME)).statusCode())
        .isEqualTo(404);
    assertThat(patch(edit("not-a-uuid", 1), admin, "{\"name\":\"%s\"}".formatted(NEW_NAME)).statusCode())
        .isEqualTo(400);
  }

  @Test
  @DisplayName("US-10 AC-1 the edit is recorded with who made it, when and which fields, and never with a value")
  void theEditIsRecordedWithoutAnyValue(CapturedOutput output) {
    var admin = UUID.randomUUID();
    var eventId = eventWithAdmin("Published", admin);

    assertThat(patch(edit(eventId, 1), admin, """
        {"name":"%s","description":"Outra semana"}""".formatted(NEW_NAME)).statusCode()).isEqualTo(200);

    assertThat(output.getOut()).contains("Edited an event's details (US-10)")
        .contains(admin.toString()).contains(eventId.toString()).contains("name,description")
        .doesNotContain(NEW_NAME).doesNotContain("Outra semana");
  }
}
