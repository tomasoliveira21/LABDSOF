package pt.isep.labdsof.events;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import pt.isep.labdsof.events.domain.Membership.Role;
import pt.isep.labdsof.events.domain.Membership.Status;

class AnnouncementsIT extends IntegrationTest {

  private static final String NOTICE = """
      {"message":"  Use Gate 1  "}
      """;

  private UUID published() {
    return insertEvent("Published", null, "code-" + UUID.randomUUID());
  }

  private String path(UUID event) {
    return "/api/v1/events/" + event + "/announcements";
  }

  private String token(UUID user) {
    return JWKS.valid(user.toString());
  }

  private String active(UUID event, Role role) {
    var user = UUID.randomUUID();
    member(event, user, role, Status.Active, 1);
    return token(user);
  }

  private HttpResponse<String> publish(UUID event, String auth, String body) {
    return new ApiClient(port).send("POST", path(event), "Bearer " + auth, body);
  }

  @Test
  @ExtendWith(OutputCaptureExtension.class)
  @DisplayName("US-44 AC-1 an open participant feed receives the timestamped publication once, without the author")
  void liveFeed(CapturedOutput output) {
    var api = new ApiClient(port);
    var event = published();
    var admin = active(event, Role.EventAdmin);
    var participant = active(event, Role.RegularUser);
    var first = ApiClient.json(api.get(path(event), participant));
    assertThat(first).containsEntry("items", List.of()).containsEntry("canPublish", false);
    var correlation = UUID.randomUUID().toString();
    var response = api.send("POST", path(event), "Bearer " + admin, NOTICE, "X-Correlation-Id", correlation);
    assertThat(response.statusCode()).isEqualTo(201);
    var item = ApiClient.json(response);
    assertThat(item).containsOnlyKeys("announcementId", "message", "publishedAt", "version")
        .containsEntry("message", "Use Gate 1").containsEntry("version", 1);
    var next = ApiClient.json(api.get(after(event, first.get("cursor")), participant));
    assertThat(next).containsEntry("items", List.of(item));
    assertThat(Instant.parse(item.get("publishedAt").toString())).isBetween(
        Instant.parse(first.get("serverTime").toString()), Instant.parse(next.get("serverTime").toString()));
    assertThat(ApiClient.json(api.get(after(event, next.get("cursor")), participant)))
        .containsEntry("items", List.of());
    assertThat(logLines(output)).anySatisfy(line -> assertThat(line)
        .containsEntry("announcementId", item.get("announcementId")).containsEntry("correlationId", correlation)
        .containsEntry("eventId", event.toString()));
    assertThat(output.getOut()).doesNotContain("Use Gate 1");
  }

  private String after(UUID event, Object cursor) {
    return path(event) + "?after=" + cursor;
  }

  private HttpResponse<String> edit(String path, String token, String body) {
    return new ApiClient(port).send("PATCH", path, "Bearer " + token, body);
  }

  private HttpResponse<String> remove(String path, String token) {
    return new ApiClient(port).send("DELETE", path, "Bearer " + token, null);
  }

