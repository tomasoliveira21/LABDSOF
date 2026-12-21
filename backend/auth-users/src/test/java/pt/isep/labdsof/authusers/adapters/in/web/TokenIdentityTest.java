package pt.isep.labdsof.authusers.adapters.in.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import pt.isep.labdsof.authusers.domain.TermsAcceptance;

@ExtendWith(OutputCaptureExtension.class)
class TokenIdentityTest {

  private static final Instant NOW = Instant.parse("2026-12-16T10:00:00Z");
  private static final String VERSION = "farol_terms_version";
  private static final String ACCEPTED_AT = "farol_terms_accepted_at";

  private static final UUID USER = UUID.fromString("11111111-2222-3333-4444-555555555555");

  @AfterEach
  void clearContext() {
    SecurityContextHolder.clearContext();
  }

  private static Jwt.Builder token() {
    return Jwt.withTokenValue("token-value").header("alg", "RS256").subject(USER.toString())
        .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60));
  }

  private static Stream<Arguments> verifiedValues() {
    return Stream.of(Arguments.of(true, true), Arguments.of(false, false), Arguments.of("true", null),
        Arguments.of(1, null));
  }

  @Test
  @DisplayName("191 D4 the identity takes the sub as user id and the email, email_verified and name claims")
  void identityComesFromTheClaims() {
    var identity = TokenIdentity.of(token().claim("email", "ana@farol.test").claim("email_verified", true)
        .claim("name", "Ana Silva").build());

    assertThat(identity.userId()).isEqualTo(USER);
    assertThat(identity.email()).isEqualTo("ana@farol.test");
    assertThat(identity.emailVerified()).isTrue();
    assertThat(identity.name()).isEqualTo("Ana Silva");
  }

  @Test
  @DisplayName("US-04 D4 the token's iat reaches the identity, and a token without iat gives null")
  void theIatReachesTheIdentity() {
    var at = Instant.parse("2026-12-18T09:30:00Z");

    assertThat(TokenIdentity.of(token().issuedAt(at).build()).issuedAt()).isEqualTo(at);
    assertThat(TokenIdentity.of(token().claims(claims -> claims.remove("iat")).build()).issuedAt()).isNull();
  }

  @Test
  @DisplayName("US-05 AC-6 auth_time says when the user logged in, and anything but a number is a login of unknown age")
  void theAuthTimeReachesTheIdentity() {
    var at = Instant.parse("2026-12-18T09:30:00Z");

    assertThat(TokenIdentity.of(token().claim("auth_time", at.getEpochSecond()).build()).authenticatedAt())
        .isEqualTo(at);
    assertThat(TokenIdentity.of(token().claim("auth_time", at.toString()).build()).authenticatedAt()).isNull();
    assertThat(TokenIdentity.of(token().build()).authenticatedAt()).isNull();
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @MethodSource("verifiedValues")
  @DisplayName("191 AC-6 only a JSON boolean true or false counts as email_verified")
  void onlyABooleanCounts(Object claim, Boolean expected) {
    assertThat(TokenIdentity.of(token().claim("email_verified", claim).build()).emailVerified())
        .isEqualTo(expected);
  }

  @Test
  @DisplayName("191 AC-6 only a JSON boolean true or false counts as email_verified")
  void absentEmailVerifiedIsUnknown() {
    assertThat(TokenIdentity.of(token().claim("email", "ana@farol.test").build()).emailVerified()).isNull();
  }

  @Test
  @DisplayName("191 AC-5 an email or name claim that is not text is read as missing")
  void claimsThatAreNotTextAreMissing() {
    var identity = TokenIdentity.of(token().claim("email", 42).claim("name", true).build());

    assertThat(identity.email()).isNull();
    assertThat(identity.name()).isNull();
    var absent = TokenIdentity.of(token().claim("other", "x").build());
    assertThat(absent.email()).isNull();
    assertThat(absent.name()).isNull();
  }

  @Test
  @DisplayName("191 D4 the current identity is read from the authenticated token")
  void currentIdentityComesFromTheSecurityContext() {
    var jwt = token().claim("email", "ana@farol.test").build();
    SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));

    var identity = TokenIdentity.current();

    assertThat(identity.userId()).isEqualTo(USER);
    assertThat(identity.email()).isEqualTo("ana@farol.test");
  }

  private static Stream<Arguments> malformedTerms() {
    long ok = 1797379200L;
    long future = NOW.getEpochSecond() + 301;
    return Stream.of(
        Arguments.of("only the version", "2026-12-16", null, ACCEPTED_AT, null),
        Arguments.of("only the time", null, ok, VERSION, null),
        Arguments.of("empty version", "", ok, VERSION, null),
        Arguments.of("33 character version", "a".repeat(33), ok, VERSION, "a".repeat(33)),
        Arguments.of("version with a space", "2026 12", ok, VERSION, "2026 12"),
        Arguments.of("version that is a number", 2026, ok, VERSION, null),
        Arguments.of("time as a string", "2026-12-16", "1797379200", ACCEPTED_AT, "1797379200"),
        Arguments.of("fractional time", "2026-12-16", 1797379200.25, ACCEPTED_AT, "1797379200.25"),
        Arguments.of("zero time", "2026-12-16", 0L, ACCEPTED_AT, null),
        Arguments.of("negative time", "2026-12-16", -1L, ACCEPTED_AT, null),
        Arguments.of("time past the skew", "2026-12-16", future, ACCEPTED_AT, String.valueOf(future)));
  }

  @Test
  @DisplayName("US-03 AC-1 both claims make the terms")
  void bothClaimsMakeTheTerms(CapturedOutput output) {
    var terms = TokenIdentity.withTerms(
        token().claim(VERSION, "2026-12-16").claim(ACCEPTED_AT, 1797379200L).build(), NOW).terms();

    assertThat(terms).isEqualTo(new TermsAcceptance("2026-12-16", Instant.ofEpochSecond(1797379200L)));
    var integer = TokenIdentity.withTerms(
        token().claim(VERSION, "2026-12-16").claim(ACCEPTED_AT, 1797379200).build(), NOW).terms();
    assertThat(integer).isEqualTo(terms);
    var limit = TokenIdentity.withTerms(
        token().claim(VERSION, "2026-12-16").claim(ACCEPTED_AT, NOW.getEpochSecond() + 300).build(), NOW).terms();
    assertThat(limit.acceptedAt()).isEqualTo(NOW.plusSeconds(300));
    assertThat(output.getAll()).doesNotContain("WARN");
  }

  @Test
  @DisplayName("US-03 D7 a token without terms claims has no terms and logs nothing")
  void noClaimsNoTermsNoLog(CapturedOutput output) {
    assertThat(TokenIdentity.withTerms(token().claim("email", "ana@farol.test").build(), NOW).terms()).isNull();
    assertThat(output.getAll()).doesNotContain("WARN").doesNotContain("terms claim");
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @MethodSource("malformedTerms")
  @DisplayName("US-03 AC-4 malformed terms claims are no terms and log a warning naming the claim")
  void malformedTermsAreRefused(String label, Object version, Object seconds, String refused,
      String leaked, CapturedOutput output) {
    var builder = token();
    if (version != null) {
      builder.claim(VERSION, version);
    }
    if (seconds != null) {
      builder.claim(ACCEPTED_AT, seconds);
    }

    assertThat(TokenIdentity.withTerms(builder.build(), NOW).terms()).isNull();

    var warnings = output.getAll().lines().filter(line -> line.contains("WARN")).toList();
    assertThat(warnings).hasSize(1);
    assertThat(warnings.get(0)).contains("Refused the terms claim " + refused);
    if (leaked != null) {
      assertThat(warnings.get(0)).doesNotContain(leaked);
    }
  }

  @Test
  @DisplayName("US-03 D7 of(Jwt) reads no terms")
  void ofReadsNoTerms() {
    var jwt = token().claim(VERSION, "2026-12-16").claim(ACCEPTED_AT, 1797379200L).build();

    assertThat(TokenIdentity.of(jwt).terms()).isNull();
  }

  @Test
  @DisplayName("US-03 D7 the current identity with terms is read from the authenticated token")
  void currentWithTermsComesFromTheSecurityContext() {
    var jwt = token().claim("email", "ana@farol.test").claim(VERSION, "2026-12-16").claim(ACCEPTED_AT, 1797379200L)
        .build();
    SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));

    var identity = TokenIdentity.currentWithTerms(NOW);

    assertThat(identity.email()).isEqualTo("ana@farol.test");
    assertThat(identity.terms().version()).isEqualTo("2026-12-16");
    assertThat(TokenIdentity.current().terms()).isNull();
  }
}
