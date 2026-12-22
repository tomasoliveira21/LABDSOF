package pt.isep.labdsof.authusers.adapters.out.identity;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import pt.isep.labdsof.authusers.application.IdentityProviderUsers;

/**
 * Deletes a user through Keycloak's Admin API (US-05 D25), as the service account of the client
 * {@code farol-auth-users}, which holds {@code manage-users} (ADR-006). Each call waits 2 s for the connection and 3 s
 * for the answer and is not repeated, as the fetch of the keys (NFR-11): the caller tries again later.
 *
 * <p>Keycloak refusing the service account does not heal by itself, so it is an ERROR. The access token carries the
 * roles, so the one kept is dropped then: the first attempt after the fix asks for a new one.
 */
@Component
class KeycloakUsers implements IdentityProviderUsers {

  private static final Logger log = LoggerFactory.getLogger(KeycloakUsers.class);

  private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);
  private static final Duration RESPONSE_TIMEOUT = Duration.ofSeconds(3);
  /** A token is replaced this long before it expires, so none expires on its way. */
  private static final Duration TOKEN_MARGIN = Duration.ofSeconds(30);
  private static final String CLIENT_ID = "farol-auth-users";

  private record AccessToken(String value, Instant replaceAt) {}

  private record TokenResponse(@JsonProperty("access_token") String accessToken,
      @JsonProperty("expires_in") long expiresIn) {}

  /** An answer of Keycloak that ends the attempt; the message names the call and the status only. */
  private static final class Refused extends RestClientException {
    Refused(String call, HttpStatusCode status) {
      super(call + " answered " + status.value());
    }
  }

  private final RestClient keycloak;
  private final String clientSecret;
  private final Clock clock;
  private volatile AccessToken token;

  KeycloakUsers(@Value("${farol.keycloak.uri}") String uri,
      @Value("${farol.keycloak.client-secret}") String clientSecret, Clock clock) {
    var requests = new JdkClientHttpRequestFactory(
        HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).version(HttpClient.Version.HTTP_1_1).build());
    requests.setReadTimeout(RESPONSE_TIMEOUT);
    this.keycloak = RestClient.builder().baseUrl(uri).requestFactory(requests).build();
    this.clientSecret = clientSecret;
    this.clock = clock;
  }

  @Override
  public Result delete(UUID userId) {
    try {
      var bearer = accessToken();
      var status = keycloak.delete().uri("/admin/realms/farol/users/{id}", userId)
          .headers(headers -> headers.setBearerAuth(bearer))
          .exchange((request, response) -> response.getStatusCode());
      if (status.is2xxSuccessful()) {
        return new Deleted();
      }
      if (status.value() == 404) {
        return new AlreadyGone();
      }
      throw refused("The Admin API", status, status.value() == 401 || status.value() == 403);
    } catch (Refused e) {
      return new Unavailable(e.getMessage());
    } catch (RestClientException e) {
      return new Unavailable(NestedExceptionUtils.getMostSpecificCause(e).getClass().getSimpleName());
    }
  }

  private String accessToken() {
    var kept = token;
    if (kept != null && clock.instant().isBefore(kept.replaceAt())) {
      return kept.value();
    }
    var form = new LinkedMultiValueMap<String, String>();
    form.add("grant_type", "client_credentials");
    form.add("client_id", CLIENT_ID);
    form.add("client_secret", clientSecret);
    var asked = clock.instant();
    var fresh = keycloak.post().uri("/realms/farol/protocol/openid-connect/token")
        .contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form)
        .exchange((request, response) -> {
          var status = response.getStatusCode();
          if (!status.is2xxSuccessful()) {
            throw refused("The token endpoint", status, status.is4xxClientError());
          }
          return response.bodyTo(TokenResponse.class);
        });
    token = new AccessToken(fresh.accessToken(), asked.plusSeconds(fresh.expiresIn()).minus(TOKEN_MARGIN));
    return fresh.accessToken();
  }

  /** Never the body of the answer, the token or the secret. */
  private Refused refused(String call, HttpStatusCode status, boolean misconfigured) {
    if (misconfigured) {
      token = null;
      log.atError()
          .addKeyValue("call", call)
          .addKeyValue("status", status.value())
          .log("Keycloak refuses the service account of Auth & Users, so no account can be deleted: check "
              + "FAROL_AUTH_USERS_CLIENT_SECRET and the role manage-users of the client farol-auth-users (US-05)");
    }
    return new Refused(call, status);
  }
}
