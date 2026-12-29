package pt.isep.labdsof.reports;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import pt.isep.labdsof.reports.domain.EventState;
import pt.isep.labdsof.reports.domain.Membership;
import pt.isep.labdsof.reports.domain.Membership.Role;
import pt.isep.labdsof.reports.domain.Permission;
import pt.isep.labdsof.reports.domain.Team;

/**
 * US-47 (#105): a member reports a problem on the map, and the reviewers of its type see it at once as Pending,
 * over HTTP on the real database (spec US-47 §5). Every test uses its own event and accounts.
 */
class ReportsIT extends IntegrationTest {

  final UUID event = UUID.randomUUID();
  final UUID security = UUID.randomUUID();
  final UUID logistics = UUID.randomUUID();
  final String rita = "participant-" + UUID.randomUUID();
  final String rui = "participant-" + UUID.randomUUID();
  final String guard = "security-" + UUID.randomUUID();
  final String cleaner = "logistics-" + UUID.randomUUID();
  final String admin = "admin-" + UUID.randomUUID();

  @BeforeEach
  void event() {
    published(event, 1);
    copies.upsertIfNewer(new Team(security, event, "Security",
        List.of(new Team.TeamPermission(Permission.REPORTS_REVIEW, Set.of("QueueAtEntrance", "CrowdedArea"))),
        Set.of(), false, 1));
    copies.upsertIfNewer(new Team(logistics, event, "Logistics",
        List.of(new Team.TeamPermission(Permission.REPORTS_REVIEW, Set.of("WcProblem", "Hazard"))), Set.of(), false,
        1));
    member(event, rita, Role.RegularUser);
    member(event, rui, Role.RegularUser);
    member(event, guard, Role.RegularUser, security);
    member(event, cleaner, Role.RegularUser, logistics);
    member(event, admin, Role.EventAdmin);
  }

  void published(UUID eventId, long version) {
    copies.upsertIfNewer(new EventState(eventId, EventState.Status.Published, version));
  }

  static String reports(UUID eventId) {
    return "/api/v1/events/" + eventId + "/reports";
  }

  static String body(String type, UUID clientRequestId) {
    return """
        {"type":"%s","location":{"mapVersion":3,"x":0.42,"y":0.77},"clientRequestId":"%s"}
        """.formatted(type, clientRequestId);
  }

  HttpResponse<String> report(String user, String type) throws Exception {
    return post(reports(event), JWKS.valid(user), body(type, UUID.randomUUID()));
  }

  List<String> ids(String user) throws Exception {
    var list = get(reports(event), JWKS.valid(user));
    assertThat(list.statusCode()).as(list.body()).isEqualTo(200);
    return JsonPath.read(list.body(), "$.items[*].id");
  }

  long saved(UUID eventId) {
    return jdbc.sql("SELECT count(*) FROM community_report WHERE event_id = :e").param("e", eventId)
        .query(Long.class).single();
  }

  @Test
  @DisplayName("US-47 AC-1 a reviewer of the type and the EventAdmin see a new report at once, as Pending, without the reporter")
  void reviewersSeeIt() throws Exception {
    var outbox = jdbc.sql("SELECT count(*) FROM outbox").query(Long.class).single();
    var before = Instant.now().minusSeconds(1);

    var created = report(rita, "QueueAtEntrance");

    assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
    Map<String, Object> report = JsonPath.read(created.body(), "$");
    assertThat(report).containsOnlyKeys("id", "type", "location", "status", "submittedAt", "updatedAt", "expiresAt")
        .containsEntry("type", "QueueAtEntrance").containsEntry("status", "Pending");
    assertThat(created.headers().firstValue("Location")).contains(reports(event) + "/" + report.get("id"));
    var submittedAt = Instant.parse((String) report.get("submittedAt"));
    assertThat(submittedAt).isAfter(before);
    assertThat(Instant.parse((String) report.get("expiresAt"))).isEqualTo(submittedAt.plus(Duration.ofMinutes(30)));
    assertThat(jdbc.sql("SELECT count(*) FROM outbox").query(Long.class).single()).isEqualTo(outbox);

    for (var reviewer : List.of(guard, admin)) {
      var list = get(reports(event), JWKS.valid(reviewer));
      assertThat(list.statusCode()).isEqualTo(200);
      assertThat(JsonPath.<List<Object>>read(list.body(), "$.items")).singleElement()
          .isEqualTo(JsonPath.read(created.body(), "$"));
      assertThat(list.body()).doesNotContain(rita);
    }
    var hazard = report(rui, "Hazard");
    assertThat(JsonPath.<Object>read(hazard.body(), "$.expiresAt")).isNull();
    assertThat(ids(admin)).hasSize(2);
  }

