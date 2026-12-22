package pt.isep.labdsof.authusers;

import static org.assertj.core.api.Assertions.assertThat;

import com.nimbusds.jwt.JWTClaimsSet;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;

/** {@code GET /api/v1/me} over real HTTP with signed tokens; every test uses its own user id. */
class MeIT extends IntegrationTest {

  private HttpResponse<String> me(String token) {
    return new ApiClient(port).get("/api/v1/me", token);
  }

  private HttpResponse<String> me(JWTClaimsSet.Builder claims) {
    return me(JWKS.sign(claims.build()));
  }

  private long accountRows(UUID user) {
    return jdbc.sql("SELECT count(*) FROM user_account WHERE user_id = :id")
        .param("id", user).query(Long.class).single();
  }

  private long outboxRows(UUID user) {
    return jdbc.sql("SELECT count(*) FROM outbox WHERE body->'payload'->>'userId' = :id")
        .param("id", user.toString()).query(Long.class).single();
  }

  private String emailOf(UUID user) {
    return jdbc.sql("SELECT email FROM user_account WHERE user_id = :id")
        .param("id", user).query(String.class).single();
  }

  /** email_verified false, so two fixtures may share an address: these tests are about the status, not the e-mail. */
  private void insertAccount(UUID user, String email, String status) {
    jdbc.sql("""
        INSERT INTO user_account (user_id, email, email_verified, display_name, status, version, created_at,
            updated_at, display_name_at)
        VALUES (:id, :email, false, 'Ana', :status, 1, '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z',
            '2026-01-01T00:00:00Z')
        """).param("id", user).param("email", email).param("status", status).update();
  }

