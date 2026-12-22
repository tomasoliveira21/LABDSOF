package pt.isep.labdsof.reports;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import javax.sql.DataSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import pt.isep.labdsof.reports.domain.Category;
import pt.isep.labdsof.reports.domain.Membership.Role;
import pt.isep.labdsof.reports.domain.Permission;

/**
 * #278: a member who leaves the team by a real MembershipChanged hands their accepted task back to the control room's
 * queue, on the real database and broker (spec 278 §5). Every test uses its own events and accounts.
 */
class HandBackFieldTaskIT extends IntegrationTest {

  static final Duration WAIT = Duration.ofSeconds(15);

  @Autowired DataSource dataSource;

  final RabbitTemplate admin = Infrastructure.adminTemplate();
  final String participant = "participant-" + UUID.randomUUID();
  final String operator = "operator-" + UUID.randomUUID();
  final String nurse = "nurse-" + UUID.randomUUID();

  /** An event with a control room and a nursing team, its operator and the nurse; the nursing team's ID. */
  UUID event(UUID event) {
    var controlRoom = UUID.randomUUID();
    var nursing = UUID.randomUUID();
    copies.upsertIfNewer(RouteRequestIT.team(controlRoom, event, "Control room", Category.Other, false, 1,
        Permission.HELP_REQUESTS_TRIAGE));
    copies.upsertIfNewer(RouteRequestIT.team(nursing, event, "Nursing", Category.Health, false, 1,
        Permission.HELP_REQUESTS_RESPOND));
    member(event, participant, Role.RegularUser);
    member(event, operator, Role.RegularUser, controlRoom);
    member(event, nurse, Role.RegularUser, nursing);
    return nursing;
  }

  static String requests(UUID event) {
    return "/api/v1/events/" + event + "/help-requests";
  }

  /** A request of the participant, routed to the team; its ID. */
  String routed(UUID event, UUID team) throws Exception {
    var created = post(requests(event), JWKS.valid(participant), submitBody(UUID.randomUUID(), "Friend fainted"));
    assertThat(created.statusCode()).isEqualTo(201);
    String id = JsonPath.read(created.body(), "$.id");
    var routed = post(requests(event) + "/" + id + "/route", JWKS.valid(operator), "{\"teamId\":\"" + team + "\"}");
    assertThat(routed.statusCode()).isEqualTo(200);
    return id;
  }

  /** A request of the participant, routed to the team, whose task the nurse accepted. */
  String accepted(UUID event, UUID team) throws Exception {
    var created = post(requests(event), JWKS.valid(participant), submitBody(UUID.randomUUID(), "Friend fainted"));
    assertThat(created.statusCode()).isEqualTo(201);
    String id = JsonPath.read(created.body(), "$.id");
    var routed = post(requests(event) + "/" + id + "/route", JWKS.valid(operator), "{\"teamId\":\"" + team + "\"}");
    assertThat(routed.statusCode()).isEqualTo(200);
    var accept = post("/api/v1/events/" + event + "/field-tasks/" + task(id) + "/accept", JWKS.valid(nurse), "");
    assertThat(accept.statusCode()).isEqualTo(200);
    return id;
  }

  String task(String requestId) {
    return jdbc.sql("SELECT id::text FROM field_task WHERE help_request_id = :id ORDER BY dispatched_at DESC LIMIT 1")
        .param("id", UUID.fromString(requestId)).query(String.class).single();
  }

  String taskStatus(String requestId) {
    return jdbc.sql("SELECT status FROM field_task WHERE id = :id").param("id", UUID.fromString(task(requestId)))
        .query(String.class).single();
  }

  Map<String, Object> request(String id) {
    return jdbc.sql("SELECT status, routed_team_id FROM help_request WHERE id = :id").param("id", UUID.fromString(id))
        .query().singleRow();
  }

  long history(String id) {
    return jdbc.sql("SELECT count(*) FROM help_request_change WHERE request_id = :id")
        .param("id", UUID.fromString(id)).query(Long.class).single();
  }

