package pt.isep.labdsof.authusers;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;
import pt.isep.labdsof.authusers.application.AccountDeletions;
import pt.isep.labdsof.authusers.application.EventMemberships;
import pt.isep.labdsof.authusers.application.Outbox;
import pt.isep.labdsof.authusers.application.OutgoingEvent;

/** US-05: {@code DELETE /api/v1/me} over real HTTP with signed tokens, on a real PostgreSQL (spec §8.3). */
class DeleteAccountIT extends IntegrationTest {

  private static final String PATH = "/api/v1/me";
  private static final String PROBLEMS = "https://farol.test/problems/";

  @Autowired AccountDeletions deletions;
  @Autowired EventMemberships memberships;
  @Autowired Outbox outbox;

  private final UUID rita = UUID.randomUUID();
  private final UUID sofia = UUID.randomUUID();
  private final UUID event = UUID.randomUUID();

  @BeforeEach
  void keycloakWorks() {
    Infrastructure.KEYCLOAK.reset();
  }

  /** A token of a login that happened that many seconds ago. */
  static String loggedIn(UUID user, long secondsAgo) {
    return JWKS.sign(JWKS.claims(user.toString())
        .claim("auth_time", Instant.now().getEpochSecond() - secondsAgo).build());
  }

  private HttpResponse<String> delete(UUID user, String... headers) {
    return new ApiClient(port).send("DELETE", PATH, "Bearer " + loggedIn(user, 5), null, headers);
  }

  private void grantFarolAdmin(UUID user) {
    jdbc.sql("INSERT INTO global_role_grant (user_id, role, version, granted_at) VALUES (:u, 'FarolAdmin', 1, now())")
        .param("u", user).update();
  }

  private void eventCopy(UUID eventId, String name) {
    jdbc.sql("INSERT INTO event_copy (event_id, name, status, version) VALUES (:id, :name, 'Published', 1)")
        .param("id", eventId).param("name", name).update();
  }

  private String statusOf(UUID user) {
    return jdbc.sql("SELECT status FROM user_account WHERE user_id = :u").param("u", user)
        .query(String.class).optional().orElse("-");
  }

  private long rows(String table, UUID user) {
    return jdbc.sql("SELECT count(*) FROM " + table + " WHERE user_id = :u").param("u", user)
        .query(Long.class).single();
  }

  /** Every outbox row about the user, published or not: its type and its correlation id. */
  private List<Map<String, Object>> outboxAbout(UUID user) {
    return jdbc.sql("""
        SELECT type, correlation_id FROM outbox WHERE body -> 'payload' ->> 'userId' = :u ORDER BY id
        """).param("u", user.toString()).query().listOfRows();
  }

  private void assertUntouched(UUID user) {
    assertThat(statusOf(user)).isEqualTo("Active");
    assertThat(jdbc.sql("SELECT version FROM user_account WHERE user_id = :u").param("u", user)
        .query(Long.class).single()).isEqualTo(1);
    assertThat(outboxAbout(user)).isEmpty();
    assertThat(Infrastructure.KEYCLOAK.deletedUsers()).doesNotContain(user.toString());
  }

  @Test
  @DisplayName("US-05 AC-1 the account and all that hangs from it go, and only the tombstone and UserDeleted stay")
  void theAccountAndAllThatHangsFromItGo() {
    seedAccount(rita, "Rita Participante");
    seedAccount(sofia, "Sofia Organiser");
    seedMembership(event, rita, "RegularUser");
    seedMembership(event, sofia, "EventAdmin");
    grantFarolAdmin(rita);
    grantFarolAdmin(sofia);
    jdbc.sql("INSERT INTO team_assignment (event_id, user_id, team_id, assigned_at) VALUES (:e, :u, :t, now())")
        .param("e", event).param("u", rita).param("t", UUID.randomUUID()).update();
    outboxRow(rita, "UserProfileChanged", true);
    outboxRow(rita, "MembershipChanged", false);
    outboxRow(sofia, "UserProfileChanged", false);
    var correlationId = "delete-" + UUID.randomUUID();

    var response = delete(rita, "X-Correlation-Id", correlationId);

    assertThat(response.statusCode()).isEqualTo(204);
    assertThat(response.body()).isEmpty();
    for (var table : List.of("user_account", "event_membership", "team_assignment", "global_role_grant")) {
      assertThat(rows(table, rita)).as(table).isZero();
    }
    assertThat(rows("user_tombstone", rita)).isEqualTo(1);
    assertThat(outboxAbout(rita)).containsExactly(Map.of("type", "UserDeleted", "correlation_id", correlationId));
    assertThat(Infrastructure.KEYCLOAK.deletedUsers()).containsExactly(rita.toString());
    // AC-iso: nobody else's data changes
    assertThat(rows("event_membership", sofia)).isEqualTo(1);
    assertThat(rows("global_role_grant", sofia)).isEqualTo(1);
    assertThat(outboxAbout(sofia)).hasSize(1);
  }