  @Test
  @DisplayName("US-47 AC-2 the reporter sees their report as Pending and other participants do not")
  void reporterOnly() throws Exception {
    String id = JsonPath.read(report(rita, "CrowdedArea").body(), "$.id");

    var own = get(reports(event), JWKS.valid(rita));
    assertThat(JsonPath.<List<String>>read(own.body(), "$.items[*].id")).containsExactly(id);
    assertThat(JsonPath.<List<String>>read(own.body(), "$.items[*].status")).containsExactly("Pending");
    assertThat(ids(rui)).isEmpty();
  }

  @Test
  @DisplayName("US-47 AC-1 a reviewer of other types does not see the report")
  void otherTypes() throws Exception {
    String queue = JsonPath.read(report(rita, "QueueAtEntrance").body(), "$.id");
    String wc = JsonPath.read(report(rita, "WcProblem").body(), "$.id");
    String info = JsonPath.read(report(rita, "WrongInformation").body(), "$.id");

    assertThat(ids(guard)).containsExactly(queue);
    assertThat(ids(cleaner)).containsExactly(wc);
    assertThat(ids(admin)).containsExactly(queue, wc, info);
    // The same member reports in another event: not in this event's list
    var other = UUID.randomUUID();
    published(other, 1);
    member(other, guard, Role.EventAdmin);
    assertThat(post(reports(other), JWKS.valid(guard), body("QueueAtEntrance", UUID.randomUUID())).statusCode())
        .isEqualTo(201);
    assertThat(ids(guard)).containsExactly(queue);
  }

  @Test
  @ExtendWith(OutputCaptureExtension.class)
  @DisplayName("US-47 AC-1 no answer or log line names the reporter")
  void reporterNeverShown(CapturedOutput output) throws Exception {
    var reporter = "reporter-" + UUID.randomUUID();
    member(event, reporter, Role.RegularUser);
    var created = post(reports(event), JWKS.valid(reporter), body("Hazard", UUID.randomUUID()));
    assertThat(created.statusCode()).isEqualTo(201);
    String id = JsonPath.read(created.body(), "$.id");

    var answers = List.of(created.body(), get(reports(event), JWKS.valid(reporter)).body(),
        get(reports(event), JWKS.valid(cleaner)).body(), get(reports(event), JWKS.valid(admin)).body());
    assertThat(answers).noneMatch(answer -> answer.contains(reporter));
    assertThat(output.getAll()).contains("Report " + id + " submitted: Hazard").doesNotContain(reporter);
  }

  @Test
  @DisplayName("US-47 AC-1 every poll has the whole list, a newcomer to a reviewing team included, and serverTime overlaps by 5 s")
  void poll() throws Exception {
    var first = get(reports(event), JWKS.valid(guard));
    var before = Instant.now();
    assertThat(JsonPath.<List<Object>>read(first.body(), "$.items")).isEmpty();
    var serverTime = Instant.parse(JsonPath.read(first.body(), "$.serverTime"));
    assertThat(serverTime).isBetween(before.minusSeconds(7), before.minusSeconds(4));

    String id = JsonPath.read(report(rita, "CrowdedArea").body(), "$.id");
    var next = get(reports(event) + "?updatedSince=" + serverTime, JWKS.valid(guard));
    assertThat(JsonPath.<List<String>>read(next.body(), "$.items[*].id")).containsExactly(id);
    // Every answer is the whole list: a pending report not changed since is still there, so the page replaces its rows
    var later = Instant.now().plusSeconds(60);
    assertThat(JsonPath.<List<String>>read(get(reports(event) + "?updatedSince=" + later, JWKS.valid(guard)).body(),
        "$.items[*].id")).containsExactly(id);

    // A member put in the reviewing team (MembershipChanged) gets the older report at the next poll (G8 review)
    var newcomer = "security-" + UUID.randomUUID();
    member(event, newcomer, Role.RegularUser);
    var since = JsonPath.<String>read(get(reports(event), JWKS.valid(newcomer)).body(), "$.serverTime");
    copies.upsertIfNewer(new Membership(event, newcomer, Role.RegularUser, Membership.Status.Active, Set.of(security),
        2));
    assertThat(JsonPath.<List<String>>read(get(reports(event) + "?updatedSince=" + since, JWKS.valid(newcomer)).body(),
        "$.items[*].id")).containsExactly(id);
  }

