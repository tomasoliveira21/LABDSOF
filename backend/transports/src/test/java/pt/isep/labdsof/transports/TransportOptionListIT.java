package pt.isep.labdsof.transports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import pt.isep.labdsof.transports.domain.EventCopy;
import pt.isep.labdsof.transports.domain.EventStatus;
import pt.isep.labdsof.transports.domain.Membership;
import pt.isep.labdsof.transports.domain.Membership.Role;
import pt.isep.labdsof.transports.domain.Membership.Status;
import pt.isep.labdsof.transports.domain.TransportStop;

/** Spec US-39 AC-1 to AC-5, D2 to D7: a member reads the event's shuttles and bus routes. */
@ExtendWith(OutputCaptureExtension.class)
class TransportOptionListIT extends IntegrationTest {

  private static final String CORRELATION_ID = "X-Correlation-Id";
  private static final String TRINDADE = "{\"destination\":\"Trindade\",\"scheduledAt\":\"2027-05-08T22:00:00Z\"}";
  private static final String BOAVISTA = "{\"destination\":\"Boavista\",\"scheduledAt\":\"2027-05-08T22:30:00Z\"}";

  private UUID event(EventStatus status) {
    var eventId = UUID.randomUUID();
    copies.upsertIfNewer(new EventCopy(eventId, status, 1));
    return eventId;
  }

  private UUID member(UUID eventId, Role role, Status status) {
    var userId = UUID.randomUUID();
    copies.upsertIfNewer(new Membership(eventId, userId, role, status, Set.of(), 1));
    return userId;
  }

  private UUID admin(UUID eventId) {
    return member(eventId, Role.EventAdmin, Status.Active);
  }

  private UUID participant(UUID eventId) {
    return member(eventId, Role.RegularUser, Status.Active);
  }

  private void stop(UUID poiId, UUID eventId, String name, boolean deleted, long version) {
    copies.upsertIfNewer(new TransportStop(poiId, eventId, 1, name, 0.5, 0.5, deleted, version));
  }

  private static String path(UUID eventId) {
    return "/api/v1/events/" + eventId + "/transport-options";
  }

  private HttpResponse<String> send(String method, String path, UUID userId, String body, String... headers) {
    return new ApiClient(port).send(method, path, "Bearer " + JWKS.valid(userId.toString()), body, headers);
  }

  private HttpResponse<String> get(UUID eventId, UUID userId, String... headers) {
    return send("GET", path(eventId), userId, null, headers);
  }

  private static String shuttle(String stops, String... departures) {
    return "{\"mode\":\"Shuttle\",\"name\":\"Shuttle Trindade\",\"stopPoiIds\":[%s],\"departures\":[%s]}"
        .formatted(stops, String.join(",", departures));
  }

  /** Adds the option and returns its id. */
  private UUID add(UUID eventId, UUID userId, String body) {
    var response = send("POST", path(eventId), userId, body);
    assertThat(response.statusCode()).isEqualTo(201);
    return UUID.fromString((String) ApiClient.json(response).get("optionId"));
  }

  @SuppressWarnings("unchecked")
  private static List<Map<String, Object>> list(HttpResponse<String> response, String field) {
    assertThat(response.statusCode()).isEqualTo(200);
    return (List<Map<String, Object>>) ApiClient.json(response).get(field);
  }

  /** The only option of the event, as this member reads it. */
  private Map<String, Object> only(UUID eventId, UUID userId) {
    var items = list(get(eventId, userId), "items");
    assertThat(items).hasSize(1);
    return items.getFirst();
  }

  /** The Problem without its {@code instance}, which names the request's path. */
  private static Map<String, Object> problem(HttpResponse<String> response) {
    var body = new HashMap<>(ApiClient.json(response));
    body.remove("instance");
    return body;
  }

