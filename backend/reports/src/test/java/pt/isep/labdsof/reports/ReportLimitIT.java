package pt.isep.labdsof.reports;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;
import pt.isep.labdsof.reports.domain.EventState;
import pt.isep.labdsof.reports.domain.Membership.Role;

/**
 * US-48 (#106): the limit L-3 of 5 reports per account and event in 10 minutes, over HTTP on the real database (spec
 * US-48 §5). The production values are set here, as the shared context lifts the limit; DocumentationIT checks
 * application.properties has them. Every test uses its own event and accounts.
 */
@TestPropertySource(properties = {"farol.reports.limit=5", "farol.reports.limit-window=10m"})
class ReportLimitIT extends IntegrationTest {

  final UUID event = UUID.randomUUID();
  final String rita = "participant-" + UUID.randomUUID();

  @BeforeEach
  void event() {
    open(event);
    member(event, rita, Role.RegularUser);
  }

  void open(UUID eventId) {
    copies.upsertIfNewer(new EventState(eventId, EventState.Status.Published, 1));
  }

  HttpResponse<String> report(UUID eventId, String user, UUID clientRequestId) throws Exception {
    return post("/api/v1/events/" + eventId + "/reports", JWKS.valid(user), """
        {"type":"QueueAtEntrance","location":{"mapVersion":3,"x":0.42,"y":0.77},"clientRequestId":"%s"}
        """.formatted(clientRequestId));
  }

  HttpResponse<String> report(String user) throws Exception {
    return report(event, user, UUID.randomUUID());
  }

  long saved(UUID eventId, String user) {
    return jdbc.sql("SELECT count(*) FROM community_report WHERE event_id = :event AND reporter_id = :user")
        .param("event", eventId).param("user", user).query(Long.class).single();
  }

  @Test
  @DisplayName("US-48 AC-1 the sixth report gets 429 with Retry-After and nothing is saved")
  void sixth() throws Exception {
    for (int i = 0; i < 5; i++) {
      assertThat(report(rita).statusCode()).isEqualTo(201);
    }

    var refused = report(rita);

    assertThat(refused.statusCode()).as(refused.body()).isEqualTo(429);
    assertThat(refused.headers().firstValue("Content-Type")).hasValueSatisfying(
        type -> assertThat(type).startsWith("application/problem+json"));
    var retryAfter = Long.parseLong(refused.headers().firstValue("Retry-After").orElseThrow());
    assertThat(retryAfter).isBetween(590L, 600L);
    assertThat(JsonPath.<String>read(refused.body(), "$.detail"))
        .isEqualTo("Too many reports: you can report again in " + retryAfter + " seconds");
    assertThat(saved(event, rita)).isEqualTo(5);
  }

  @Test
  @DisplayName("US-48 AC-1 a retry at the limit is answered and another event or account is not limited")
  void notLimited() throws Exception {
    var first = UUID.randomUUID();
    var created = report(event, rita, first);
    assertThat(created.statusCode()).isEqualTo(201);
    for (int i = 0; i < 4; i++) {
      assertThat(report(rita).statusCode()).isEqualTo(201);
    }
    // A rejected report still counts (D3)
    jdbc.sql("UPDATE community_report SET status = 'Rejected' WHERE id = :id")
        .param("id", UUID.fromString(JsonPath.read(created.body(), "$.id"))).update();
    assertThat(report(rita).statusCode()).isEqualTo(429);

    var retried = report(event, rita, first);
    assertThat(retried.statusCode()).as(retried.body()).isEqualTo(200);
    assertThat(JsonPath.<String>read(retried.body(), "$.id")).isEqualTo(JsonPath.read(created.body(), "$.id"));

    // The key is the account and the event (D2)
    var other = UUID.randomUUID();
    open(other);
    member(other, rita, Role.RegularUser);
    assertThat(report(other, rita, UUID.randomUUID()).statusCode()).isEqualTo(201);
    var rui = "participant-" + UUID.randomUUID();
    member(event, rui, Role.RegularUser);
    assertThat(report(rui).statusCode()).isEqualTo(201);
    assertThat(saved(event, rita)).isEqualTo(5);
  }

  @Test
  @DisplayName("US-48 AC-1 two reports at once at four save one")
  void atOnce() throws Exception {
    for (int i = 0; i < 4; i++) {
      assertThat(report(rita).statusCode()).isEqualTo(201);
    }
    var start = new CountDownLatch(1);
    Callable<Integer> one = () -> {
      start.await();
      return report(rita).statusCode();
    };
    try (var pool = Executors.newFixedThreadPool(2)) {
      var a = pool.submit(one);
      var b = pool.submit(one);
      start.countDown();
      assertThat(List.of(a.get(), b.get())).containsExactlyInAnyOrder(201, 429);
    }
    assertThat(saved(event, rita)).isEqualTo(5);
  }
}
