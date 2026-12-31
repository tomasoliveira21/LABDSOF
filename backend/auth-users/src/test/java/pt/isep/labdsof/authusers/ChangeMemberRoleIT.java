package pt.isep.labdsof.authusers;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** PATCH /api/v1/events/{eventId}/members/{userId} over HTTP with signed tokens, on PostgreSQL (US-15). */
@ExtendWith(OutputCaptureExtension.class)
class ChangeMemberRoleIT extends IntegrationTest {

  private final UUID event = eventId();

  private static UUID eventId() {
    return UUID.randomUUID();
  }

  private void eventCopy(String status) {
    jdbc.sql("INSERT INTO event_copy (event_id, name, status, version) VALUES (:id, 'Queima 2027', :s, 1)")
        .param("id", event).param("s", status).update();
  }

  private UUID member(String name, String role) {
    var user = UUID.randomUUID();
    seedAccount(user, name);
    seedMembership(event, user, role);
    return user;
  }

  private HttpResponse<String> change(UUID eventId, UUID actor, UUID userId, String role) {
    return new ApiClient(port).send("PATCH", "/api/v1/events/" + eventId + "/members/" + userId,
        "Bearer " + JWKS.valid(actor.toString()), "{\"role\":\"" + role + "\"}");
  }

  private HttpResponse<String> members(UUID actor) {
    return new ApiClient(port).get("/api/v1/events/" + event + "/members", JWKS.valid(actor.toString()));
  }

  private String roleOf(UUID userId) {
    return jdbc.sql("SELECT role FROM event_membership WHERE event_id = :e AND user_id = :u")
        .param("e", event).param("u", userId).query(String.class).optional().orElse("-");
  }

  private long eventAdmins() {
    return jdbc.sql("SELECT count(*) FROM event_membership WHERE event_id = :e AND role = 'EventAdmin'")
        .param("e", event).query(Long.class).single();
  }

  private List<String> changesOf(UUID userId) {
    return jdbc.sql("""
        SELECT c.role || '|' || c.actor_user_id || '|' || c.actor_name
        FROM event_membership_change c WHERE c.event_id = :e AND c.user_id = :u ORDER BY c.change_id
        """).param("e", event).param("u", userId).query(String.class).list();
  }

  private List<Long> publishedVersions(UUID userId) {
    return jdbc.sql("""
        SELECT CAST(body->'payload'->>'version' AS bigint) FROM outbox
        WHERE type = 'MembershipChanged' AND body->'payload'->>'userId' = :u ORDER BY 1
        """).param("u", userId.toString()).query(Long.class).list();
  }

  @Test
  @DisplayName("US-15 AC-1 a RegularUser made EventAdmin manages this event only, and the change has my name and the time")
  void aMemberIsMadeEventAdmin(CapturedOutput output) {
    var sofia = member("Sofia Role", "EventAdmin");
    var rita = member("Rita Role", "RegularUser");
    var team = UUID.randomUUID();
    seedTeam(event, team, false);
    jdbc.sql("""
        INSERT INTO team_assignment (event_id, user_id, team_id, assigned_at, assigned_by)
        VALUES (:e, :u, :t, now(), :a)
        """).param("e", event).param("u", rita).param("t", team).param("a", sofia).update();
    var other = UUID.randomUUID();
    seedMembership(other, rita, "RegularUser");
    assertThat(members(rita).statusCode()).isEqualTo(403);

    var response = change(event, sofia, rita, "EventAdmin");

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(ApiClient.json(response)).isEqualTo(Map.of("userId", rita.toString(), "displayName", "Rita Role",
        "role", "EventAdmin", "teamIds", List.of(team.toString())));
    assertThat(members(rita).statusCode()).isEqualTo(200);
    ApiClient.assertProblem(new ApiClient(port).get("/api/v1/events/" + other + "/members",
        JWKS.valid(rita.toString())), 403);
    assertThat(changesOf(rita)).containsExactly("EventAdmin|" + sofia + "|Sofia Role");
    assertThat(jdbc.sql("""
        SELECT count(*) FROM event_membership_change c JOIN event_membership m
          ON m.event_id = c.event_id AND m.user_id = c.user_id AND m.updated_at = c.occurred_at
        WHERE c.event_id = :e AND c.user_id = :u AND m.updated_by = c.actor_user_id
        """).param("e", event).param("u", rita).query(Long.class).single()).isOne();
    assertThat(publishedVersions(rita)).containsExactly(2L);
    // The log has the ids and the role, never a name (M-10)
    assertThat(logLines(output)).anyMatch(line ->
        "Changed the role of a member of an event (US-15)".equals(line.get("message"))
            && sofia.toString().equals(line.get("actorUserId")) && rita.toString().equals(line.get("userId"))
            && event.toString().equals(line.get("eventId")) && "EventAdmin".equals(line.get("role"))
            && line.get("correlationId") != null);
    assertThat(output.getAll()).doesNotContain("Sofia Role").doesNotContain("Rita Role");
  }

