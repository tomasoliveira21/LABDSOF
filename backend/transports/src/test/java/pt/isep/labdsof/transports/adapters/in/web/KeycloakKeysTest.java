package pt.isep.labdsof.transports.adapters.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration;
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.servlet.OAuth2ResourceServerAutoConfiguration;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

/**
 * NFR-11 (guide J1, architecture.md §9.1): the Keycloak keys are fetched with a connect timeout of 2 s, a response
 * timeout of 3 s and no retry, and kept once fetched. The decoder is the one Boot builds for the API, with
 * {@link KeycloakKeys} applied; a local HTTP server stands in for Keycloak's certs endpoint and counts the requests.
 */
class KeycloakKeysTest {

  private static final RSAKey KEY = generate();
  private static final byte[] JWKS = new JWKSet(KEY.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);

  private final WebApplicationContextRunner contexts = new WebApplicationContextRunner()
      .withConfiguration(AutoConfigurations.of(ServletWebSecurityAutoConfiguration.class,
          OAuth2ResourceServerAutoConfiguration.class))
      .withUserConfiguration(KeycloakKeys.class);
  private final AtomicInteger requests = new AtomicInteger();
  private final ExecutorService handlers = Executors.newCachedThreadPool();
  private final CountDownLatch finished = new CountDownLatch(1);
  private HttpServer server;

  @AfterEach
  void stop() {
    finished.countDown();
    if (server != null) {
      server.stop(0);
    }
    handlers.shutdownNow();
  }

  @Test
  @DisplayName("283 NFR-11 a key response slower than 3 s is given up after 3 s and the token is refused, with no retry")
  void slowResponseIsGivenUpAfterThreeSeconds() {
    var uri = serve(exchange -> {
      requests.incrementAndGet();
      if (waitedFor(Duration.ofSeconds(6))) {
        sendKeys(exchange);
      }
    });
    var token = token();

    decoder(uri, decoder -> {
      var start = System.nanoTime();
      assertThatThrownBy(() -> decoder.decode(token)).isInstanceOf(JwtException.class);
      var waited = Duration.ofNanos(System.nanoTime() - start);

      assertThat(waited).isBetween(Duration.ofMillis(2_900), Duration.ofMillis(4_500));
      assertThat(requests).hasValue(1);
    });
  }

  @Test
  @DisplayName("283 NFR-11 the connection to Keycloak is given up after 2 s")
  void connectionIsGivenUpAfterTwoSeconds() {
    assertThat(KeycloakKeys.httpClient().connectTimeout()).contains(Duration.ofSeconds(2));
  }

  @Test
  @DisplayName("283 NFR-11 a 503 from Keycloak refuses the token, with one request and no retry")
  void unavailableKeycloakIsAskedOnce() {
    var uri = serve(exchange -> {
      requests.incrementAndGet();
      exchange.sendResponseHeaders(503, -1);
      exchange.close();
    });
    var token = token();

    decoder(uri, decoder -> {
      assertThatThrownBy(() -> decoder.decode(token)).isInstanceOf(JwtException.class);
      assertThat(requests).hasValue(1);
    });
  }

  @Test
  @DisplayName("283 NFR-11 a connection Keycloak drops after 2.5 s refuses the token within 3 s: the JDK's one resend "
      + "of the GET stays inside the response timeout (D3)")
  void droppedConnectionStaysInsideTheResponseTimeout() {
    var uri = serve(exchange -> {
      requests.incrementAndGet();
      if (waitedFor(Duration.ofMillis(2_500))) {
        exchange.close();
      }
    });
    var token = token();

    decoder(uri, decoder -> {
      var start = System.nanoTime();
      assertThatThrownBy(() -> decoder.decode(token)).isInstanceOf(JwtException.class);
      var waited = Duration.ofNanos(System.nanoTime() - start);

      assertThat(waited).isLessThan(Duration.ofMillis(3_500));
      assertThat(requests.get()).isBetween(1, 2);
    });
  }

  @Test
  @DisplayName("283 NFR-11 the keys are fetched once and kept: a second token needs no request")
  void keysAreKept() {
    var uri = serve(exchange -> {
      requests.incrementAndGet();
      sendKeys(exchange);
    });

    decoder(uri, decoder -> {
      assertThat(decoder.decode(token()).getSubject()).isEqualTo("subject");
      assertThat(decoder.decode(token()).getSubject()).isEqualTo("subject");
      assertThat(requests).hasValue(1);
    });
  }

  private void decoder(String jwksUri, ThrowingDecoderTest test) {
    contexts.withPropertyValues("spring.security.oauth2.resourceserver.jwt.jwk-set-uri=" + jwksUri)
        .run(context -> test.accept(context.getBean(JwtDecoder.class)));
  }

  private String serve(HttpHandler handler) {
    try {
      server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
    server.setExecutor(handlers);
    server.createContext("/certs", handler);
    server.start();
    return "http://127.0.0.1:" + server.getAddress().getPort() + "/certs";
  }

  private static void sendKeys(com.sun.net.httpserver.HttpExchange exchange) throws IOException {
    exchange.getResponseHeaders().add("Content-Type", "application/json");
    exchange.sendResponseHeaders(200, JWKS.length);
    try (var out = exchange.getResponseBody()) {
      out.write(JWKS);
    }
  }

  private static String token() {
    var now = Instant.now();
    var claims = new JWTClaimsSet.Builder().subject("subject").issueTime(Date.from(now))
        .expirationTime(Date.from(now.plusSeconds(300))).build();
    try {
      var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(KEY.getKeyID()).build(), claims);
      jwt.sign(new RSASSASigner(KEY));
      return jwt.serialize();
    } catch (JOSEException e) {
      throw new IllegalStateException(e);
    }
  }

  private static RSAKey generate() {
    try {
      return new RSAKeyGenerator(2048).keyID("keycloak-key").generate();
    } catch (JOSEException e) {
      throw new IllegalStateException(e);
    }
  }

  /** Keycloak taking its time: true once the duration has passed, false if the test finished first. */
  private boolean waitedFor(Duration duration) {
    try {
      return !finished.await(duration.toMillis(), TimeUnit.MILLISECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return false;
    }
  }

  @FunctionalInterface
  private interface ThrowingDecoderTest {
    void accept(JwtDecoder decoder) throws Exception;
  }
}
