package pt.isep.labdsof.badges;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import pt.isep.labdsof.badges.application.AccountService;
import pt.isep.labdsof.badges.application.AccountStatuses;
import pt.isep.labdsof.badges.application.BadgePreferencesService;
import pt.isep.labdsof.badges.application.EventAttendance;
import pt.isep.labdsof.badges.application.EventAttendance.Outcome;
import pt.isep.labdsof.badges.application.ReportHistory;
import pt.isep.labdsof.badges.domain.AccountDeletion;
import pt.isep.labdsof.badges.domain.AccountStatus;
import pt.isep.labdsof.badges.domain.AccountStatusChange;
import pt.isep.labdsof.badges.domain.BadgeSettings.Visibility;
import pt.isep.labdsof.badges.domain.ReportCredit;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ExtendWith(OutputCaptureExtension.class)
class BadgesIT {

  private static final String ISSUER = "https://keycloak.example/realms/farol";
  private static final String BADGES = "/api/v1/me/badges";
  private static final Instant DELETED_AT = Instant.parse("2027-05-08T23:14:05Z");
  private static final String PREFERENCES = BADGES + "/preferences";
  private static final String DEFAULT = "{\"earningEnabled\":false,\"visibility\":\"Private\"}";
  private static final String ENABLED = "{\"earningEnabled\":true,\"visibility\":\"Private\"}";
  private static final String HIDDEN = "{\"earningEnabled\":true,\"visibility\":\"Hidden\"}";
  private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(DockerImageName.parse(
      "postgres:18.7-alpine3.24@sha256:b6972e1115a4ff8eba5d7f7d19184926d1e16d7d1136ae1e1a7ebf286da0f015")
      .asCompatibleSubstituteFor("postgres"))
      .withDatabaseName("badges").withUsername("badges").withPassword("test-only-badges-db");

  private static HttpServer jwks;
  private static RSAKey signingKey;

  @LocalServerPort private int port;
  @Autowired private JdbcClient jdbc;
  @Autowired private RabbitTemplate rabbit;
  @Autowired private ReportHistory history;
  @Autowired private EventAttendance attendance;
  @Autowired private AccountStatuses statuses;
  @Autowired private AccountService accounts;
  @Autowired private PlatformTransactionManager transactions;
  @Autowired private BadgePreferencesService preferences;
  @Autowired private JsonMapper json;

  @BeforeAll
  static void startInfrastructure() throws Exception {
    POSTGRES.start();
    ReportBroker.BROKER.start();
    signingKey = new RSAKeyGenerator(2048).keyID("badges-test").generate();
    jwks = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    jwks.createContext("/jwks", exchange -> {
      byte[] body = new JWKSet(signingKey.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
      exchange.getResponseHeaders().set("Content-Type", "application/json");
      exchange.sendResponseHeaders(200, body.length);
      try (var output = exchange.getResponseBody()) {
        output.write(body);
      }
    });
    jwks.start();
  }

  // Boot against a real broker before the Badges user exists. The same listener must
  // recover and consume the test decisions once Compose's setup script has run.
  @BeforeEach
  void provisionAfterStartup() throws Exception {
    ReportBroker.setUpOnce();
  }

  @AfterAll
  static void stopInfrastructure() {
    ReportBroker.close();
    if (jwks != null) {
      jwks.stop(0);
    }
    // Testcontainers removes PostgreSQL after the Spring context has finished.
  }

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry registry) {
    registry.add("spring.rabbitmq.host", ReportBroker.BROKER::getHost);
    registry.add("spring.rabbitmq.port", ReportBroker.BROKER::getAmqpPort);
    registry.add("spring.rabbitmq.username", () -> "badges");
    registry.add("spring.rabbitmq.password", () -> "test-only-badges");
    registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
    registry.add("spring.datasource.username", POSTGRES::getUsername);
    registry.add("spring.datasource.password", POSTGRES::getPassword);
    registry.add("FAROL_ISSUER_URI", () -> ISSUER);
    registry.add("FAROL_JWKS_URI", () -> "http://127.0.0.1:" + jwks.getAddress().getPort() + "/jwks");
  }

  @Test
  @DisplayName("US-14 AC-3 an account cannot read another account's event badges")
  void aNewAccountGetsAnEmptyListAndCannotSeeSomeoneElsesBadges() throws Exception {
    var owner = UUID.randomUUID();
    var event = UUID.randomUUID();
    insertBadge(owner, "ReportHistory", null, 1, "Wood");
    insertBadge(owner, "EventReporter", event, 3, "Bronze");

    var newAccount = get(BADGES, token(UUID.randomUUID().toString(), "farol-api", signingKey));
    assertThat(newAccount.statusCode()).isEqualTo(200);
    assertThat(newAccount.body()).isEqualTo("[]");

    var own = get(BADGES, token(owner.toString(), "farol-api", signingKey));
    assertThat(own.statusCode()).isEqualTo(200);
    var result = json.readTree(own.body());
    assertThat(result.size()).isEqualTo(2);
    assertThat(result.get(0).get("track").asString()).isEqualTo("EventReporter");
    assertThat(result.get(0).get("eventId").asString()).isEqualTo(event.toString());
    assertThat(result.get(0).get("qualifyingCount").asInt()).isEqualTo(3);
    assertThat(result.get(0).get("tier").asString()).isEqualTo("Bronze");
    assertThat(result.get(1).get("track").asString()).isEqualTo("ReportHistory");

    assertThatThrownBy(() -> insertBadge(owner, "ReportHistory", null, 2, "Wood"))
        .isInstanceOf(DuplicateKeyException.class);
  }

  @Test
  void theServiceChecksTheTokenIndependentlyOfTheGateway() throws Exception {
    String subject = UUID.randomUUID().toString();
    var untrusted = new RSAKeyGenerator(2048).keyID("badges-test").generate();
    for (String invalid : new String[] {null, token(subject, "farol-api", untrusted),
        token(subject, "wrong-audience", signingKey), token("not-a-uuid", "farol-api", signingKey)}) {
      var response = get(BADGES, invalid);
      assertThat(response.statusCode()).isEqualTo(401);
      assertThat(response.headers().firstValue("Content-Type")).contains("application/problem+json");
      assertThat(response.headers().firstValue("X-Correlation-Id")).isPresent();
    }
  }

