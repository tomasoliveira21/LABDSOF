package pt.isep.labdsof.authusers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class MigrationIT extends IntegrationTest {

  // email_verified false, so the same address may be reused: these tests are about the other constraints, and only a
  // verified e-mail is unique (D3, D5)
  private static final String ACCOUNT_SQL = """
      INSERT INTO user_account (user_id, email, email_verified, display_name, status, version, created_at, updated_at,
          display_name_at)
      VALUES (:id, 'a@farol.test', false, :name, :status, 1, now(), now(), now())
      """;

  private static final OffsetDateTime ACCEPTED_AT = OffsetDateTime.parse("2026-12-16T10:00:00Z");

  @Test
  @DisplayName("191 AC-1 Flyway creates the schema of D3 in the auth_users database")
  void flywayCreatesTheSchema() {
    assertThat(jdbc.sql("SELECT current_database()").query(String.class).single()).isEqualTo("auth_users");
    assertThat(jdbc.sql("SELECT success FROM flyway_schema_history WHERE version = '1'")
        .query(Boolean.class).single()).isTrue();
    assertThat(jdbc.sql("""
        SELECT table_name FROM information_schema.tables
        WHERE table_schema = 'public' AND table_type = 'BASE TABLE'
        """).query(String.class).list())
        .containsExactlyInAnyOrder("user_account", "user_tombstone", "global_role_grant", "event_membership",
            "event_membership_change", "team_assignment", "outbox", "flyway_schema_history", "event_copy",
            "event_team_copy", "friend_link", "friendship");
    assertThat(jdbc.sql("SELECT success FROM flyway_schema_history WHERE version = '2'")
        .query(Boolean.class).single()).isTrue();
    assertThat(columnType("user_account", "user_id")).isEqualTo("uuid");
  }

  @Test
  @DisplayName("191 AC-1 the database refuses an account status outside Active, Disabled and DeletionPending")
  void refusesAccountStatusOutsideTheThree() {
    for (var status : List.of("Active", "Disabled", "DeletionPending")) {
      insertAccount(UUID.randomUUID(), "Ana", status);
    }
    for (var status : List.of("Deleted", "active", "")) {
      assertThatThrownBy(() -> insertAccount(UUID.randomUUID(), "Ana", status))
          .isInstanceOf(DataIntegrityViolationException.class);
    }
  }

  @Test
  @DisplayName("191 AC-1 the database refuses a global role other than FarolAdmin and an event role other than "
      + "EventAdmin and RegularUser")
  void refusesRolesOutsideTheContract() {
    var user = UUID.randomUUID();
    insertAccount(user, "Ana", "Active");
    assertThatThrownBy(() -> grant(user, "EventAdmin")).isInstanceOf(DataIntegrityViolationException.class);
    grant(user, "FarolAdmin");

    var event = UUID.randomUUID();
    assertThatThrownBy(() -> membership(event, user, "FarolAdmin"))
        .isInstanceOf(DataIntegrityViolationException.class);
    membership(event, user, "EventAdmin");
    membership(UUID.randomUUID(), user, "RegularUser");
    assertThat(columns("event_membership")).doesNotContain("status");
  }

  @Test
  @DisplayName("191 AC-1 the database refuses an empty display name or one longer than 100 characters")
  void refusesDisplayNameOutsideOneToHundred() {
    insertAccount(UUID.randomUUID(), "a", "Active");
    insertAccount(UUID.randomUUID(), "a".repeat(100), "Active");
    assertThatThrownBy(() -> insertAccount(UUID.randomUUID(), "", "Active"))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThatThrownBy(() -> insertAccount(UUID.randomUUID(), "a".repeat(101), "Active"))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  @DisplayName("US-08 AC-2 the record of a role change keeps the ids, the role, the name and the time, and "
      + "refuses a role or a name outside what is agreed")
  void refusesAnInvalidRoleChangeRecord() {
    var event = UUID.randomUUID();
    var user = UUID.randomUUID();
    var actor = UUID.randomUUID();
    assertThat(columns("event_membership_change")).containsExactlyInAnyOrder("change_id", "event_id", "user_id",
        "role", "actor_user_id", "actor_name", "occurred_at");

    roleChange(event, user, "EventAdmin", actor, "Daniel Platform");
    roleChange(event, user, "RegularUser", actor, null); // an actor with no display name yet (D3)
    roleChange(event, user, "EventAdmin", actor, "a".repeat(100));
    assertThatThrownBy(() -> roleChange(event, user, "FarolAdmin", actor, "Daniel Platform"))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThatThrownBy(() -> roleChange(event, user, "EventAdmin", actor, "   "))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThatThrownBy(() -> roleChange(event, user, "EventAdmin", actor, "a".repeat(101)))
        .isInstanceOf(DataIntegrityViolationException.class);

    // Append-only: the three accepted decisions are all there, newest last
    assertThat(jdbc.sql("SELECT count(*) FROM event_membership_change WHERE event_id = :e").param("e", event)
        .query(Long.class).single()).isEqualTo(3);
  }

  private void roleChange(UUID eventId, UUID userId, String role, UUID actor, String actorName) {
    jdbc.sql("""
        INSERT INTO event_membership_change (event_id, user_id, role, actor_user_id, actor_name, occurred_at)
        VALUES (:e, :u, :role, :actor, :name, now())
        """).param("e", eventId).param("u", userId).param("role", role).param("actor", actor)
        .param("name", actorName).update();
  }

  @Test
  @DisplayName("191 AC-1 a team assignment needs the membership it belongs to")
  void teamAssignmentNeedsItsMembership() {
    var user = UUID.randomUUID();
    var event = UUID.randomUUID();
    insertAccount(user, "Ana", "Active");
    assertThatThrownBy(() -> assign(event, user)).isInstanceOf(DataIntegrityViolationException.class);
    membership(event, user, "RegularUser");
    assign(event, user);
  }

  @Test
  @DisplayName("191 review only one account may hold an e-mail as verified, whatever the case; unverified copies of "
      + "the same address are allowed")
  void onlyOneAccountHoldsAVerifiedEmail() {
    assertThat(jdbc.sql("SELECT indexdef FROM pg_indexes WHERE indexname = 'user_account_verified_email'")
        .query(String.class).single()).contains("lower(email)").contains("WHERE email_verified");

    insertVerified(UUID.randomUUID(), "rita@farol.test");
    assertThatThrownBy(() -> insertVerified(UUID.randomUUID(), "RITA@Farol.TEST"))
        .isInstanceOf(DataIntegrityViolationException.class);
    insertUnverified(UUID.randomUUID(), "rita@farol.test");
    insertUnverified(UUID.randomUUID(), "rita@farol.test");
  }

  @Test
  @DisplayName("191 AC-1 the outbox has the columns of #214 D4 plus correlation_id and a partial index on "
      + "unpublished rows")
  void outboxHasItsColumnsAndPartialIndex() {
    assertThat(columns("outbox")).containsExactlyInAnyOrder("id", "message_id", "exchange", "routing_key",
        "type", "body", "correlation_id", "created_at", "attempts", "next_attempt_at", "published_at",
        "last_error");
    assertThat(jdbc.sql("SELECT indexdef FROM pg_indexes WHERE indexname = 'outbox_due'")
        .query(String.class).single()).contains("WHERE (published_at IS NULL)");
  }

  @Test
  @DisplayName("US-03 AC-1 Flyway adds the terms columns")
  void flywayAddsTheTermsColumns() {
    assertThat(jdbc.sql("SELECT success FROM flyway_schema_history WHERE version = '3'")
        .query(Boolean.class).single()).isTrue();
    assertThat(columnType("user_account", "terms_version")).isEqualTo("text");
    assertThat(columnType("user_account", "terms_accepted_at")).isEqualTo("timestamp with time zone");
    assertThat(jdbc.sql("""
        SELECT is_nullable FROM information_schema.columns
        WHERE table_name = 'user_account' AND column_name IN ('terms_version', 'terms_accepted_at')
        """).query(String.class).list()).containsExactly("YES", "YES");
  }

  @Test
  @DisplayName("US-04 D5 Flyway adds display_name_at as a required timestamptz, and an insert without it gets the "
      + "insert's time, so an Auth & Users from before US-04 can still create accounts")
  void flywayAddsDisplayNameAtAsARequiredTimestamptzDefaultingToTheInsertTime() {
    assertThat(columnType("user_account", "display_name_at")).isEqualTo("timestamp with time zone");
    assertThat(jdbc.sql("""
        SELECT is_nullable FROM information_schema.columns
        WHERE table_name = 'user_account' AND column_name = 'display_name_at'
        """).query(String.class).single()).isEqualTo("NO");
    var id = UUID.randomUUID();

    // The insert of an Auth & Users from before US-04, which does not know the column
    jdbc.sql("""
        INSERT INTO user_account (user_id, email, email_verified, display_name, status, version, created_at,
            updated_at)
        VALUES (:id, 'a@farol.test', false, 'Rita', 'Active', 1, now(), now())
        """).param("id", id).update();

    assertThat(jdbc.sql("SELECT display_name_at = created_at FROM user_account WHERE user_id = :id")
        .param("id", id).query(Boolean.class).single())
        .as("now() in the insert's transaction, as created_at").isTrue();
  }

  @Test
  @DisplayName("US-04 D5 V4 gives an account created before US-04 its creation time as the time of its name")
  void v4BackfillsDisplayNameAtWithTheCreationTime() {
    // A database of its own, migrated to V3 first: the shared one is already at the latest version, and a second
    // user_account in it would break the information_schema lookups of the other tests
    var database = "backfill_" + UUID.randomUUID().toString().replace("-", "");
    jdbc.sql("CREATE DATABASE " + database).update();
    try {
      var postgres = Infrastructure.POSTGRES;
      var source = new DriverManagerDataSource(
          "jdbc:postgresql://%s:%d/%s".formatted(postgres.getHost(), postgres.getMappedPort(5432), database),
          postgres.getUsername(), postgres.getPassword());
      Flyway.configure().dataSource(source).target("3").load().migrate();
      var id = UUID.randomUUID();
      var created = OffsetDateTime.parse("2026-11-02T09:30:00Z");
      var before = JdbcClient.create(source);
      before.sql("""
          INSERT INTO user_account (user_id, email, email_verified, display_name, status, version, created_at,
              updated_at)
          VALUES (:id, 'a@farol.test', false, 'Rita', 'Active', 1, :created, :created)
          """).param("id", id).param("created", created).update();

      Flyway.configure().dataSource(source).load().migrate();

      assertThat(before.sql("SELECT display_name_at FROM user_account WHERE user_id = :id")
          .param("id", id).query(OffsetDateTime.class).single())
          .as("created_at, not the time of the migration").isAtSameInstantAs(created);
    } finally {
      jdbc.sql("DROP DATABASE IF EXISTS " + database + " WITH (FORCE)").update();
    }
  }

  @Test
  @DisplayName("US-03 D9 the database refuses half a terms record and a version over 32 characters")
  void refusesHalfATermsRecordAndALongVersion() {
    insertWithTerms("a".repeat(32), ACCEPTED_AT);
    assertThatThrownBy(() -> insertWithTerms("2026-12-16", null))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThatThrownBy(() -> insertWithTerms(null, ACCEPTED_AT))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThatThrownBy(() -> insertWithTerms("a".repeat(33), ACCEPTED_AT))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  private void insertWithTerms(String version, OffsetDateTime acceptedAt) {
    jdbc.sql("""
        INSERT INTO user_account (user_id, email, email_verified, display_name, status, version, created_at,
            updated_at, terms_version, terms_accepted_at, display_name_at)
        VALUES (:id, 'a@farol.test', false, 'Rita', 'Active', 1, now(), now(), :v, :t, now())
        """).param("id", UUID.randomUUID()).param("v", version).param("t", acceptedAt).update();
  }

  private void insertAccount(UUID id, String name, String status) {
    jdbc.sql(ACCOUNT_SQL).param("id", id).param("name", name).param("status", status).update();
  }

  private void insertVerified(UUID id, String email) {
    insertWithEmail(id, email, true);
  }

  private void insertUnverified(UUID id, String email) {
    insertWithEmail(id, email, false);
  }

  private void insertWithEmail(UUID id, String email, boolean verified) {
    jdbc.sql("""
        INSERT INTO user_account (user_id, email, email_verified, display_name, status, version, created_at,
            updated_at, display_name_at)
        VALUES (:id, :email, :verified, 'Rita', 'Active', 1, now(), now(), now())
        """).param("id", id).param("email", email).param("verified", verified).update();
  }

  private void grant(UUID user, String role) {
    jdbc.sql("INSERT INTO global_role_grant (user_id, role, version, granted_at) VALUES (:u, :r, 1, now())")
        .param("u", user).param("r", role).update();
  }

  private void membership(UUID event, UUID user, String role) {
    jdbc.sql("""
        INSERT INTO event_membership (event_id, user_id, role, version, created_at, updated_at)
        VALUES (:e, :u, :r, 1, now(), now())
        """).param("e", event).param("u", user).param("r", role).update();
  }

  private void assign(UUID event, UUID user) {
    jdbc.sql("INSERT INTO team_assignment (event_id, user_id, team_id, assigned_at) VALUES (:e, :u, :t, now())")
        .param("e", event).param("u", user).param("t", UUID.randomUUID()).update();
  }

  private List<String> columns(String table) {
    return jdbc.sql("SELECT column_name FROM information_schema.columns WHERE table_name = :t")
        .param("t", table).query(String.class).list();
  }

  private String columnType(String table, String column) {
    return jdbc.sql("SELECT data_type FROM information_schema.columns WHERE table_name = :t AND column_name = :c")
        .param("t", table).param("c", column).query(String.class).single();
  }

  @Test
  @DisplayName("US-05 D24 V6 adds the state of a pending deletion, empty for every account, and indexes the due ones")
  void v6AddsTheStateOfAPendingDeletion() {
    assertThat(jdbc.sql("SELECT success FROM flyway_schema_history WHERE version = '6'")
        .query(Boolean.class).single()).isTrue();
    var user = UUID.randomUUID();
    insertAccount(user, "Ana", "Active");
    assertThat(jdbc.sql("""
        SELECT deletion_requested_at, deletion_attempts, deletion_next_attempt_at, deletion_correlation_id
        FROM user_account WHERE user_id = :id
        """).param("id", user).query().singleRow().values()).containsOnlyNulls();
    assertThat(jdbc.sql("SELECT indexdef FROM pg_indexes WHERE indexname = 'user_account_deletion_due'")
        .query(String.class).single())
        .contains("(deletion_next_attempt_at)").contains("WHERE (status = 'DeletionPending'::text)");
  }

  @Test
  @DisplayName("US-61 D4 the database keeps one row per pair, whoever asks first")
  void keepsOneFriendshipRowPerPair() {
    var rita = UUID.randomUUID();
    var joao = UUID.randomUUID();
    insertAccount(rita, "Rita", "Active");
    insertAccount(joao, "Joao", "Active");
    friendship(rita, joao);

    assertThatThrownBy(() -> friendship(joao, rita))
        .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("friendship_pair");
    assertThatThrownBy(() -> friendship(rita, joao))
        .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("friendship_pair");
  }

  @Test
  @DisplayName("US-61 D6 the database refuses a request to oneself")
  void refusesAFriendRequestToOneself() {
    var rita = UUID.randomUUID();
    insertAccount(rita, "Rita", "Active");

    assertThatThrownBy(() -> friendship(rita, rita))
        .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("friendship_two_people");
  }

  @Test
  @DisplayName("US-61 D2 the database refuses a code that is not 22 base64url characters, or one already used")
  void refusesACodeThatIsNot22Base64UrlCharactersOrIsTaken() {
    // Random, because the database is shared and a code is unique in it
    var code = "-_" + UUID.randomUUID().toString().replace("-", "").substring(0, 20);
    friendLink(code);

    for (var wrong : List.of(code.substring(1), code + "a", "+" + code.substring(1))) {
      assertThatThrownBy(() -> friendLink(wrong)).as(wrong)
          .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("\"friend_link_code\"");
    }
    assertThatThrownBy(() -> friendLink(code))
        .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("friend_link_code_key");
  }

  private void friendship(UUID requester, UUID addressee) {
    jdbc.sql("""
        INSERT INTO friendship (friendship_id, requester_id, addressee_id, requested_at)
        VALUES (:id, :requester, :addressee, now())
        """).param("id", UUID.randomUUID()).param("requester", requester).param("addressee", addressee).update();
  }

  /** A link of an account of its own, since an account has at most one. */
  private void friendLink(String code) {
    var user = UUID.randomUUID();
    insertAccount(user, "Ana", "Active");
    jdbc.sql("INSERT INTO friend_link (user_id, code, created_at) VALUES (:u, :c, now())")
        .param("u", user).param("c", code).update();
  }
}
