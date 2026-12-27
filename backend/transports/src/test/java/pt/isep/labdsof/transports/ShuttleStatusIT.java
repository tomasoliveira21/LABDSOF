package pt.isep.labdsof.transports;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;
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

/** Specs US-38 AC-1 to AC-4, D2 to D7, and #331: marking departures late, or a shuttle cancelled, through the API. */
@ExtendWith(OutputCaptureExtension.class)
class ShuttleStatusIT extends IntegrationTest {

  private static final String TRINDADE = "{\"destination\":\"Trindade\",\"scheduledAt\":\"2027-05-08T23:00:00Z\"}";
  private static final String BOAVISTA = "{\"destination\":\"Boavista\",\"scheduledAt\":\"2027-05-08T23:30:00Z\"}";
  /** Clears every delay and a cancellation (US-38 D4). */
  private static final String CLEAR = "{\"delayMinutes\":0}";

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

  /** The body of a delay of the departures it names. */
  private static String late(int minutes, String... departures) {
    return "{\"delayMinutes\":" + minutes + ",\"departures\":[" + String.join(",", departures) + "]}";
  }

  private static String late(int minutes, String note, List<String> departures) {
    return "{\"delayMinutes\":" + minutes + ",\"note\":\"" + note + "\",\"departures\":["
        + String.join(",", departures) + "]}";
  }

  private UUID shuttle(UUID eventId, UUID userId) {
    return shuttle(eventId, userId, TRINDADE, BOAVISTA);
  }

  private UUID shuttle(UUID eventId, UUID userId, String... departures) {
    var created = post("/api/v1/events/" + eventId + "/transport-options", userId,
        "{\"mode\":\"Shuttle\",\"name\":\"Shuttle Trindade\",\"departures\":["
            + String.join(",", departures) + "]}");
    assertThat(created.statusCode()).isEqualTo(201);
    return UUID.fromString((String) ApiClient.json(created).get("optionId"));
  }

  private HttpResponse<String> delay(UUID eventId, UUID userId, UUID optionId, String body, String... headers) {
    return post("/api/v1/events/" + eventId + "/transport-options/" + optionId + "/delay", userId, body, headers);
  }

  private HttpResponse<String> cancel(UUID eventId, UUID userId, UUID optionId, String... headers) {
    return post("/api/v1/events/" + eventId + "/transport-options/" + optionId + "/cancel", userId, null, headers);
  }