  @Test
  @DisplayName("US-47 AC-1 a reviewer no longer gets a pending report past its expiry, the reporter does")
  void expired() throws Exception {
    String id = JsonPath.read(report(rita, "CrowdedArea").body(), "$.id");
    String hazard = JsonPath.read(report(rita, "Hazard").body(), "$.id");
    assertThat(ids(guard)).containsExactly(id);

    jdbc.sql("UPDATE community_report SET expires_at = now() - interval '1 minute' WHERE id = :id")
        .param("id", UUID.fromString(id)).update();

    assertThat(ids(guard)).isEmpty();
    var since = Instant.now().minusSeconds(3600);
    assertThat(JsonPath.<List<String>>read(get(reports(event) + "?updatedSince=" + since, JWKS.valid(guard)).body(),
        "$.items[*].id")).isEmpty();
    assertThat(ids(admin)).containsExactly(hazard);
    assertThat(ids(rita)).containsExactly(id, hazard);
  }

  @Test
  @DisplayName("US-47 AC-1 an invalid body is refused with 400 and nothing is saved")
  void invalid() throws Exception {
    var token = JWKS.valid(rita);
    var client = UUID.randomUUID();
    var point = "\"location\":{\"mapVersion\":3,\"x\":0.42,\"y\":0.77}";
    for (var json : List.of(
        body("Litter", client), body("queueAtEntrance", client), body("'; DROP TABLE community_report; --", client),
        "{\"type\":\"Hazard\",\"location\":{\"mapVersion\":0,\"x\":0.4,\"y\":0.7},\"clientRequestId\":\"" + client
            + "\"}",
        "{\"type\":\"Hazard\",\"location\":{\"mapVersion\":3,\"x\":1.01,\"y\":0.7},\"clientRequestId\":\"" + client
            + "\"}",
        "{\"type\":\"Hazard\",\"location\":{\"mapVersion\":3,\"x\":0.4,\"y\":-0.1},\"clientRequestId\":\"" + client
            + "\"}",
        "{\"type\":\"Hazard\"," + point + "}",
        "{" + point + ",\"clientRequestId\":\"" + client + "\"}",
        "{\"type\":\"Hazard\",\"clientRequestId\":\"" + client + "\"}",
        "{\"type\":null," + point + ",\"clientRequestId\":\"" + client + "\"}",
        "{\"type\":\"Hazard\"," + point + ",\"clientRequestId\":\"not-a-uuid\"}",
        "{\"type\":\"Hazard\"," + point + ",\"clientRequestId\":\"" + client + "\",\"description\":\"glass\"}",
        "{\"type\":\"QueueAtEntrance\"," + point + ",\"clientRequestId\":\"" + client + "\",\"queueLength\":\"long\"}",
        "{\"type\":\"Hazard\"," + point + ",\"clientRequestId\":\"" + client + "\",\"reporterId\":\"" + rui + "\"}",
        "{\"type\":\"Hazard\"," + point + ",\"clientRequestId\":\"" + client + "\",\"status\":\"Confirmed\"}",
        "{\"type\":\"Hazard\",",
        "")) {
      var response = post(reports(event), token, json);
      assertThat(response.statusCode()).as(json).isEqualTo(400);
    }
    assertThat(saved(event)).isZero();
  }

  @Test
  @DisplayName("US-47 AC-1 a retry returns the saved report, other content gets 409, and two at once save one")
  void retry() throws Exception {
    var client = UUID.randomUUID();
    var first = post(reports(event), JWKS.valid(rita), body("NoWater", client));
    var again = post(reports(event), JWKS.valid(rita), body("NoWater", client));

    assertThat(first.statusCode()).isEqualTo(201);
    assertThat(again.statusCode()).isEqualTo(200);
    assertThat(again.body()).isEqualTo(first.body());
    assertThat(again.headers().firstValue("Location")).isEqualTo(first.headers().firstValue("Location"));
    var other = post(reports(event), JWKS.valid(rita), body("Hazard", client));
    assertThat(other.statusCode()).isEqualTo(409);
    assertThat(JsonPath.<String>read(other.body(), "$.detail")).contains("report");
    assertThat(saved(event)).isEqualTo(1);

    var racing = UUID.randomUUID();
    var start = new CountDownLatch(1);
    Callable<HttpResponse<String>> one = () -> {
      start.await();
      return post(reports(event), JWKS.valid(rui), body("TransportProblem", racing));
    };
    try (var pool = Executors.newFixedThreadPool(2)) {
      var a = pool.submit(one);
      var b = pool.submit(one);
      start.countDown();
      var responses = List.of(a.get(), b.get());
      assertThat(responses).extracting(HttpResponse::statusCode).containsExactlyInAnyOrder(201, 200);
      assertThat(responses.get(0).body()).isEqualTo(responses.get(1).body());
    }
    assertThat(saved(event)).isEqualTo(2);
  }

