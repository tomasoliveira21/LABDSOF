package pt.isep.labdsof.reports;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.test.context.TestPropertySource;
import pt.isep.labdsof.reports.domain.EventState;
import pt.isep.labdsof.reports.domain.Membership.Role;

/**
 * #282 part 1: the help-request create time (NFR-06) and outcomes (NFR-12) reach Prometheus, on the management port as
 * infra/compose.yaml runs it (spec 282 §5).
 */
@TestPropertySource(properties = {
    "management.server.port=0",
    "management.endpoints.web.exposure.include=health,prometheus"})
class HelpRequestSlisIT extends IntegrationTest {

  static final String CREATE = "method=\"POST\",outcome=\"%s\",status=\"%s\",uri=\"/api/v1/events/{eventId}/help-requests\"";

  @LocalManagementPort int managementPort;

  String scrape() throws Exception {
    try (var client = HttpClient.newHttpClient()) {
      var answer = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + managementPort
          + "/actuator/prometheus")).build(), HttpResponse.BodyHandlers.ofString());
      assertThat(answer.statusCode()).isEqualTo(200);
      return answer.body();
    }
  }

  /** The value of one series, found by its name and every label it must have (in Prometheus' label order). */
  static double value(String metrics, String name, String labels) {
    var line = Pattern.compile("^" + Pattern.quote(name) + "\\{[^}]*" + Pattern.quote(labels) + "[^}]*} (\\S+)$",
        Pattern.MULTILINE).matcher(metrics);
    assertThat(line.find()).as(name + " " + labels).isTrue();
    return Double.parseDouble(line.group(1));
  }

  @Test
  @DisplayName("282 AC-1 the create time histogram and the outcomes reach Prometheus")
  void histogramAndOutcomes() throws Exception {
    var event = UUID.randomUUID();
    var user = "participant-" + UUID.randomUUID();
    copies.upsertIfNewer(new EventState(event, EventState.Status.Published, 1));
    member(event, user, Role.RegularUser);
    var path = "/api/v1/events/" + event + "/help-requests";
    var body = submitBody(UUID.randomUUID(), "Friend fainted");
    var before = scrape();
    var saved = before.contains("status=\"201\",uri=\"/api/v1/events/{eventId}/help-requests\"")
        ? value(before, "http_server_requests_seconds_count", CREATE.formatted("SUCCESS", "201")) : 0;

    assertThat(post(path, JWKS.valid(user), body).statusCode()).isEqualTo(201);
    assertThat(post(path, JWKS.valid(user), body).statusCode()).isEqualTo(200);
    assertThat(post(path, JWKS.valid(user), "{}").statusCode()).isEqualTo(400);
    var metrics = scrape();

    // NFR-12: the outcome is the status (D2)
    assertThat(value(metrics, "http_server_requests_seconds_count", CREATE.formatted("SUCCESS", "201")))
        .isEqualTo(saved + 1);
    assertThat(value(metrics, "http_server_requests_seconds_count", CREATE.formatted("SUCCESS", "200")))
        .isPositive();
    assertThat(value(metrics, "http_server_requests_seconds_count", CREATE.formatted("CLIENT_ERROR", "400")))
        .isPositive();
    // NFR-06: the five buckets of D1 (Prometheus writes le last), and the saved create is within 2 s
    var created = CREATE.formatted("SUCCESS", "201");
    for (var le : new String[] {"0.25", "0.5", "1.0", "5.0"}) {
      assertThat(value(metrics, "http_server_requests_seconds_bucket", created + ",le=\"" + le + "\"")).as(le)
          .isNotNegative();
    }
    assertThat(value(metrics, "http_server_requests_seconds_bucket", created + ",le=\"2.0\"")).isEqualTo(saved + 1);
    assertThat(value(metrics, "http_server_requests_seconds_bucket", created + ",le=\"+Inf\"")).isEqualTo(saved + 1);
    assertThat(metrics).doesNotContain("uri=\"/api/v1/events/{eventId}/help-requests\",le=\"0.1\"");
  }
}
