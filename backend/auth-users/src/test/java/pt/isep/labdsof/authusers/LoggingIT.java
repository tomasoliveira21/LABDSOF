package pt.isep.labdsof.authusers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import tools.jackson.databind.json.JsonMapper;

/** Correlation id (spec D8) and what reaches the logs (M-10), read from the structured console output. */
@ExtendWith(OutputCaptureExtension.class)
class LoggingIT extends IntegrationTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String HEADER = "X-Correlation-Id";

  private ApiClient api() {
    return new ApiClient(port);
  }

  private HttpResponse<String> get(String path, String token, String correlationId) {
    return api().send("GET", path, token == null ? null : "Bearer " + token, null,
        correlationId == null ? new String[0] : new String[] {HEADER, correlationId});
  }

  private static boolean accessLine(Map<String, Object> line, String correlationId, int status) {
    return correlationId.equals(line.get("correlationId")) && line.get("message") instanceof String message
        && message.contains(" -> " + status + " in ");
  }

  /** The access line is written after the response may have reached the client, so wait for it. */
  private static void awaitAccessLine(CapturedOutput output, String correlationId, int status) {
    await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
        assertThat(logLines(output)).anyMatch(line -> accessLine(line, correlationId, status)));
  }

  private static Stream<Arguments> correlationIds() {
    return Stream.of(Arguments.of("abcdefgh-1234-5678", true), Arguments.of(null, false),
        Arguments.of("abcd efgh", false), Arguments.of("abcdefg", false), Arguments.of("a".repeat(65), false));
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @MethodSource("correlationIds")
  @DisplayName("191 AC-8 a valid X-Correlation-Id is returned as sent, any other gets a new UUID")
  void correlationIdIsKeptOrReplaced(String sent, boolean kept) {
    var response = get("/api/v1/status", null, sent);

    var returned = response.headers().firstValue(HEADER).orElseThrow();
    if (kept) {
      assertThat(returned).isEqualTo(sent);
    } else {
      assertThat(returned).isNotEqualTo(sent);
      assertThat(UUID.fromString(returned)).hasToString(returned);
    }
  }

  @Test
  @DisplayName("191 AC-8 a 401 of the security layer carries the correlation id")
  void securityRefusalCarriesTheCorrelationId() {
    var response = get("/api/v1/me", null, "from-the-client-401");

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(response.headers().allValues(HEADER)).containsExactly("from-the-client-401");
    var generated = get("/api/v1/me", null, null);
    assertThat(generated.statusCode()).isEqualTo(401);
    assertThat(generated.headers().firstValue(HEADER)).isPresent();
  }

  @Test
  @DisplayName("191 AC-8 the outbox row of a first GET /api/v1/me keeps the request's correlation id")
  void outboxRowKeepsTheCorrelationId() {
    var user = UUID.randomUUID();
    var correlationId = "outbox-" + UUID.randomUUID();

    var response = get("/api/v1/me", JWKS.valid(user.toString()), correlationId);

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(jdbc.sql("SELECT correlation_id FROM outbox WHERE body->'payload'->>'userId' = :id")
        .param("id", user.toString()).query(String.class).list()).containsExactly(correlationId);
  }

  @Test
  @DisplayName("191 AC-8 every request is logged as logstash JSON carrying its correlation id")
  void requestsAreLoggedAsJsonWithTheCorrelationId(CapturedOutput output) {
    var user = UUID.randomUUID();
    var correlationId = "logged-" + UUID.randomUUID();

    get("/api/v1/me", JWKS.valid(user.toString()), correlationId);

    awaitAccessLine(output, correlationId, 200);
    var mine = logLines(output).stream().filter(line -> correlationId.equals(line.get("correlationId"))).toList();
    assertThat(mine).allSatisfy(line -> assertThat(line).containsKeys("@timestamp", "level", "logger_name",
        "message"));
    assertThat(mine).anyMatch(line -> line.get("message") instanceof String message
        && message.startsWith("GET /api/v1/me -> 200 in "));
    assertThat(mine).anyMatch(line -> ("GET /me by userId=" + user).equals(line.get("message")));
  }

  @Test
  @DisplayName("US-03 AC-4 recording the terms is logged with the correlation id")
  void recordingTheTermsIsLogged(CapturedOutput output) {
    var user = UUID.randomUUID();
    var correlationId = "terms-" + UUID.randomUUID();
    var token = JWKS.sign(JWKS.claims(user.toString()).claim("farol_terms_version", "2026-12-16")
        .claim("farol_terms_accepted_at", 1797379200L).build());

    get("/api/v1/me", token, correlationId);

    awaitAccessLine(output, correlationId, 200);
    var recorded = logLines(output).stream()
        .filter(line -> correlationId.equals(line.get("correlationId"))
            && "Recorded the accepted terms (US-03)".equals(line.get("message")))
        .toList();
    assertThat(recorded).hasSize(1);
    assertThat(recorded.get(0)).containsEntry("termsVersion", "2026-12-16")
        .containsEntry("userId", user.toString()).containsEntry("acceptedAt", "2026-12-16T00:00:00Z");
    assertThat(recorded.get(0)).doesNotContainKey("email");
    assertThat(recorded.get(0).toString()).doesNotContain(user + "@farol.test");
  }

  @Test
  @DisplayName("US-04 AC-3 following a name change is logged with the correlation id, the userId and the version, "
      + "never the name")
  void followingTheNameIsLogged(CapturedOutput output) {
    var user = UUID.randomUUID();
    var oldName = "Antiga Pessoa " + user;
    var newName = "Nova Pessoa " + user;
    var now = java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
    get("/api/v1/me", JWKS.sign(JWKS.claims(user.toString()).claim("name", oldName)
        .issueTime(java.util.Date.from(now.minusSeconds(60))).build()), "first-" + UUID.randomUUID());
    var correlationId = "rename-" + UUID.randomUUID();
    var token = JWKS.sign(JWKS.claims(user.toString()).claim("name", newName)
        .issueTime(java.util.Date.from(now)).build());

    get("/api/v1/me", token, correlationId);

    awaitAccessLine(output, correlationId, 200);
    var followed = logLines(output).stream()
        .filter(line -> correlationId.equals(line.get("correlationId"))
            && "Followed the name in the token (US-04)".equals(line.get("message")))
        .toList();
    assertThat(followed).hasSize(1);
    assertThat(followed.get(0)).containsEntry("level", "INFO").containsEntry("userId", user.toString());
    assertThat(String.valueOf(followed.get(0).get("version"))).isEqualTo("2");
    assertThat(followed.get(0).toString()).doesNotContain(oldName, newName, user + "@farol.test");
  }

  private String awaitedRequest(CapturedOutput output, String method, String path, String token, String body,
      int status) {
    var correlationId = "leak-" + UUID.randomUUID();
    api().send(method, path, token == null ? null : "Bearer " + token, body, HEADER, correlationId);
    awaitAccessLine(output, correlationId, status);
    return correlationId;
  }

  @Test
  @DisplayName("191 AC-8 no e-mail, name or token reaches the logs")
  void noPersonalDataReachesTheLogs(CapturedOutput output) {
    var id = UUID.randomUUID();
    var email = "leak-" + id + "@farol.test";
    var name = "Leaky Name " + id;
    var user = UUID.randomUUID();
    var valid = JWKS.sign(JWKS.claims(user.toString()).claim("email", email).claim("name", name).build());
    var expired = JWKS.expired(UUID.randomUUID().toString(), Duration.ofSeconds(120));
    var tampered = Jwks.tampered(JWKS.valid(UUID.randomUUID().toString()));
    var disabled = UUID.randomUUID();
    jdbc.sql("""
        INSERT INTO user_account (user_id, email, email_verified, display_name, status, version, created_at,
            updated_at, display_name_at)
        VALUES (:id, :email, true, :name, 'Disabled', 1, '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z',
            '2026-01-01T00:00:00Z')
        """).param("id", disabled).param("email", email.replace("leak-", "disabled-")).param("name", name).update();
    var disabledToken = JWKS.sign(JWKS.claims(disabled.toString()).claim("email", email).claim("name", name).build());
    var badEmail = URLEncoder.encode("not-" + email.replace("@", "-at-"), StandardCharsets.UTF_8);
    var goodEmail = URLEncoder.encode(email, StandardCharsets.UTF_8);
    var unknownField = "{\"userId\":\"" + user + "\",\"role\":\"EventAdmin\",\"note\":\"" + email + "\"}";
    var members = "/api/v1/events/" + UUID.randomUUID() + "/members";

    awaitedRequest(output, "GET", "/api/v1/me", valid, null, 200);
    awaitedRequest(output, "GET", "/api/v1/me", expired, null, 401);
    awaitedRequest(output, "GET", "/api/v1/me", tampered, null, 401);
    awaitedRequest(output, "GET", "/api/v1/me", disabledToken, null, 403);
    awaitedRequest(output, "GET", "/api/v1/accounts?email=" + badEmail, valid, null, 400);
    awaitedRequest(output, "POST", members, valid, unknownField, 400);
    // GET /me above created this caller's account with that very e-mail, so making them a FarolAdmin lets the
    // lookup below really find it: the no-personal-data assertion then runs over a hit, not over a refusal
    jdbc.sql("INSERT INTO global_role_grant (user_id, role, granted_at, version) "
        + "VALUES (:u, 'FarolAdmin', now(), 1)").param("u", user).update();
    awaitedRequest(output, "GET", "/api/v1/accounts?email=" + goodEmail, valid, null, 200);

    var logged = output.getAll();
    for (var secret : List.of(email, name, valid, expired, tampered, disabledToken, "Leaky Name",
        email.replace("leak-", "disabled-"), valid.split("\\.")[1])) {
      assertThat(logged).doesNotContain(secret);
    }
  }

  @Test
  @DisplayName("US-18 AC-1 the team assignment is recorded with who made it and when, and never with a name")
  void theTeamAssignmentIsRecordedWithoutAnyName(CapturedOutput output) {
    var sofia = UUID.randomUUID();
    var rita = UUID.randomUUID();
    var event = UUID.randomUUID();
    var team = UUID.randomUUID();
    seedAccount(sofia, "Sofia Logged");
    seedMembership(event, sofia, "EventAdmin");
    seedAccount(rita, "Rita Logged");
    seedMembership(event, rita, "RegularUser");
    seedTeam(event, team, false);
    var path = "/api/v1/events/" + event + "/members/" + rita + "/teams/" + team;
    var correlationId = "assign-" + UUID.randomUUID();

    api().send("PUT", path, "Bearer " + JWKS.valid(sofia.toString()), null, HEADER, correlationId);
    api().send("DELETE", path, "Bearer " + JWKS.valid(sofia.toString()), null, HEADER, correlationId);
    awaitAccessLine(output, correlationId, 204);

    var mine = logLines(output).stream().filter(line -> correlationId.equals(line.get("correlationId"))).toList();
    assertThat(mine).anyMatch(line -> "Added a member to a team (US-18)".equals(line.get("message"))
        && sofia.toString().equals(line.get("actorUserId")) && rita.toString().equals(line.get("userId"))
        && team.toString().equals(line.get("teamId")) && event.toString().equals(line.get("eventId")));
    assertThat(mine).anyMatch(line -> "Removed a member from a team (US-18)".equals(line.get("message")));
    assertThat(output.getAll()).doesNotContain("Sofia Logged").doesNotContain("Rita Logged");
  }

  @Test
  @DisplayName("US-12 AC-1 the join is recorded with who joined and when, and never with a name")
  void theJoinIsRecordedWithoutAnyName(CapturedOutput output) {
    var rita = UUID.randomUUID();
    var event = UUID.randomUUID();
    seedAccount(rita, "Rita Joined");
    jdbc.sql("INSERT INTO event_copy (event_id, name, status, version) VALUES (:id, 'Queima', 'Published', 1)")
        .param("id", event).update();
    var correlationId = "join-" + UUID.randomUUID();

    api().send("POST", "/api/v1/events/" + event + "/members/me", "Bearer " + JWKS.valid(rita.toString()), null,
        HEADER, correlationId);
    awaitAccessLine(output, correlationId, 201);

    assertThat(logLines(output)).anyMatch(line -> correlationId.equals(line.get("correlationId"))
        && "Joined an event by its link (US-12)".equals(line.get("message"))
        && rita.toString().equals(line.get("userId")) && event.toString().equals(line.get("eventId")));
    assertThat(output.getAll()).doesNotContain("Rita Joined");
  }

  @Test
  @DisplayName("US-14 a refused call about an event's members is recorded with the reason")
  void aRefusedCallAboutMembersIsRecorded(CapturedOutput output) {
    var stranger = UUID.randomUUID();
    var event = UUID.randomUUID();
    var correlationId = awaitedRequest(output, "GET", "/api/v1/events/" + event + "/members",
        JWKS.valid(stranger.toString()), null, 404);

    assertThat(logLines(output)).anyMatch(line -> correlationId.equals(line.get("correlationId"))
        && "Refused a call about an event's members (US-14)".equals(line.get("message"))
        && "NOT_A_MEMBER".equals(line.get("refusal")) && event.toString().equals(line.get("eventId")));
  }

  @Test
  @DisplayName("191 AC-8 a rejected correlation id is not logged")
  void rejectedCorrelationIdIsNotLogged(CapturedOutput output) {
    var rejected = "reject me " + UUID.randomUUID();

    // Not /api/v1/status: the health check is logged at DEBUG, so it writes no access line to wait for
    var response = get("/api/v1/me", null, rejected);

    var replaced = response.headers().firstValue(HEADER).orElseThrow();
    awaitAccessLine(output, replaced, 401);
    assertThat(output.getAll()).doesNotContain(rejected).doesNotContain(rejected.substring(10));
  }

  private static List<Map<String, Object>> linesOf(CapturedOutput output, String correlationId, UUID user) {
    return logLines(output).stream().filter(line -> correlationId.equals(line.get("correlationId"))
        && user.toString().equals(line.get("userId"))).toList();
  }

  @Test
  @DisplayName("US-05 AC-8 each step of a deletion is one INFO line with the correlation id and the userId, never the "
      + "name or the e-mail")
  void eachStepOfADeletionIsLogged(CapturedOutput output) {
    Infrastructure.KEYCLOAK.reset();
    var user = UUID.randomUUID();
    var name = "Pessoa Apagada " + user;
    seedAccount(user, name);

    var correlationId = awaitedRequest(output, "DELETE", "/api/v1/me", DeleteAccountIT.loggedIn(user, 5), null, 204);

    var steps = linesOf(output, correlationId, user);
    assertThat(steps).extracting(line -> line.get("message")).containsExactly("Account deletion requested (US-05)",
        "Deleted the user in Keycloak (US-05)", "Account deleted (US-05)");
    assertThat(steps).allSatisfy(line -> assertThat(line).containsEntry("level", "INFO"));
    assertThat(output.getAll()).doesNotContain(name, user + "@farol.test", FakeKeycloak.SECRET, "service-token");
  }

  @Test
  @DisplayName("US-05 AC-8 a refused deletion is one INFO line with how many events, never their names")
  void aRefusedDeletionIsLogged(CapturedOutput output) {
    var user = UUID.randomUUID();
    var event = UUID.randomUUID();
    var eventName = "Festa Secreta " + event;
    seedAccount(user, "Sofia Organiser");
    seedMembership(event, user, "EventAdmin");
    jdbc.sql("INSERT INTO event_copy (event_id, name, status, version) VALUES (:id, :name, 'Published', 1)")
        .param("id", event).param("name", eventName).update();

    var correlationId = awaitedRequest(output, "DELETE", "/api/v1/me", DeleteAccountIT.loggedIn(user, 5), null, 422);

    assertThat(linesOf(output, correlationId, user)).singleElement().satisfies(line -> {
      assertThat(line).containsEntry("level", "INFO").containsEntry("message", "Refused to delete the account (US-05)")
          .containsEntry("refusal", "LAST_EVENT_ADMIN");
      assertThat(String.valueOf(line.get("events"))).isEqualTo("1");
    });
    assertThat(output.getAll()).doesNotContain(eventName);
  }

  /** The members every JSON line has; what a line about friends adds to them is all it says. */
  private static final List<String> LINE_KEYS = List.of("@timestamp", "@version", "message", "logger_name",
      "thread_name", "level", "level_value", "correlationId", "actorUserId", "at");

  private record Step(String correlationId, UUID actor, String level, String message, String refusal) {}

  @Test
  @DisplayName("US-61 AC-7 each step is one line with who and when, never a name, a code or the request")
  void eachStepAboutFriendsIsLogged(CapturedOutput output) {
    var rita = UUID.randomUUID();
    var bruno = UUID.randomUUID();
    var ritaName = "Rita Amizade " + rita;
    var brunoName = "Bruno Amizade " + bruno;
    seedAccount(rita, ritaName);
    seedAccount(bruno, brunoName);
    var owner = JWKS.valid(rita.toString());
    var sender = JWKS.valid(bruno.toString());
    var requests = "/api/v1/me/friend-requests";
    var unknownCode = "Z".repeat(22);
    var malformedCode = "malformed.code." + rita;
    var steps = new ArrayList<Step>();

    steps.add(new Step(awaitedRequest(output, "POST", "/api/v1/me/friend-link", owner, null, 201), rita, "INFO",
        "Created a friend link (US-61)", null));
    var code = jdbc.sql("SELECT code FROM friend_link WHERE user_id = :id").param("id", rita)
        .query(String.class).single();
    var body = "{\"code\":\"" + code + "\"}";
    var looked = awaitedRequest(output, "GET", "/api/v1/me/friend-links?code=" + code, sender, null, 200);
    steps.add(new Step(awaitedRequest(output, "POST", requests, sender, body, 201), bruno, "INFO",
        "Sent a friend request (US-61)", null));
    var declinedId = friendshipOf(bruno);
    steps.add(new Step(awaitedRequest(output, "POST", requests + "/" + declinedId + "/decline", owner, null, 204),
        rita, "INFO", "Declined a friend request (US-61)", null));
    steps.add(new Step(awaitedRequest(output, "POST", requests, sender, body, 201), bruno, "INFO",
        "Sent a friend request (US-61)", null));
    var acceptedId = friendshipOf(bruno);
    steps.add(new Step(awaitedRequest(output, "POST", requests + "/" + acceptedId + "/accept", owner, null, 204),
        rita, "INFO", "Accepted a friend request (US-61)", null));
    var refused = "Refused a call about friends (US-61)";
    steps.add(new Step(awaitedRequest(output, "GET", "/api/v1/me/friend-links?code=" + unknownCode, sender, null, 404),
        bruno, "WARN", refused, "LINK_UNAVAILABLE"));
    steps.add(new Step(awaitedRequest(output, "POST", requests, owner, body, 422), rita, "WARN", refused, "OWN_LINK"));
    steps.add(new Step(awaitedRequest(output, "POST", requests + "/" + acceptedId + "/decline", owner, null, 404),
        rita, "WARN", refused, "REQUEST_UNAVAILABLE"));
    awaitedRequest(output, "GET", "/api/v1/me/friend-links?code=" + malformedCode, sender, null, 400);
    // The same code in a body, which the refusal of the body must not repeat
    awaitedRequest(output, "POST", requests, sender, "{\"code\":\"" + malformedCode + "\"}", 400);

    var about = logLines(output).stream()
        .filter(line -> String.valueOf(line.get("logger_name")).endsWith(".LoggingFriendAudit")).toList();
    assertThat(about).hasSameSizeAs(steps);
    for (var i = 0; i < steps.size(); i++) {
      var step = steps.get(i);
      var line = about.get(i);
      assertThat(line).containsEntry("correlationId", step.correlationId()).containsEntry("level", step.level())
          .containsEntry("message", step.message()).containsEntry("actorUserId", step.actor().toString());
      var keys = new ArrayList<>(LINE_KEYS);
      if (step.refusal() != null) {
        keys.add("refusal");
        assertThat(line).containsEntry("refusal", step.refusal());
      }
      assertThat(line).containsOnlyKeys(keys.toArray(String[]::new));
      assertThat(java.time.Instant.parse((String) line.get("at"))).isBeforeOrEqualTo(java.time.Instant.now());
      assertThat(line.toString()).doesNotContain(declinedId, acceptedId);
    }
    // A read that succeeds writes the request line only, and that one has no query string
    assertThat(logLines(output).stream().filter(line -> looked.equals(line.get("correlationId"))))
        .singleElement().satisfies(line -> assertThat((String) line.get("message"))
            .startsWith("GET /api/v1/me/friend-links -> 200 in "));
    assertThat(output.getAll()).doesNotContain(ritaName, brunoName, code, unknownCode, malformedCode);
    assertThat(logLines(output).stream().map(Map::toString).filter(line -> line.contains(bruno.toString())))
        .isNotEmpty().allSatisfy(line -> assertThat(line).doesNotContain(declinedId, acceptedId));
  }

  @Test
  @DisplayName("US-62 AC-3 a removal is one line with who and when, and no line joins the two people")
  void aRemovalIsLoggedAndJoinsNobody(CapturedOutput output) {
    var rita = UUID.randomUUID();
    var bruno = UUID.randomUUID();
    var ritaName = "Rita Removida " + rita;
    var brunoName = "Bruno Removido " + bruno;
    seedAccount(rita, ritaName);
    seedAccount(bruno, brunoName);
    var asked = JWKS.valid(rita.toString());
    var sender = JWKS.valid(bruno.toString());
    awaitedRequest(output, "POST", "/api/v1/me/friend-link", asked, null, 201);
    var code = jdbc.sql("SELECT code FROM friend_link WHERE user_id = :id").param("id", rita)
        .query(String.class).single();
    awaitedRequest(output, "POST", "/api/v1/me/friend-requests", sender, "{\"code\":\"" + code + "\"}", 201);
    var id = friendshipOf(bruno);
    var accepted = awaitedRequest(output, "POST", "/api/v1/me/friend-requests/" + id + "/accept", asked, null, 204);

    // The sender removes: the id is already in the log, in the path of the accept of the person asked
    var path = "/api/v1/me/friends?friendshipId=" + id;
    var removed = awaitedRequest(output, "DELETE", path, sender, null, 204);
    var refused = awaitedRequest(output, "DELETE", path, sender, null, 404);

    assertThat(linesAbout(output, removed)).singleElement().satisfies(line -> assertThat(line)
        .containsOnlyKeys(LINE_KEYS.toArray(String[]::new)).containsEntry("level", "INFO")
        .containsEntry("message", "Removed a friend (US-62)").containsEntry("actorUserId", bruno.toString()));
    assertThat(linesAbout(output, refused)).singleElement().satisfies(line -> assertThat(line)
        .containsEntry("level", "WARN").containsEntry("message", "Refused a call about friends (US-61)")
        .containsEntry("refusal", "FRIENDSHIP_UNAVAILABLE").containsEntry("actorUserId", bruno.toString()));
    assertThat(logLines(output).stream().filter(line -> line.toString().contains(id))
        .map(line -> line.get("correlationId"))).isNotEmpty().containsOnly(accepted);
    assertThat(output.getAll()).doesNotContain(ritaName, brunoName);
  }

  private static List<Map<String, Object>> linesAbout(CapturedOutput output, String correlationId) {
    return logLines(output).stream().filter(line -> correlationId.equals(line.get("correlationId"))
        && String.valueOf(line.get("logger_name")).endsWith(".LoggingFriendAudit")).toList();
  }

  private String friendshipOf(UUID requester) {
    return jdbc.sql("SELECT friendship_id FROM friendship WHERE requester_id = :id").param("id", requester)
        .query(UUID.class).single().toString();
  }

  @Autowired
  private pt.isep.labdsof.authusers.application.DeleteAccountService deletion;

  @Test
  @DisplayName("US-05 D27 a failed attempt is one WARN with the reason, and the retry's lines carry the first request's id")
  void aFailedAttemptIsLogged(CapturedOutput output) {
    var user = UUID.randomUUID();
    var name = "Pessoa Pendente " + user;
    seedAccount(user, name);
    Infrastructure.KEYCLOAK.reset();
    Infrastructure.KEYCLOAK.usersAnswer(503);

    var correlationId = awaitedRequest(output, "DELETE", "/api/v1/me", DeleteAccountIT.loggedIn(user, 5), null, 202);

    var lines = linesOf(output, correlationId, user);
    assertThat(lines).extracting(line -> line.get("level")).containsExactly("INFO", "WARN");
    assertThat(lines.getLast())
        .containsEntry("message", "Account deletion not finished, it will be tried again (US-05)")
        .containsEntry("reason", "The Admin API answered 503").containsKey("nextAttemptAt");
    assertThat(String.valueOf(lines.getLast().get("attempts"))).isEqualTo("1");

    Infrastructure.KEYCLOAK.reset();
    jdbc.sql("UPDATE user_account SET deletion_next_attempt_at = CASE WHEN user_id = :u THEN CAST(:now AS timestamptz) END")
        .param("now", java.sql.Timestamp.from(java.time.Instant.now())).param("u", user).update();
    assertThat(deletion.retryDue(10)).isEqualTo(1);
    assertThat(linesOf(output, correlationId, user)).extracting(line -> line.get("message"))
        .endsWith("Deleted the user in Keycloak (US-05)", "Account deleted (US-05)");
    assertThat(output.getAll()).doesNotContain(name);
  }
}
