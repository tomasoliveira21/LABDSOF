package pt.isep.labdsof.transports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.awaitility.Awaitility.await;
import static pt.isep.labdsof.transports.NgsiFixtures.answer;
import static pt.isep.labdsof.transports.NgsiFixtures.ok;
import static pt.isep.labdsof.transports.NgsiFixtures.vehicle;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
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
 * Scenario D2 end to end (spec US-43 F4, architecture §9.2): real import runs through the simulator, each followed by
 * the team's read of the source status. Each test starts from one valid import of the recorded buses.
 */
class SourceDownScenarioIT {

  private static final WireMockAdmin WIREMOCK = new WireMockAdmin(Infrastructure.wiremockUrl());
  /** Long enough for the circuit to stay open until a test's next run; the tests close it themselves. */
  private static final Duration OPEN = Duration.ofSeconds(30);
  private static ConfigurableApplicationContext transports;
  private static UUID eventId;
  private static UUID eventAdmin;

  private final List<String> stubs = new ArrayList<>();
  /** The valid import every test starts from. */
  private ImportRun valid;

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
    seedAPublishedEventWithOneRoute();
  }

  private static void seedAPublishedEventWithOneRoute() {
    var copies = transports.getBean(LocalCopies.class);
    eventId = UUID.randomUUID();
    eventAdmin = UUID.randomUUID();
    copies.upsertIfNewer(new EventCopy(eventId, EventStatus.Published, 1));
    copies.upsertIfNewer(new Membership(eventId, eventAdmin, Role.EventAdmin, Status.Active, Set.of(), 1));
    transports.getBean(JdbcClient.class).sql("""
        INSERT INTO transport_option (option_id, event_id, mode, external_route, version, last_updated_at,
                                      last_updated_by)
        VALUES (:optionId, :eventId, 'ExternalBus', '205', 1, now(), :by)
        """)
        .param("optionId", UUID.randomUUID())
        .param("eventId", eventId)
        .param("by", eventAdmin)
        .update();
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
    var port = transports.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
    var response = new ApiClient(port).send("GET", "/api/v1/events/" + eventId + "/transport-source-status",
        "Bearer " + Infrastructure.JWKS.valid(eventAdmin.toString()), null);
    assertThat(response.statusCode()).isEqualTo(200);
    return ApiClient.json(response);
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