  /** The nurse's MembershipChanged for the event, through the broker as Auth & Users sends it. */
  void membershipChanged(UUID event, String status, long version, UUID... teams) {
    var messageId = UUID.randomUUID();
    var ids = String.join(",", java.util.Arrays.stream(teams).map(t -> "\"" + t + "\"").toList());
    var body = """
        {"messageId":"%s","type":"MembershipChanged","schemaVersion":1,"occurredAt":"2027-05-08T23:14:05Z",
         "producer":"auth-users","eventId":"%s","actorUserId":"","payload":{"userId":"%s","role":"RegularUser",
         "status":"%s","teamIds":[%s],"version":%d}}
        """.formatted(messageId, event, nurse, status, ids, version);
    var properties = new MessageProperties();
    properties.setMessageId(messageId.toString());
    properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
    admin.send("farol.auth-users", "membership.changed", new Message(body.getBytes(UTF_8), properties));
  }

  /** The request's status as one list sees it, from the control room or the participant (mine=true). */
  String listed(UUID event, String id, String user, String query) throws Exception {
    var list = get(requests(event) + query, JWKS.valid(user));
    assertThat(list.statusCode()).as(list.body()).isEqualTo(200);
    List<String> statuses = JsonPath.read(list.body(), "$.items[?(@.id == '" + id + "')].status");
    assertThat(statuses).hasSize(1);
    return statuses.get(0);
  }

  @Test
  @DisplayName("278 AC-1 a member taken out of the team by MembershipChanged hands the request back to the queue")
  void handedBack() throws Exception {
    var event = UUID.randomUUID();
    var nursing = event(event);
    var id = accepted(event, nursing);
    assertThat(listed(event, id, participant, "?mine=true")).isEqualTo("OnTheWay");
    var entries = history(id);

    membershipChanged(event, "Active", 2);

    await().atMost(WAIT).until(() -> "Cancelled".equals(taskStatus(id)));
    assertThat(request(id)).containsEntry("status", "Seen").containsEntry("routed_team_id", null);
    assertThat(listed(event, id, operator, "")).isEqualTo("Seen");
    assertThat(listed(event, id, participant, "?mine=true")).isEqualTo("Seen");
    // A system change: no history entry (US-29 D6)
    assertThat(history(id)).isEqualTo(entries);
  }

  @Test
  @DisplayName("278 AC-1 another event's tasks of the member are untouched")
  void otherEvent() throws Exception {
    var left = UUID.randomUUID();
    var kept = UUID.randomUUID();
    var handedBack = accepted(left, event(left));
    var stays = accepted(kept, event(kept));

    membershipChanged(left, "Removed", 2);

    await().atMost(WAIT).until(() -> "Cancelled".equals(taskStatus(handedBack)));
    assertThat(taskStatus(stays)).isEqualTo("Accepted");
    assertThat(request(stays)).containsEntry("status", "OnTheWay");
  }

  @Test
  @DisplayName("278 AC-1 an acceptance waits for a membership change in flight, so it never strands the task")
  void acceptanceWaitsForTheChange() throws Exception {
    var event = UUID.randomUUID();
    var id = routed(event, event(event));
    var accept = "/api/v1/events/" + event + "/field-tasks/" + task(id) + "/accept";
    try (var change = dataSource.getConnection(); var pool = Executors.newSingleThreadExecutor()) {
      // The MembershipChanged's transaction: the copy updated, not committed yet (review finding of #278)
      change.setAutoCommit(false);
      try (var update = change.prepareStatement(
          "UPDATE membership_copy SET team_ids = '{}', version = 2 WHERE event_id = ? AND user_id = ?")) {
        update.setObject(1, event);
        update.setString(2, nurse);
        assertThat(update.executeUpdate()).isEqualTo(1);
      }
      var answer = pool.submit(() -> post(accept, JWKS.valid(nurse), ""));
      try {
        assertThatThrownBy(() -> answer.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);
      } finally {
        change.commit();
      }
      // Read after the change: out of the team, the nurse no longer has HelpRequests.Respond
      assertThat(answer.get(10, TimeUnit.SECONDS).statusCode()).isEqualTo(403);
    }
    assertThat(taskStatus(id)).isEqualTo("Open");
  }
}
