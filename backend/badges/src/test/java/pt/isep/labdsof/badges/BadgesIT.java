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
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import pt.isep.labdsof.badges.application.BadgePreferencesService;
import pt.isep.labdsof.badges.application.ReportHistory;
import pt.isep.labdsof.badges.domain.BadgeSettings.Visibility;
import pt.isep.labdsof.badges.domain.ReportCredit;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class BadgesIT {

  private static final String ISSUER = "https://keycloak.example/realms/farol";
  private static final String BADGES = "/api/v1/me/badges";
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
        .query(Integer.class).list()).containsExactly(1, 2, 3, 4);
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
    return user;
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

  private void expectHistory(String owner, int count, String tier) throws Exception {
    var access = token(owner, "farol-api", signingKey);
    await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
      var response = get(BADGES, access);
      assertThat(response.statusCode()).isEqualTo(200);
      var badges = json.readTree(response.body());
      assertThat(badges.size()).isEqualTo(count == 0 ? 0 : 1);
      if (count > 0) {
        var badge = badges.get(0);
        assertThat(badge.get("track").asString()).isEqualTo("ReportHistory");
        assertThat(badge.get("qualifyingCount").asInt()).isEqualTo(count);
        assertThat(badge.get("tier").asString()).isEqualTo(tier);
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
