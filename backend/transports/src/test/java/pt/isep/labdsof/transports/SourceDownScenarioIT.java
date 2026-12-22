package pt.isep.labdsof.transports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.awaitility.Awaitility.await;
import static pt.isep.labdsof.transports.NgsiFixtures.answer;
import static pt.isep.labdsof.transports.NgsiFixtures.ok;
import static pt.isep.labdsof.transports.NgsiFixtures.vehicle;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import pt.isep.labdsof.transports.application.BusData;
import pt.isep.labdsof.transports.application.ImportRun;
import pt.isep.labdsof.transports.application.LocalCopies;
import pt.isep.labdsof.transports.application.SourceImportService;
import pt.isep.labdsof.transports.application.SourceImports;
import pt.isep.labdsof.transports.domain.EventCopy;
import pt.isep.labdsof.transports.domain.EventStatus;
import pt.isep.labdsof.transports.domain.ImportOutcome;
import pt.isep.labdsof.transports.domain.Membership;
import pt.isep.labdsof.transports.domain.Membership.Role;
import pt.isep.labdsof.transports.domain.Membership.Status;

/**
 * Scenario D2 end to end (specs US-43 F4 and US-42 F2, architecture §9.2): real import runs through the simulator, each
 * followed by what the team and a participant read. Each test starts from one valid import of the recorded buses.
 */
class SourceDownScenarioIT {

  private static final WireMockAdmin WIREMOCK = new WireMockAdmin(Infrastructure.wiremockUrl());
  /** Long enough for the circuit to stay open until a test's next run; the tests close it themselves. */
  private static final Duration OPEN = Duration.ofSeconds(30);
  private static ConfigurableApplicationContext transports;
  private static UUID eventId;
  private static UUID eventAdmin;
  private static UUID participant;
  private static UUID shuttle;

  private final List<String> stubs = new ArrayList<>();
  /** The valid import every test starts from. */
  private ImportRun valid;
  /** What the participant reads after it. */
  private Map<String, Object> validBuses;

  @BeforeAll
  static void start() {
    WIREMOCK.resetScenarios();
    var started = Instant.now();
    transports = Infrastructure.startTransports(Map.of(
        "farol.transport.source.enabled", "true",
        "farol.transport.source.url", Infrastructure.wiremockUrl(),
        "farol.transport.source.interval", "1h",
        "farol.transport.source.read-timeout", "300ms",
        "resilience4j.retry.instances.transport-source.wait-duration", "50ms",
        "resilience4j.circuitbreaker.instances.transport-source.wait-duration-in-open-state", OPEN.toMillis() + "ms"));
    // The read at start-up runs on the scheduler's thread: wait for it, so no test's stub can reach it
    await().atMost(Duration.ofSeconds(20)).until(() ->
        transports.getBean(SourceImports.class).lastSucceededAt().filter(at -> !at.isBefore(started)).isPresent());
    seedAPublishedEventWithOneRouteAndAShuttle();
  }

  private static void seedAPublishedEventWithOneRouteAndAShuttle() {
    var copies = transports.getBean(LocalCopies.class);
    eventId = UUID.randomUUID();
    eventAdmin = UUID.randomUUID();
    participant = UUID.randomUUID();
    copies.upsertIfNewer(new EventCopy(eventId, EventStatus.Published, 1));
    copies.upsertIfNewer(new Membership(eventId, eventAdmin, Role.EventAdmin, Status.Active, Set.of(), 1));
    copies.upsertIfNewer(new Membership(eventId, participant, Role.RegularUser, Status.Active, Set.of(), 1));
    transports.getBean(JdbcClient.class).sql("""
        INSERT INTO transport_option (option_id, event_id, mode, external_route, version, last_updated_at,
                                      last_updated_by)
        VALUES (:optionId, :eventId, 'ExternalBus', '205', 1, now(), :by)
        """)
        .param("optionId", UUID.randomUUID())
        .param("eventId", eventId)
        .param("by", eventAdmin)
        .update();
    var added = send("POST", "transport-options", eventAdmin, """
        {"mode":"Shuttle","name":"Shuttle Trindade",
         "departures":[{"destination":"Trindade","scheduledAt":"2027-05-08T22:00:00Z"}]}""");
    assertThat(added.statusCode()).isEqualTo(201);
    shuttle = UUID.fromString((String) ApiClient.json(added).get("optionId"));
  }

  @AfterAll
  static void stop() {
    transports.close();
  }