  @Test
  @DisplayName("US-39 AC-1 a participant sees each shuttle's stops and departures, and the bus routes")
  void listed() {
    var eventId = event(EventStatus.Published);
    var admin = admin(eventId);
    var north = UUID.randomUUID();
    stop(north, eventId, "Paragem Norte", false, 1);
    var shuttle = add(eventId, admin, shuttle("\"" + north + "\"", BOAVISTA, TRINDADE));
    var route = add(eventId, admin, "{\"mode\":\"ExternalBus\",\"externalRoute\":\"205\"}");

    var response = get(eventId, participant(eventId));

    var items = list(response, "items");
    assertThat(items).hasSize(2);
    assertThat(items.getFirst()).containsOnlyKeys("optionId", "mode", "name", "version", "status", "lastUpdatedAt",
            "stopPoiIds", "departures")
        .containsEntry("optionId", shuttle.toString()).containsEntry("mode", "Shuttle")
        .containsEntry("name", "Shuttle Trindade").containsEntry("version", 1).containsEntry("status", "Scheduled")
        .containsEntry("stopPoiIds", List.of(north.toString()))
        .containsEntry("departures", List.of(
            Map.of("destination", "Trindade", "scheduledAt", "2027-05-08T22:00:00Z"),
            Map.of("destination", "Boavista", "scheduledAt", "2027-05-08T22:30:00Z")));
    assertThat(items.get(1)).containsOnlyKeys("optionId", "mode", "externalRoute", "version", "status",
            "lastUpdatedAt", "stopPoiIds", "departures")
        .containsEntry("optionId", route.toString()).containsEntry("mode", "ExternalBus")
        .containsEntry("externalRoute", "205");
    assertThat(list(response, "stops")).containsExactly(Map.of("poiId", north.toString(), "name", "Paragem Norte"));
  }

  @Test
  @DisplayName("US-39 AC-2 a delay shows with its minutes, its time and the new times; a cancellation with its time; a "
      + "clear with none of it")
  void statusShown() {
    var eventId = event(EventStatus.Published);
    var admin = admin(eventId);
    var reader = participant(eventId);
    var option = path(eventId) + "/" + add(eventId, admin, shuttle("", TRINDADE));

    var delayed = ApiClient.json(send("POST", option + "/delay", admin,
        "{\"delayMinutes\":15,\"departures\":[" + TRINDADE + "]}"));
    assertThat(only(eventId, reader)).containsEntry("status", "Delayed").containsEntry("delayMinutes", 15)
        .containsEntry("statusChangedAt", delayed.get("statusChangedAt"))
        .containsEntry("lastUpdatedAt", delayed.get("statusChangedAt"))
        .containsEntry("departures", List.of(Map.of("destination", "Trindade",
            "scheduledAt", "2027-05-08T22:00:00Z", "expectedAt", "2027-05-08T22:15:00Z")));

    var cancelled = ApiClient.json(send("POST", option + "/cancel", admin, null));
    assertThat(only(eventId, reader)).containsEntry("status", "Cancelled").doesNotContainKey("delayMinutes")
        .containsEntry("statusChangedAt", cancelled.get("statusChangedAt"))
        .containsEntry("lastUpdatedAt", cancelled.get("statusChangedAt"));

    send("POST", option + "/delay", admin, "{\"delayMinutes\":0}");
    assertThat(only(eventId, reader)).containsEntry("status", "Scheduled").doesNotContainKey("delayMinutes")
        .containsEntry("departures", List.of(Map.of("destination", "Trindade",
            "scheduledAt", "2027-05-08T22:00:00Z")));
  }

  @Test
  @DisplayName("US-39 AC-4 the team's note is sent to the EventAdmin and never to a participant")
  void noteForTheTeamOnly() {
    var eventId = event(EventStatus.Published);
    var admin = admin(eventId);
    var optionId = add(eventId, admin, shuttle("", TRINDADE));
    send("POST", path(eventId) + "/" + optionId + "/delay", admin,
        "{\"delayMinutes\":15,\"departures\":[" + TRINDADE + "],\"note\":\"driver on the way\"}");

    assertThat(only(eventId, admin)).containsEntry("note", "driver on the way");
    var seen = get(eventId, participant(eventId));
    assertThat(list(seen, "items")).hasSize(1);
    assertThat(seen.body()).doesNotContain("\"note\"").doesNotContain("driver on the way");
  }

  @Test
  @DisplayName("US-39 D5 a departure in the past is still in the answer, for the form that sends the list back")
  void pastDeparture() {
    var eventId = event(EventStatus.Published);
    add(eventId, admin(eventId),
        shuttle("", "{\"destination\":\"Trindade\",\"scheduledAt\":\"2020-01-01T00:00:00Z\"}"));

    assertThat(only(eventId, participant(eventId))).containsEntry("departures",
        List.of(Map.of("destination", "Trindade", "scheduledAt", "2020-01-01T00:00:00Z")));
  }

  @Test
  @DisplayName("US-39 D6 a stop removed in Events keeps its id on the shuttle and has no name in the answer")
  void removedStop() {
    var eventId = event(EventStatus.Published);
    var stop = UUID.randomUUID();
    stop(stop, eventId, "Paragem Norte", false, 1);
    add(eventId, admin(eventId), shuttle("\"" + stop + "\"", TRINDADE));
    stop(stop, eventId, "Paragem Norte", true, 2);

    var response = get(eventId, participant(eventId));

    assertThat(list(response, "items").getFirst()).containsEntry("stopPoiIds", List.of(stop.toString()));
    assertThat(list(response, "stops")).isEmpty();
  }

