package pt.isep.labdsof.authusers.adapters.out.identity;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import pt.isep.labdsof.authusers.FakeKeycloak;
import pt.isep.labdsof.authusers.application.IdentityProviderUsers.AlreadyGone;
import pt.isep.labdsof.authusers.application.IdentityProviderUsers.Deleted;
import pt.isep.labdsof.authusers.application.IdentityProviderUsers.Unavailable;

/** US-05 D25: the Admin API call, against a local HTTP server that answers as Keycloak does. */
@ExtendWith(OutputCaptureExtension.class)
class KeycloakUsersTest {

  private static final Instant NOW = Instant.parse("2027-04-30T10:15:30Z");
  private static final String MISCONFIGURED = "Keycloak refuses the service account of Auth & Users";

  private final FakeKeycloak keycloak = new FakeKeycloak();
  private Instant now = NOW;
  private final KeycloakUsers users = new KeycloakUsers(keycloak.uri(), FakeKeycloak.SECRET, new Clock() {
    @Override
    public Instant instant() {
      return now;
    }

    @Override
    public ZoneOffset getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(java.time.ZoneId zone) {
      return this;
    }
  });
  private final UUID rita = UUID.randomUUID();

  @AfterEach
  void stop() {
    keycloak.close();
  }

  @Test
  @DisplayName("US-05 D25 the user is deleted with a client_credentials token of farol-auth-users")
  void deletesTheUserAsTheServiceAccount(CapturedOutput output) {
    assertThat(users.delete(rita)).isEqualTo(new Deleted());

    assertThat(keycloak.deletedUsers()).containsExactly(rita.toString());
    assertThat(keycloak.bearers()).containsExactly("DELETE Bearer service-token-1");
    assertThat(keycloak.tokenForms()).containsExactly("POST grant_type=client_credentials"
        + "&client_id=farol-auth-users&client_secret=" + FakeKeycloak.SECRET);
    assertThat(output.getAll()).doesNotContain("service-token", FakeKeycloak.SECRET, MISCONFIGURED);
  }

  @Test
  @DisplayName("US-05 D25 a user Keycloak does not have is already gone")
  void aMissingUserIsAlreadyGone() {
    keycloak.usersAnswer(404);

    assertThat(users.delete(rita)).isEqualTo(new AlreadyGone());
  }

  @ParameterizedTest(name = "{0}")
  @ValueSource(ints = {400, 500, 503})
  @DisplayName("US-05 D25 any other answer of the Admin API is unavailable, asked once and not an ERROR")
  void anyOtherAnswerIsUnavailable(int status, CapturedOutput output) {
    keycloak.usersAnswer(status);

    assertThat(users.delete(rita)).isEqualTo(new Unavailable("The Admin API answered " + status));

    assertThat(keycloak.deletedUsers()).hasSize(1);
    assertThat(output.getAll()).doesNotContain(MISCONFIGURED);
  }

  @ParameterizedTest(name = "{0}")
  @ValueSource(ints = {401, 403})
  @DisplayName("US-05 D25 the Admin API refusing the service account is one ERROR, and the next try asks for a new token")
  void aRefusedServiceAccountIsAnError(int status, CapturedOutput output) {
    keycloak.usersAnswer(status);

    assertThat(users.delete(rita)).isEqualTo(new Unavailable("The Admin API answered " + status));

    assertThat(output.getAll().split(MISCONFIGURED, -1)).hasSize(2);
    assertThat(output.getAll()).contains("ERROR").doesNotContain("service-token", FakeKeycloak.SECRET);

    keycloak.usersAnswer(204);
    assertThat(users.delete(rita)).isEqualTo(new Deleted());
    assertThat(keycloak.bearers()).endsWith("DELETE Bearer service-token-2");
  }

  @Test
  @DisplayName("US-05 D25 a refused client secret is one ERROR, and the Admin API is not called")
  void aRefusedSecretIsAnError(CapturedOutput output) {
    keycloak.tokenAnswers(401);

    assertThat(users.delete(rita)).isEqualTo(new Unavailable("The token endpoint answered 401"));

    assertThat(keycloak.deletedUsers()).isEmpty();
    assertThat(output.getAll().split(MISCONFIGURED, -1)).hasSize(2);
    assertThat(output.getAll()).doesNotContain(FakeKeycloak.SECRET, "invalid_client");
  }

  @Test
  @DisplayName("US-05 D25 a token endpoint that is down is unavailable and not an ERROR")
  void aTokenEndpointThatIsDownIsUnavailable(CapturedOutput output) {
    keycloak.tokenAnswers(503);

    assertThat(users.delete(rita)).isEqualTo(new Unavailable("The token endpoint answered 503"));

    assertThat(keycloak.deletedUsers()).isEmpty();
    assertThat(output.getAll()).doesNotContain(MISCONFIGURED);
  }

  @Test
  @DisplayName("US-05 D25 the token is kept until 30 s before it expires")
  void theTokenIsKeptUntilItIsAboutToExpire() {
    users.delete(rita);
    now = NOW.plusSeconds(269);
    users.delete(rita);
    assertThat(keycloak.tokenForms()).hasSize(1);

    now = NOW.plusSeconds(270);
    users.delete(rita);

    assertThat(keycloak.tokenForms()).hasSize(2);
    assertThat(keycloak.bearers()).containsExactly("DELETE Bearer service-token-1", "DELETE Bearer service-token-1",
        "DELETE Bearer service-token-2");
  }

  @Test
  @DisplayName("US-05 AC-7 an answer slower than 3 s is given up after 3 s, with no second try")
  void aSlowAnswerIsGivenUpAfterThreeSeconds() {
    keycloak.usersAnswerAfter(Duration.ofSeconds(6));
    var start = System.nanoTime();

    assertThat(users.delete(rita)).isEqualTo(new Unavailable("HttpTimeoutException"));

    assertThat(Duration.ofNanos(System.nanoTime() - start))
        .isBetween(Duration.ofMillis(2_900), Duration.ofMillis(4_500));
    assertThat(keycloak.deletedUsers()).hasSize(1);
  }

  @Test
  @DisplayName("US-05 AC-7 a Keycloak that is not there is unavailable")
  void aRefusedConnectionIsUnavailable() {
    keycloak.close();

    assertThat(users.delete(rita)).isInstanceOfSatisfying(Unavailable.class,
        unavailable -> assertThat(unavailable.reason()).isIn("ConnectException", "ClosedChannelException"));
  }
}
