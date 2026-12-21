package pt.isep.labdsof.reports;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import pt.isep.labdsof.reports.domain.Membership.Role;

/** Spec D5: a disabled or deleted account is refused on every request, before any controller. */
class AccountStatusFilterIT extends IntegrationTest {

  final UUID event = UUID.randomUUID();
  final String user = UUID.randomUUID().toString();

  String path() {
    return "/api/v1/events/" + event + "/help-requests";
  }

  void status(String account, String status) {
    jdbc.sql("INSERT INTO account_status_copy (user_id, status, version, changed_at) VALUES (:u, :s, 1, now())")
        .param("u", account).param("s", status).update();
  }

  @Test
  @DisplayName("US-05 AC-5 a deleted user's token is refused")
  void deleted() throws Exception {
    member(event, user, Role.EventAdmin);
    deleteAccount(user, Instant.now());

    var response = get(path(), JWKS.valid(user));

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(response.headers().firstValue("WWW-Authenticate")).contains("Bearer error=\"invalid_token\"");
    assertThat(response.headers().firstValue("Content-Type").orElse("")).startsWith("application/problem+json");
    assertThat((String) JsonPath.read(response.body(), "$.detail"))
        .isEqualTo("The token does not identify an available account.");
    assertThat((String) JsonPath.read(response.body(), "$.title")).isEqualTo("Unauthorized");
    assertThat((Integer) JsonPath.read(response.body(), "$.status")).isEqualTo(401);
    assertThat((String) JsonPath.read(response.body(), "$.instance")).isEqualTo(path());
  }

  @Test
  @DisplayName("US-05 AC-7 a disabled user's token is refused")
  void disabled() throws Exception {
    member(event, user, Role.EventAdmin);
    status(user, "Disabled");

    var response = get(path(), JWKS.valid(user));

    assertThat(response.statusCode()).isEqualTo(403);
    assertThat(response.headers().firstValue("WWW-Authenticate")).isEmpty();
    assertThat(response.headers().firstValue("Content-Type").orElse("")).startsWith("application/problem+json");
    assertThat((String) JsonPath.read(response.body(), "$.detail")).isEqualTo("The account is disabled.");
    assertThat((String) JsonPath.read(response.body(), "$.title")).isEqualTo("Forbidden");
    assertThat((Integer) JsonPath.read(response.body(), "$.status")).isEqualTo(403);
  }

  @Test
  @DisplayName("US-05 D5 an active user and a user with no row pass")
  void passes() throws Exception {
    var active = UUID.randomUUID().toString();
    member(event, user, Role.EventAdmin);
    member(event, active, Role.EventAdmin);
    status(active, "Active");

    assertThat(get(path(), JWKS.valid(user)).statusCode()).isEqualTo(200);
    assertThat(get(path(), JWKS.valid(active)).statusCode()).isEqualTo(200);
  }

  @Test
  @DisplayName("US-05 D5 the status endpoint is not filtered")
  void statusEndpoint() throws Exception {
    var disabled = UUID.randomUUID().toString();
    status(disabled, "Disabled");
    deleteAccount(user, Instant.now());

    assertThat(get("/api/v1/status", null).statusCode()).isEqualTo(200);
    assertThat(get("/api/v1/status", JWKS.valid(user)).statusCode()).isEqualTo(200);
    assertThat(get("/api/v1/status", JWKS.valid(disabled)).statusCode()).isEqualTo(200);
    assertThat(get("/openapi.yaml", JWKS.valid(user)).statusCode()).isEqualTo(200);
  }

  @Test
  @DisplayName("US-05 D5 a token with no sub passes the filter")
  void noSubject() throws Exception {
    assertThat(get(path() + "/" + UUID.randomUUID(), JWKS.withoutSubject()).statusCode()).isEqualTo(404);
  }
}