  @BeforeEach
  void startFromAValidImport() {
    WIREMOCK.resetScenarios();
    breaker().reset();
    valid = run();

    assertThat(valid.sourceImport().outcome()).isEqualTo(ImportOutcome.Succeeded);
    var status = status();
    assertThat(status).containsEntry("available", true).containsEntry("busRouteCount", 1);
    assertLastValidImport(status, valid);
    validBuses = buses();
    assertTheParticipantIsNotWarned(valid);
    assertThat((List<?>) validBuses.get("buses")).isNotEmpty();
  }

  /** The simulator is shared by every test class: no stub of a test outlives it. */
  @AfterEach
  void removeStubs() {
    stubs.forEach(WIREMOCK::remove);
  }

  private static CircuitBreaker breaker() {
    return transports.getBean(CircuitBreakerRegistry.class).circuitBreaker("transport-source");
  }

  private static ImportRun run() {
    return transports.getBean(SourceImportService.class).runOnce();
  }

  /** The source answers {@code response} (a WireMock response definition) until {@link #recovers}. */
  private String answers(String response) {
    var stub = WIREMOCK.failure(response);
    stubs.add(stub);
    return stub;
  }

  /** The stub is gone: the source answers the recorded buses again. */
  private void recovers(String stub) {
    WIREMOCK.remove(stub);
    stubs.remove(stub);
  }

  /** What the event's EventAdmin reads, over HTTP. */
  private static Map<String, Object> status() {
    return read("transport-source-status", eventAdmin);
  }

  /** What a participant of the event reads, over HTTP. */
  private static Map<String, Object> buses() {
    return read("bus-observations", participant);
  }

  private static Map<String, Object> read(String resource, UUID userId) {
    var response = send("GET", resource, userId, null);
    assertThat(response.statusCode()).isEqualTo(200);
    return ApiClient.json(response);
  }

  private static HttpResponse<String> send(String method, String resource, UUID userId, String body) {
    var port = transports.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
    return new ApiClient(port).send(method, "/api/v1/events/" + eventId + "/" + resource,
        "Bearer " + Infrastructure.JWKS.valid(userId.toString()), body);
  }

  /** The time of {@code run}, as the database keeps it (to the microsecond). */
  private static void assertLastValidImport(Map<String, Object> status, ImportRun run) {
    assertThat(Instant.parse((String) status.get("lastValidImportAt")))
        .isCloseTo(run.sourceImport().finishedAt(), within(1, ChronoUnit.MICROS));
  }

  /** The source is down, and the last valid import is still the one the test started from. */
  private void assertDownSinceTheValidImport() {
    var status = status();
    assertThat(status).containsEntry("available", false).containsEntry("busRouteCount", 1);
    assertLastValidImport(status, valid);
  }

  /** The data may be out of date: the buses and their time are still the valid import's, and the shuttle is listed. */
  private void assertTheParticipantIsWarned() {
    var expected = new HashMap<>(validBuses);
    expected.put("stale", true);
    assertThat(buses()).isEqualTo(expected);
    assertThat(read("transport-options", participant)).extractingByKey("items", InstanceOfAssertFactories.LIST)
        .anySatisfy(item -> assertThat((Map<?, ?>) item).extracting("optionId").isEqualTo(shuttle.toString()));
  }

  private static void assertTheParticipantIsNotWarned(ImportRun run) {
    var buses = buses();
    assertThat(buses).containsEntry("stale", false);
    assertThat(Instant.parse((String) buses.get("dataAsOf")))
        .isCloseTo(run.sourceImport().finishedAt(), within(1, ChronoUnit.MICROS));
  }