  @Test
  @ExtendWith(OutputCaptureExtension.class)
  @DisplayName("US-45 AC-1 an open page receives the edit time, then just the removed ID, once")
  void changes(CapturedOutput output) {
    var api = new ApiClient(port);
    var event = published();
    var admin = active(event, Role.EventAdmin);
    var participant = active(event, Role.RegularUser);
    var posted = ApiClient.json(publish(event, admin, NOTICE));
    var id = posted.get("announcementId");
    var target = path(event) + "/" + id + "?version=1";
    var other = ApiClient.json(publish(event, admin, NOTICE));
    var before = ApiClient.json(api.get(path(event), participant));
    var correlation = UUID.randomUUID().toString();
    var response = api.send("PATCH", target, "Bearer " + admin, "{\"message\":\"  Gate 2 only \"}",
        "X-Correlation-Id", correlation);
    assertThat(response.statusCode()).isEqualTo(200);
    var changed = ApiClient.json(response);
    assertThat(changed).containsEntry("announcementId", id).containsEntry("message", "Gate 2 only")
        .containsEntry("publishedAt", posted.get("publishedAt"));
    var delta = ApiClient.json(api.get(after(event, before.get("cursor")), participant));
    assertThat(delta).containsEntry("items", List.of(changed)).containsEntry("cursor", "3");
    assertThat(Instant.parse(changed.get("editedAt").toString())).isBetween(
        Instant.parse(before.get("serverTime").toString()), Instant.parse(delta.get("serverTime").toString()));
    assertThat(ApiClient.json(api.get(path(event), participant))).containsEntry("items", List.of(other, changed));

    assertThat(remove(path(event) + "/" + id + "?version=2", admin).statusCode()).isEqualTo(204);
    // The previous image filters only on expiry and expects every message to be non-null.
    assertThat(jdbc.sql("""
        SELECT count(*) FROM announcement WHERE announcement_id = ?
          AND (expires_at IS NULL OR expires_at > clock_timestamp())
        """).param(UUID.fromString(id.toString())).query(Integer.class).single()).isZero();
    var removed = ApiClient.json(api.get(after(event, delta.get("cursor")), participant));
    assertThat(removed).containsEntry("items", List.of()).containsEntry("removedIds", List.of(id))
        .containsEntry("cursor", "4");
    assertThat(ApiClient.json(api.get(after(event, removed.get("cursor")), participant)))
        .containsEntry("items", List.of()).containsEntry("removedIds", List.of());
    assertThat(ApiClient.json(api.get(path(event), participant))).containsEntry("items", List.of(other));
    ApiClient.assertProblem(edit(target, admin, NOTICE), 404);
    ApiClient.assertProblem(remove(target, admin), 404);
    assertThat(logLines(output)).anySatisfy(line -> assertThat(line)
        .containsEntry("announcementId", id).containsEntry("correlationId", correlation));
    assertThat(output.getOut()).doesNotContain("Gate 2 only");
  }

  @Test
  @DisplayName("US-45 two administrators cannot overwrite or remove a correction before the next poll")
  void staleVersion() {
    var event = published();
    var admin = active(event, Role.EventAdmin);
    var colleague = active(event, Role.EventAdmin);
    var post = ApiClient.json(publish(event, admin, NOTICE));
    var target = path(event) + "/" + post.get("announcementId");
    var original = target + "?version=" + post.get("version");
    var edited = ApiClient.json(edit(original, admin, "{\"message\":\"Gate 2\"}"));
    assertThat(edited).containsEntry("version", 2);
    ApiClient.assertProblem(edit(original, colleague, NOTICE), 409);
    ApiClient.assertProblem(remove(original, colleague), 409);
    ApiClient.assertProblem(edit(target, colleague, NOTICE), 400);
    ApiClient.assertProblem(remove(target, colleague), 400);
    assertThat(ApiClient.json(new ApiClient(port).get(path(event), colleague)))
        .containsEntry("items", List.of(edited)).containsEntry("cursor", "2");
    assertThat(remove(target + "?version=2", colleague).statusCode()).isEqualTo(204);
  }

  @Test
  @DisplayName("US-45 expiry can be preserved, cleared or shortened past the next poll")
  void changedExpiry() {
    var event = published();
    var admin = active(event, Role.EventAdmin);
    var post = ApiClient.json(publish(event, admin, NOTICE));
    var id = post.get("announcementId");
    var target = path(event) + "/" + id + "?version=";
    var body = "{\"message\":\"Gate 2\",\"expiresAt\":\"" + Instant.now().plusSeconds(600) + "\"}";
    var withExpiry = ApiClient.json(edit(target + 1, admin, body));
    assertThat(withExpiry).containsKey("expiresAt");
    assertThat(ApiClient.json(edit(target + 2, admin, NOTICE))).containsEntry("expiresAt", withExpiry.get("expiresAt"));
    assertThat(ApiClient.json(edit(target + 3, admin, "{\"message\":\"Gate 3\",\"clearExpiry\":true}")))
        .doesNotContainKey("expiresAt");
    assertThat(edit(target + 4, admin, body).statusCode()).isEqualTo(200);
    jdbc.sql("""
        UPDATE announcement SET published_at = now() - interval '1 hour', expires_at = now()
        WHERE event_id = ?
        """).param(event).update();
    var api = new ApiClient(port);
    assertThat(ApiClient.json(api.get(after(event, 4), admin)))
        .containsEntry("items", List.of()).containsEntry("removedIds", List.of(id));
    assertThat(ApiClient.json(api.get(path(event), admin))).containsEntry("items", List.of());
    ApiClient.assertProblem(edit(target + 5, admin, NOTICE), 404);
    ApiClient.assertProblem(remove(target + 5, admin), 404);
  }