  @Test
  void statusReadinessAndContractAreAvailableAndFlywayAppliedAllMigrations() throws Exception {
    var status = get("/api/v1/status", null);
    assertThat(status.statusCode()).isEqualTo(200);
    assertThat(status.body()).isEqualTo("{\"service\":\"badges\",\"status\":\"ok\"}");
    assertThat(get("/actuator/health/readiness", null).statusCode()).isEqualTo(200);
    var contract = get("/openapi.yaml", null);
    assertThat(contract.statusCode()).isEqualTo(200);
    assertThat(contract.body()).contains("/api/v1/me/badges/preferences:", "operationId: putMyBadgePreferences");
    assertThat(jdbc.sql("SELECT current_database()").query(String.class).single()).isEqualTo("badges");
    assertThat(jdbc.sql("SELECT installed_rank FROM flyway_schema_history WHERE success ORDER BY installed_rank")
        .query(Integer.class).list()).containsExactly(1, 2, 3, 4, 5, 6, 7);
    assertThat(jdbc.sql("SELECT count(*) FROM outbox").query(Long.class).single()).isZero();
  }

  @Test
  @DisplayName("US-56 AC-1 preferences are private, off by default and scoped to the signed subject")
  void privateByDefault() throws Exception {
    var user = UUID.randomUUID();
    var owner = token(user.toString(), "farol-api", signingKey);
    var other = token(UUID.randomUUID().toString(), "farol-api", signingKey);
    assertThat(get(PREFERENCES, null).statusCode()).isEqualTo(401);
    assertThat(send(PREFERENCES, null, ENABLED).statusCode()).isEqualTo(401);
    assertThat(json.readTree(get(PREFERENCES, owner).body())).isEqualTo(json.readTree(DEFAULT));
    assertThat(jdbc.sql("SELECT count(*) FROM badge_preferences WHERE user_id = ?").param(user)
        .query(Integer.class).single()).isZero();

    insertBadge(user, "ReportHistory", null, 3, "Bronze");
    assertThat(send(PREFERENCES, owner, HIDDEN).statusCode()).isEqualTo(200);
    assertThat(json.readTree(get(PREFERENCES, owner).body())).isEqualTo(json.readTree(HIDDEN));
    assertThat(get(BADGES, owner).body()).isEqualTo("[]");
    assertThat(json.readTree(get(PREFERENCES + "?userId=" + user, other).body())).isEqualTo(json.readTree(DEFAULT));
    assertThat(send(PREFERENCES, other, ENABLED).statusCode()).isEqualTo(200);
    assertThat(get(BADGES + "?userId=" + user, other).body()).isEqualTo("[]");
    assertThat(get(BADGES, owner).body()).isEqualTo("[]");
    var since = preferences.get(user).earningSince();
    assertThat(json.readTree(send(PREFERENCES, owner, ENABLED).body())).isEqualTo(json.readTree(ENABLED));
    assertThat(preferences.get(user).earningSince()).isEqualTo(since);
    assertThat(get(BADGES, owner).body()).contains("Bronze");
    assertThat(get(BADGES, other).body()).isEqualTo("[]");
  }

  @Test
  void invalidPreferencesCannotOptIn() throws Exception {
    var owner = token(UUID.randomUUID().toString(), "farol-api", signingKey);
    for (var body : new String[] {"{}", ENABLED.replace("true", "1"), ENABLED.replace("true", "\"true\""),
        ENABLED.replace("Private", "Public"), ENABLED.replace("true", "null"),
        ENABLED.replace("}", ",\"userId\":\"" + UUID.randomUUID() + "\"}")}) {
      assertThat(send(PREFERENCES, owner, body).statusCode()).as(body).isEqualTo(400);
    }
    assertThat(json.readTree(get(PREFERENCES, owner).body())).isEqualTo(json.readTree(DEFAULT));
  }

  @Test
  @DisplayName("US-56 AC-2 paused confirmations stay out, withdrawals correct existing progress and resuming is prospective")
  void pauseAndResume() throws Exception {
    var user = UUID.randomUUID();
    var owner = token(user.toString(), "farol-api", signingKey);
    var event = UUID.randomUUID();
    var report = UUID.randomUUID();
    assertThat(send(PREFERENCES, owner, ENABLED).statusCode()).isEqualTo(200);
    awaitOptIn(user);
    ReportBroker.publish(UUID.randomUUID(), report, user.toString(), event, 2, true);
    expectHistory(user.toString(), 1, "Wood");
    assertThat(send(PREFERENCES, owner, DEFAULT).statusCode()).isEqualTo(200);
    var missed = UUID.randomUUID();
    var pausedAt = Instant.now();
    ReportBroker.publish(missed, UUID.randomUUID(), user.toString(), event, 2, true);
    await().atMost(Duration.ofSeconds(10)).until(() -> jdbc.sql(
        "SELECT count(*) FROM processed_message WHERE message_id = ?").param(missed).query(Integer.class).single() == 1);
    expectHistory(user.toString(), 1, "Wood");
    ReportBroker.publish(UUID.randomUUID(), report, user.toString(), event, 3, false);
    expectHistory(user.toString(), 0, null);
    assertThat(send(PREFERENCES, owner, HIDDEN).statusCode()).isEqualTo(200);
    awaitOptIn(user);
    var delayed = new ReportCredit(UUID.randomUUID(), user, event, 2, true);
    assertThat(history.apply(UUID.randomUUID(), delayed, pausedAt)).isEqualTo(ReportHistory.Outcome.DISABLED);
    var fresh = new ReportCredit(UUID.randomUUID(), user, event, 2, true);
    assertThat(history.apply(UUID.randomUUID(), fresh, Instant.now())).isEqualTo(ReportHistory.Outcome.UPDATED);
    assertThat(get(BADGES, owner).body()).isEqualTo("[]");
    assertThat(send(PREFERENCES, owner, ENABLED).statusCode()).isEqualTo(200);
    expectHistory(user.toString(), 1, "Wood");
  }

  private UUID optedIn() {
    var user = UUID.randomUUID();
    preferences.replace(user, true, Visibility.Private);
    awaitOptIn(user);
    return user;
  }