  /** US-42 D3: one rule, so what the team and the participant read is always the same. */
  private static void assertBothAreToldTheSame() {
    var team = status();
    var buses = buses();
    assertThat(buses.get("stale")).isEqualTo(!(Boolean) team.get("available"));
    assertThat(buses.get("dataAsOf")).isEqualTo(team.get("lastValidImportAt"));
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource(delimiter = '|', quoteCharacter = '`', textBlock = """
      invalid answer | Invalid     | {"status":200,"body":"[{}]","headers":{"Content-Type":"application/json"}}
      HTTP 503       | Unavailable | {"status":503}
      timeout        | Unavailable | {"status":200,"body":"[]","fixedDelayMilliseconds":1000}
      """)
  @DisplayName("US-42 AC-1 a failed import: the last valid buses and their time, out of date, and the shuttle")
  void participantWarnedFromTheFirstFailure(String failure, ImportOutcome outcome, String response) {
    answers(response);

    var failed = run();

    assertThat(failed.sourceImport().outcome()).isEqualTo(outcome);
    assertTheParticipantIsWarned();
  }

  @Test
  @DisplayName("US-42 AC-1 the circuit open: still out of date")
  void participantWarnedWhileTheCircuitIsOpen() {
    var failing = answers("{\"status\":503}");
    run();
    recovers(failing);

    var paused = run();

    assertThat(paused.sourceImport().error()).isEqualTo("circuit open");
    assertTheParticipantIsWarned();
  }

  @Test
  @DisplayName("US-42 AC-2 the next valid import clears the warning, with its own time")
  void nextValidImportClearsTheParticipantsWarning() {
    var failing = answers("{\"status\":503}");
    run();
    assertTheParticipantIsWarned();
    recovers(failing);
    breaker().reset();

    var recovered = run();

    assertThat(recovered.sourceImport().outcome()).isEqualTo(ImportOutcome.Succeeded);
    assertThat(recovered.sourceImport().finishedAt()).isAfter(valid.sourceImport().finishedAt());
    assertTheParticipantIsNotWarned(recovered);
  }

  @Test
  @DisplayName("US-42 D3 the team and the participant are told the same before, during and after a failure")
  void teamAndParticipantAgree() {
    assertBothAreToldTheSame();
    var failing = answers("{\"status\":503}");
    run();
    assertBothAreToldTheSame();
    recovers(failing);
    breaker().reset();
    run();
    assertBothAreToldTheSame();
  }

  @Test
  @DisplayName("US-43 AC-1 an invalid answer: down with the last valid time, and the buses in use do not change")
  void invalidAnswer() {
    var inUse = transports.getBean(BusData.class).inUse();
    var now = Instant.now();
    answers(ok(answer(vehicle("urn:ngsi-ld:Vehicle:porto:stcp:bus:1001", "205", -8.68, 41.17, now),
        vehicle("urn:ngsi-ld:Vehicle:porto:stcp:bus:9999", null, -8.67, 41.16, now))));

    var rejected = run();

    assertThat(rejected.sourceImport().outcome()).isEqualTo(ImportOutcome.Invalid);
    assertDownSinceTheValidImport();
    assertThat(transports.getBean(BusData.class).inUse()).isNotEmpty().isEqualTo(inUse);
  }

  @Test
  @DisplayName("US-43 AC-1 HTTP 503: down with the last valid time")
  void serviceUnavailable() {
    answers("{\"status\":503}");

    var failed = run();

    assertThat(failed.sourceImport().outcome()).isEqualTo(ImportOutcome.Unavailable);
    assertThat(failed.sourceImport().error()).isEqualTo("HTTP 503");
    assertDownSinceTheValidImport();
  }

  @Test
  @DisplayName("US-43 AC-1 a timeout: down with the last valid time")
  void timeout() {
    answers("{\"status\":200,\"body\":\"[]\",\"fixedDelayMilliseconds\":1000}");

    var failed = run();

    assertThat(failed.sourceImport().outcome()).isEqualTo(ImportOutcome.Unavailable);
    assertThat(failed.sourceImport().error()).startsWith("HttpTimeoutException");
    assertDownSinceTheValidImport();
  }

  @Test
  @DisplayName("US-43 AC-1 the circuit open: still down")
  void circuitOpen() {
    var failing = answers("{\"status\":503}");
    run();
    assertThat(breaker().getState()).isEqualTo(CircuitBreaker.State.OPEN);
    // The source answers again, but the circuit calls nothing until its open period ends
    recovers(failing);

    var paused = run();

    assertThat(paused.sourceImport().outcome()).isEqualTo(ImportOutcome.Unavailable);
    assertThat(paused.sourceImport().error()).isEqualTo("circuit open");
    assertDownSinceTheValidImport();
  }

  @Test
  @DisplayName("US-43 AC-2 after a failure, the next valid import clears it")
  void nextValidImportClearsIt() {
    var failing = answers("{\"status\":503}");
    run();
    assertDownSinceTheValidImport();
    recovers(failing);
    breaker().reset();

    var recovered = run();

    assertThat(recovered.sourceImport().outcome()).isEqualTo(ImportOutcome.Succeeded);
    assertThat(recovered.sourceImport().finishedAt()).isAfter(valid.sourceImport().finishedAt());
    var status = status();
    assertThat(status).containsEntry("available", true).containsEntry("busRouteCount", 1);
    assertLastValidImport(status, recovered);
  }
}
