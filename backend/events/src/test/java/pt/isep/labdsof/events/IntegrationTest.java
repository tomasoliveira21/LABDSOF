package pt.isep.labdsof.events;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
import pt.isep.labdsof.events.application.LocalCopies;
import pt.isep.labdsof.events.domain.Membership;
import tools.jackson.databind.json.JsonMapper;

/** One Spring context on the shared containers, reused by every *IT that extends this class. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public abstract class IntegrationTest {

  private static final JsonMapper LOG_JSON = JsonMapper.builder().build();

  /** Stands in for the volume of the deployment (US-19 D9): one directory for the whole context. */
  protected static final Path MAP_DIRECTORY = tempDirectory();

  @DynamicPropertySource
  static void infrastructure(DynamicPropertyRegistry registry) {
    Infrastructure.properties().forEach((key, value) -> registry.add(key, () -> value));
    registry.add("farol.map.directory", MAP_DIRECTORY::toString);
  }

  private static Path tempDirectory() {
    try {
      return Files.createTempDirectory("farol-maps");
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  @LocalServerPort protected int port;
  @Autowired protected JdbcClient jdbc;
  @Autowired protected LocalCopies copies;

  protected static final Jwks JWKS = Infrastructure.JWKS;
  protected static final Duration WAIT = Duration.ofSeconds(15);

  /** The broker as its administrator, to publish what Auth &amp; Users sends. */
  private static final RabbitTemplate AUTH_USERS = Infrastructure.adminTemplate();

  /** An envelope of Auth &amp; Users (API outline 7.1) with a null eventId, as UserStatusChanged and UserDeleted. */
  protected static String authUsersEnvelope(UUID messageId, String type, UUID actor, String payload) {
    return """
        {"messageId":"%s","type":"%s","schemaVersion":1,"occurredAt":"2027-05-08T23:14:05Z",
         "producer":"auth-users","eventId":null,"actorUserId":"%s","payload":%s}
        """.formatted(messageId, type, actor, payload);
  }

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

  /** Auth &amp; Users deletes the account (spec US-05 D9); returns once Events has processed the message. */
  protected UUID deleteAccount(UUID user) {
    var messageId = UUID.randomUUID();
    publishAuthUsers("user.deleted", messageId, authUsersEnvelope(messageId, "UserDeleted", user,
        "{\"userId\":\"%s\",\"deletedAt\":\"2027-05-08T23:14:05Z\",\"version\":4}".formatted(user)));
    await().atMost(WAIT).until(() -> processed(messageId) == 1);
    return messageId;
  }

  /** Auth &amp; Users changes the account's status (spec US-05 D9); returns once Events has processed it. */
  protected UUID changeAccountStatus(UUID user, String status, long version) {
    var messageId = UUID.randomUUID();
    publishAuthUsers("user-status.changed", messageId, authUsersEnvelope(messageId, "UserStatusChanged", user,
        "{\"userId\":\"%s\",\"status\":\"%s\",\"version\":%d}".formatted(user, status, version)));
    await().atMost(WAIT).until(() -> processed(messageId) == 1);
    return messageId;
  }

  protected void member(UUID eventId, UUID userId, Membership.Role role, Membership.Status status, long version) {
    member(eventId, userId, role, status, version, Set.of());
  }

  /** A member who is in teams, which is what the permissions of a team grant them (US-19 D6). */
  protected void member(UUID eventId, UUID userId, Membership.Role role, Membership.Status status, long version,
      Set<UUID> teamIds) {
    copies.upsertIfNewer(new Membership(eventId, userId, role, status, teamIds, version));
  }

  /** Inserts an event with fixed fields; the caller supplies the status and what the checks tie to it. */
  protected UUID insertEvent(String status, String previousStatus, String joinCode) {
    var id = UUID.randomUUID();
    jdbc.sql("""
        INSERT INTO event (event_id, name, organiser_name, start_date, end_date, description, status,
                           previous_status, join_code, version, created_at, created_by, updated_at, updated_by)
        VALUES (:id, 'Queima das Fitas 2027', 'FAP', DATE '2027-05-02', DATE '2027-05-09', 'Semana academica',
                :status, :previous, :code, 1, now(), :by, now(), :by)
        """)
        .param("id", id).param("status", status).param("previous", previousStatus).param("code", joinCode)
        .param("by", UUID.randomUUID()).update();
    return id;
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