  private void outboxRow(UUID user, String type, boolean published) {
    jdbc.sql("""
        INSERT INTO outbox (message_id, exchange, routing_key, type, body, published_at)
        VALUES (:id, 'farol.auth-users', 'x.y', :type, CAST(:body AS jsonb), CASE WHEN :published THEN now() END)
        """).param("id", UUID.randomUUID()).param("type", type)
        .param("body", "{\"payload\":{\"userId\":\"" + user + "\",\"displayName\":\"Rita Participante\"}}")
        .param("published", published).update();
  }

  @Test
  @DisplayName("US-05 AC-1 the name this account copied into the record of a role change goes, and the record itself "
      + "and another member's name stay")
  void theNameCopiedIntoTheRecordOfARoleChangeGoes() {
    seedAccount(rita, "Rita Platform");
    seedAccount(sofia, "Sofia Platform");
    grantFarolAdmin(rita);
    grantFarolAdmin(sofia);
    var member = UUID.randomUUID();
    seedAccount(member, "Ana Organiser");
    seedMembership(event, member, "EventAdmin");
    var decidedAt = Instant.parse("2026-12-20T10:00:00Z");
    roleChange(event, member, rita, "Rita Platform", decidedAt);
    roleChange(event, member, sofia, "Sofia Platform", decidedAt);

    assertThat(delete(rita).statusCode()).isEqualTo(204);

    // The row stays: the record is append-only and is the event's, not the deleted member's (US-08 D7)
    assertThat(jdbc.sql("""
        SELECT actor_name IS NULL AND occurred_at = :at AND role = 'EventAdmin' AND event_id = :e AND user_id = :m
        FROM event_membership_change WHERE actor_user_id = :u
        """).param("u", rita).param("at", Timestamp.from(decidedAt)).param("e", event).param("m", member)
        .query(Boolean.class).single())
        .as("the name is gone, the opaque id, the role, the ids and the time stay").isTrue();
    assertThat(jdbc.sql("SELECT actor_name FROM event_membership_change WHERE actor_user_id = :u")
        .param("u", sofia).query(String.class).single()).isEqualTo("Sofia Platform");
  }

  private void roleChange(UUID eventId, UUID userId, UUID actor, String actorName, Instant occurredAt) {
    jdbc.sql("""
        INSERT INTO event_membership_change (event_id, user_id, role, actor_user_id, actor_name, occurred_at)
        VALUES (:e, :u, 'EventAdmin', :actor, :name, :at)
        """).param("e", eventId).param("u", userId).param("actor", actor).param("name", actorName)
        .param("at", Timestamp.from(occurredAt)).update();
  }