  private HttpResponse<String> patch(UUID eventId, UUID userId, UUID optionId, long version, String departure) {
    return new ApiClient(port).send("PATCH", "/api/v1/events/" + eventId + "/transport-options/" + optionId,
        "Bearer " + JWKS.valid(userId.toString()),
        "{\"version\":" + version + ",\"name\":\"Shuttle Boavista\",\"departures\":[" + departure + "]}",
        "Content-Type", "application/json");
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
  @DisplayName("US-38 AC-1 a delay is stored with its time and moves the expected time of the departures it names")
  void delayed() {
    var eventId = event(EventStatus.Published);
    var admin = member(eventId, Role.EventAdmin, Status.Active);
    var optionId = shuttle(eventId, admin);

    var response = delay(eventId, admin, optionId, late(15, "driver on the way", List.of(TRINDADE, BOAVISTA)));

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
    delay(eventId, admin, optionId, late(15, TRINDADE));

    var response = delay(eventId, admin, optionId, CLEAR);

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
    delay(eventId, admin, optionId, late(15, TRINDADE));

    var response = cancel(eventId, admin, optionId);

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(ApiClient.json(response)).containsEntry("status", "Cancelled").doesNotContainKey("delayMinutes")
        .doesNotContainKey("note");
    // The expected times stay: nobody waits for a cancelled shuttle (D4)
    assertThat(departures(response).getFirst()).containsEntry("expectedAt", "2027-05-08T23:15:00Z");
    assertThat(cancel(eventId, admin, optionId).statusCode()).isEqualTo(200);

    var refused = delay(eventId, admin, optionId, late(15, TRINDADE));
    ApiClient.assertProblem(refused, 409);
    assertThat(detail(refused)).isEqualTo("This shuttle is cancelled; clear it with a delay of 0 first.");

    var back = delay(eventId, admin, optionId, CLEAR);
    assertThat(ApiClient.json(back)).containsEntry("status", "Scheduled");
  }

  @Test
  @DisplayName("#331 D7 changing a delayed shuttle keeps the delay of the departures the PATCH leaves as they were, "
      + "though it sends no expected time; one it moves starts on time")
  void changeOfADelayedShuttle() {
    var eventId = event(EventStatus.Published);
    var admin = member(eventId, Role.EventAdmin, Status.Active);
    var optionId = shuttle(eventId, admin);
    delay(eventId, admin, optionId, late(15, TRINDADE));

    var changed = patch(eventId, admin, optionId, 1, TRINDADE);

    assertThat(changed.statusCode()).isEqualTo(200);
    assertThat(ApiClient.json(changed)).containsEntry("status", "Delayed").containsEntry("delayMinutes", 15)
        .containsEntry("name", "Shuttle Boavista").containsEntry("version", 2);
    assertThat(departures(changed)).singleElement()
        .satisfies(departure -> assertThat(departure).containsEntry("expectedAt", "2027-05-08T23:15:00Z"));

    var moved = patch(eventId, admin, optionId, 2, TRINDADE.replace("23:00", "23:10"));
    assertThat(ApiClient.json(moved)).containsEntry("status", "Scheduled").doesNotContainKey("delayMinutes");
    assertThat(departures(moved)).containsExactly(
        Map.of("destination", "Trindade", "scheduledAt", "2027-05-08T23:10:00Z"));
  }

  @Test
  @DisplayName("#331 AC-1 a departure that left on time keeps its time when the next one is delayed")
  void theOneThatLeftKeepsItsTime() {
    var eventId = event(EventStatus.Published);
    var admin = member(eventId, Role.EventAdmin, Status.Active);
    var optionId = shuttle(eventId, admin);

    var response = delay(eventId, admin, optionId, late(60, BOAVISTA));

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(ApiClient.json(response)).containsEntry("status", "Delayed").containsEntry("delayMinutes", 60);
    assertThat(departures(response)).containsExactly(
        Map.of("destination", "Trindade", "scheduledAt", "2027-05-08T23:00:00Z"),
        Map.of("destination", "Boavista", "scheduledAt", "2027-05-08T23:30:00Z",
            "expectedAt", "2027-05-09T00:30:00Z"));
  }

  @Test
  @DisplayName("#331 AC-2 a departure that is late and still to leave gets the delay after its scheduled time")
  void delayedAfterItsTime() {
    var eventId = event(EventStatus.Published);
    var admin = member(eventId, Role.EventAdmin, Status.Active);
    var tenMinutesAgo = Instant.now().truncatedTo(ChronoUnit.SECONDS).minusSeconds(600);
    var waiting = "{\"destination\":\"Trindade\",\"scheduledAt\":\"" + tenMinutesAgo + "\"}";
    var optionId = shuttle(eventId, admin, waiting);

    var response = delay(eventId, admin, optionId, late(30, waiting));

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(departures(response)).singleElement().satisfies(departure ->
        assertThat(Instant.parse((String) departure.get("expectedAt"))).isEqualTo(tenMinutesAgo.plusSeconds(1800)));
  }

  @Test
  @DisplayName("#331 AC-3 each departure keeps its own delay, and a 0 clears only the one it names")
  void eachItsOwnDelay() {
    var eventId = event(EventStatus.Published);
    var admin = member(eventId, Role.EventAdmin, Status.Active);
    var optionId = shuttle(eventId, admin);
    delay(eventId, admin, optionId, late(30, TRINDADE));

    var both = delay(eventId, admin, optionId, late(10, BOAVISTA));
    assertThat(ApiClient.json(both)).containsEntry("status", "Delayed").containsEntry("delayMinutes", 30);
    assertThat(departures(both)).extracting(departure -> departure.get("expectedAt"))
        .containsExactly("2027-05-08T23:30:00Z", "2027-05-08T23:40:00Z");

    var one = delay(eventId, admin, optionId, late(0, TRINDADE));
    assertThat(ApiClient.json(one)).containsEntry("status", "Delayed").containsEntry("delayMinutes", 10);
    assertThat(departures(one)).extracting(departure -> departure.get("expectedAt"))
        .containsExactly(null, "2027-05-08T23:40:00Z");

    var none = delay(eventId, admin, optionId, late(0, BOAVISTA));
    assertThat(ApiClient.json(none)).containsEntry("status", "Scheduled").doesNotContainKey("delayMinutes");
  }

  @Test
  @DisplayName("#331 D3 a departure the shuttle does not have is 409, and the known one named with it is not delayed")
  void unknownDeparture() {
    var eventId = event(EventStatus.Published);
    var admin = member(eventId, Role.EventAdmin, Status.Active);
    var optionId = shuttle(eventId, admin, TRINDADE);
    var bare = shuttle(eventId, admin, new String[0]);

    var response = delay(eventId, admin, optionId, late(15, TRINDADE, BOAVISTA));

    ApiClient.assertProblem(response, 409);
    assertThat(detail(response)).isEqualTo("This shuttle has no such departure; read it again.");
    assertThat(jdbc.sql("""
        SELECT count(*) FROM transport_option o JOIN transport_departure d USING (option_id)
        WHERE option_id = :id AND o.status = 'Scheduled' AND o.status_changed_at IS NULL AND d.expected_at IS NULL
        """).param("id", optionId).query(Integer.class).single()).isOne();
    // A shuttle with no departures has none to delay
    ApiClient.assertProblem(delay(eventId, admin, bare, late(15, TRINDADE)), 409);
    ApiClient.assertProblem(delay(eventId, admin, bare, late(15)), 400);
  }

  @Test
  @DisplayName("#331 D4 a 0 that names a departure does not bring a cancelled shuttle back")
  void clearOfOneOnACancelledShuttle() {
    var eventId = event(EventStatus.Published);
    var admin = member(eventId, Role.EventAdmin, Status.Active);
    var optionId = shuttle(eventId, admin);
    cancel(eventId, admin, optionId);

    var refused = delay(eventId, admin, optionId, late(0, TRINDADE));

    ApiClient.assertProblem(refused, 409);
    assertThat(detail(refused)).isEqualTo("This shuttle is cancelled; clear it with a delay of 0 first.");
  }

  @Test
  @DisplayName("#331 D2 a delay names at most 50 departures")
  void tooManyDepartures() {
    var eventId = event(EventStatus.Published);
    var admin = member(eventId, Role.EventAdmin, Status.Active);
    var optionId = shuttle(eventId, admin);
    var named = IntStream.range(0, 51).mapToObj(i -> TRINDADE.replace("23:00:00", "22:00:%02d".formatted(i)))
        .toArray(String[]::new);

    ApiClient.assertProblem(delay(eventId, admin, optionId, late(15, named)), 400);
    ApiClient.assertProblem(delay(eventId, admin, optionId, late(15, Arrays.copyOf(named, 50))), 409);
  }

  @Test
  @DisplayName("US-38 D3 a float or a string is not an integer, so it cannot un-cancel a shuttle: the contract says "
      + "integer, and Jackson used to truncate 0.5 and read \"0\" as the 0 that D4 makes a clear")
  void coercedDelayDoesNotUnCancel() {
    var eventId = event(EventStatus.Published);
    var admin = member(eventId, Role.EventAdmin, Status.Active);
    var optionId = shuttle(eventId, admin);
    assertThat(cancel(eventId, admin, optionId).statusCode()).isEqualTo(200);

    for (var body : List.of("{\"delayMinutes\":0.5}", "{\"delayMinutes\":\"0\"}",
        "{\"delayMinutes\":\"15\",\"departures\":[" + TRINDADE + "]}")) {
      ApiClient.assertProblem(delay(eventId, admin, optionId, body), 400);
      assertThat(jdbc.sql("SELECT status FROM transport_option WHERE option_id = :id").param("id", optionId)
          .query(String.class).single()).isEqualTo("Cancelled");
    }
    // Only a real 0 clears it
    assertThat(ApiClient.json(delay(eventId, admin, optionId, CLEAR)))
        .containsEntry("status", "Scheduled");
  }

  @Test
  @DisplayName("US-38 D4 a cancellation keeps the note of the delay that came before it")
  void cancellationKeepsTheNote() {
    var eventId = event(EventStatus.Published);
    var admin = member(eventId, Role.EventAdmin, Status.Active);
    var optionId = shuttle(eventId, admin);
    delay(eventId, admin, optionId, late(15, "driver stuck", List.of(TRINDADE)));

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

    var delayed = delay(eventId, admin, optionId, late(15, TRINDADE));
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

    var answers = List.of(delay(eventId, UUID.randomUUID(), optionId, late(15, TRINDADE)),
        delay(eventId, removed, optionId, late(15, TRINDADE)),
        delay(UUID.randomUUID(), removed, optionId, late(15, TRINDADE)),
        delay(suspended, suspendedAdmin, optionId, late(15, TRINDADE)),
        cancel(eventId, UUID.randomUUID(), optionId));

    answers.forEach(response -> ApiClient.assertProblem(response, 404));
    assertThat(answers.stream().map(ShuttleStatusIT::problem).distinct()).hasSize(1);
    assertThat(detail(answers.getFirst())).isEqualTo("Event not found.");

    // The option belongs to another event, so it is not this one's to change
    var elsewhere = delay(other, otherAdmin, optionId, late(15, TRINDADE));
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

    assertThat(delay(eventId, logistics, optionId, late(10, TRINDADE)).statusCode()).isEqualTo(200);
    ApiClient.assertProblem(delay(eventId, mapper, optionId, late(10, TRINDADE)), 403);
    ApiClient.assertProblem(cancel(eventId, deleted, optionId), 403);

    copies.upsertIfNewer(new EventCopy(eventId, EventStatus.Closed, 2));
    var closed = cancel(eventId, admin, optionId);
    ApiClient.assertProblem(closed, 409);
    assertThat(detail(closed)).isEqualTo("This event is closed.");
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @CsvSource(delimiter = '|', textBlock = """
      no delay       | {} |
      1441 minutes   | {"delayMinutes":1441,"departures":[T]} |
      negative       | {"delayMinutes":-1,"departures":[T]} |
      no departures  | {"delayMinutes":15} | A delay names the departures that are late.
      an empty list  | {"delayMinutes":15,"departures":[]} | A delay names the departures that are late.
      a repeated one | {"delayMinutes":15,"departures":[T,T]} | A departure is repeated.
      an empty one   | {"delayMinutes":15,"departures":[null]} | A departure is empty.
      no time        | {"delayMinutes":15,"departures":[{"destination":"Trindade"}]} |
      its own time   | {"delayMinutes":15,"departures":[{"destination":"Trindade","scheduledAt":"2027-05-08T23:00:00Z","expectedAt":"2027-05-08T23:40:00Z"}]} |
      blank note     | {"delayMinutes":15,"departures":[T],"note":"  "} | The note is blank.
      201 characters | {"delayMinutes":15,"departures":[T],"note":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"} |
      unknown field  | {"delayMinutes":15,"departures":[T],"minutes":2} |
      a float        | {"delayMinutes":0.5} |
      a string       | {"delayMinutes":"15","departures":[T]} |
      zero as text   | {"delayMinutes":"0"} |
      """)
  @DisplayName("US-38 D3, #331 D2 a delay outside its bounds, with a blank or too long note, an unknown field, or "
      + "departures that are missing or not right, gets 400")
  void badDelays(String name, String body, String expectedDetail) {
    var eventId = event(EventStatus.Published);
    var admin = member(eventId, Role.EventAdmin, Status.Active);
    var optionId = shuttle(eventId, admin);

    var response = delay(eventId, admin, optionId,
        body.replace("[T", "[" + TRINDADE).replace(",T]", "," + TRINDADE + "]"));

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

    delay(eventId, admin, optionId, late(15, "Driver-Note-Test", List.of(TRINDADE)),
        "X-Correlation-Id", "us38-delay");
    cancel(eventId, admin, optionId, "X-Correlation-Id", "us38-cancel");

    assertThat(logLines(output)).filteredOn(line -> "us38-delay".equals(line.get("correlationId"))
            && optionId.toString().equals(line.get("optionId")))
        .singleElement()
        .satisfies(line -> assertThat(line).containsEntry("eventId", eventId.toString())
            .containsEntry("status", "Delayed").containsEntry("delayMinutes", "15")
            // How many departures it named (#331 D8), never where they go
            .containsEntry("departures", "1").doesNotContainValue("Trindade")
            .containsEntry("userId", admin.toString()).containsEntry("level", "INFO"));
    // A cancel carries no minutes, so the key is left out rather than logged as the string "null"
    assertThat(logLines(output)).filteredOn(line -> "us38-cancel".equals(line.get("correlationId"))
            && "Cancelled".equals(line.get("status")))
        .singleElement()
        .satisfies(line -> assertThat(line).doesNotContainKeys("delayMinutes", "departures"));
    assertThat(output.getOut()).doesNotContain("Driver-Note-Test").doesNotContain("delayMinutes\":\"null");
  }
}