  @Test
  @DisplayName("US-47 AC-1 a draft, suspended, closed or unknown event refuses reports")
  void notPublished() throws Exception {
    var client = UUID.randomUUID();
    assertThat(post(reports(event), JWKS.valid(rita), body("Hazard", client)).statusCode()).isEqualTo(201);
    long version = 2;
    for (var status : List.of(EventState.Status.Draft, EventState.Status.Suspended, EventState.Status.Closed)) {
      copies.upsertIfNewer(new EventState(event, status, version++));
      var refused = report(rita, "Hazard");
      assertThat(refused.statusCode()).as(status.name()).isEqualTo(422);
      assertThat(JsonPath.<String>read(refused.body(), "$.detail")).isEqualTo("The event does not take reports");
    }
    // The retry of a report saved before the close is still answered, and the list still read
    assertThat(post(reports(event), JWKS.valid(rita), body("Hazard", client)).statusCode()).isEqualTo(200);
    assertThat(ids(admin)).hasSize(1);
    var unknown = UUID.randomUUID();
    // An event Reports holds no copy of: the refusal must come from the missing status, not the membership
    memberOfUncopiedEvent(unknown, admin, Role.EventAdmin);
    assertThat(post(reports(unknown), JWKS.valid(admin), body("Hazard", UUID.randomUUID())).statusCode())
        .isEqualTo(422);
    assertThat(saved(event)).isEqualTo(1);
    assertThat(saved(unknown)).isZero();
  }

  /** The problem's instance is the path asked for; the rest of a 404 body must be the same in every case. */
  static final String INSTANCE = "\"instance\":\"[^\"]*\"";

  @Test
  @DisplayName("US-47 AC-1 another event's member gets 404 without revealing it")
  void notFound() throws Exception {
    var removed = "removed-" + UUID.randomUUID();
    copies.upsertIfNewer(new Membership(event, removed, Role.EventAdmin, Membership.Status.Removed, Set.of(), 1));
    var otherEvent = UUID.randomUUID();
    var elsewhere = "elsewhere-" + UUID.randomUUID();
    member(otherEvent, elsewhere, Role.EventAdmin);
    report(rita, "Hazard");
    var reference = get(reports(UUID.randomUUID()), JWKS.valid(admin));
    assertThat(reference.statusCode()).isEqualTo(404);
    var expected = reference.body().replaceAll(INSTANCE, "");

    var responses = new ArrayList<HttpResponse<String>>();
    for (var token : List.of(JWKS.valid("nobody-" + UUID.randomUUID()), JWKS.valid(removed), JWKS.valid(elsewhere),
        JWKS.withoutSubject())) {
      responses.add(get(reports(event), token));
      responses.add(post(reports(event), token, body("Hazard", UUID.randomUUID())));
    }
    // A closed event says nothing to a non-member either
    copies.upsertIfNewer(new EventState(event, EventState.Status.Closed, 9));
    responses.add(post(reports(event), JWKS.valid(elsewhere), body("Hazard", UUID.randomUUID())));
    assertThat(responses).allSatisfy(response -> {
      assertThat(response.statusCode()).isEqualTo(404);
      assertThat(response.body().replaceAll(INSTANCE, "")).isEqualTo(expected);
    });
    assertThat(saved(event)).isEqualTo(1);
  }

  @Test
  @DisplayName("US-47 AC-1 every bad token gets 401")
  void badTokens() throws Exception {
    for (var token : java.util.Arrays.asList(null, JWKS.expired(rita), JWKS.wrongSignature(rita),
        JWKS.wrongIssuer(rita), JWKS.wrongAudience(rita), "not-a-jwt")) {
      assertThat(get(reports(event), token).statusCode()).as(String.valueOf(token)).isEqualTo(401);
      assertThat(post(reports(event), token, body("Hazard", UUID.randomUUID())).statusCode()).isEqualTo(401);
    }
    assertThat(saved(event)).isZero();
  }

  @Test
  @DisplayName("US-47 AC-1 a malformed event ID or updatedSince is rejected")
  void malformed() throws Exception {
    assertThat(get("/api/v1/events/not-a-uuid/reports", JWKS.valid(rita)).statusCode()).isEqualTo(400);
    assertThat(post("/api/v1/events/not-a-uuid/reports", JWKS.valid(rita), body("Hazard", UUID.randomUUID()))
        .statusCode()).isEqualTo(400);
    assertThat(get(reports(event) + "?updatedSince=yesterday", JWKS.valid(rita)).statusCode()).isEqualTo(400);
  }
}