  @Test
  @DisplayName("US-05 AC-3 the last EventAdmin of two events gets 422 with both, and nothing changes")
  void theLastEventAdminGetsTheEvents() {
    seedAccount(rita, "Rita Organiser");
    var unnamed = UUID.randomUUID();
    seedMembership(event, rita, "EventAdmin");
    seedMembership(unnamed, rita, "EventAdmin");
    eventCopy(event, "Queima das Fitas 2027"); // the copy of the other one has not arrived yet

    var response = delete(rita);

    assertThat(response.statusCode()).isEqualTo(422);
    assertThat(response.headers().firstValue("Content-Type")).contains("application/problem+json");
    var problem = ApiClient.json(response);
    assertThat(problem).containsOnlyKeys("type", "title", "status", "detail", "instance", "events")
        .containsEntry("type", PROBLEMS + "last-event-admin").containsEntry("status", 422)
        .containsEntry("instance", PATH);
    var second = new java.util.HashMap<String, Object>(Map.of("eventId", unnamed.toString()));
    second.put("name", null);
    assertThat(problem.get("events")).isEqualTo(
        List.of(Map.of("eventId", event.toString(), "name", "Queima das Fitas 2027"), second));
    assertUntouched(rita);
    assertThat(rows("event_membership", rita)).isEqualTo(2);
  }

  @Test
  @DisplayName("US-05 AC-iso an EventAdmin is deleted while another Active one stays, and that one is untouched")
  void anEventAdminWithAFellowIsDeleted() {
    seedAccount(rita, "Rita Organiser");
    seedAccount(sofia, "Sofia Organiser");
    seedMembership(event, rita, "EventAdmin");
    seedMembership(event, sofia, "EventAdmin");

    assertThat(delete(rita).statusCode()).isEqualTo(204);

    assertThat(statusOf(rita)).isEqualTo("-");
    assertUntouched(sofia);
    assertThat(rows("event_membership", sofia)).isEqualTo(1);
    // and now Sofia is the last one
    ApiClient.assertProblem(new ApiClient(port).get(PATH + "/memberships", loggedIn(rita, 5)), 401);
    assertThat(delete(sofia).statusCode()).isEqualTo(422);
  }

  @Test
  @DisplayName("US-05 D23 of two EventAdmins deleting at once, the second waits for the first and gets 422")
  void theSecondOfTwoEventAdminsIsRefused() throws Exception {
    seedAccount(rita, "Rita Organiser");
    seedAccount(sofia, "Sofia Organiser");
    seedMembership(event, rita, "EventAdmin");
    seedMembership(event, sofia, "EventAdmin");

    var response = waitingFor(() -> {
      var account = deletions.lock(sofia).orElseThrow();
      assertThat(deletions.eventsLeftWithoutAdmin(sofia)).isEmpty();
      deletions.begin(account.pendingDeletion(Instant.now()));
    }, () -> delete(rita));

    assertThat(response.statusCode()).isEqualTo(422);
    assertUntouched(rita);
  }

  @Test
  @DisplayName("US-05 D23 two EventAdmins of one event asking at the same time leave exactly one")
  void twoEventAdminsAtOnceLeaveOne() throws Exception {
    for (int round = 0; round < 5; round++) {
      var one = UUID.randomUUID();
      var other = UUID.randomUUID();
      var shared = UUID.randomUUID();
      seedAccount(one, "One");
      seedAccount(other, "Other");
      seedMembership(shared, one, "EventAdmin");
      seedMembership(shared, other, "EventAdmin");

      assertThat(atOnce(() -> delete(one).statusCode(), () -> delete(other).statusCode()))
          .containsExactlyInAnyOrder(204, 422);

      assertThat(jdbc.sql("SELECT count(*) FROM event_membership WHERE event_id = :e AND role = 'EventAdmin'")
          .param("e", shared).query(Long.class).single()).isEqualTo(1);
    }
  }

  private static List<Integer> atOnce(Callable<Integer> one, Callable<Integer> other) throws Exception {
    try (var executor = Executors.newFixedThreadPool(2)) {
      var results = executor.invokeAll(List.of(one, other));
      return List.of(results.get(0).get(30, TimeUnit.SECONDS), results.get(1).get(30, TimeUnit.SECONDS));
    }
  }

  /** The other classes leave FarolAdmins behind; none of them reads a grant it did not make itself. */
  private void onlyFarolAdmins(UUID... users) {
    jdbc.sql("DELETE FROM global_role_grant").update();
    for (var user : users) {
      grantFarolAdmin(user);
    }
  }

