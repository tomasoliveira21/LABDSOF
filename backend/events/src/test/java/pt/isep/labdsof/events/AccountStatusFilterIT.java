package pt.isep.labdsof.events;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import pt.isep.labdsof.events.domain.Membership.Role;
import pt.isep.labdsof.events.domain.Membership.Status;

/** Spec US-05 D5: a disabled or deleted account is refused on every path that needs a token, before any controller. */
@ExtendWith(OutputCaptureExtension.class)
class AccountStatusFilterIT extends IntegrationTest {

  final UUID user = UUID.randomUUID();
  UUID event;

  @BeforeEach
  void anEventTheUserIsIn() {
    event = insertEvent("Published", null, "it-" + UUID.randomUUID().toString().substring(0, 8));
    member(event, user, Role.RegularUser, Status.Active, 1);
  }

  String path() {
    return "/api/v1/events/" + event;
  }

  HttpResponse<String> get(String path, UUID caller) {
    return new ApiClient(port).send("GET", path, "Bearer " + JWKS.valid(caller.toString()), null);
  }

  @Test
  @DisplayName("US-05 AC-5 a deleted user's token is refused with 401 and invalid_token")
  void deleted(CapturedOutput output) {
    deleteAccount(user);

    var response = get(path(), user);

    ApiClient.assertProblem(response, 401);
    assertThat(response.headers().firstValue("WWW-Authenticate")).contains("Bearer error=\"invalid_token\"");
    var problem = ApiClient.json(response);
    assertThat(problem).containsEntry("title", "Unauthorized")
        .containsEntry("detail", "The token does not identify an available account.")
        .containsEntry("instance", path());
    assertThat(logLines(output)).anyMatch(line -> "Request of a refused account answered".equals(line.get("message"))
        && user.toString().equals(line.get("userId")) && "Deleted".equals(line.get("status"))
        && Integer.valueOf(401).equals(line.get("httpStatus")) && "INFO".equals(line.get("level")));
  }

  @Test
  @DisplayName("US-05 AC-7 a disabled user's token is refused with 403")
  void disabled() {
    changeAccountStatus(user, "Disabled", 2);

    var response = get(path(), user);

    ApiClient.assertProblem(response, 403);
    assertThat(response.headers().firstValue("WWW-Authenticate")).isEmpty();
    assertThat(ApiClient.json(response)).containsEntry("title", "Forbidden")
        .containsEntry("detail", "The account is disabled.").containsEntry("instance", path());
  }

  @Test
  @DisplayName("US-05 D5 an active user and a user with no row pass")
  void activeAndUnknownPass() {
    var active = UUID.randomUUID();
    member(event, active, Role.RegularUser, Status.Active, 1);
    changeAccountStatus(active, "Active", 1);

    assertThat(get(path(), user).statusCode()).isEqualTo(200);
    assertThat(get(path(), active).statusCode()).isEqualTo(200);
  }

  @Test
  @DisplayName("US-05 D5 a disabled account is refused, then served again once a newer UserStatusChanged enables it")
  void enabledAgain() {
    changeAccountStatus(user, "Disabled", 2);
    assertThat(get(path(), user).statusCode()).isEqualTo(403);

    changeAccountStatus(user, "Active", 3);

    assertThat(get(path(), user).statusCode()).isEqualTo(200);
  }

  @Test
  @DisplayName("US-05 D5 the public paths are not filtered, whoever holds the token")
  void publicPathsAreNotFiltered() {
    var disabled = UUID.randomUUID();
    changeAccountStatus(disabled, "Disabled", 2);
    deleteAccount(user);

    for (var path : new String[] {"/api/v1/status", "/openapi.yaml"}) {
      assertThat(get(path, user).statusCode()).as(path).isEqualTo(200);
      assertThat(get(path, disabled).statusCode()).as(path).isEqualTo(200);
    }
  }
}
