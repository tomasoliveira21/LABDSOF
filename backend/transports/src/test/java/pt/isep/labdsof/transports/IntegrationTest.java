package pt.isep.labdsof.transports;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.awaitility.Awaitility.await;
import static pt.isep.labdsof.transports.Fixtures.userDeleted;
import static pt.isep.labdsof.transports.Fixtures.userDeletedPayload;
import static pt.isep.labdsof.transports.Fixtures.userStatusChanged;
import static pt.isep.labdsof.transports.Fixtures.userStatusPayload;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import pt.isep.labdsof.transports.application.LocalCopies;
import tools.jackson.databind.json.JsonMapper;

/** One Spring context on the shared containers, reused by every *IT that extends this class. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public abstract class IntegrationTest {

  protected static final Duration WAIT = Duration.ofSeconds(15);

  private static final JsonMapper LOG_JSON = JsonMapper.builder().build();

  /** The broker as its administrator, to publish what Auth &amp; Users sends. */
  private static final RabbitTemplate AUTH_USERS = Infrastructure.adminTemplate();

  @DynamicPropertySource
  static void infrastructure(DynamicPropertyRegistry registry) {
    Infrastructure.properties().forEach((key, value) -> registry.add(key, () -> value));
  }

  @LocalServerPort protected int port;
  @Autowired protected JdbcClient jdbc;
  @Autowired protected LocalCopies copies;

  protected static final Jwks JWKS = Infrastructure.JWKS;

  /** Publishes to farol.auth-users as Auth &amp; Users does, with the AMQP correlationId {@code corr-<messageId>}. */
  protected static void publishAuthUsers(String routingKey, UUID messageId, String body) {
    var properties = new MessageProperties();
    properties.setMessageId(messageId.toString());
    properties.setCorrelationId("corr-" + messageId);
    properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
    AUTH_USERS.send("farol.auth-users", routingKey, new Message(body.getBytes(UTF_8), properties));
  }

  protected long processed(UUID messageId) {
    return jdbc.sql("SELECT count(*) FROM processed_message WHERE message_id = :id").param("id", messageId)
        .query(Long.class).single();
  }

  /** Auth &amp; Users deletes the account (spec US-05 D9); returns once Transports has processed the message. */
  protected UUID deleteAccount(UUID user) {
    var messageId = UUID.randomUUID();
    publishAuthUsers("user.deleted", messageId,
        userDeleted(messageId, userDeletedPayload(user, "2027-05-08T23:14:05Z", 4)));
    await().atMost(WAIT).until(() -> processed(messageId) == 1);
    return messageId;
  }

  /** Auth &amp; Users changes the account's status (spec US-05 D9); returns once Transports has processed it. */
  protected UUID changeAccountStatus(UUID user, String status, long version) {
    var messageId = UUID.randomUUID();
    publishAuthUsers("user-status.changed", messageId,
        userStatusChanged(messageId, userStatusPayload(user, status, version)));
    await().atMost(WAIT).until(() -> processed(messageId) == 1);
    return messageId;
  }

  /** The JSON log lines written so far (other lines, such as the banner, are skipped). */
  @SuppressWarnings("unchecked")
  protected static List<Map<String, Object>> logLines(CapturedOutput output) {
    var lines = new ArrayList<Map<String, Object>>();
    for (var line : output.getOut().split("\\R")) {
      if (line.startsWith("{")) {
        try {
          lines.add(LOG_JSON.readValue(line, Map.class));
        } catch (RuntimeException e) {
          // not a complete JSON line
        }
      }
    }
    return lines;
  }
}