  @Test
  @DisplayName("US-05 AC-4 the last FarolAdmin gets 422 and nothing changes")
  void theLastFarolAdminIsRefused() {
    seedAccount(rita, "Rita Platform");
    onlyFarolAdmins(rita);

    var response = delete(rita);

    ApiClient.assertProblem(response, 422);
    assertThat(ApiClient.json(response)).containsEntry("type", PROBLEMS + "last-farol-admin");
    assertUntouched(rita);
    assertThat(rows("global_role_grant", rita)).isEqualTo(1);
  }

  @Test
  @DisplayName("US-05 D23 of two FarolAdmins deleting at once, the second waits for the first and gets 422")
  void theSecondOfTwoFarolAdminsIsRefused() throws Exception {
    seedAccount(rita, "Rita Platform");
    seedAccount(sofia, "Sofia Platform");
    onlyFarolAdmins(rita, sofia);

    var response = waitingFor(() -> {
      var account = deletions.lock(sofia).orElseThrow();
      assertThat(deletions.isLastFarolAdmin(sofia)).isFalse();
      deletions.begin(account.pendingDeletion(Instant.now()));
    }, () -> delete(rita));

    assertThat(response.statusCode()).isEqualTo(422);
    assertUntouched(rita);
  }

  @Test
  @DisplayName("US-05 AC-6 a login more than 5 minutes ago, or of unknown age, gets the RFC 9470 challenge")
  void anOldLoginGetsTheChallenge() {
    seedAccount(rita, "Rita Participante");

    for (var token : List.of(loggedIn(rita, 301), JWKS.valid(rita.toString()))) {
      var response = new ApiClient(port).send("DELETE", PATH, "Bearer " + token);

      ApiClient.assertProblem(response, 401, token);
      assertThat(ApiClient.json(response)).containsEntry("type", PROBLEMS + "reauthentication-required");
      assertThat(response.headers().firstValue("WWW-Authenticate"))
          .contains("Bearer error=\"insufficient_user_authentication\", max_age=300");
    }
    assertUntouched(rita);
  }

  @Test
  @DisplayName("US-05 AC-7 with Keycloak down the answer is 202 and every other call is refused at once, saying why")
  void withKeycloakDownTheAccountIsRefusedAtOnce() {
    seedAccount(rita, "Rita Participante");
    seedMembership(event, rita, "RegularUser");
    Infrastructure.KEYCLOAK.usersAnswer(503);
    var correlationId = "delete-" + UUID.randomUUID();

    var response = delete(rita, "X-Correlation-Id", correlationId);

    assertThat(response.statusCode()).isEqualTo(202);
    assertThat(response.body()).isEmpty();
    assertThat(statusOf(rita)).isEqualTo("DeletionPending");
    assertThat(outboxAbout(rita))
        .containsExactly(Map.of("type", "UserStatusChanged", "correlation_id", correlationId));
    var row = jdbc.sql("""
        SELECT version, deletion_attempts, deletion_correlation_id,
               deletion_next_attempt_at - deletion_requested_at >= interval '15 seconds' AS later
        FROM user_account WHERE user_id = :u
        """).param("u", rita).query().singleRow();
    assertThat(row).containsEntry("version", 2L).containsEntry("deletion_attempts", 1)
        .containsEntry("deletion_correlation_id", correlationId).containsEntry("later", true);

    var api = new ApiClient(port);
    for (var path : List.of(PATH, PATH + "/memberships", "/api/v1/events/" + event + "/members")) {
      var refused = api.get(path, loggedIn(rita, 5));
      ApiClient.assertProblem(refused, 401);
      assertThat(ApiClient.json(refused)).as(path)
          .containsEntry("type", PROBLEMS + "account-deletion-pending").containsEntry("instance", path);
      assertThat(refused.headers().firstValue("WWW-Authenticate")).contains("Bearer");
    }

    // Asking again ends it, under the id of the request that asked for it first
    Infrastructure.KEYCLOAK.usersAnswer(204);
    assertThat(delete(rita, "X-Correlation-Id", "again-" + UUID.randomUUID()).statusCode()).isEqualTo(204);
    assertThat(statusOf(rita)).isEqualTo("-");
    assertThat(outboxAbout(rita)).containsExactly(Map.of("type", "UserDeleted", "correlation_id", correlationId));
  }

