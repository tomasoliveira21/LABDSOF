package pt.isep.labdsof.transports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.net.http.HttpResponse;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import pt.isep.labdsof.transports.domain.EventCopy;
import pt.isep.labdsof.transports.domain.EventStatus;
import pt.isep.labdsof.transports.domain.ImportOutcome;
import pt.isep.labdsof.transports.domain.Membership;
import pt.isep.labdsof.transports.domain.Membership.Role;
import pt.isep.labdsof.transports.domain.Membership.Status;
import pt.isep.labdsof.transports.domain.Permission;
import pt.isep.labdsof.transports.domain.Team;

/** Spec US-43 AC-1 to AC-4, D2 to D4, D8: the team reads whether the bus source is available. */
@ExtendWith(OutputCaptureExtension.class)
class TransportSourceStatusIT extends IntegrationTest {

  private static final String CORRELATION_ID = "X-Correlation-Id";

  /** The import record is shared by every test: each test starts with no run. */
  @BeforeEach
  void startWithoutRuns() {
    jdbc.sql("DELETE FROM source_import").update();
  }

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

  private void route(UUID eventId, String externalRoute) {
    jdbc.sql("""
        INSERT INTO transport_option (option_id, event_id, mode, external_route, version, last_updated_at,
                                      last_updated_by)
        VALUES (:optionId, :eventId, 'ExternalBus', :route, 1, now(), :by)
        """)
        .param("optionId", UUID.randomUUID())
        .param("eventId", eventId)
        .param("route", externalRoute)
        .param("by", UUID.randomUUID())
        .update();
  }

  /** A run of the import that ended at {@code finishedAt}. */
  private void run(ImportOutcome outcome, Instant finishedAt) {
    var succeeded = outcome == ImportOutcome.Succeeded;
    jdbc.sql("""
        INSERT INTO source_import (started_at, finished_at, outcome, vehicle_count, error)
        VALUES (:startedAt, :finishedAt, :outcome, :vehicleCount, :error)
        """)
        .param("startedAt", Timestamp.from(finishedAt.minusMillis(300)))
        .param("finishedAt", Timestamp.from(finishedAt))
        .param("outcome", outcome.name())
        .param("vehicleCount", succeeded ? 12 : null)
        .param("error", succeeded ? null : "HTTP 503")
        .update();
  }

  private static Instant now() {
    return Instant.now().truncatedTo(ChronoUnit.MILLIS);
  }

  private static String path(UUID eventId) {
    return "/api/v1/events/" + eventId + "/transport-source-status";
  }

  private HttpResponse<String> get(UUID eventId, UUID userId, String... headers) {
    return new ApiClient(port).send("GET", path(eventId), "Bearer " + JWKS.valid(userId.toString()), null,
        headers);
  }

  /** The answer of an EventAdmin of a new published event with {@code routes} bus routes. */
  private Map<String, Object> status(int routes) {
    var eventId = event(EventStatus.Published);
    for (var i = 0; i < routes; i++) {
      route(eventId, "50" + i);
    }
    var response = get(eventId, member(eventId, Role.EventAdmin, Status.Active));
    assertThat(response.statusCode()).isEqualTo(200);
    return ApiClient.json(response);
  }

  private static Instant lastValidImportAt(Map<String, Object> body) {
    return Instant.parse((String) body.get("lastValidImportAt"));
  }

  private static String detail(HttpResponse<String> response) {
    return (String) ApiClient.json(response).get("detail");
  }

  /** The Problem without its {@code instance}, which names the request's path. */
  private static Map<String, Object> problem(HttpResponse<String> response) {
    var body = new HashMap<>(ApiClient.json(response));
    body.remove("instance");
    return body;
  }

  @Test
  @DisplayName("US-43 AC-1 after a failed run the answer is not available, with the last valid time and the route "
      + "count")
  void notAvailableAfterAFailedRun() {
    var now = now();
    run(ImportOutcome.Succeeded, now.minusSeconds(60));
    run(ImportOutcome.Invalid, now.minusSeconds(30));

    var body = status(1);

    assertThat(body).containsOnlyKeys("available", "lastValidImportAt", "busRouteCount")
        .containsEntry("available", false).containsEntry("busRouteCount", 1);
    assertThat(lastValidImportAt(body)).isEqualTo(now.minusSeconds(60));
  }

  @Test
  @DisplayName("US-43 AC-2 a success after failures answers available")
  void availableAfterFailures() {
    var now = now();
    run(ImportOutcome.Succeeded, now.minusSeconds(90));
    run(ImportOutcome.Unavailable, now.minusSeconds(60));
    run(ImportOutcome.Invalid, now.minusSeconds(30));
    run(ImportOutcome.Succeeded, now.minusSeconds(5));

    var body = status(1);

    assertThat(body).containsEntry("available", true).containsEntry("busRouteCount", 1);
    assertThat(lastValidImportAt(body)).isEqualTo(now.minusSeconds(5));
  }

  @Test
  @DisplayName("US-43 D3 no run yet: not available and no lastValidImportAt key")
  void noRunYet() {
    assertThat(status(1)).containsOnlyKeys("available", "busRouteCount").containsEntry("available", false);
  }

  @Test
  @DisplayName("US-43 D3 only failed runs: not available and no lastValidImportAt key")
  void onlyFailedRuns() {
    var now = now();
    run(ImportOutcome.Unavailable, now.minusSeconds(60));
    run(ImportOutcome.Invalid, now.minusSeconds(30));

    assertThat(status(1)).containsOnlyKeys("available", "busRouteCount").containsEntry("available", false);
  }

