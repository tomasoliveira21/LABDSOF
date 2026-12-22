package pt.isep.labdsof.authusers.adapters.in.web;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import pt.isep.labdsof.authusers.application.Identity;
import pt.isep.labdsof.authusers.domain.TermsAcceptance;

/** Reads the caller's {@link Identity} from the validated access token (spec D4, D5, D6). */
final class TokenIdentity {

  private static final Logger log = LoggerFactory.getLogger(TokenIdentity.class);
  private static final String TERMS_VERSION = "farol_terms_version";
  private static final String TERMS_ACCEPTED_AT = "farol_terms_accepted_at";
  private static final long CLOCK_SKEW_SECONDS = 300;

  private TokenIdentity() {}

  /** The {@code sub} is already known to be a canonical UUID: {@link SubjectValidator} runs on every token. */
  static Identity of(Jwt jwt) {
    return identity(jwt, null);
  }

  /** As {@link #of(Jwt)}, plus the terms claims (US-03 D7); a refused claim means no terms and one WARN. */
  static Identity withTerms(Jwt jwt, Instant now) {
    return identity(jwt, terms(jwt, now));
  }

  /** Every path but status and the contract needs an authenticated JWT, so any other principal is a bug (500). */
  static Identity current() {
    return of(currentToken());
  }

  /** As {@link #current()}, with the terms claims; only {@code GET /me} records them. */
  static Identity currentWithTerms(Instant now) {
    return withTerms(currentToken(), now);
  }

  private static Jwt currentToken() {
    return ((JwtAuthenticationToken) SecurityContextHolder.getContext().getAuthentication()).getToken();
  }

  private static Identity identity(Jwt jwt, TermsAcceptance terms) {
    var claims = jwt.getClaims();
    // Only a JSON boolean counts: the string "true" must not grant the bootstrap role (spec T4)
    Boolean emailVerified = claims.get("email_verified") instanceof Boolean verified ? verified : null;
    return new Identity(UUID.fromString(jwt.getSubject()), text(claims, "email"), emailVerified, text(claims, "name"),
        terms, jwt.getIssuedAt(), authenticatedAt(claims));
  }

  /** {@code auth_time}, in seconds as OpenID Connect defines it; anything else is a login of unknown age. */
  private static Instant authenticatedAt(Map<String, Object> claims) {
    return claims.get("auth_time") instanceof Number seconds ? Instant.ofEpochSecond(seconds.longValue()) : null;
  }

  /** Both claims valid, or none: anything else is no terms, and one WARN that names the claim, never its value. */
  private static TermsAcceptance terms(Jwt jwt, Instant now) {
    var claims = jwt.getClaims();
    var version = claims.get(TERMS_VERSION);
    var seconds = claims.get(TERMS_ACCEPTED_AT);
    if (version == null && seconds == null) {
      return null;
    }
    if (version == null) {
      return refuse(jwt, TERMS_VERSION);
    }
    if (seconds == null) {
      return refuse(jwt, TERMS_ACCEPTED_AT);
    }
    if (!(version instanceof String text) || !TermsAcceptance.isValidVersion(text)) {
      return refuse(jwt, TERMS_VERSION);
    }
    if (!(seconds instanceof Long || seconds instanceof Integer)) {
      return refuse(jwt, TERMS_ACCEPTED_AT);
    }
    long epochSecond = ((Number) seconds).longValue();
    if (epochSecond <= 0 || epochSecond > now.getEpochSecond() + CLOCK_SKEW_SECONDS) {
      return refuse(jwt, TERMS_ACCEPTED_AT);
    }
    return new TermsAcceptance(text, Instant.ofEpochSecond(epochSecond));
  }

  private static TermsAcceptance refuse(Jwt jwt, String claim) {
    log.atWarn().addKeyValue("userId", jwt.getSubject()).log("Refused the terms claim {} (US-03 D7)", claim);
    return null;
  }

  private static String text(Map<String, Object> claims, String name) {
    return claims.get(name) instanceof String value ? value : null;
  }
}
