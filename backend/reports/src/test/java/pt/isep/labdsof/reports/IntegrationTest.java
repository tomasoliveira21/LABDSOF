package pt.isep.labdsof.reports;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.awaitility.Awaitility.await;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import pt.isep.labdsof.reports.application.LocalCopies;
import pt.isep.labdsof.reports.domain.EventState;
import pt.isep.labdsof.reports.domain.Membership;

/**
 * One Spring context on the shared containers, reused by every *IT that extends this class. Its tests send many help
 * requests and reports from one account, so the limits L-2 and L-3 are lifted here; AskForHelpIT and ReportLimitIT test
 * them with the production values in their own contexts (specs US-23 D6, US-48 D7).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = {"farol.help-requests.limit=1000000", "farol.reports.limit=1000000"})
public abstract class IntegrationTest {

  @DynamicPropertySource
  static void infrastructure(DynamicPropertyRegistry registry) {
    Infrastructure.properties().forEach((key, value) -> registry.add(key, () -> value));
  }

  @LocalServerPort protected int port;
  @Autowired protected JdbcClient jdbc;
  @Autowired protected LocalCopies copies;

  protected static final Jwks JWKS = Infrastructure.JWKS;
  protected static final Duration WAIT = Duration.ofSeconds(15);

  /** The broker as its administrator: publishes what other services send, and reads the queues no service reads yet. */
  protected final RabbitTemplate broker = Infrastructure.adminTemplate();

  /**
   * An active member of the event — and, at version 1, the published event copy that membership implies. Nobody
   * can be a member of an event Reports has never heard of: Auth &amp; Users only joins a published one (US-12),
   * and a write to an event with no copy is refused, reports since US-47 D6 and help requests since US-13 D7. A
   * test that wants another status sets it itself at a later version, which {@code upsertIfNewer} then keeps.
   *
   * <p>For the one state this does not reproduce — a membership of an event with <em>no</em> copy, which the real
   * system reaches only on a restart with an empty database — use {@link #memberOfUncopiedEvent}.
   */
  protected void member(UUID eventId, String user, Membership.Role role, UUID... teams) {
    copies.upsertIfNewer(new EventState(eventId, EventState.Status.Published, 1));
    memberOfUncopiedEvent(eventId, user, role, teams);
  }

  /**
   * An active member of an event Reports holds no copy of, so that a write to it is refused by US-47 D6 and
   * US-13 D8 rather than by the membership. Only the tests of that refusal want this; everything else wants
   * {@link #member}.
   */
  protected void memberOfUncopiedEvent(UUID eventId, String user, Membership.Role role, UUID... teams) {
    copies.upsertIfNewer(new Membership(eventId, user, role, Membership.Status.Active, Set.of(teams), 1));
  }

  protected void publish(String exchange, String routingKey, UUID messageId, String body) {
    var properties = new MessageProperties();
    properties.setMessageId(messageId.toString());
    properties.setCorrelationId("corr-" + messageId);
    properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
    broker.send(exchange, routingKey, new Message(body.getBytes(UTF_8), properties));
  }

  /** A UserDeleted as Auth & Users sends it (spec US-05 D9): the user is the actor. */
  protected void publishDeletion(UUID messageId, String user, Instant at) {
    publish("farol.auth-users", "user.deleted", messageId, """
        {"messageId":"%s","type":"UserDeleted","schemaVersion":1,"occurredAt":"%s","producer":"auth-users",
         "eventId":null,"actorUserId":"%s","payload":{"userId":"%s","deletedAt":"%s","version":4}}
        """.formatted(messageId, at, user, user, at));
  }

  /** Auth & Users deletes the account; returns once Reports has processed the message. */
  protected UUID deleteAccount(String user, Instant at) {
    var messageId = UUID.randomUUID();
    publishDeletion(messageId, user, at);
    await().atMost(WAIT).until(() -> processed(messageId) == 1);
    return messageId;
  }

  protected long processed(UUID messageId) {
    return jdbc.sql("SELECT count(*) FROM processed_message WHERE message_id = :id").param("id", messageId)
        .query(Long.class).single();
  }

  protected HttpResponse<String> get(String path, String token) throws Exception {
    return send(builder(path, token).GET());
  }

  protected HttpResponse<String> post(String path, String token, String json) throws Exception {
    return send(builder(path, token).header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(json)));
  }

  protected HttpResponse<String> patch(String path, String token, String json) throws Exception {
    return send(builder(path, token).header("Content-Type", "application/json")
        .method("PATCH", HttpRequest.BodyPublishers.ofString(json)));
  }

  protected static String submitBody(UUID clientRequestId, String description) {
    return """
        {"clientRequestId":"%s","location":{"mapVersion":3,"x":0.42,"y":0.77},"description":"%s"}
        """.formatted(clientRequestId, description);
  }

  private HttpRequest.Builder builder(String path, String token) {
    var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
        .timeout(Duration.ofSeconds(10));
    return token == null ? builder : builder.header("Authorization", "Bearer " + token);
  }

  private static HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
    try (var client = HttpClient.newHttpClient()) {
      return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
  }
}