  @Test
  @DisplayName("US-43 D3 a success older than 5 minutes is not available")
  void oldSuccess() {
    var sixMinutesAgo = now().minus(Duration.ofMinutes(6));
    run(ImportOutcome.Succeeded, sixMinutesAgo);

    var body = status(1);

    assertThat(body).containsEntry("available", false);
    assertThat(lastValidImportAt(body)).isEqualTo(sixMinutesAgo);
  }

  @Test
  @DisplayName("US-43 D2 an EventAdmin of a draft, published and closed event, and a member of a team with "
      + "Transport.Edit, get 200")
  void whoMayRead() {
    var draft = event(EventStatus.Draft);
    var published = event(EventStatus.Published);
    var closed = event(EventStatus.Closed);
    var logistics = member(draft, Role.RegularUser, Status.Active, team(draft, false, Permission.TRANSPORT_EDIT));

    var answers = List.of(get(draft, member(draft, Role.EventAdmin, Status.Active)),
        get(published, member(published, Role.EventAdmin, Status.Active)),
        get(closed, member(closed, Role.EventAdmin, Status.Active)), get(draft, logistics));

    assertThat(answers).allSatisfy(response -> assertThat(response.statusCode()).isEqualTo(200));
  }

  @Test
  @DisplayName("US-43 AC-3 a member without Transport.Edit and a member of a deleted team that had it get 403")
  void forbidden() {
    var eventId = event(EventStatus.Published);
    var mapper = member(eventId, Role.RegularUser, Status.Active, team(eventId, false, Permission.MAP_EDIT));
    var deleted = member(eventId, Role.RegularUser, Status.Active, team(eventId, true, Permission.TRANSPORT_EDIT));

    var refused = get(eventId, mapper);

    ApiClient.assertProblem(refused, 403);
    assertThat(detail(refused)).isEqualTo("No permission in this event.");
    ApiClient.assertProblem(get(eventId, deleted), 403);
  }

  @Test
  @DisplayName("US-43 AC-3 a removed member, a non-member, an unknown event and a suspended event get the same 404 "
      + "body")
  void sameNotFound() {
    var eventId = event(EventStatus.Published);
    var suspended = event(EventStatus.Suspended);

    var answers = List.of(get(eventId, member(eventId, Role.EventAdmin, Status.Removed)),
        get(eventId, UUID.randomUUID()), get(UUID.randomUUID(), member(eventId, Role.EventAdmin, Status.Active)),
        get(suspended, member(suspended, Role.EventAdmin, Status.Active)));

    answers.forEach(response -> ApiClient.assertProblem(response, 404));
    assertThat(answers.stream().map(TransportSourceStatusIT::problem).distinct()).hasSize(1);
    assertThat(detail(answers.getFirst())).isEqualTo("Event not found.");
  }

  @Test
  @DisplayName("US-43 D4 the first route added while the source is down shows in the next answer")
  void firstRouteWhileDown() {
    var now = now();
    run(ImportOutcome.Succeeded, now.minusSeconds(60));
    run(ImportOutcome.Unavailable, now.minusSeconds(30));
    var eventId = event(EventStatus.Published);
    var admin = member(eventId, Role.EventAdmin, Status.Active);

    assertThat(ApiClient.json(get(eventId, admin))).containsEntry("available", false)
        .containsEntry("busRouteCount", 0);

    route(eventId, "500");

    assertThat(ApiClient.json(get(eventId, admin))).containsEntry("available", false)
        .containsEntry("busRouteCount", 1);
  }

  @Test
  @DisplayName("US-43 D4 an event with 20 bus routes, the most it may have, answers busRouteCount 20 while the source "
      + "is down")
  void twentyRoutesWhileDown() {
    var now = now();
    run(ImportOutcome.Succeeded, now.minusSeconds(60));
    run(ImportOutcome.Unavailable, now.minusSeconds(30));

    assertThat(status(20)).containsEntry("available", false).containsEntry("busRouteCount", 20);
  }

  @Test
  @DisplayName("US-43 AC-4 a refused read logs the audit line with the correlation id; an answered read writes only "
      + "the request line")
  void logged(CapturedOutput output) {
    var eventId = event(EventStatus.Published);
    var mapper = member(eventId, Role.RegularUser, Status.Active, team(eventId, false, Permission.MAP_EDIT));
    var admin = member(eventId, Role.EventAdmin, Status.Active);
    var refusedId = "us43-refused-" + UUID.randomUUID();
    var answeredId = "us43-answered-" + UUID.randomUUID();

    ApiClient.assertProblem(get(eventId, mapper, CORRELATION_ID, refusedId), 403);
    assertThat(get(eventId, admin, CORRELATION_ID, answeredId).statusCode()).isEqualTo(200);

    var requestLine = "GET " + path(eventId) + " -> 200 in ";
    // The request line is written after the response may have reached the client, so wait for it
    await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(logLines(output))
        .anyMatch(line -> answeredId.equals(line.get("correlationId"))
            && String.valueOf(line.get("message")).startsWith(requestLine)));
    var lines = logLines(output);
    assertThat(lines).filteredOn(line -> refusedId.equals(line.get("correlationId"))
            && "Refused access to an event (US-14)".equals(line.get("message")))
        .singleElement()
        .satisfies(line -> assertThat(line).containsEntry("level", "WARN")
            .containsEntry("refusal", "MISSING_PERMISSION").containsEntry("eventId", eventId.toString())
            .containsEntry("userId", mapper.toString()));
    assertThat(lines).filteredOn(line -> answeredId.equals(line.get("correlationId")))
        .singleElement()
        .satisfies(line -> assertThat(String.valueOf(line.get("message"))).startsWith(requestLine));
  }
}
