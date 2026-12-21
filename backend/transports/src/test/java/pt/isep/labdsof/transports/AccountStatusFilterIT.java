package pt.isep.labdsof.transports;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import pt.isep.labdsof.transports.domain.EventCopy;
import pt.isep.labdsof.transports.domain.EventStatus;
import pt.isep.labdsof.transports.domain.Membership;
import pt.isep.labdsof.transports.domain.Membership.Role;
import pt.isep.labdsof.transports.domain.Membership.Status;

/** Spec US-05 D5: a disabled or deleted account is refused on every path that needs a token, before any controller. */
@ExtendWith(OutputCaptureExtension.class)
class AccountStatusFilterIT extends IntegrationTest {

  final UUID user = UUID.randomUUID();
  final UUID event = UUID.randomUUID();

  /** A published event without bus routes: its bus observations answer 200 to a member, with nothing in them. */
  @BeforeEach
  void anEventTheUserIsIn() {
    copies.upsertIfNewer(new EventCopy(event, EventStatus.Published, 1));
    member(user);
  }

  void member(UUID userId) {
    copies.upsertIfNewer(new Membership(event, userId, Role.RegularUser, Status.Active, Set.of(), 1));
  }

  String path() {
    return "/api/v1/events/" + event + "/bus-observations";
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
    assertThat(ApiClient.json(response)).containsEntry("title", "Unauthorized")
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
    member(active);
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
