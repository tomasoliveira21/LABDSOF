package pt.isep.labdsof.authusers;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Stands in for Keycloak's token endpoint and Admin API (US-05 D25): it issues a numbered service token, records what
 * it is asked and answers as told. The JDK's own server, as {@code KeycloakKeysTest} uses, so no new dependency.
 */
public final class FakeKeycloak implements AutoCloseable {

  public static final String SECRET = "test-only-auth-users-client-secret";

  private static final String TOKEN = "/realms/farol/protocol/openid-connect/token";
  private static final String USERS = "/admin/realms/farol/users/";

  private final HttpServer server;
  private final java.util.concurrent.ExecutorService handlers =
      Executors.newCachedThreadPool(Thread.ofPlatform().daemon().factory());
  private final List<String> deletedUsers = new CopyOnWriteArrayList<>();
  private final List<String> bearers = new CopyOnWriteArrayList<>();
  private final List<String> tokenForms = new CopyOnWriteArrayList<>();
  private final AtomicInteger issued = new AtomicInteger();
  private volatile int tokenStatus;
  private volatile int userStatus;
  private volatile Duration delay;

  public FakeKeycloak() {
    try {
      server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
    server.setExecutor(handlers);
    server.createContext(TOKEN, this::token);
    server.createContext(USERS, this::user);
    reset();
    server.start();
  }

  public String uri() {
    return "http://127.0.0.1:" + server.getAddress().getPort();
  }

  /** Everything works again, and nothing was asked yet. */
  public void reset() {
    tokenStatus = 200;
    userStatus = 204;
    delay = Duration.ZERO;
    deletedUsers.clear();
    bearers.clear();
    tokenForms.clear();
  }

  public void tokenAnswers(int status) {
    tokenStatus = status;
  }

  public void usersAnswer(int status) {
    userStatus = status;
  }

  /** How long the Admin API thinks before it answers. */
  public void usersAnswerAfter(Duration wait) {
    delay = wait;
  }

  /** The ids the Admin API was asked to delete, whatever it answered. */
  public List<String> deletedUsers() {
    return List.copyOf(deletedUsers);
  }

  public List<String> bearers() {
    return List.copyOf(bearers);
  }

  public List<String> tokenForms() {
    return List.copyOf(tokenForms);
  }

  private void token(HttpExchange exchange) throws IOException {
    tokenForms.add(exchange.getRequestMethod() + " "
        + new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
    answer(exchange, tokenStatus, tokenStatus == 200
        ? "{\"access_token\":\"service-token-%d\",\"expires_in\":300,\"token_type\":\"Bearer\"}"
            .formatted(issued.incrementAndGet())
        : "{\"error\":\"invalid_client\"}");
  }

  private void user(HttpExchange exchange) throws IOException {
    deletedUsers.add(exchange.getRequestURI().getPath().substring(USERS.length()));
    bearers.add(exchange.getRequestMethod() + " " + exchange.getRequestHeaders().getFirst("Authorization"));
    try {
      Thread.sleep(delay);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
    answer(exchange, userStatus, userStatus == 204 ? "" : "{\"error\":\"as told\"}");
  }

  private static void answer(HttpExchange exchange, int status, String body) throws IOException {
    var bytes = body.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().add("Content-Type", "application/json");
    exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
    if (bytes.length > 0) {
      exchange.getResponseBody().write(bytes);
    }
    exchange.close();
  }

  @Override
  public void close() {
    server.stop(0);
    handlers.shutdownNow();
  }
}
