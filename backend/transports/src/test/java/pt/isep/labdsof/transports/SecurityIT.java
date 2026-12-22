package pt.isep.labdsof.transports;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Authentication of every request (spec AC-2, D10), over real HTTP with signed tokens. */
class SecurityIT extends IntegrationTest {

  private ApiClient api() {
    return new ApiClient(port);
  }

  private static String user() {
    return UUID.randomUUID().toString();
  }

  /** A 401 Problem Details with a Bearer challenge that repeats none of the given texts. */
  static void assertRefused(HttpResponse<String> response, String... mustNotContain) {
    ApiClient.assertProblem(response, 401, mustNotContain);
    assertThat(response.headers().firstValue("WWW-Authenticate")).hasValueSatisfying(
        challenge -> assertThat(challenge).startsWith("Bearer"));
  }

  /**
   * The token passed the security layer and reached the operation: since US-41 its access check answers the 404 of a
   * user who is not a member of the event (before, the 501 of its story).
   */
  static void assertAccepted(HttpResponse<String> response) {
    ApiClient.assertProblem(response, 404);
    assertThat(ApiClient.json(response).get("detail")).isEqualTo("Event not found.");
  }

  private static String busObservations() {
    return "/api/v1/events/" + UUID.randomUUID() + "/bus-observations";
  }

  private static String sourceStatus() {
    return "/api/v1/events/" + UUID.randomUUID() + "/transport-source-status";
  }

  @Test
  @DisplayName("193 AC-2 a request without a token gets 401 Problem Details with WWW-Authenticate Bearer")
  void noTokenIsRefused() {
    assertRefused(api().get(busObservations(), null));
  }

  @Test
  @DisplayName("193 AC-2 a valid token is accepted")
  void validTokenIsAccepted() {
    assertAccepted(api().get(busObservations(), JWKS.valid(user())));
  }

  @Test
  @DisplayName("US-43 AC-3 the source status without a token gets 401 with WWW-Authenticate Bearer")
  void sourceStatusWithoutATokenIsRefused() {
    assertRefused(api().get(sourceStatus(), null));
  }

  @Test
  @DisplayName("US-43 AC-3 the source status with a valid token reaches the access check")
  void sourceStatusWithAValidTokenReachesTheAccessCheck() {
    assertAccepted(api().get(sourceStatus(), JWKS.valid(user())));
  }

  @Test
  @DisplayName("193 AC-2 a token expired more than 60 s ago gets 401")
  void expiredTokenIsRefused() {
    var token = JWKS.expired(user(), Duration.ofSeconds(120));

    assertRefused(api().get(busObservations(), token), token);
  }

  @Test
  @DisplayName("193 AC-2 a token expired less than 60 s ago is still accepted (clock skew)")
  void slightlyExpiredTokenIsAccepted() {
    assertAccepted(api().get(busObservations(), JWKS.expired(user(), Duration.ofSeconds(30))));
  }

  @Test
  @DisplayName("193 AC-2 a token whose payload was changed after signing gets 401")
  void tamperedTokenIsRefused() {
    var token = Jwks.tampered(JWKS.valid(user()));

    assertRefused(api().get(busObservations(), token), token);
  }

  @Test
  @DisplayName("193 AC-2 a token signed by another key under the same key id gets 401")
  void wrongSignatureIsRefused() {
    var token = JWKS.wrongSignature(user());

    assertRefused(api().get(busObservations(), token), token);
  }

  @Test
  @DisplayName("193 AC-2 a token signed by an unknown key gets 401")
  void unknownKeyIsRefused() {
    var token = JWKS.unknownKey(user());

    assertRefused(api().get(busObservations(), token), token);
  }

  @Test
  @DisplayName("193 AC-2 a token from another issuer gets 401")
  void wrongIssuerIsRefused() {
    var token = JWKS.wrongIssuer(user());

    assertRefused(api().get(busObservations(), token), token);
  }

  @Test
  @DisplayName("193 AC-2 a token for another audience gets 401")
  void wrongAudienceIsRefused() {
    var token = JWKS.wrongAudience(user());

    assertRefused(api().get(busObservations(), token), token);
  }