  @Test
  @DisplayName("US-45 the grant and the announcement must belong to this event")
  void changesAreScoped() {
    var event = published();
    var admin = active(event, Role.EventAdmin);
    var other = published();
    var foreign = active(other, Role.EventAdmin);
    var original = ApiClient.json(publish(event, admin, NOTICE));
    var suffix = "/" + original.get("announcementId") + "?version=1";
    var target = path(event) + suffix;
    var viewer = active(event, Role.RegularUser);
    ApiClient.assertProblem(edit(target, viewer, NOTICE), 403);
    ApiClient.assertProblem(remove(target, viewer), 403);
    for (var url : List.of(target, path(other) + suffix)) {
      ApiClient.assertProblem(edit(url, foreign, NOTICE), 404);
      ApiClient.assertProblem(remove(url, foreign), 404);
    }
    for (var body : List.of("{}", "{\"message\":\" \"}", "{\"message\":\"x\",\"editedAt\":null}",
        "{\"message\":\"x\",\"expiresAt\":\"2000-01-01T00:00:00Z\"}",
        "{\"message\":\"x\",\"expiresAt\":\"2099-01-01T00:00:00Z\",\"clearExpiry\":true}")) {
      ApiClient.assertProblem(edit(target, admin, body), 400);
    }
    assertThat(ApiClient.json(new ApiClient(port).get(path(event), admin)))
        .containsEntry("items", List.of(original)).containsEntry("cursor", "1");
  }

  @Test
  @DisplayName("US-44 a clock rollback cannot hide or reorder a new publication")
  void clockRollback() {
    var api = new ApiClient(port);
    var event = published();
    var admin = active(event, Role.EventAdmin);
    var first = ApiClient.json(publish(event, admin, NOTICE));
    var cursor = ApiClient.json(api.get(path(event), admin)).get("cursor");
    assertThat(cursor).isEqualTo("1");
    var second = ApiClient.json(publish(event, admin, "{\"message\":\"Second\"}"));
    // Simulate the second publication having a wall time earlier than the first poll.
    jdbc.sql("UPDATE announcement SET published_at = now() - interval '1 day' WHERE event_id = ? AND feed_position = 2")
        .param(event).update();
    var delta = ApiClient.json(api.get(after(event, cursor), admin));
    assertThat(delta).containsEntry("cursor", "2");
    assertThat(delta.get("items").toString()).contains(second.get("announcementId").toString())
        .doesNotContain(first.get("announcementId").toString());
    var all = api.get(path(event), admin);
    assertThat(all.body()).containsSubsequence(second.get("announcementId").toString(), first.get("announcementId").toString());
    ApiClient.assertProblem(api.get(after(event, -1), admin), 400);
  }

  @Test
  @DisplayName("US-44 AC-1 active notices are newest first, expired notices are omitted and events are isolated")
  void activeOnly() {
    var api = new ApiClient(port);
    var event = published();
    var admin = active(event, Role.EventAdmin);
    var first = ApiClient.json(publish(event, admin, NOTICE));
    var second = ApiClient.json(publish(event, admin,
        "{\"message\":\"<b>Gate 2</b>\",\"expiresAt\":\"" + Instant.now().plusSeconds(600) + "\"}"));
    assertThat(second).containsKey("expiresAt");
    assertThat(ApiClient.json(api.get(path(event), admin))).containsEntry("items", List.of(second, first))
        .containsEntry("canPublish", true);
    jdbc.sql("""
        UPDATE announcement SET published_at = now() - interval '1 hour', expires_at = now()
        WHERE event_id = ? AND announcement_id = ?
        """).params(event, UUID.fromString(second.get("announcementId").toString())).update();
    assertThat(ApiClient.json(api.get(path(event), admin))).containsEntry("items", List.of(first));
    var other = published();
    assertThat(ApiClient.json(api.get(path(other), active(other, Role.RegularUser)))).containsEntry("items", List.of());
  }