  @Test
  @DisplayName("US-39 D2 an event with no option answers two empty lists")
  void nothingYet() {
    var eventId = event(EventStatus.Published);

    var response = get(eventId, participant(eventId));

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(ApiClient.json(response)).isEqualTo(Map.of("items", List.of(), "stops", List.of()));
  }

  @Test
  @DisplayName("US-39 D7 the answers to POST, PATCH and /delay carry no lastUpdatedAt")
  void writesWithoutLastUpdate() {
    var eventId = event(EventStatus.Published);
    var admin = admin(eventId);
    var added = send("POST", path(eventId), admin, shuttle("", TRINDADE));
    var option = path(eventId) + "/" + ApiClient.json(added).get("optionId");
    var changed = send("PATCH", option, admin,
        "{\"version\":1,\"name\":\"Shuttle\",\"departures\":[" + TRINDADE + "]}");
    var delayed = send("POST", option + "/delay", admin, "{\"delayMinutes\":15,\"departures\":[" + TRINDADE + "]}");

    assertThat(List.of(added.statusCode(), changed.statusCode(), delayed.statusCode())).containsExactly(201, 200, 200);
    assertThat(List.of(added, changed, delayed))
        .allSatisfy(answer -> assertThat(ApiClient.json(answer)).doesNotContainKey("lastUpdatedAt"));
  }

  @Test
  @DisplayName("US-39 D3 a RegularUser of a draft gets 404 and its EventAdmin 200; a closed event answers both")
  void statusesRead() {
    var draft = event(EventStatus.Draft);
    ApiClient.assertProblem(get(draft, participant(draft)), 404);
    assertThat(get(draft, admin(draft)).statusCode()).isEqualTo(200);

    var closed = event(EventStatus.Closed);
    assertThat(get(closed, participant(closed)).statusCode()).isEqualTo(200);
    assertThat(get(closed, admin(closed)).statusCode()).isEqualTo(200);
  }

  @Test
  @DisplayName("US-39 AC-3 a removed member, a non-member, an unknown event and a suspended event get the same 404 "
      + "body")
  void sameNotFound() {
    var eventId = event(EventStatus.Published);
    add(eventId, admin(eventId), shuttle("", TRINDADE));
    var suspended = event(EventStatus.Suspended);

    var answers = List.of(get(eventId, member(eventId, Role.EventAdmin, Status.Removed)),
        get(eventId, admin(event(EventStatus.Published))), get(UUID.randomUUID(), admin(eventId)),
        get(suspended, admin(suspended)));

    answers.forEach(response -> ApiClient.assertProblem(response, 404, "Trindade"));
    assertThat(answers.stream().map(TransportOptionListIT::problem).distinct()).hasSize(1);
    assertThat(ApiClient.json(answers.getFirst())).containsEntry("detail", "Event not found.");
  }

  @Test
  @DisplayName("US-39 AC-5 a refused read logs the audit line with the correlation id; an answered read writes only "
      + "the request line")
  void logged(CapturedOutput output) {
    var eventId = event(EventStatus.Published);
    var outsider = UUID.randomUUID();
    var refusedId = "us39-refused-" + UUID.randomUUID();
    var answeredId = "us39-answered-" + UUID.randomUUID();

    ApiClient.assertProblem(get(eventId, outsider, CORRELATION_ID, refusedId), 404);
    assertThat(get(eventId, participant(eventId), CORRELATION_ID, answeredId).statusCode()).isEqualTo(200);

    var requestLine = "GET " + path(eventId) + " -> 200 in ";
    // The request line is written after the response may have reached the client, so wait for it
    await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(logLines(output))
        .anyMatch(line -> answeredId.equals(line.get("correlationId"))
            && String.valueOf(line.get("message")).startsWith(requestLine)));
    var lines = logLines(output);
    assertThat(lines).filteredOn(line -> refusedId.equals(line.get("correlationId"))
            && "Refused access to an event (US-14)".equals(line.get("message")))
        .singleElement()
        .satisfies(line -> assertThat(line).containsEntry("level", "WARN").containsEntry("refusal", "NOT_A_MEMBER")
            .containsEntry("eventId", eventId.toString()).containsEntry("userId", outsider.toString()));
    assertThat(lines).filteredOn(line -> answeredId.equals(line.get("correlationId")))
        .singleElement()
        .satisfies(line -> assertThat(String.valueOf(line.get("message"))).startsWith(requestLine));
  }
}