  @Test
  @DisplayName("US-05 D25 a user Keycloak no longer has is deleted here too")
  void aUserAlreadyGoneFromKeycloakIsDeleted() {
    seedAccount(rita, "Rita Participante");
    Infrastructure.KEYCLOAK.usersAnswer(404);

    assertThat(delete(rita).statusCode()).isEqualTo(204);

    assertThat(statusOf(rita)).isEqualTo("-");
    assertThat(rows("user_tombstone", rita)).isEqualTo(1);
  }

  @Test
  @DisplayName("US-05 AC-5 a token from before the deletion is refused everywhere and brings no account back")
  void aTokenFromBeforeTheDeletionIsRefused() {
    seedAccount(rita, "Rita Participante");
    eventCopy(event, "Queima das Fitas 2027");
    var token = loggedIn(rita, 5);
    var api = new ApiClient(port);
    assertThat(api.send("DELETE", PATH, "Bearer " + token).statusCode()).isEqualTo(204);

    SecurityIT.assertRefused(api.get(PATH, token));
    SecurityIT.assertRefused(api.get(PATH + "/memberships", token));
    SecurityIT.assertRefused(api.send("POST", "/api/v1/events/" + event + "/members/me", "Bearer " + token));
    // Asking again reads as done and writes nothing (D28)
    assertThat(api.send("DELETE", PATH, "Bearer " + token).statusCode()).isEqualTo(204);

    assertThat(statusOf(rita)).isEqualTo("-");
    assertThat(outboxAbout(rita)).extracting(row -> row.get("type")).containsExactly("UserDeleted");
    assertThat(Infrastructure.KEYCLOAK.deletedUsers()).containsExactly(rita.toString());
  }

  @ParameterizedTest(name = "{0}")
  @ValueSource(strings = {"GET /api/v1/me", "DELETE /api/v1/me", "GET /api/v1/me/memberships",
      "GET /api/v1/accounts?email=ana@farol.test", "GET /api/v1/events/%s/members", "POST /api/v1/events/%s/members/me",
      "GET /api/v1/me/friends"})
  @DisplayName("US-05 D28 a disabled account gets 403 from every operation")
  void aDisabledAccountIsRefusedEverywhere(String operation) {
    seedAccount(rita, "Rita Organiser");
    seedMembership(event, rita, "EventAdmin");
    grantFarolAdmin(rita);
    jdbc.sql("UPDATE user_account SET status = 'Disabled' WHERE user_id = :u").param("u", rita).update();
    var call = operation.formatted(event).split(" ");

    var response = new ApiClient(port).send(call[0], call[1], "Bearer " + loggedIn(rita, 5));

    ApiClient.assertProblem(response, 403);
    assertThat(ApiClient.json(response)).containsEntry("detail", "The account is disabled.");
    assertThat(statusOf(rita)).isEqualTo("Disabled");
  }

  @Test
  @DisplayName("US-05 D28 a refused account still reaches what needs no token, and a caller with no account gets 401")
  void publicPathsAndUnknownCallers() {
    seedAccount(rita, "Rita Participante");
    jdbc.sql("UPDATE user_account SET status = 'Disabled' WHERE user_id = :u").param("u", rita).update();
    var api = new ApiClient(port);

    assertThat(api.get("/api/v1/status", loggedIn(rita, 5)).statusCode()).isEqualTo(200);
    assertThat(api.get("/openapi.yaml", loggedIn(rita, 5)).statusCode()).isEqualTo(200);
    SecurityIT.assertRefused(delete(sofia)); // GET /me is what creates an account
    assertThat(Infrastructure.KEYCLOAK.deletedUsers()).isEmpty();
  }

