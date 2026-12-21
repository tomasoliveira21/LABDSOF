package pt.isep.labdsof.badges;

import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.testcontainers.rabbitmq.RabbitMQContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;
import tools.jackson.databind.json.JsonMapper;

/** Use the production bindings and credentials scoped separately to Reports and Badges. */
final class ReportBroker {
  static final RabbitMQContainer BROKER = new RabbitMQContainer(DockerImageName.parse(
      "rabbitmq:4.2.9-management-alpine@sha256:77ca2ba3621a95208918e6e331199a6c81129690bf7fc570dc61b6e64726840a")
      .asCompatibleSubstituteFor("rabbitmq"))
      .withCopyFileToContainer(MountableFile.forHostPath(Path.of("../../infra/rabbitmq/setup.sh")), "/etc/farol/setup.sh")
      .withCopyFileToContainer(MountableFile.forHostPath(Path.of("../../infra/rabbitmq/topology.json")), "/etc/farol/topology.json");

  private static final JsonMapper JSON = new JsonMapper();
  private static CachingConnectionFactory factory;

  private ReportBroker() {}

  static void setUpOnce() throws Exception {
    if (factory != null) return;
    var setup = BROKER.execInContainer("env", "RABBITMQADMIN_TARGET_HOST=localhost",
        "RABBITMQADMIN_USERNAME=" + BROKER.getAdminUsername(), "RABBITMQADMIN_PASSWORD=" + BROKER.getAdminPassword(),
        "RABBITMQ_AUTH_USERS_PASSWORD=test-only-auth-users", "RABBITMQ_EVENTS_PASSWORD=test-only-events",
        "RABBITMQ_REPORTS_PASSWORD=test-only-reports", "RABBITMQ_TRANSPORTS_PASSWORD=test-only-transports",
        "RABBITMQ_BADGES_PASSWORD=test-only-badges", "sh", "/etc/farol/setup.sh");
    if (setup.getExitCode() != 0) throw new IllegalStateException(setup.getStderr());
    factory = new CachingConnectionFactory(BROKER.getHost(), BROKER.getAmqpPort());
    factory.setUsername("reports");
    factory.setPassword("test-only-reports");
  }

  static void close() {
    if (factory != null) factory.destroy();
  }

  static void publish(UUID messageId, UUID report, String owner, UUID event, long version, boolean confirmed) {
    publish(messageId, report, owner, event, version, confirmed, "Hazard");
  }

  static void publish(UUID messageId, UUID report, String owner, UUID event, long version, boolean confirmed,
      String reportType) {
    String type = confirmed ? "ReportConfirmed" : "ReportUnconfirmed";
    var now = Instant.now().toString();
    var payload = Map.of("reportId", report.toString(), "reporterUserId", owner, "type", reportType,
        "confirmed", confirmed, confirmed ? "confirmedAt" : "revokedAt", now, "version", version);
    var envelope = Map.of("messageId", messageId.toString(), "schemaVersion", 1, "type", type, "producer", "reports",
        "occurredAt", now, "eventId", event.toString(), "actorUserId", UUID.randomUUID().toString(), "payload", payload);
    var properties = new MessageProperties();
    properties.setMessageId(messageId.toString());
    properties.setType(type);
    properties.setCorrelationId("badges-" + messageId);
    properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
    new RabbitTemplate(factory).send("farol.reports", confirmed ? "report.confirmed" : "report.unconfirmed",
        new Message(JSON.writeValueAsBytes(envelope), properties));
  }

  static void replay(Message letter) {
    var admin = new CachingConnectionFactory(BROKER.getHost(), BROKER.getAmqpPort());
    admin.setUsername(BROKER.getAdminUsername());
    admin.setPassword(BROKER.getAdminPassword());
    try {
      new RabbitTemplate(admin).send("", "badges.reports-events", letter);
    } finally {
      admin.destroy();
    }
  }
}