  @Test
  @DisplayName("193 AC-2 an unsigned token (alg none) gets 401")
  void unsignedTokenIsRefused() {
    var token = JWKS.unsigned(user());

    assertRefused(api().get(busObservations(), token), token);
  }

  @Test
  @DisplayName("193 AC-2 a token signed with HS256 instead of RS256 gets 401")
  void hmacTokenIsRefused() {
    var token = JWKS.hmac(user());

    assertRefused(api().get(busObservations(), token), token);
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @ValueSource(strings = {"Bearer", "Bearer not a jwt", "Bearer a.b.c", "Bearer not-a-jwt",
      "Basic dXNlcjpwYXNz", "Token {valid}"})
  @DisplayName("193 AC-2 a malformed Authorization header gets 401")
  void malformedHeaderIsRefused(String header) {
    var valid = JWKS.valid(user());

    assertRefused(api().send("GET", busObservations(), header.replace("{valid}", valid)), valid);
  }

  private static Stream<String> badSubjects() {
    return Stream.of("not-a-uuid", "1-1-1-1-1", "UPPER", "", "ABSENT");
  }

  @ParameterizedTest(name = "[{index}] sub {0}")
  @MethodSource("badSubjects")
  @DisplayName("193 AC-2 a token whose sub is not a canonical UUID gets 401")
  void subThatIsNotACanonicalUuidIsRefused(String subject) {
    var claims = JWKS.claims(subject.equals("UPPER") ? user().toUpperCase() : subject);
    if (subject.equals("ABSENT")) {
      claims = JWKS.claims("placeholder").subject(null);
    }
    var token = JWKS.sign(claims.build());

    assertRefused(api().get(busObservations(), token), token);
  }

  private record TokenKind(String name, Function<String, String> token) {

    @Override
    public String toString() {
      return name;
    }
  }

  private static List<TokenKind> badTokens() {
    return List.of(
        new TokenKind("no token", subject -> null),
        new TokenKind("expired", subject -> JWKS.expired(subject, Duration.ofSeconds(120))),
        new TokenKind("same key id, other key", JWKS::wrongSignature),
        new TokenKind("unknown key", JWKS::unknownKey),
        new TokenKind("wrong issuer", JWKS::wrongIssuer),
        new TokenKind("wrong audience", JWKS::wrongAudience),
        new TokenKind("alg none", JWKS::unsigned),
        new TokenKind("tampered", subject -> Jwks.tampered(JWKS.valid(subject))),
        new TokenKind("sub not a uuid", subject -> JWKS.valid("not-a-uuid")));
  }

  private static Stream<Arguments> securedOperationsWithBadTokens() {
    return ContractIT.contractOperations().stream()
        .filter(operation -> !operation.equals("GET /api/v1/status"))
        .sorted()
        .flatMap(operation -> badTokens().stream().map(kind -> Arguments.of(operation, kind)));
  }

  @ParameterizedTest(name = "[{index}] {0} with {1}")
  @MethodSource("securedOperationsWithBadTokens")
  @DisplayName("193 AC-2 every secured operation of the contract refuses a missing or invalid token with 401 "
      + "Problem Details")
  void everySecuredOperationRefusesBadTokens(String operation, TokenKind kind) {
    var sample = ContractIT.sampleRequest(operation);
    var token = kind.token().apply(user());
    var headers = sample.contentType() == null ? new String[0] : new String[] {"Content-Type", sample.contentType()};

    var response = api().send(sample.method(), sample.path(), token == null ? null : "Bearer " + token,
        sample.body(), headers);

    assertRefused(response, token == null ? new String[0] : new String[] {token});
  }

  @Test
  @DisplayName("193 AC-2 GET /api/v1/status is public for the health check")
  void statusIsPublic() {
    var response = api().get("/api/v1/status", null);

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body()).isEqualTo("{\"service\":\"transports\",\"status\":\"ok\"}");
  }

  @Test
  @DisplayName("193 D12 the actuator health endpoint needs a token")
  void actuatorHealthNeedsAToken() {
    assertRefused(api().get("/actuator/health", null));
  }
}
