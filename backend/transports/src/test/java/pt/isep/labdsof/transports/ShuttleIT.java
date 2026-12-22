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
import pt.isep.labdsof.transports.domain.TransportStop;

/** Spec US-37 AC-1 and AC-3 to AC-5, D4 to D10: adding, changing and removing an option through the API. */
@ExtendWith(OutputCaptureExtension.class)
class ShuttleIT extends IntegrationTest {

  private static final String DEPARTURE = "{\"destination\":\"Trindade\",\"scheduledAt\":\"2027-05-08T23:14:05Z\"}";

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

  private UUID stop(UUID eventId, boolean deleted) {
    var poiId = UUID.randomUUID();
    copies.upsertIfNewer(new TransportStop(poiId, eventId, 1, "Paragem Trindade", 0.5, 0.5, deleted, 1));
    return poiId;
  }

  private HttpResponse<String> post(UUID eventId, UUID userId, String body, String... headers) {
    return send("POST", "/api/v1/events/" + eventId + "/transport-options", userId, body, headers);
  }

  private HttpResponse<String> patch(UUID eventId, UUID userId, UUID optionId, String body) {
    return send("PATCH", "/api/v1/events/" + eventId + "/transport-options/" + optionId, userId, body);
  }

  private HttpResponse<String> delete(UUID eventId, UUID userId, UUID optionId, String... headers) {
    return send("DELETE", "/api/v1/events/" + eventId + "/transport-options/" + optionId, userId, null, headers);
  }

  private HttpResponse<String> send(String method, String path, UUID userId, String body, String... headers) {
    var all = new String[headers.length + (body == null ? 0 : 2)];
    if (body != null) {
      all[0] = "Content-Type";
      all[1] = "application/json";
    }
    System.arraycopy(headers, 0, all, all.length - headers.length, headers.length);
    return new ApiClient(port).send(method, path, "Bearer " + JWKS.valid(userId.toString()), body, all);
  }

  private static String shuttle(String name, String stops, String departures) {
    return "{\"mode\":\"Shuttle\",\"name\":\"%s\",\"stopPoiIds\":[%s],\"departures\":[%s]}"
        .formatted(name, stops, departures);
  }

  private static String detail(HttpResponse<String> response) {
    return (String) ApiClient.json(response).get("detail");
  }

  private static UUID optionId(HttpResponse<String> response) {
    return UUID.fromString((String) ApiClient.json(response).get("optionId"));
  }

  /** The Problem without its {@code instance}, which names the request's path. */
  private static Map<String, Object> problem(HttpResponse<String> response) {
    var body = new HashMap<>(ApiClient.json(response));
    body.remove("instance");
    return body;
  }

  @Test
  @DisplayName("US-37 AC-1 an EventAdmin adds a shuttle with its stops and departure times")
  void added() {
    var eventId = event(EventStatus.Published);
    var admin = member(eventId, Role.EventAdmin, Status.Active);
    var stop = stop(eventId, false);

    var response = post(eventId, admin, shuttle("Shuttle Trindade", "\"" + stop + "\"", DEPARTURE));

    assertThat(response.statusCode()).isEqualTo(201);
    var body = ApiClient.json(response);
    assertThat(body).containsEntry("mode", "Shuttle").containsEntry("name", "Shuttle Trindade")
        .containsEntry("version", 1).containsEntry("stopPoiIds", List.of(stop.toString()))
        .doesNotContainKey("externalRoute");
    assertThat((List<Map<String, Object>>) body.get("departures")).singleElement()
        .satisfies(departure -> assertThat(departure).containsEntry("destination", "Trindade")
            .containsKey("scheduledAt").doesNotContainKey("expectedAt"));
    var optionId = optionId(response);
    assertThat(response.headers().firstValue("Location"))
        .contains("/api/v1/events/" + eventId + "/transport-options/" + optionId);
    assertThat(jdbc.sql("""
        SELECT mode || ' ' || name || ' ' || version || ' ' || last_updated_by
        FROM transport_option WHERE option_id = :id
        """).param("id", optionId).query(String.class).single())
        .isEqualTo("Shuttle Shuttle Trindade 1 " + admin);
    assertThat(jdbc.sql("SELECT destination FROM transport_departure WHERE option_id = :id")
        .param("id", optionId).query(String.class).single()).isEqualTo("Trindade");
  }