  @Test
  @DisplayName("US-15 AC-2 an EventAdmin made RegularUser again is refused at their next action")
  void anEventAdminLosesTheRole() {
    var sofia = member("Sofia Organiser", "EventAdmin");
    var miguel = member("Miguel Organiser", "EventAdmin");
    assertThat(members(miguel).statusCode()).isEqualTo(200);

    assertThat(change(event, sofia, miguel, "RegularUser").statusCode()).isEqualTo(200);

    ApiClient.assertProblem(members(miguel), 403);
    ApiClient.assertProblem(change(event, miguel, miguel, "EventAdmin"), 403);
    assertThat(changesOf(miguel)).containsExactly("RegularUser|" + sofia + "|Sofia Organiser");
    assertThat(publishedVersions(miguel)).containsExactly(2L);
  }

  @Test
  @DisplayName("US-15 AC-3 the last EventAdmin gets 422 naming the event, and keeps the role")
  void theLastEventAdminIsRefused(CapturedOutput output) {
    eventCopy("Published");
    var sofia = member("Sofia Organiser", "EventAdmin");
    var disabled = member("Disabled Organiser", "EventAdmin");
    jdbc.sql("UPDATE user_account SET status = 'Disabled' WHERE user_id = :u").param("u", disabled).update();

    var response = change(event, sofia, sofia, "RegularUser");

    assertThat(response.statusCode()).isEqualTo(422);
    assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json");
    assertThat(ApiClient.json(response))
        .containsEntry("type", "https://farol.test/problems/last-event-admin")
        .containsEntry("events", List.of(Map.of("eventId", event.toString(), "name", "Queima 2027")));
    assertThat(roleOf(sofia)).isEqualTo("EventAdmin");
    assertThat(changesOf(sofia)).isEmpty();
    assertThat(publishedVersions(sofia)).isEmpty();
    assertThat(logLines(output)).anyMatch(line -> "LAST_EVENT_ADMIN".equals(line.get("refusal"))
        && event.toString().equals(line.get("eventId")));
  }

  @ParameterizedTest
  @ValueSource(strings = {"Suspended", "Closed"})
  @DisplayName("US-15 D9 a suspended or closed event answers 409, and the roles stay")
  void aSuspendedOrClosedEventTakesNoChange(String status) {
    eventCopy(status);
    var sofia = member("Sofia Organiser", "EventAdmin");
    var miguel = member("Miguel Organiser", "EventAdmin");
    var rita = member("Rita Participante", "RegularUser");

    ApiClient.assertProblem(change(event, sofia, rita, "EventAdmin"), 409);
    ApiClient.assertProblem(change(event, sofia, miguel, "RegularUser"), 409);
    ApiClient.assertProblem(change(event, rita, rita, "EventAdmin"), 403);

    assertThat(roleOf(rita)).isEqualTo("RegularUser");
    assertThat(roleOf(miguel)).isEqualTo("EventAdmin");
    assertThat(changesOf(rita)).isEmpty();
    assertThat(publishedVersions(rita)).isEmpty();
    assertThat(publishedVersions(miguel)).isEmpty();
  }

  @Test
  @DisplayName("US-15 D4 a repeated call gets 200, and publishes and records nothing more")
  void aRepeatedCallChangesNothing() {
    var sofia = member("Sofia Organiser", "EventAdmin");
    var rita = member("Rita Participante", "RegularUser");
    var first = change(event, sofia, rita, "EventAdmin");

    var again = change(event, sofia, rita, "EventAdmin");

    assertThat(again.statusCode()).isEqualTo(200);
    assertThat(again.body()).isEqualTo(first.body());
    assertThat(changesOf(rita)).hasSize(1);
    assertThat(publishedVersions(rita)).containsExactly(2L);
  }

