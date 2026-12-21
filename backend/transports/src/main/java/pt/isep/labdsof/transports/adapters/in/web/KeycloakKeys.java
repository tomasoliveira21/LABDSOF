package pt.isep.labdsof.transports.adapters.in.web;

import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.servlet.JwkSetUriJwtDecoderBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestTemplate;

/**
 * NFR-11 (guide J1, architecture.md §9.1, confirmed on 26 October 2026): the Keycloak keys are fetched with a connect
 * timeout of 2 s, a response timeout of 3 s and no retry, so a slow Keycloak holds a request for at most 5 s; Spring
 * Security's own client waits 30 s for each. Boot's JwtDecoder applies this customizer and keeps Spring Security's
 * cache of the keys (spec #283 D2). The JDK client sends the GET once more when Keycloak closes the connection before
 * answering, inside the same 3 s (D3).
 */
@Configuration(proxyBeanMethods = false)
class KeycloakKeys {

  private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);
  private static final Duration RESPONSE_TIMEOUT = Duration.ofSeconds(3);

  @Bean
  JwkSetUriJwtDecoderBuilderCustomizer keycloakKeyTimeouts() {
    var requests = new JdkClientHttpRequestFactory(httpClient());
    requests.setReadTimeout(RESPONSE_TIMEOUT);
    return builder -> builder.restOperations(new RestTemplate(requests));
  }

  static HttpClient httpClient() {
    return HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).version(HttpClient.Version.HTTP_1_1).build();
  }
}