  @Test
  @DisplayName("US-37 AC-1 a shuttle with no stops and no departures is accepted")
  void bare() {
    var eventId = event(EventStatus.Published);

    var response = post(eventId, member(eventId, Role.EventAdmin, Status.Active),
        "{\"mode\":\"Shuttle\",\"name\":\"Shuttle\"}");

    assertThat(response.statusCode()).isEqualTo(201);
    assertThat(ApiClient.json(response)).containsEntry("stopPoiIds", List.of())
        .containsEntry("departures", List.of());
  }

  @Test
  @DisplayName("US-37 AC-2 a member of a team with Transport.Edit adds a shuttle; one without it gets 403")
  void teamPermission() {
    var eventId = event(EventStatus.Draft);
    var logistics = member(eventId, Role.RegularUser, Status.Active, team(eventId, false, Permission.TRANSPORT_EDIT));
    var mapper = member(eventId, Role.RegularUser, Status.Active, team(eventId, false, Permission.MAP_EDIT));
    var deleted = member(eventId, Role.RegularUser, Status.Active, team(eventId, true, Permission.TRANSPORT_EDIT));
    var body = "{\"mode\":\"Shuttle\",\"name\":\"Shuttle\"}";

    assertThat(post(eventId, logistics, body).statusCode()).isEqualTo(201);
    ApiClient.assertProblem(post(eventId, mapper, body), 403);
    ApiClient.assertProblem(post(eventId, deleted, body), 403);
  }

  @Test
  @DisplayName("US-37 AC-4 an outsider, a removed member, an unknown event and a suspended event get the same 404")
  void sameNotFound() {
    var eventId = event(EventStatus.Published);
    var suspended = event(EventStatus.Suspended);
    var removed = member(eventId, Role.EventAdmin, Status.Removed);
    var suspendedAdmin = member(suspended, Role.EventAdmin, Status.Active);
    var optionId = UUID.randomUUID();
    var body = "{\"mode\":\"Shuttle\",\"name\":\"Shuttle\"}";

    var answers = List.of(post(eventId, UUID.randomUUID(), body), post(eventId, removed, body),
        post(UUID.randomUUID(), removed, body), post(suspended, suspendedAdmin, body),
        patch(eventId, UUID.randomUUID(), optionId, "{\"version\":1,\"name\":\"A\"}"),
        delete(eventId, UUID.randomUUID(), optionId));

    answers.forEach(response -> ApiClient.assertProblem(response, 404));
    assertThat(answers.stream().map(ShuttleIT::problem).distinct()).hasSize(1);
    assertThat(detail(answers.getFirst())).isEqualTo("Event not found.");
  }

  @Test
  @DisplayName("US-37 D5 a stop the copy does not hold, one of another event and a removed one are the same 409")
  void unknownStop() {
    var eventId = event(EventStatus.Published);
    var admin = member(eventId, Role.EventAdmin, Status.Active);
    var removed = stop(eventId, true);
    var elsewhere = stop(event(EventStatus.Published), false);

    var answers = List.of(post(eventId, admin, shuttle("Shuttle", "\"" + UUID.randomUUID() + "\"", "")),
        post(eventId, admin, shuttle("Shuttle", "\"" + removed + "\"", "")),
        post(eventId, admin, shuttle("Shuttle", "\"" + elsewhere + "\"", "")));

    answers.forEach(response -> ApiClient.assertProblem(response, 409));
    assertThat(detail(answers.getFirst())).isEqualTo("A stop is not known in this event yet; try again.");
    assertThat(jdbc.sql("SELECT count(*) FROM transport_option WHERE event_id = :e").param("e", eventId)
        .query(Long.class).single()).isZero();
  }

  @Test
  @DisplayName("US-37 D4 a 21st shuttle gets 409")
  void twentyFirst() {
    var eventId = event(EventStatus.Published);
    var admin = member(eventId, Role.EventAdmin, Status.Active);
    for (var i = 0; i < 20; i++) {
      assertThat(post(eventId, admin, "{\"mode\":\"Shuttle\",\"name\":\"Shuttle " + i + "\"}").statusCode())
          .isEqualTo(201);
    }

    var response = post(eventId, admin, "{\"mode\":\"Shuttle\",\"name\":\"One more\"}");

    ApiClient.assertProblem(response, 409);
    assertThat(detail(response)).isEqualTo("This event already has 20 shuttles.");
  }