  @Test
  @DisplayName("US-15 AC-1 only an EventAdmin of this event: 403 for its members, the same 404 for everyone else")
  void othersAreRefused() {
    var sofia = member("Sofia Organiser", "EventAdmin");
    var rita = member("Rita Participante", "RegularUser");
    var stranger = UUID.randomUUID();
    seedAccount(stranger, "Admin Of Another Event");
    var other = UUID.randomUUID();
    seedMembership(other, stranger, "EventAdmin");
    var farolAdmin = UUID.randomUUID();
    seedAccount(farolAdmin, "Daniel Platform");
    jdbc.sql("INSERT INTO global_role_grant (user_id, role, granted_at, version) VALUES (:u, 'FarolAdmin', now(), 1)")
        .param("u", farolAdmin).update();

    ApiClient.assertProblem(change(event, rita, rita, "EventAdmin"), 403);
    var unknownEvent = change(UUID.randomUUID(), sofia, rita, "EventAdmin");
    ApiClient.assertProblem(unknownEvent, 404);
    for (var refused : List.of(change(event, stranger, rita, "EventAdmin"),
        change(event, farolAdmin, rita, "EventAdmin"), change(event, sofia, stranger, "EventAdmin"),
        change(event, sofia, UUID.randomUUID(), "RegularUser"))) {
      ApiClient.assertProblem(refused, 404);
      assertThat(ApiClient.json(refused).get("detail")).isEqualTo(ApiClient.json(unknownEvent).get("detail"));
    }
    assertThat(roleOf(rita)).isEqualTo("RegularUser");
    assertThat(roleOf(stranger)).isEqualTo("-");
    assertThat(changesOf(rita)).isEmpty();
  }

  @RepeatedTest(5)
  @DisplayName("US-15 AC-3 two EventAdmins who remove each other at once leave one")
  void twoEventAdminsRemoveEachOther() throws Exception {
    var sofia = member("Sofia Organiser", "EventAdmin");
    var miguel = member("Miguel Organiser", "EventAdmin");
    var together = new CyclicBarrier(2);

    try (var pool = Executors.newFixedThreadPool(2)) {
      var one = pool.submit(() -> {
        together.await();
        return change(event, sofia, miguel, "RegularUser").statusCode();
      });
      var two = pool.submit(() -> {
        together.await();
        return change(event, miguel, sofia, "RegularUser").statusCode();
      });
      assertThat(List.of(one.get(30, TimeUnit.SECONDS), two.get(30, TimeUnit.SECONDS)))
          .containsExactlyInAnyOrder(200, 403);
    }
    assertThat(eventAdmins()).isOne();
  }

  @Test
  @DisplayName("US-15 D3 a caller who loses the role while the call waits is refused")
  void theCallerLosesTheRoleWhileWaiting() throws Exception {
    var sofia = member("Sofia Organiser", "EventAdmin");
    var miguel = member("Miguel Organiser", "EventAdmin");

    var response = waitingFor(() -> jdbc.sql("""
        UPDATE event_membership SET role = 'RegularUser', version = 2 WHERE event_id = :e AND user_id = :u
        """).param("e", event).param("u", sofia).update(), () -> change(event, sofia, miguel, "RegularUser"));

    ApiClient.assertProblem(response, 403);
    assertThat(roleOf(miguel)).isEqualTo("EventAdmin");
  }

  @Test
  @DisplayName("US-15 AC-3 the other EventAdmin's account deletion begins first: the one left is the last")
  void theOtherAccountIsBeingDeleted() throws Exception {
    var sofia = member("Sofia Organiser", "EventAdmin");
    var miguel = member("Miguel Organiser", "EventAdmin");

    // The locks and the write of US-05 D23 and D24, in its order
    var response = waitingFor(() -> {
      jdbc.sql("SELECT 1 FROM user_account WHERE user_id = :u FOR UPDATE").param("u", miguel)
          .query(Integer.class).single();
      jdbc.sql("""
          SELECT 1 FROM event_membership WHERE event_id = :e AND role = 'EventAdmin'
          ORDER BY event_id, user_id FOR UPDATE
          """).param("e", event).query(Integer.class).list();
      jdbc.sql("""
          UPDATE user_account SET status = 'DeletionPending', deletion_requested_at = now(), deletion_attempts = 0,
              deletion_next_attempt_at = now() + interval '1 hour' WHERE user_id = :u
          """).param("u", miguel).update();
    }, () -> change(event, sofia, sofia, "RegularUser"));

    assertThat(response.statusCode()).isEqualTo(422);
    assertThat(roleOf(sofia)).isEqualTo("EventAdmin");
  }
}