  /** PostgreSQL's clock sets the start and this JVM's dates the decisions: the container's can run a little ahead. */
  private void awaitOptIn(UUID user) {
    var since = preferences.get(user).earningSince();
    await().atMost(Duration.ofSeconds(10)).until(() -> !Instant.now().isBefore(since));
  }

  @Test
  @DisplayName("US-57 AC-1 a replay or fresh message for the same event counts once, only for the owner")
  void attendanceThroughTheBroker(CapturedOutput output) throws Exception {
    var user = optedIn();
    var event = UUID.randomUUID();
    var message = UUID.randomUUID();
    var body = ReportBroker.checkIn(message, event, user, Instant.now());
    ReportBroker.publishEvent("check-in.recorded", message, body);
    ReportBroker.publishEvent("check-in.recorded", message, body);
    var replay = UUID.randomUUID();
    ReportBroker.publishEvent("check-in.recorded", replay, ReportBroker.checkIn(replay, event, user, Instant.now()));
    var access = token(user.toString(), "farol-api", signingKey);
    expectBadges(access, new Earned("EventAttendance", null, 1, "Wood"));
    await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(output.getAll().lines()
        .filter(line -> line.contains("attendance-" + replay))).anySatisfy(line ->
            assertThat(line).contains("ALREADY_COUNTED").doesNotContain(user.toString(), event.toString())));
    assertThat(rows("attendance_credit", user)).isOne();
    var other = token(UUID.randomUUID().toString(), "farol-api", signingKey);
    assertThat(get(BADGES + "?userId=" + user, other).body()).isEqualTo("[]");
    for (int i = 0; i < 2; i++) {
      var id = UUID.randomUUID();
      ReportBroker.publishEvent("check-in.recorded", id, ReportBroker.checkIn(id, UUID.randomUUID(), user, Instant.now()));
    }
    expectBadges(access, new Earned("EventAttendance", null, 3, "Bronze"));
  }

  @Test
  @DisplayName("US-57 AC-2 all six thresholds use the account total, independently of report badges")
  void attendanceTiers() throws Exception {
    var user = optedIn();
    var access = token(user.toString(), "farol-api", signingKey);
    var at = preferences.get(user).earningSince();
    var tiers = Map.of(1, "Wood", 3, "Bronze", 10, "Silver", 50, "Gold", 100, "Platinum", 500, "Diamond");
    for (int count = 1; count <= 500; count++) {
      assertThat(attendance.apply(UUID.randomUUID(), user, UUID.randomUUID(), at)).isEqualTo(Outcome.UPDATED);
      if (tiers.containsKey(count)) {
        expectBadges(access, new Earned("EventAttendance", null, count, tiers.get(count)));
      }
    }
    var event = UUID.randomUUID();
    history.apply(UUID.randomUUID(), confirmed(user, event), at);
    expectBadges(access, new Earned("EventAttendance", null, 500, "Diamond"),
        new Earned("ReportHistory", null, 1, "Wood"), new Earned("EventReporter", event, 1, "Wood"));
  }

  @Test
  @DisplayName("US-57 honours opt-in at scan time, pauses, visibility and account deletion")
  void attendancePreferences() throws Exception {
    var user = UUID.randomUUID();
    var event = UUID.randomUUID();
    var message = UUID.randomUUID();
    assertThat(attendance.apply(message, user, event, Instant.now())).isEqualTo(Outcome.DISABLED);
    assertThat(rows("attendance_credit", user)).isZero();
    preferences.replace(user, true, Visibility.Hidden);
    var since = preferences.get(user).earningSince();
    assertThat(attendance.apply(message, user, event, since)).isEqualTo(Outcome.DUPLICATE);
    assertThat(attendance.apply(UUID.randomUUID(), user, event, since.minusNanos(1))).isEqualTo(Outcome.DISABLED);
    assertThat(attendance.apply(UUID.randomUUID(), user, event, since)).isEqualTo(Outcome.UPDATED);
    var access = token(user.toString(), "farol-api", signingKey);
    assertThat(get(BADGES, access).body()).isEqualTo("[]");
    preferences.replace(user, false, Visibility.Private);
    expectBadges(access, new Earned("EventAttendance", null, 1, "Wood"));
    assertThat(attendance.apply(UUID.randomUUID(), user, UUID.randomUUID(), since)).isEqualTo(Outcome.DISABLED);
    preferences.replace(user, true, Visibility.Private);
    assertThat(attendance.apply(UUID.randomUUID(), user, UUID.randomUUID(), since)).isEqualTo(Outcome.DISABLED);
    assertThat(attendance.apply(UUID.randomUUID(), user, event, preferences.get(user).earningSince()))
        .isEqualTo(Outcome.ALREADY_COUNTED);
    var other = optedIn();
    assertThat(attendance.apply(UUID.randomUUID(), other, event, Instant.now())).isEqualTo(Outcome.UPDATED);
    var late = whileFirstIsInProgress(
        () -> accounts.apply(UUID.randomUUID(), new AccountDeletion(user, DELETED_AT, 4)),
        () -> attendance.apply(UUID.randomUUID(), user, UUID.randomUUID(), Instant.now()));
    assertThat(late).isEqualTo(Outcome.DELETED_ACCOUNT);
    assertThat(rows("attendance_credit", user)).isZero();
    assertThat(rows("badge_progress", user)).isZero();
    assertThat(rows("attendance_credit", other)).isOne();
  }

  @Test
  void concurrentCheckInsAndDeletion() throws Exception {
    var user = optedIn();
    var event = UUID.randomUUID();
    var at = Instant.now();
    var duplicate = whileFirstIsInProgress(
        () -> attendance.apply(UUID.randomUUID(), user, event, at),
        () -> attendance.apply(UUID.randomUUID(), user, event, at));
    assertThat(duplicate).isEqualTo(Outcome.ALREADY_COUNTED);
    var deleted = whileFirstIsInProgress(
        () -> attendance.apply(UUID.randomUUID(), user, UUID.randomUUID(), at),
        () -> accounts.apply(UUID.randomUUID(), new AccountDeletion(user, DELETED_AT, 4)));
    assertThat(deleted.badges()).isOne();
    assertThat(rows("attendance_credit", user)).isZero();
  }

  @Test
  void invalidAttendanceGoesToItsOwnDeadLetterQueue() {
    var id = UUID.randomUUID();
    var user = optedIn();
    var body = ReportBroker.checkIn(id, UUID.randomUUID(), user, Instant.now());
    ReportBroker.publishEvent("event.changed", UUID.randomUUID(), body.replace("CheckInRecorded", "EventChanged"));
    ReportBroker.publishEvent("check-in.recorded", id, body.replaceFirst(user.toString(), UUID.randomUUID().toString()));
    var letter = rabbit.receive("badges.events-events.dlq", 10_000);
    assertThat(letter).isNotNull();
    assertThat(letter.getMessageProperties().getMessageId()).isEqualTo(id.toString());
    assertThat(letter.getMessageProperties().getHeaders()).containsEntry("x-farol-error", "Invalid attendance event")
        .containsEntry("x-original-routingKey", "check-in.recorded");
    assertThat(rows("attendance_credit", user)).isZero();
  }

  @Test
  @DisplayName("US-54 AC-1 confirmations across events belong to the reporter only and replays count once")
  void confirmations() throws Exception {
    var owner = optedIn().toString();
    var event = UUID.randomUUID();
    var report = UUID.randomUUID();
    var message = UUID.randomUUID();
    ReportBroker.publish(message, report, owner, event, 2, true);
    ReportBroker.publish(message, report, owner, event, 2, true);
    ReportBroker.publish(UUID.randomUUID(), report, owner, event, 2, true);
    ReportBroker.publish(UUID.randomUUID(), UUID.randomUUID(), owner, event, 2, true);
    ReportBroker.publish(UUID.randomUUID(), UUID.randomUUID(), owner, UUID.randomUUID(), 2, true);
    expectHistory(owner, 3, "Bronze");
    var other = token(UUID.randomUUID().toString(), "farol-api", signingKey);
    assertThat(get(BADGES + "?userId=" + owner, other).body()).isEqualTo("[]");
  }

  @Test
  @DisplayName("US-55 AC-1 and AC-2 only the affected event gains, loses or drops its badge")
  void eventReporter() throws Exception {
    var owner = optedIn().toString();
    var access = token(owner, "farol-api", signingKey);
    var first = UUID.randomUUID();
    var second = UUID.randomUUID();
    var reports = new UUID[] {UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()};
    var otherEvent = new Earned("EventReporter", second, 1, "Wood");
    ReportBroker.publish(UUID.randomUUID(), UUID.randomUUID(), owner, second, 2, true);
    for (var report : reports) ReportBroker.publish(UUID.randomUUID(), report, owner, first, 2, true);
    ReportBroker.publish(UUID.randomUUID(), reports[0], owner, first, 2, true);
    expectBadges(access, new Earned("ReportHistory", null, 4, "Bronze"),
        new Earned("EventReporter", first, 3, "Bronze"), otherEvent);

    ReportBroker.publish(UUID.randomUUID(), reports[0], owner, first, 3, false);
    expectBadges(access, new Earned("ReportHistory", null, 3, "Bronze"),
        new Earned("EventReporter", first, 2, "Wood"), otherEvent);
    ReportBroker.publish(UUID.randomUUID(), reports[0], owner, first, 2, true);
    ReportBroker.publish(UUID.randomUUID(), reports[1], owner, first, 3, false);
    ReportBroker.publish(UUID.randomUUID(), reports[2], owner, first, 3, false);
    expectBadges(access, new Earned("ReportHistory", null, 1, "Wood"), otherEvent);
  }

  @Test
  @DisplayName("US-55 existing credits are grouped by event even when earning is paused")
  void backfillEventBadges() throws Exception {
    var user = UUID.randomUUID();
    var event = UUID.randomUUID();
    jdbc.sql("""
        INSERT INTO report_credit (report_id, user_id, event_id, version, confirmed)
        SELECT gen_random_uuid(), ?, ?, 2, n <= 3 FROM generate_series(1, 4) AS n
        """).params(user, event).update();
    insertBadge(user, "ReportHistory", null, 3, "Bronze");
    var sql = new ClassPathResource("db/migration/V6__backfill_event_reporter.sql")
        .getContentAsString(StandardCharsets.UTF_8);
    jdbc.sql(sql).update();
    jdbc.sql(sql).update();
    expectBadges(token(user.toString(), "farol-api", signingKey),
        new Earned("ReportHistory", null, 3, "Bronze"), new Earned("EventReporter", event, 3, "Bronze"));
  }

  @Test
  @DisplayName("US-54 AC-2 withdrawing a report lowers the tier, then removes the last badge")
  void withdrawals() throws Exception {
    var owner = optedIn().toString();
    var event = UUID.randomUUID();
    var reports = new UUID[] {UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()};
    for (var report : reports) ReportBroker.publish(UUID.randomUUID(), report, owner, event, 2, true);
    expectHistory(owner, 3, "Bronze");
    ReportBroker.publish(UUID.randomUUID(), reports[0], owner, event, 3, false);
    expectHistory(owner, 2, "Wood");
    ReportBroker.publish(UUID.randomUUID(), reports[0], owner, event, 3, false);
    ReportBroker.publish(UUID.randomUUID(), reports[1], owner, event, 3, false);
    ReportBroker.publish(UUID.randomUUID(), reports[2], owner, event, 3, false);
    expectHistory(owner, 0, null);
  }

  @Test
  @DisplayName("US-54 AC-2 an early withdrawal survives a late confirmation and a duplicate message id")
  void outOfOrder() {
    var user = optedIn();
    var event = UUID.randomUUID();
    var report = UUID.randomUUID();
    var message = UUID.randomUUID();
    var first = new ReportCredit(report, user, event, 3, false);
    var old = new ReportCredit(report, user, event, 2, true);
    assertThat(history.apply(message, first, Instant.now())).isEqualTo(ReportHistory.Outcome.UPDATED);
    assertThat(history.apply(UUID.randomUUID(), old, Instant.now())).isEqualTo(ReportHistory.Outcome.STALE);
    var next = new ReportCredit(UUID.randomUUID(), user, event, 2, true);
    assertThat(history.apply(message, next, Instant.now())).isEqualTo(ReportHistory.Outcome.DUPLICATE);
    assertThat(jdbc.sql("SELECT count(*) FROM badge_progress WHERE user_id = ?").param(user)
        .query(Integer.class).single()).isZero();
  }

  @Test
  @DisplayName("US-54 AC-1 concurrent reports for one account preserve every credit")
  void concurrent() throws Exception {
    var user = optedIn();
    try (var pool = Executors.newFixedThreadPool(4)) {
      var updates = IntStream.range(0, 10).mapToObj(i -> pool.submit(() -> history.apply(UUID.randomUUID(),
          new ReportCredit(UUID.randomUUID(), user, UUID.randomUUID(), 2, true), Instant.now()))).toList();
      for (var update : updates) assertThat(update.get()).isEqualTo(ReportHistory.Outcome.UPDATED);
    }
    expectHistory(user.toString(), 10, "Silver");
  }

  @Test
  @DisplayName("US-54 a deleted reporter is ignored and invalid messages go to the dead-letter queue")
  void invalidEvents() {
    var event = UUID.randomUUID();
    ReportBroker.publish(UUID.randomUUID(), UUID.randomUUID(), "", event, 2, true);
    var bad = UUID.randomUUID();
    ReportBroker.publish(bad, UUID.randomUUID(), "1-1-1-1-1", event, 2, true);
    var letter = rabbit.receive("badges.reports-events.dlq", 10_000);
    assertThat(letter).isNotNull();
    assertThat(letter.getMessageProperties().getMessageId()).isEqualTo(bad.toString());
    assertThat(letter.getMessageProperties().getHeaders())
        .containsEntry("x-farol-error", "Invalid report decision")
        .containsEntry("x-farol-exception", "IllegalArgumentException")
        .containsEntry("x-original-routingKey", "report.confirmed");
    assertThat(jdbc.sql("SELECT count(*) FROM report_credit WHERE event_id = ?").param(event)
        .query(Integer.class).single()).isZero();
  }

  @Test
  @DisplayName("US-54 a new report type earns credit after a failed write and a manual DLQ replay")
  void replayAfterRecovery() throws Exception {
    var owner = optedIn().toString();
    var message = UUID.randomUUID();
    // Force a real transaction failure on all four attempts for just this version.
    jdbc.sql("ALTER TABLE report_credit ADD CONSTRAINT simulate_failure CHECK (version <> 999)").update();
    Message letter;
    try {
      ReportBroker.publish(message, UUID.randomUUID(), owner, UUID.randomUUID(), 999, true, "NewReportType");
      letter = rabbit.receive("badges.reports-events.dlq", 30_000);
    } finally {
      jdbc.sql("ALTER TABLE report_credit DROP CONSTRAINT simulate_failure").update();
    }
    assertThat(letter).isNotNull();
    assertThat(letter.getMessageProperties().getMessageId()).isEqualTo(message.toString());
    assertThat(letter.getMessageProperties().getHeaders())
        .containsEntry("x-farol-error", "Report processing failed after retries")
        .containsEntry("x-farol-exception", "PSQLException")
        .containsEntry("x-original-routingKey", "report.confirmed");
    ReportBroker.replay(letter);
    expectHistory(owner, 1, "Wood");
  }

  @Test
  @DisplayName("US-54 disabled earning consumes the decision once without storing account data")
  void disabledEarning() {
    var message = UUID.randomUUID();
    var user = UUID.randomUUID();
    var credit = new ReportCredit(UUID.randomUUID(), user, UUID.randomUUID(), 2, true);
    assertThat(history.apply(message, credit, Instant.now())).isEqualTo(ReportHistory.Outcome.DISABLED);
    var withdrawal = new ReportCredit(credit.reportId(), user, credit.eventId(), 3, false);
    assertThat(history.apply(UUID.randomUUID(), withdrawal, Instant.now())).isEqualTo(ReportHistory.Outcome.DISABLED);
    preferences.replace(user, true, Visibility.Private);
    assertThat(history.apply(message, credit, Instant.now())).isEqualTo(ReportHistory.Outcome.DUPLICATE);
    assertThat(jdbc.sql("SELECT count(*) FROM report_credit WHERE user_id = ?").param(user)
        .query(Integer.class).single()).isZero();
    assertThat(jdbc.sql("SELECT count(*) FROM badge_progress WHERE user_id = ?").param(user)
        .query(Integer.class).single()).isZero();
  }

  @Test
  @DisplayName("US-54 AC-1 and AC-2 earning and losing Diamond across events")
  void diamond() throws Exception {
    var user = optedIn();
    jdbc.sql("""
        INSERT INTO report_credit (report_id, user_id, event_id, version, confirmed)
        SELECT gen_random_uuid(), ?, gen_random_uuid(), 2, true FROM generate_series(1, 499)
        """).param(user).update();
    var report = UUID.randomUUID();
    var event = UUID.randomUUID();
    ReportBroker.publish(UUID.randomUUID(), report, user.toString(), event, 2, true);
    expectHistory(user.toString(), 500, "Diamond");
    ReportBroker.publish(UUID.randomUUID(), report, user.toString(), event, 3, false);
    expectHistory(user.toString(), 499, "Platinum");
  }

  @Test
  @DisplayName("US-54 a failed credit write rolls back the message id so a retry can apply it")
  void rollback() {
    var message = UUID.randomUUID();
    var user = optedIn();
    var report = UUID.randomUUID();
    var event = UUID.randomUUID();
    var invalid = new ReportCredit(report, user, event, 0, true);
    assertThatThrownBy(() -> history.apply(message, invalid, Instant.now())).isInstanceOf(DataIntegrityViolationException.class);
    assertThat(history.apply(message, new ReportCredit(report, user, event, 2, true), Instant.now()))
        .isEqualTo(ReportHistory.Outcome.UPDATED);
  }

  @Test
  @DisplayName("US-05 D3 an account's status is copied by version, and an account with no row has no status")
  void statusIsCopiedByVersion() {
    var user = UUID.randomUUID();
    assertThat(statuses.find(user)).isEmpty();
    assertThat(statuses.upsertIfNewer(new AccountStatusChange(user, AccountStatus.Disabled, 2), DELETED_AT)).isTrue();
    assertThat(statuses.upsertIfNewer(new AccountStatusChange(user, AccountStatus.Active, 2), DELETED_AT)).isFalse();
    assertThat(statuses.upsertIfNewer(new AccountStatusChange(user, AccountStatus.Active, 1), DELETED_AT)).isFalse();
    assertThat(statuses.find(user)).contains(AccountStatus.Disabled);
    assertThat(statuses.upsertIfNewer(new AccountStatusChange(user, AccountStatus.Active, 3), DELETED_AT)).isTrue();
    assertThat(statuses.find(user)).contains(AccountStatus.Active);
  }

  @Test
  @DisplayName("US-05 D3 Deleted never goes back, and the tombstone keeps the larger version and the time")
  void deletedNeverGoesBack() {
    var user = UUID.randomUUID();
    statuses.upsertIfNewer(new AccountStatusChange(user, AccountStatus.Disabled, 5), DELETED_AT.minusSeconds(60));
    statuses.markDeleted(user, 2, DELETED_AT);
    assertThat(statuses.upsertIfNewer(new AccountStatusChange(user, AccountStatus.Active, 9), DELETED_AT)).isFalse();
    assertThat(statuses.find(user)).contains(AccountStatus.Deleted);
    assertThat(jdbc.sql("SELECT version || ' ' || (changed_at = ?::timestamptz) FROM account_status_copy WHERE user_id = ?")
        .params(DELETED_AT.toString(), user).query(String.class).single()).isEqualTo("5 true");
    statuses.markDeleted(user, 7, DELETED_AT);
    assertThat(jdbc.sql("SELECT version FROM account_status_copy WHERE user_id = ?").param(user)
        .query(Long.class).single()).isEqualTo(7);
  }

  @Test
  @DisplayName("US-05 D3 the database refuses an unknown status and a version below 1")
  void statusCopyIsChecked() {
    for (var refused : new String[] {"'DeletionPending', 1", "'Active', 0"}) {
      assertThatThrownBy(() -> jdbc.sql("INSERT INTO account_status_copy (user_id, status, version, changed_at) "
          + "VALUES (gen_random_uuid(), " + refused + ", now())").update())
          .as(refused).isInstanceOf(DataIntegrityViolationException.class);
    }
  }

  @Test
  @DisplayName("US-05 AC-1 a deleted reporter loses every badge and report credit; AC-iso other reporters keep theirs")
  void deletionTakesOnlyTheUsersBadges() {
    var user = optedIn();
    var other = optedIn();
    var event = UUID.randomUUID();
    for (int i = 0; i < 3; i++) history.apply(UUID.randomUUID(), confirmed(user, event), Instant.now());
    history.apply(UUID.randomUUID(), confirmed(other, event), Instant.now());

    assertThat(accounts.apply(UUID.randomUUID(), new AccountDeletion(user, DELETED_AT, 4)))
        .isEqualTo(new AccountService.Result(AccountService.Outcome.APPLIED, 2, 3, 1));

    assertThat(rows("badge_progress", user)).isZero();
    assertThat(rows("report_credit", user)).isZero();
    assertThat(statuses.find(user)).contains(AccountStatus.Deleted);
    assertThat(rows("badge_progress", other)).isEqualTo(2);
    assertThat(rows("report_credit", other)).isEqualTo(1);
    assertThat(statuses.find(other)).isEmpty();
  }

  @Test
  @DisplayName("US-05 AC-5 a report decision that arrives after the deletion earns nothing, and is consumed once")
  void decisionAfterDeletion() {
    var user = optedIn();
    accounts.apply(UUID.randomUUID(), new AccountDeletion(user, DELETED_AT, 4));
    var message = UUID.randomUUID();
    var late = confirmed(user, UUID.randomUUID());

    assertThat(history.apply(message, late, Instant.now())).isEqualTo(ReportHistory.Outcome.DELETED_ACCOUNT);

    assertThat(rows("report_credit", user)).isZero();
    assertThat(rows("badge_progress", user)).isZero();
    assertThat(history.apply(message, late, Instant.now())).isEqualTo(ReportHistory.Outcome.DUPLICATE);
  }

  @Test
  @DisplayName("US-05 D6 a second UserDeleted changes nothing")
  void secondDeletion() {
    var user = UUID.randomUUID();
    var message = UUID.randomUUID();
    accounts.apply(message, new AccountDeletion(user, DELETED_AT, 4));

    assertThat(accounts.apply(message, new AccountDeletion(user, DELETED_AT.plusSeconds(60), 9)))
        .isEqualTo(new AccountService.Result(AccountService.Outcome.DUPLICATE, 0, 0, 0));

    assertThat(jdbc.sql("SELECT version FROM account_status_copy WHERE user_id = ?").param(user)
        .query(Long.class).single()).isEqualTo(4);
  }

  @Test
  @DisplayName("US-05 D3 a UserStatusChanged is applied by version, and dropped once the account is deleted")
  void statusChanges() {
    var user = UUID.randomUUID();
    var message = UUID.randomUUID();
    assertThat(accounts.apply(message, new AccountStatusChange(user, AccountStatus.Disabled, 2)))
        .isEqualTo(AccountService.Outcome.APPLIED);
    assertThat(accounts.apply(message, new AccountStatusChange(user, AccountStatus.Active, 3)))
        .isEqualTo(AccountService.Outcome.DUPLICATE);
    assertThat(accounts.apply(UUID.randomUUID(), new AccountStatusChange(user, AccountStatus.Active, 1)))
        .isEqualTo(AccountService.Outcome.STALE);
    assertThat(statuses.find(user)).contains(AccountStatus.Disabled);

    accounts.apply(UUID.randomUUID(), new AccountDeletion(user, DELETED_AT, 3));

    assertThat(accounts.apply(UUID.randomUUID(), new AccountStatusChange(user, AccountStatus.Active, 9)))
        .isEqualTo(AccountService.Outcome.DELETED_ACCOUNT);
    assertThat(statuses.find(user)).contains(AccountStatus.Deleted);
  }

  @Test
  @DisplayName("US-05 D20 with earning paused, a deletion still takes the earlier credits and writes the tombstone")
  void deletionWithEarningPaused() {
    var user = optedIn();
    history.apply(UUID.randomUUID(), confirmed(user, UUID.randomUUID()), Instant.now());
    preferences.replace(user, false, Visibility.Private);
    assertThat(history.apply(UUID.randomUUID(), confirmed(user, UUID.randomUUID()), Instant.now()))
        .isEqualTo(ReportHistory.Outcome.DISABLED);

    assertThat(accounts.apply(UUID.randomUUID(), new AccountDeletion(user, DELETED_AT, 4)))
        .isEqualTo(new AccountService.Result(AccountService.Outcome.APPLIED, 2, 1, 1));

    assertThat(statuses.find(user)).contains(AccountStatus.Deleted);
  }

  @Test
  @DisplayName("US-05 D20 a deletion waits for a report decision in progress, then takes its credit")
  void deletionAfterDecisionInProgress() throws Exception {
    var user = optedIn();

    var result = whileFirstIsInProgress(
        () -> history.apply(UUID.randomUUID(), confirmed(user, UUID.randomUUID()), Instant.now()),
        () -> accounts.apply(UUID.randomUUID(), new AccountDeletion(user, DELETED_AT, 4)));

    assertThat(result).isEqualTo(new AccountService.Result(AccountService.Outcome.APPLIED, 2, 1, 1));
    assertThat(rows("report_credit", user)).isZero();
    assertThat(rows("badge_progress", user)).isZero();
  }

  @Test
  @DisplayName("US-05 D21 a report decision waits for a deletion in progress, then is dropped")
  void decisionAfterDeletionInProgress() throws Exception {
    var user = optedIn();

    var outcome = whileFirstIsInProgress(
        () -> accounts.apply(UUID.randomUUID(), new AccountDeletion(user, DELETED_AT, 4)),
        () -> history.apply(UUID.randomUUID(), confirmed(user, UUID.randomUUID()), Instant.now()));

    assertThat(outcome).isEqualTo(ReportHistory.Outcome.DELETED_ACCOUNT);
    assertThat(rows("report_credit", user)).isZero();
    assertThat(rows("badge_progress", user)).isZero();
  }

  @ParameterizedTest(name = "earning {0}")
  @ValueSource(booleans = {true, false})
  @DisplayName("US-05 AC-1 a deletion takes the account's badge preferences, earning or paused; others keep theirs")
  void deletionTakesThePreferences(boolean earning) {
    var user = optedIn();
    var other = optedIn();
    preferences.replace(user, earning, Visibility.Hidden);
    var message = UUID.randomUUID();
    var deletion = new AccountDeletion(user, DELETED_AT, 4);

    assertThat(accounts.apply(message, deletion))
        .isEqualTo(new AccountService.Result(AccountService.Outcome.APPLIED, 0, 0, 1));

    assertThat(rows("badge_preferences", user)).isZero();
    assertThat(rows("badge_preferences", other)).isEqualTo(1);
    assertThat(accounts.apply(message, deletion))
        .isEqualTo(new AccountService.Result(AccountService.Outcome.DUPLICATE, 0, 0, 0));
    assertThat(accounts.apply(UUID.randomUUID(), deletion))
        .isEqualTo(new AccountService.Result(AccountService.Outcome.APPLIED, 0, 0, 0));
  }

  @Test
  @DisplayName("US-05 D22 a preference change that passed the filter waits for a deletion in progress, then gets 401")
  void preferencesAfterDeletionInProgress() throws Exception {
    var user = optedIn();
    var token = token(user.toString(), "farol-api", signingKey);

    var refused = whileFirstIsInProgress(
        () -> accounts.apply(UUID.randomUUID(), new AccountDeletion(user, DELETED_AT, 4)),
        () -> send(PREFERENCES, token, HIDDEN));

    assertThat(refused.statusCode()).isEqualTo(401);
    assertThat(refused.headers().firstValue("WWW-Authenticate")).contains("Bearer error=\"invalid_token\"");
    assertThat(refused.headers().firstValue("Content-Type")).contains("application/problem+json");
    var problem = json.readTree(refused.body());
    assertThat(problem.get("detail").asString()).isEqualTo("The token does not identify an available account.");
    assertThat(problem.get("instance").asString()).isEqualTo(PREFERENCES);
    assertThat(rows("badge_preferences", user)).isZero();
  }

  @Test
  @DisplayName("US-05 D22 a deletion waits for a preference change in progress, then takes it")
  void deletionAfterPreferencesInProgress() throws Exception {
    var user = UUID.randomUUID();

    var result = whileFirstIsInProgress(() -> preferences.replace(user, true, Visibility.Hidden),
        () -> accounts.apply(UUID.randomUUID(), new AccountDeletion(user, DELETED_AT, 4)));

    assertThat(result).isEqualTo(new AccountService.Result(AccountService.Outcome.APPLIED, 0, 0, 1));
    assertThat(rows("badge_preferences", user)).isZero();
  }

  @Test
  @DisplayName("US-05 AC-5 after UserDeleted the token is refused with 401 and a waiting confirmation earns nothing; "
      + "AC-8 one log line has the userId, the counts and the correlation id")
  void deletedAccountThroughTheBroker(CapturedOutput output) throws Exception {
    var user = optedIn();
    ReportBroker.publish(UUID.randomUUID(), UUID.randomUUID(), user.toString(), UUID.randomUUID(), 2, true);
    expectHistory(user.toString(), 1, "Wood");

    var deletion = UUID.randomUUID();
    ReportBroker.publishAccount("user.deleted", deletion, AccountMessages.deleted(deletion, user, 4));
    await().atMost(Duration.ofSeconds(10)).until(() -> statuses.find(user).equals(Optional.of(AccountStatus.Deleted)));

    var token = token(user.toString(), "farol-api", signingKey);
    for (var path : new String[] {BADGES, BADGES + "/preferences"}) {
      var refused = get(path, token);
      assertThat(refused.statusCode()).as(path).isEqualTo(401);
      assertThat(refused.headers().firstValue("WWW-Authenticate")).contains("Bearer error=\"invalid_token\"");
      assertThat(refused.headers().firstValue("Content-Type")).contains("application/problem+json");
      assertThat(refused.headers().firstValue("X-Correlation-Id")).isPresent();
      var problem = json.readTree(refused.body());
      assertThat(problem.get("detail").asString()).isEqualTo("The token does not identify an available account.");
      assertThat(problem.get("instance").asString()).isEqualTo(path);
    }

    var late = UUID.randomUUID();
    ReportBroker.publish(late, UUID.randomUUID(), user.toString(), UUID.randomUUID(), 2, true);
    await().atMost(Duration.ofSeconds(10)).until(() -> jdbc.sql(
        "SELECT count(*) FROM processed_message WHERE message_id = ?").param(late).query(Integer.class).single() == 1);
    assertThat(rows("report_credit", user)).isZero();
    assertThat(rows("badge_progress", user)).isZero();

    await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(output.getAll().lines()
        .filter(line -> line.contains("UserDeleted applied to the account's badges") && line.contains(user.toString())))
        .singleElement().asString()
        .contains("\"badges\":2", "\"reportCredits\":1", "\"preferences\":1",
            "\"correlationId\":\"account-" + deletion + "\""));
  }

  @Test
  @DisplayName("US-05 AC-7 a disabled account is refused with 403 until it is enabled again; public paths stay open")
  void disabledAccountThroughTheBroker() throws Exception {
    var user = UUID.randomUUID();
    var token = token(user.toString(), "farol-api", signingKey);
    assertThat(get(BADGES, token).statusCode()).isEqualTo(200);

    var disabled = UUID.randomUUID();
    ReportBroker.publishAccount("user-status.changed", disabled, AccountMessages.status(disabled, user, "Disabled", 2));
    await().atMost(Duration.ofSeconds(10)).until(() -> get(BADGES, token).statusCode() == 403);
    var refused = get(BADGES, token);
    assertThat(json.readTree(refused.body()).get("detail").asString()).isEqualTo("The account is disabled.");
    assertThat(refused.headers().firstValue("WWW-Authenticate")).isEmpty();
    for (var open : new String[] {"/api/v1/status", "/openapi.yaml", "/actuator/health/liveness",
        "/actuator/health/readiness"}) {
      assertThat(get(open, token).statusCode()).as(open).isEqualTo(200);
    }

    var enabled = UUID.randomUUID();
    ReportBroker.publishAccount("user-status.changed", enabled, AccountMessages.status(enabled, user, "Active", 3));
    await().atMost(Duration.ofSeconds(10)).until(() -> get(BADGES, token).statusCode() == 200);
  }

  @Test
  @DisplayName("US-05 D7 an invalid account event goes to the dead-letter queue without retries")
  void invalidAccountEvent() {
    var user = UUID.randomUUID();
    var bad = UUID.randomUUID();
    ReportBroker.publishAccount("user.deleted", bad, AccountMessages.deleted(bad, user, 0));
    var letter = rabbit.receive("badges.auth-users-events.dlq", 10_000);
    assertThat(letter).isNotNull();
    assertThat(letter.getMessageProperties().getMessageId()).isEqualTo(bad.toString());
    assertThat(letter.getMessageProperties().getHeaders())
        .containsEntry("x-farol-error", "Invalid account event")
        .containsEntry("x-farol-exception", "IllegalArgumentException")
        .containsEntry("x-original-routingKey", "user.deleted");
    assertThat(statuses.find(user)).isEmpty();
  }

  /** Commits {@code first} only once {@code second}, on another connection, is waiting for the account's lock. */
  private <T> T whileFirstIsInProgress(Runnable first, Callable<T> second) throws Exception {
    try (var pool = Executors.newSingleThreadExecutor()) {
      var waiting = new TransactionTemplate(transactions).execute(status -> {
        first.run();
        var started = pool.submit(second);
        await().atMost(Duration.ofSeconds(10)).until(() -> jdbc.sql(
            "SELECT count(*) FROM pg_locks WHERE locktype = 'advisory' AND NOT granted").query(Integer.class).single() == 1);
        return started;
      });
      return waiting.get(10, TimeUnit.SECONDS);
    }
  }

  private static ReportCredit confirmed(UUID user, UUID event) {
    return new ReportCredit(UUID.randomUUID(), user, event, 2, true);
  }

  private int rows(String table, UUID user) {
    return jdbc.sql("SELECT count(*) FROM " + table + " WHERE user_id = ?").param(user).query(Integer.class).single();
  }

  private record Earned(String track, UUID eventId, int qualifyingCount, String tier) {}

  private void expectBadges(String access, Earned... expected) {
    await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
      var response = get(BADGES, access);
      assertThat(response.statusCode()).isEqualTo(200);
      assertThat(json.readValue(response.body(), Earned[].class)).containsExactlyInAnyOrder(expected);
    });
  }

  private void expectHistory(String owner, int count, String tier) throws Exception {
    var access = token(owner, "farol-api", signingKey);
    await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
      var response = get(BADGES, access);
      assertThat(response.statusCode()).isEqualTo(200);
      var badges = json.readValue(response.body(), Earned[].class);
      if (count == 0) {
        assertThat(badges).isEmpty();
      } else {
        assertThat(badges).filteredOn(badge -> badge.track().equals("ReportHistory"))
            .containsExactly(new Earned("ReportHistory", null, count, tier));
        assertThat(response.body()).doesNotContain(owner, "reportId", "reporterUserId");
      }
    });
  }

  private void insertBadge(UUID user, String track, UUID event, int count, String tier) {
    jdbc.sql("""
        INSERT INTO badge_progress (user_id, track, event_id, qualifying_count, tier)
        VALUES (:user, :track, :event, :count, :tier)
        """)
        .param("user", user).param("track", track).param("event", event)
        .param("count", count).param("tier", tier).update();
  }

  private HttpResponse<String> get(String path, String token) throws Exception {
    return send(path, token, null);
  }

  private HttpResponse<String> send(String path, String token, String body) throws Exception {
    var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
        .timeout(Duration.ofSeconds(10));
    if (token != null) {
      request.header("Authorization", "Bearer " + token);
    }
    if (body != null) {
      request.header("Content-Type", "application/json").PUT(HttpRequest.BodyPublishers.ofString(body));
    }
    try (var client = HttpClient.newHttpClient()) {
      return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
  }

  private static String token(String subject, String audience, RSAKey key) throws Exception {
    var claims = new JWTClaimsSet.Builder().issuer(ISSUER).subject(subject).audience(audience)
        .expirationTime(Date.from(Instant.now().plusSeconds(120))).build();
    var signed = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims);
    signed.sign(new RSASSASigner(key));
    return signed.serialize();
  }
}