  @Test
  @DisplayName("US-05 AC-1 a team change that commits while the account is being deleted leaves no outbox row behind")
  void aTeamChangeInProgressLeavesNothingBehind() throws Exception {
    var team = UUID.randomUUID();
    seedAccount(rita, "Rita Participante");
    seedMembership(event, rita, "RegularUser");
    seedTeam(event, team, false);
    jdbc.sql("INSERT INTO team_assignment (event_id, user_id, team_id, assigned_at) VALUES (:e, :u, :t, now())")
        .param("e", event).param("u", rita).param("t", team).update();

    var response = waitingFor(() -> {
      var updated = memberships.lockForUpdate(event, rita).orElseThrow().withoutTeam(team);
      memberships.removeFromTeam(updated, team, sofia, Instant.now());
      outbox.add(OutgoingEvent.membershipChanged(UUID.randomUUID(), updated, Instant.now(), sofia.toString()));
    }, () -> delete(rita));

    assertThat(response.statusCode()).isEqualTo(204);
    assertThat(outboxAbout(rita)).extracting(row -> row.get("type")).containsExactly("UserDeleted");
  }

  @Test
  @DisplayName("US-05 D26 the last step locks the memberships in the order of the checks, so no two deletions deadlock")
  void theLastStepLocksInTheOrderOfTheChecks() throws Exception {
    var first = UUID.fromString("00000000" + rita.toString().substring(8));
    var second = UUID.fromString("ffffffff" + rita.toString().substring(8));
    seedAccount(rita, "Rita Participante");
    seedMembership(second, rita, "RegularUser"); // the older row: the cascade alone would take it first
    seedMembership(first, rita, "RegularUser");
    var lock = "SELECT 1 FROM event_membership WHERE event_id = :e AND user_id = :u FOR UPDATE NOWAIT";

    try (var executor = Executors.newSingleThreadExecutor()) {
      var response = new TransactionTemplate(transactions).execute(status -> {
        // As the checks of another EventAdmin's deletion, which go from the first event to the second
        jdbc.sql(lock).param("e", first).param("u", rita).query(Integer.class).single();
        var started = executor.submit(() -> delete(rita));
        awaitLockWaiter(started);
        assertThat(jdbc.sql(lock).param("e", second).param("u", rita).query(Integer.class).single()).isEqualTo(1);
        return started;
      });
      assertThat(response.get(30, TimeUnit.SECONDS).statusCode()).isEqualTo(204);
    }
    assertThat(statusOf(rita)).isEqualTo("-");
  }

  /** A request, or a friendship when accepted. */
  private void seedFriendship(UUID friendshipId, UUID requester, UUID addressee, boolean accepted) {
    jdbc.sql("""
        INSERT INTO friendship (friendship_id, requester_id, addressee_id, requested_at, accepted_at)
        VALUES (:id, :requester, :addressee, now(), CASE WHEN :accepted THEN now() END)
        """).param("id", friendshipId).param("requester", requester).param("addressee", addressee)
        .param("accepted", accepted).update();
  }

  private void seedFriendLink(UUID user) {
    jdbc.sql("INSERT INTO friend_link (user_id, code, created_at) VALUES (:u, :code, now())")
        .param("u", user).param("code", user.toString().replace("-", "").substring(0, 22)).update();
  }

  private long friendshipsOf(UUID user) {
    return jdbc.sql("SELECT count(*) FROM friendship WHERE requester_id = :u OR addressee_id = :u").param("u", user)
        .query(Long.class).single();
  }