  @Test
  @DisplayName("US-37 D8 a closed event refuses every write")
  void closed() {
    var eventId = event(EventStatus.Closed);
    var admin = member(eventId, Role.EventAdmin, Status.Active);

    var answers = List.of(post(eventId, admin, "{\"mode\":\"Shuttle\",\"name\":\"Shuttle\"}"),
        patch(eventId, admin, UUID.randomUUID(), "{\"version\":1,\"name\":\"A\"}"),
        delete(eventId, admin, UUID.randomUUID()));

    answers.forEach(response -> ApiClient.assertProblem(response, 409));
    assertThat(detail(answers.getFirst())).isEqualTo("This event is closed.");
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @CsvSource(delimiter = '|', textBlock = """
      no name        | {"mode":"Shuttle"} | The name is blank.
      blank name     | {"mode":"Shuttle","name":"  "} | The name is blank.
      a route        | {"mode":"Shuttle","name":"A","externalRoute":"500"} | A shuttle has no route (US-41 is for bus routes).
      repeated stop  | {"mode":"Shuttle","name":"A","stopPoiIds":["11111111-2222-3333-4444-555555555555","11111111-2222-3333-4444-555555555555"]} | A stop is repeated.
      blank where    | {"mode":"Shuttle","name":"A","departures":[{"destination":" ","scheduledAt":"2027-05-08T23:14:05Z"}]} | A departure's destination is blank.
      twice the same | {"mode":"Shuttle","name":"A","departures":[{"destination":"T","scheduledAt":"2027-05-08T23:14:05Z"},{"destination":"T","scheduledAt":"2027-05-08T23:14:05Z"}]} | A departure is repeated.
      unknown field  | {"mode":"Shuttle","name":"A","version":2} |
      101 characters | {"mode":"Shuttle","name":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"} |
      no time        | {"mode":"Shuttle","name":"A","departures":[{"destination":"T"}]} |
      null departure | {"mode":"Shuttle","name":"A","departures":[null]} | A departure is empty.
      year 300000    | {"mode":"Shuttle","name":"A","departures":[{"destination":"T","scheduledAt":"+300000-01-01T00:00:00Z"}]} | A departure's time is out of range.
      year 1970      | {"mode":"Shuttle","name":"A","departures":[{"destination":"T","scheduledAt":"1970-01-01T00:00:00Z"}]} | A departure's time is out of range.
      """)
  @DisplayName("US-37 D4 a shuttle that breaks a rule of the body gets 400")
  void badRequests(String name, String body, String expectedDetail) {
    var eventId = event(EventStatus.Published);

    var response = post(eventId, member(eventId, Role.EventAdmin, Status.Active), body);

    ApiClient.assertProblem(response, 400);
    if (expectedDetail != null) {
      assertThat(detail(response)).isEqualTo(expectedDetail);
    }
  }

  @Test
  @DisplayName("US-37 AC-3 a change replaces the state and moves the version on; the older read gets 409")
  void changed() {
    var eventId = event(EventStatus.Published);
    var admin = member(eventId, Role.EventAdmin, Status.Active);
    var stop = stop(eventId, false);
    var optionId = optionId(post(eventId, admin, shuttle("Shuttle Trindade", "\"" + stop + "\"", DEPARTURE)));

    var response = patch(eventId, admin, optionId, "{\"version\":1,\"name\":\"Shuttle Boavista\"}");

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(ApiClient.json(response)).containsEntry("name", "Shuttle Boavista").containsEntry("version", 2)
        .containsEntry("stopPoiIds", List.of()).containsEntry("departures", List.of());
    var stale = patch(eventId, admin, optionId, "{\"version\":1,\"name\":\"Shuttle Campanhã\"}");
    ApiClient.assertProblem(stale, 409);
    assertThat(detail(stale)).isEqualTo("This option changed meanwhile; read it again.");
  }

  @Test
  @DisplayName("US-37 D5 a change that adds a stop the copy does not hold is refused, and the option is untouched")
  void changeAddingUnknownStop() {
    var eventId = event(EventStatus.Published);
    var admin = member(eventId, Role.EventAdmin, Status.Active);
    var optionId = optionId(post(eventId, admin, shuttle("Shuttle", "", "")));

    var response = patch(eventId, admin, optionId,
        "{\"version\":1,\"name\":\"Shuttle\",\"stopPoiIds\":[\"" + UUID.randomUUID() + "\"]}");

    ApiClient.assertProblem(response, 409);
    assertThat(detail(response)).isEqualTo("A stop is not known in this event yet; try again.");
    assertThat(jdbc.sql("SELECT version FROM transport_option WHERE option_id = :id").param("id", optionId)
        .query(Integer.class).single()).isEqualTo(1);
  }

  @Test
  @DisplayName("US-37 D5 a stop removed in Events after the option named it does not block a later change: the "
      + "PATCH carries the whole state (D6), so only the stops it adds are checked")
  void changeKeepingRemovedStop() {
    var eventId = event(EventStatus.Published);
    var admin = member(eventId, Role.EventAdmin, Status.Active);
    var stop = stop(eventId, false);
    var optionId = optionId(post(eventId, admin, shuttle("Shuttle", "\"" + stop + "\"", "")));
    copies.upsertIfNewer(new TransportStop(stop, eventId, 1, "Paragem Trindade", 0.5, 0.5, true, 2));

    var response = patch(eventId, admin, optionId,
        "{\"version\":1,\"name\":\"Shuttle Boavista\",\"stopPoiIds\":[\"" + stop + "\"]}");

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(ApiClient.json(response)).containsEntry("name", "Shuttle Boavista").containsEntry("version", 2)
        .containsEntry("stopPoiIds", List.of(stop.toString()));
    // And a second one still goes through, so the option is never stuck
    var again = patch(eventId, admin, optionId,
        "{\"version\":2,\"name\":\"Shuttle Campanhã\",\"stopPoiIds\":[\"" + stop + "\"]}");
    assertThat(again.statusCode()).isEqualTo(200);
  }

  @Test
  @DisplayName("US-37 D5 a change that drops a removed stop and adds a live one is accepted")
  void changeReplacingRemovedStop() {
    var eventId = event(EventStatus.Published);
    var admin = member(eventId, Role.EventAdmin, Status.Active);
    var removed = stop(eventId, true);
    var live = stop(eventId, false);
    var optionId = optionId(post(eventId, admin, shuttle("Shuttle", "", "")));

    var response = patch(eventId, admin, optionId,
        "{\"version\":1,\"name\":\"Shuttle\",\"stopPoiIds\":[\"" + live + "\"]}");

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(ApiClient.json(response)).containsEntry("stopPoiIds", List.of(live.toString()));
    var withRemoved = patch(eventId, admin, optionId,
        "{\"version\":2,\"name\":\"Shuttle\",\"stopPoiIds\":[\"" + removed + "\"]}");
    ApiClient.assertProblem(withRemoved, 409); // it never held that one
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @CsvSource(delimiter = '|', textBlock = """
      no version     | {"name":"A"} |
      version zero   | {"version":0,"name":"A"} |
      a mode         | {"version":1,"mode":"Shuttle","name":"A"} |
      a route        | {"version":1,"externalRoute":"500"} |
      null departure | {"version":1,"name":"A","departures":[null]} | A departure is empty.
      year 300000    | {"version":1,"name":"A","departures":[{"destination":"T","scheduledAt":"+300000-01-01T00:00:00Z"}]} | A departure's time is out of range.
      """)
  @DisplayName("US-37 D6 a change without its version, or carrying what never changes, gets 400 (the contract's "
      + "own check answers the first two, so their detail is the generic one)")
  void badChanges(String name, String body, String expectedDetail) {
    var eventId = event(EventStatus.Published);
    var admin = member(eventId, Role.EventAdmin, Status.Active);
    var optionId = optionId(post(eventId, admin, "{\"mode\":\"Shuttle\",\"name\":\"Shuttle\"}"));

    var response = patch(eventId, admin, optionId, body);

    ApiClient.assertProblem(response, 400);
    if (expectedDetail != null) {
      assertThat(detail(response)).isEqualTo(expectedDetail);
    }
  }

  @Test
  @DisplayName("US-37 D6 a shuttle keeps a name, and only a shuttle has departures")
  void modeRules() {
    var eventId = event(EventStatus.Published);
    var admin = member(eventId, Role.EventAdmin, Status.Active);
    var shuttleId = optionId(post(eventId, admin, "{\"mode\":\"Shuttle\",\"name\":\"Shuttle\"}"));
    var routeId = optionId(post(eventId, admin, "{\"mode\":\"ExternalBus\",\"externalRoute\":\"500\",\"name\":\"H\"}"));

    var noName = patch(eventId, admin, shuttleId, "{\"version\":1}");
    ApiClient.assertProblem(noName, 400);
    assertThat(detail(noName)).isEqualTo("The name is blank.");

    var withDepartures = patch(eventId, admin, routeId, "{\"version\":1,\"departures\":[" + DEPARTURE + "]}");
    ApiClient.assertProblem(withDepartures, 400);
    assertThat(detail(withDepartures)).isEqualTo("Departures are for shuttles (US-37).");

    // A bus route keeps its route and may lose its name (D6)
    var cleared = patch(eventId, admin, routeId, "{\"version\":1}");
    assertThat(cleared.statusCode()).isEqualTo(200);
    assertThat(ApiClient.json(cleared)).containsEntry("externalRoute", "500").doesNotContainKey("name");
  }

  @Test
  @DisplayName("US-37 D9 a bus route may now carry stops, and keeps them through a change")
  void busRouteStops() {
    var eventId = event(EventStatus.Published);
    var admin = member(eventId, Role.EventAdmin, Status.Active);
    var stop = stop(eventId, false);

    var created = post(eventId, admin,
        "{\"mode\":\"ExternalBus\",\"externalRoute\":\"500\",\"stopPoiIds\":[\"" + stop + "\"]}");

    assertThat(created.statusCode()).isEqualTo(201);
    var changed = patch(eventId, admin, optionId(created),
        "{\"version\":1,\"name\":\"Hospital\",\"stopPoiIds\":[\"" + stop + "\"]}");
    assertThat(changed.statusCode()).isEqualTo(200);
    assertThat(ApiClient.json(changed)).containsEntry("stopPoiIds", List.of(stop.toString()))
        .containsEntry("name", "Hospital");
  }

  @Test
  @DisplayName("US-37 D7 a removal takes the option and its departures; a second one is 404")
  void removed() {
    var eventId = event(EventStatus.Published);
    var admin = member(eventId, Role.EventAdmin, Status.Active);
    var optionId = optionId(post(eventId, admin, shuttle("Shuttle Trindade", "", DEPARTURE)));

    assertThat(delete(eventId, admin, optionId).statusCode()).isEqualTo(204);

    var again = delete(eventId, admin, optionId);
    ApiClient.assertProblem(again, 404);
    assertThat(detail(again)).isEqualTo("Transport option not found.");
    assertThat(jdbc.sql("SELECT count(*) FROM transport_departure WHERE option_id = :id").param("id", optionId)
        .query(Long.class).single()).isZero();
  }

  @Test
  @DisplayName("US-37 D7 an option of another event is not changed or removed")
  void otherEventOption() {
    var first = event(EventStatus.Published);
    var second = event(EventStatus.Published);
    var admin = member(first, Role.EventAdmin, Status.Active);
    copies.upsertIfNewer(new Membership(second, admin, Role.EventAdmin, Status.Active, Set.of(), 1));
    var optionId = optionId(post(first, admin, "{\"mode\":\"Shuttle\",\"name\":\"Shuttle\"}"));

    ApiClient.assertProblem(patch(second, admin, optionId, "{\"version\":1,\"name\":\"A\"}"), 404);
    ApiClient.assertProblem(delete(second, admin, optionId), 404);
    assertThat(jdbc.sql("SELECT name FROM transport_option WHERE option_id = :id").param("id", optionId)
        .query(String.class).single()).isEqualTo("Shuttle");
  }

  @Test
  @DisplayName("US-37 D8 a malformed option id is a 400, before anything about the event")
  void malformedOptionId() {
    var eventId = event(EventStatus.Published);

    var response = new ApiClient(port).send("DELETE",
        "/api/v1/events/" + eventId + "/transport-options/not-a-uuid",
        "Bearer " + JWKS.valid(UUID.randomUUID().toString()));

    ApiClient.assertProblem(response, 400);
  }

  @Test
  @DisplayName("US-37 AC-5 every write logs one line with the correlation id, and no stop name")
  void logged(CapturedOutput output) {
    var eventId = event(EventStatus.Published);
    var admin = member(eventId, Role.EventAdmin, Status.Active);
    var stop = stop(eventId, false);
    var optionId = optionId(post(eventId, admin,
        shuttle("Shuttle Trindade", "\"" + stop + "\"", DEPARTURE), "X-Correlation-Id", "us37-add"));
    patch(eventId, admin, optionId, "{\"version\":1,\"name\":\"Shuttle Boavista\"}");
    delete(eventId, admin, optionId, "X-Correlation-Id", "us37-remove");

    var added = logLines(output).stream()
        .filter(line -> "us37-add".equals(line.get("correlationId")) && optionId.toString().equals(line.get(
            "optionId")))
        .toList();
    assertThat(added).singleElement().satisfies(line -> assertThat(line)
        .containsEntry("eventId", eventId.toString()).containsEntry("mode", "Shuttle")
        .containsEntry("action", "added").containsEntry("userId", admin.toString())
        .containsEntry("level", "INFO"));
    assertThat(logLines(output)).filteredOn(line -> "us37-remove".equals(line.get("correlationId"))
        && "removed".equals(line.get("action"))).hasSize(1);
    assertThat(output.getOut()).doesNotContain("Paragem Trindade").doesNotContain("Trindade\",\"scheduledAt");
  }
}