  @Test
  @DisplayName("191 AC-5 a first GET /api/v1/me creates the account from the token and answers the Me schema")
  void firstCallCreatesTheAccount() {
    var user = UUID.randomUUID();

    var response = me(JWKS.claims(user.toString()).claim("name", "Ana Silva"));

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
        type -> assertThat(type).startsWith("application/json"));
    var body = ApiClient.json(response);
    assertThat(body).containsOnlyKeys("userId", "email", "displayName", "globalRoles");
    assertThat(body).containsEntry("userId", user.toString()).containsEntry("email", user + "@farol.test")
        .containsEntry("displayName", "Ana Silva").containsEntry("globalRoles", List.of());
    assertThat(accountRows(user)).isEqualTo(1);
    assertThat(jdbc.sql("SELECT type FROM outbox WHERE body->'payload'->>'userId' = :id")
        .param("id", user.toString()).query(String.class).list()).containsExactly("UserProfileChanged");
  }

  @Test
  @DisplayName("191 AC-5 a second GET /api/v1/me answers the same account, refreshes the e-mail and writes no event")
  void secondCallRefreshesTheEmail() {
    var user = UUID.randomUUID();
    me(JWKS.claims(user.toString()).claim("name", "Ana Silva"));

    var response = me(JWKS.claims(user.toString()).claim("email", "new-" + user + "@farol.test")
        .claim("name", "Ana Silva"));

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(ApiClient.json(response)).containsEntry("userId", user.toString())
        .containsEntry("email", "new-" + user + "@farol.test").containsEntry("displayName", "Ana Silva");
    assertThat(emailOf(user)).isEqualTo("new-" + user + "@farol.test");
    assertThat(outboxRows(user)).isEqualTo(1);
  }

  private JWTClaimsSet.Builder namedAt(UUID user, String name, java.time.Instant issuedAt) {
    return JWKS.claims(user.toString()).claim("name", name).issueTime(java.util.Date.from(issuedAt));
  }

  private List<Long> outboxVersions(UUID user) {
    return jdbc.sql("SELECT (body->'payload'->>'version')::bigint FROM outbox "
        + "WHERE type = 'UserProfileChanged' AND body->'payload'->>'userId' = :id ORDER BY 1")
        .param("id", user.toString()).query(Long.class).list();
  }

  private static java.time.Instant secondsAgo(long seconds) {
    return java.time.Instant.now().minusSeconds(seconds).truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
  }

  @Test
  @DisplayName("US-04 AC-1 a later token with a new name changes displayName and publishes a second "
      + "UserProfileChanged")
  void aLaterTokenWithANewNameRenames() {
    var user = UUID.randomUUID();
    me(namedAt(user, "Ana Silva", secondsAgo(60)));

    var response = me(namedAt(user, "Conceição Gonçalves", secondsAgo(0)));

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(ApiClient.json(response)).containsEntry("displayName", "Conceição Gonçalves");
    assertThat(outboxVersions(user)).containsExactly(1L, 2L);
  }

  @Test
  @DisplayName("US-04 D4 the old token after the change keeps the new name and writes no event")
  void theOldTokenKeepsTheNewName() {
    var user = UUID.randomUUID();
    var old = namedAt(user, "Ana Silva", secondsAgo(60)).build();
    me(JWKS.sign(old));
    me(namedAt(user, "Conceição Gonçalves", secondsAgo(0)));

    var response = me(JWKS.sign(old));

    assertThat(ApiClient.json(response)).containsEntry("displayName", "Conceição Gonçalves");
    assertThat(outboxRows(user)).isEqualTo(2);
  }

  @Test
  @DisplayName("US-04 D4 concurrent calls with the same new token rename once")
  void concurrentCallsRenameOnce() throws Exception {
    var user = UUID.randomUUID();
    me(namedAt(user, "Ana Silva", secondsAgo(60)));
    var token = JWKS.sign(namedAt(user, "Nova Pessoa", secondsAgo(0)).build());

    try (var pool = Executors.newFixedThreadPool(8)) {
      var calls = java.util.stream.IntStream.range(0, 8).mapToObj(i -> pool.submit(() -> me(token))).toList();
      for (var call : calls) {
        var response = call.get();
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(ApiClient.json(response)).containsEntry("displayName", "Nova Pessoa");
      }
    }

    assertThat(outboxRows(user)).isEqualTo(2);
    assertThat(jdbc.sql("SELECT version FROM user_account WHERE user_id = :id").param("id", user)
        .query(Long.class).single()).isEqualTo(2L);
  }

  @Test
  @DisplayName("US-04 D4 two changes arriving in reverse order end on the later name")
  void changesInReverseOrderEndOnTheLaterName() {
    var user = UUID.randomUUID();
    me(namedAt(user, "Ana Silva", secondsAgo(60)));

    me(namedAt(user, "Nome B", secondsAgo(0)));
    var response = me(namedAt(user, "Nome A", secondsAgo(30)));

    assertThat(ApiClient.json(response)).containsEntry("displayName", "Nome B");
    assertThat(outboxVersions(user)).containsExactly(1L, 2L);
  }

  @Test
  @DisplayName("191 AC-5 concurrent first calls create one account and one event")
  void concurrentFirstCallsCreateOneAccount() throws Exception {
    var user = UUID.randomUUID();
    var token = JWKS.valid(user.toString());

    try (var pool = Executors.newFixedThreadPool(3)) {
      var calls = List.of(pool.submit(() -> me(token)), pool.submit(() -> me(token)), pool.submit(() -> me(token)));
      for (var call : calls) {
        assertThat(call.get().statusCode()).isEqualTo(200);
      }
    }

    assertThat(accountRows(user)).isEqualTo(1);
    assertThat(outboxRows(user)).isEqualTo(1);
  }

  private static final long ACCEPTED_AT = 1797379200L;

  private JWTClaimsSet.Builder withTerms(UUID user) {
    return JWKS.claims(user.toString()).claim("farol_terms_version", "2026-12-16")
        .claim("farol_terms_accepted_at", ACCEPTED_AT);
  }

  private java.util.Map<String, Object> termsRow(UUID user) {
    return jdbc.sql("SELECT terms_version, terms_accepted_at, version, updated_at FROM user_account "
        + "WHERE user_id = :id").param("id", user).query().singleRow();
  }

  @Test
  @DisplayName("US-03 AC-1 a first GET /api/v1/me with terms stores them")
  void firstCallWithTermsStoresThem() {
    var user = UUID.randomUUID();

    var response = me(withTerms(user));

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(ApiClient.json(response)).containsOnlyKeys("userId", "email", "displayName", "globalRoles");
    var row = termsRow(user);
    assertThat(row.get("terms_version")).isEqualTo("2026-12-16");
    assertThat(((java.sql.Timestamp) row.get("terms_accepted_at")).toInstant())
        .isEqualTo(java.time.Instant.parse("2026-12-16T00:00:00Z"));
    assertThat(outboxRows(user)).isEqualTo(1);
  }

  @Test
  @DisplayName("US-03 D8 a later call never changes stored terms")
  void laterCallNeverChangesStoredTerms() {
    var user = UUID.randomUUID();
    me(withTerms(user));
    var before = termsRow(user);

    var response = me(JWKS.claims(user.toString()).claim("farol_terms_version", "2027-01-01")
        .claim("farol_terms_accepted_at", ACCEPTED_AT + 86400));

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(termsRow(user)).isEqualTo(before);
    assertThat(me(JWKS.claims(user.toString())).statusCode()).isEqualTo(200);
    assertThat(termsRow(user)).isEqualTo(before);
  }

  @Test
  @DisplayName("US-03 D8 an account without terms stores them at the first call that has them")
  void accountWithoutTermsStoresThemLater() {
    var user = UUID.randomUUID();
    me(JWKS.claims(user.toString()));
    assertThat(termsRow(user).get("terms_version")).isNull();
    var versionBefore = termsRow(user).get("version");
    var updatedBefore = ((java.sql.Timestamp) termsRow(user).get("updated_at")).toInstant();

    me(withTerms(user));

    var row = termsRow(user);
    assertThat(row.get("terms_version")).isEqualTo("2026-12-16");
    assertThat(((java.sql.Timestamp) row.get("terms_accepted_at")).toInstant())
        .isEqualTo(java.time.Instant.parse("2026-12-16T00:00:00Z"));
    assertThat(((java.sql.Timestamp) row.get("updated_at")).toInstant()).isAfter(updatedBefore);
    assertThat(row.get("version")).isEqualTo(versionBefore);
    assertThat(outboxRows(user)).isEqualTo(1);
  }

  @Test
  @DisplayName("US-03 D8 concurrent first calls with terms write them once")
  void concurrentFirstCallsWithTermsWriteThemOnce() throws Exception {
    var user = UUID.randomUUID();
    var token = JWKS.sign(withTerms(user).build());

    try (var pool = Executors.newFixedThreadPool(3)) {
      var calls = List.of(pool.submit(() -> me(token)), pool.submit(() -> me(token)), pool.submit(() -> me(token)));
      for (var call : calls) {
        assertThat(call.get().statusCode()).isEqualTo(200);
      }
    }

    assertThat(accountRows(user)).isEqualTo(1);
    assertThat(termsRow(user).get("terms_version")).isEqualTo("2026-12-16");
    assertThat(outboxRows(user)).isEqualTo(1);
  }

  @Autowired
  private pt.isep.labdsof.authusers.application.UserAccounts accounts;

  @Test
  @DisplayName("US-03 D8 the database writes the terms only once")
  void databaseWritesTheTermsOnlyOnce() {
    var user = UUID.randomUUID();
    me(JWKS.claims(user.toString()));
    var first = new pt.isep.labdsof.authusers.domain.TermsAcceptance("2026-12-16",
        java.time.Instant.parse("2026-12-16T00:00:00Z"));
    var second = new pt.isep.labdsof.authusers.domain.TermsAcceptance("2027-01-01",
        java.time.Instant.parse("2027-01-01T00:00:00Z"));

    assertThat(accounts.recordTerms(user, first, java.time.Instant.now())).isTrue();
    assertThat(accounts.recordTerms(user, second, java.time.Instant.now())).isFalse();

    var row = termsRow(user);
    assertThat(row.get("terms_version")).isEqualTo("2026-12-16");
    assertThat(((java.sql.Timestamp) row.get("terms_accepted_at")).toInstant()).isEqualTo(first.acceptedAt());
  }

  @Test
  @DisplayName("US-04 D4 the database renames only from a later token and answers the new version")
  void databaseRenamesOnlyFromALaterToken() {
    var user = UUID.randomUUID();
    var t = java.time.Instant.parse("2026-12-18T10:00:00Z");
    jdbc.sql("""
        INSERT INTO user_account (user_id, email, email_verified, display_name, status, version, created_at,
            updated_at, display_name_at)
        VALUES (:id, :email, false, 'Ana', 'Active', 1, :t, :t, :t)
        """).param("id", user).param("email", user + "@farol.test")
        .param("t", java.sql.Timestamp.from(t)).update();
    var now = java.time.Instant.now();

    assertThat(accounts.rename(user, "Nova", t.plusSeconds(1), now)).isEqualTo(java.util.OptionalLong.of(2));
    assertThat(accounts.rename(user, "Nova", t.plusSeconds(1), now)).isEmpty();
    assertThat(accounts.rename(user, "Outra", t, now)).isEmpty();

    var row = jdbc.sql("SELECT display_name, display_name_at, version FROM user_account WHERE user_id = :id")
        .param("id", user).query().singleRow();
    assertThat(row.get("display_name")).isEqualTo("Nova");
    assertThat(((java.sql.Timestamp) row.get("display_name_at")).toInstant()).isEqualTo(t.plusSeconds(1));
    assertThat(row.get("version")).isEqualTo(2L);
  }

  @Test
  @DisplayName("US-03 AC-4 malformed terms claims still create the account without terms")
  void malformedTermsClaimsStillCreateTheAccount() {
    var user = UUID.randomUUID();

    var response = me(JWKS.claims(user.toString()).claim("farol_terms_version", "2026-12-16")
        .claim("farol_terms_accepted_at", "x"));

    assertThat(response.statusCode()).isEqualTo(200);
    var row = termsRow(user);
    assertThat(row.get("terms_version")).isNull();
    assertThat(row.get("terms_accepted_at")).isNull();
  }

  @Test
  @DisplayName("191 AC-5 the display name comes from the name claim, trimmed")
  void displayNameIsTrimmed() {
    var response = me(JWKS.claims(UUID.randomUUID().toString()).claim("name", "  Ana Silva  "));

    assertThat(ApiClient.json(response)).containsEntry("displayName", "Ana Silva");
  }

  private static Stream<Arguments> tokensWithoutEmail() {
    return Stream.of(Arguments.of("absent", null), Arguments.of("empty", ""), Arguments.of("blank", "   "),
        Arguments.of("a number", 42));
  }

  @ParameterizedTest(name = "[{index}] e-mail {0}")
  @MethodSource("tokensWithoutEmail")
  @DisplayName("191 AC-5 a token without e-mail gets 401 Problem Details and nothing is created")
  void tokenWithoutEmailIsRefused(String description, Object email) {
    var user = UUID.randomUUID();

    var response = me(JWKS.claims(user.toString()).claim("email", email));

    SecurityIT.assertRefused(response);
    assertThat(accountRows(user)).isZero();
    assertThat(outboxRows(user)).isZero();
  }

  @ParameterizedTest(name = "[{index}] sub {0}")
  @MethodSource("subjectsThatAreNotUuids")
  @DisplayName("191 AC-2 a token whose sub is not a uuid is refused")
  void subjectThatIsNotAUuidIsRefused(String description, String subject) {
    var response = me(JWKS.claims("placeholder").subject(subject));

    SecurityIT.assertRefused(response);
  }

  private static Stream<Arguments> subjectsThatAreNotUuids() {
    return Stream.of(Arguments.of("text", "not-a-uuid"), Arguments.of("short groups", "1-1-1-1-1"),
        Arguments.of("empty", ""), Arguments.of("absent", null));
  }

  @Test
  @DisplayName("191 AC-2 a token whose sub is not a uuid is refused")
  void upperCaseSubjectIsRefused() {
    var user = UUID.randomUUID();

    var response = me(JWKS.claims(user.toString().toUpperCase()));

    SecurityIT.assertRefused(response);
    assertThat(accountRows(user)).isZero();
  }

  @Test
  @DisplayName("191 AC-6 the verified bootstrap e-mail gets FarolAdmin in globalRoles")
  void verifiedBootstrapEmailGetsFarolAdmin() {
    var response = me(JWKS.claims(UUID.randomUUID().toString()).claim("email", "Admin@Farol.test")
        .claim("email_verified", true));

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(ApiClient.json(response)).containsEntry("globalRoles", List.of("FarolAdmin"));
  }

  private static Stream<Arguments> unverified() {
    return Stream.of(Arguments.of("false", false), Arguments.of("absent", null), Arguments.of("a string", "true"));
  }

  @ParameterizedTest(name = "[{index}] email_verified {0}")
  @MethodSource("unverified")
  @DisplayName("191 AC-6 an unverified bootstrap e-mail, or one without email_verified, gets no role")
  void unverifiedBootstrapEmailGetsNoRole(String description, Object verified) {
    var response = me(JWKS.claims(UUID.randomUUID().toString()).claim("email", Infrastructure.BOOTSTRAP_EMAIL)
        .claim("email_verified", verified));

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(ApiClient.json(response)).containsEntry("globalRoles", List.of());
  }

  @Test
  @DisplayName("191 AC-7 a deleted (tombstone) account gets 401 Problem Details and nothing is created")
  void tombstoneIsRefused() {
    var user = UUID.randomUUID();
    jdbc.sql("INSERT INTO user_tombstone (user_id, deleted_at) VALUES (:id, now())").param("id", user).update();

    var response = me(JWKS.valid(user.toString()));

    SecurityIT.assertRefused(response, user + "@farol.test");
    assertThat(accountRows(user)).isZero();
    assertThat(outboxRows(user)).isZero();
  }

  @Test
  @DisplayName("191 AC-7 an account pending deletion gets 401 Problem Details and nothing changes")
  void deletionPendingIsRefused() {
    var user = UUID.randomUUID();
    insertAccount(user, "old@farol.test", "DeletionPending");

    var response = me(JWKS.valid(user.toString()));

    SecurityIT.assertRefused(response, user + "@farol.test");
    assertThat(emailOf(user)).isEqualTo("old@farol.test");
    assertThat(outboxRows(user)).isZero();
  }

  @Test
  @DisplayName("191 AC-7 a disabled account gets 403 Problem Details and nothing changes")
  void disabledIsRefused() {
    var user = UUID.randomUUID();
    insertAccount(user, "old@farol.test", "Disabled");

    var response = me(JWKS.valid(user.toString()));

    ApiClient.assertProblem(response, 403, user + "@farol.test");
    assertThat(emailOf(user)).isEqualTo("old@farol.test");
    assertThat(outboxRows(user)).isZero();
  }

  @Test
  @DisplayName("US-05 D24 a GET /me that read the account before the deletion began writes nothing and gets 401")
  void aCallThatRacesTheDeletionWritesNothing() throws Exception {
    var user = UUID.randomUUID();
    insertAccount(user, "old@farol.test", "Active");
    var token = namedAt(user, "New Name", secondsAgo(1));

    var response = waitingFor(() -> jdbc.sql("""
        UPDATE user_account SET status = 'DeletionPending', version = 2 WHERE user_id = :id
        """).param("id", user).update(), () -> me(token));

    SecurityIT.assertRefused(response, user + "@farol.test");
    var row = jdbc.sql("SELECT email, display_name, version FROM user_account WHERE user_id = :id")
        .param("id", user).query().singleRow();
    assertThat(row.get("email")).isEqualTo("old@farol.test");
    assertThat(row.get("display_name")).isEqualTo("Ana");
    assertThat(row.get("version")).isEqualTo(2L);
    assertThat(outboxRows(user)).isZero();
  }

  @Test
  @DisplayName("US-05 D24 the database writes no e-mail, terms or name to an account that is not Active")
  void databaseWritesNothingToAnAccountThatIsNotActive() {
    for (var status : List.of("DeletionPending", "Disabled")) {
      var user = UUID.randomUUID();
      insertAccount(user, "old@farol.test", status);
      var now = java.time.Instant.now();
      var account = accounts.findById(user).orElseThrow();

      assertThat(accounts.updateEmail(account.withEmail(user + "@farol.test", true, now))).isFalse();
      assertThat(accounts.recordTerms(user, new pt.isep.labdsof.authusers.domain.TermsAcceptance("2026-12-16", now),
          now)).isFalse();
      assertThat(accounts.rename(user, "Nova", now, now)).isEmpty();

      assertThat(accounts.findById(user)).contains(account);
    }
  }

  @Test
  @DisplayName("US-05 AC-5 a GET /me that waited for the end of the deletion gets 401 and creates no account again")
  void aCallThatWaitedForTheDeletionCreatesNoAccount() throws Exception {
    var user = UUID.randomUUID();
    insertAccount(user, "old@farol.test", "Active");
    var token = namedAt(user, "New Name", secondsAgo(1));

    var response = waitingFor(() -> {
      jdbc.sql("DELETE FROM user_account WHERE user_id = :id").param("id", user).update();
      jdbc.sql("INSERT INTO user_tombstone (user_id, deleted_at) VALUES (:id, now())").param("id", user).update();
    }, () -> me(token));

    SecurityIT.assertRefused(response, user + "@farol.test");
    assertThat(accountRows(user)).isZero();
    assertThat(outboxRows(user)).isZero();
  }
}