  @Test
  @DisplayName("US-61 AC-6 the link, the friendships and the requests go with the account, for the others too")
  void theLinkTheFriendshipsAndTheRequestsGoWithTheAccount() {
    var friend = UUID.randomUUID();
    var asked = UUID.randomUUID();
    var asking = UUID.randomUUID();
    var other = UUID.randomUUID();
    seedAccount(rita, "Rita Participante");
    for (var user : List.of(sofia, other, friend, asked, asking)) {
      seedAccount(user, "Other");
    }
    seedFriendLink(rita);
    seedFriendship(UUID.randomUUID(), friend, rita, true);
    seedFriendship(UUID.randomUUID(), rita, asked, false);
    seedFriendship(UUID.randomUUID(), asking, rita, false);
    seedFriendship(UUID.randomUUID(), sofia, other, true);

    assertThat(delete(rita).statusCode()).isEqualTo(204);

    assertThat(rows("friend_link", rita)).isZero();
    assertThat(friendshipsOf(rita)).isZero();
    for (var user : List.of(friend, asked, asking)) {
      var response = new ApiClient(port).get(PATH + "/friends", loggedIn(user, 5));
      assertThat(response.statusCode()).isEqualTo(200);
      var lists = ApiClient.json(response);
      for (var list : List.of("friends", "received", "sent")) {
        assertThat(lists.get(list)).as(list).isEqualTo(List.of());
      }
    }
    assertThat(friendshipsOf(sofia)).isEqualTo(1);
  }

  // The deletion's account asks in one run and is asked in the other, so neither side of the pair can be left out
  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  @DisplayName("US-61 D12 the last step locks the friendships in one order, so no two deletions deadlock")
  void theLastStepLocksTheFriendshipsInOneOrder(boolean ritaAsks) throws Exception {
    var first = UUID.fromString("00000000" + UUID.randomUUID().toString().substring(8));
    var second = UUID.fromString("ffffffff" + first.toString().substring(8));
    var bruno = UUID.randomUUID();
    seedAccount(rita, "Rita Participante");
    seedAccount(sofia, "Sofia Organiser");
    seedAccount(bruno, "Bruno Amigo");
    for (var row : List.of(Map.entry(second, sofia), Map.entry(first, bruno))) { // the older row is the second
      seedFriendship(row.getKey(), ritaAsks ? rita : row.getValue(), ritaAsks ? row.getValue() : rita, true);
    }
    var lock = "SELECT 1 FROM friendship WHERE friendship_id = :id FOR UPDATE NOWAIT";

    try (var executor = Executors.newSingleThreadExecutor()) {
      var response = new TransactionTemplate(transactions).execute(status -> {
        // As the deletion of the friend of both, which goes from the first row to the second
        jdbc.sql(lock).param("id", first).query(Integer.class).single();
        var started = executor.submit(() -> delete(rita));
        awaitLockWaiter(started);
        assertThat(jdbc.sql(lock).param("id", second).query(Integer.class).single()).isEqualTo(1);
        return started;
      });
      assertThat(response.get(30, TimeUnit.SECONDS).statusCode()).isEqualTo(204);
    }
    assertThat(friendshipsOf(rita)).isZero();
  }

  @Test
  @DisplayName("US-61 D12 three friends of each other who delete their accounts at once all end")
  void threeFriendsDeletingAtOnceAllEnd() throws Exception {
    for (int round = 0; round < 5; round++) {
      var people = List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
      for (var user : people) {
        seedAccount(user, "Friend");
        seedFriendLink(user);
      }
      for (int i = 0; i < 3; i++) {
        seedFriendship(UUID.randomUUID(), people.get(i), people.get((i + 1) % 3), true);
      }

      try (var executor = Executors.newFixedThreadPool(3)) {
        var calls = people.stream().<Callable<Integer>>map(user -> () -> delete(user).statusCode()).toList();
        for (var result : executor.invokeAll(calls)) {
          assertThat(result.get(30, TimeUnit.SECONDS)).isEqualTo(204);
        }
      }

      for (var user : people) {
        assertThat(rows("friend_link", user)).isZero();
        assertThat(friendshipsOf(user)).isZero();
      }
    }
  }

  @Test
  @DisplayName("US-05 D28 a database error while the caller is checked is still Problem Details, with nothing of it")
  void aDatabaseErrorInTheFilterIsProblemDetails() {
    jdbc.sql("ALTER TABLE user_tombstone RENAME TO user_tombstone_away").update();
    try {
      var response = new ApiClient(port).get(PATH + "/memberships", loggedIn(rita, 5));

      ApiClient.assertProblem(response, 500, "user_tombstone", "SQL");
    } finally {
      jdbc.sql("ALTER TABLE user_tombstone_away RENAME TO user_tombstone").update();
    }
  }
}