  @Test
  @DisplayName("US-44 AC-2 a team grant enables publishing and removing it takes effect on the next POST")
  void rechecksPermission() {
    var api = new ApiClient(port);
    var event = published();
    var user = UUID.randomUUID();
    var team = UUID.randomUUID();
    jdbc.sql("""
        INSERT INTO team (team_id, event_id, name, handled_categories, version, created_at, created_by,
                          updated_at, updated_by)
        VALUES (?, ?, 'Control', '{}', 1, now(), ?, now(), ?)
        """).params(team, event, user, user).update();
    member(event, user, Role.RegularUser, Status.Active, 1, Set.of(team));
    var auth = token(user);
    ApiClient.assertProblem(publish(event, auth, NOTICE), 403);
    jdbc.sql("INSERT INTO team_permission (event_id, team_id, permission) VALUES (?, ?, 'Announcements.Publish')")
        .params(event, team).update();
    assertThat(ApiClient.json(api.get(path(event), auth))).containsEntry("canPublish", true);
    var target = path(event) + "/" + ApiClient.json(publish(event, auth, NOTICE)).get("announcementId") + "?version=1";
    assertThat(edit(target, auth, NOTICE).statusCode()).isEqualTo(200);
    jdbc.sql("DELETE FROM team_permission WHERE event_id = ? AND team_id = ?").params(event, team).update();
    ApiClient.assertProblem(publish(event, auth, NOTICE), 403);
    ApiClient.assertProblem(edit(target, auth, NOTICE), 403);
    ApiClient.assertProblem(remove(target, auth), 403);
    assertThat(ApiClient.json(api.get(path(event), auth))).containsEntry("canPublish", false);
    assertThat(jdbc.sql("SELECT count(*) FROM announcement WHERE event_id = ?").param(event)
        .query(Integer.class).single()).isOne();
  }

  @Test
  @DisplayName("US-44 AC-2 other events and removed members see neither the feed nor the publication endpoint")
  void hidden() {
    var event = published();
    var user = UUID.randomUUID();
    member(event, user, Role.EventAdmin, Status.Removed, 2);
    for (var auth : List.of(active(published(), Role.EventAdmin), token(user))) {
      ApiClient.assertProblem(new ApiClient(port).get(path(event), auth), 404);
      ApiClient.assertProblem(publish(event, auth, NOTICE), 404);
    }
    ApiClient.assertProblem(publish(event, active(event, Role.RegularUser), NOTICE), 403);
  }

  @Test
  void unpublishedEventsDoNotAcceptNotices() {
    for (var event : List.of(insertEvent("Draft", null, null), insertEvent("Suspended", "Draft", null),
        insertEvent("Closed", null, "code-" + UUID.randomUUID()))) {
      var admin = active(event, Role.EventAdmin);
      ApiClient.assertProblem(publish(event, admin, NOTICE), 409);
      var target = path(event) + "/" + UUID.randomUUID() + "?version=1";
      ApiClient.assertProblem(edit(target, admin, NOTICE), 409);
      ApiClient.assertProblem(remove(target, admin), 409);
      assertThat(ApiClient.json(new ApiClient(port).get(path(event), admin))).containsEntry("canPublish", false);
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"{}", "{\"message\":\"  \"}", "{\"message\":\"x\",\"expiresAt\":\"2000-01-01T00:00:00Z\"}",
      "{\"message\":\"x\",\"publishedAt\":\"2020-01-01T00:00:00Z\"}"})
  void invalidPublication(String body) {
    var event = published();
    ApiClient.assertProblem(publish(event, active(event, Role.EventAdmin), body), 400);
  }
}
