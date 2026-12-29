package pt.isep.labdsof.badges.adapters.in.messaging;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import pt.isep.labdsof.badges.application.EventAttendance;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.json.JsonMapper;

@Component
class AttendanceListener {
  static final String QUEUE = "badges.events-events";
  private static final Logger log = LoggerFactory.getLogger(AttendanceListener.class);
  private final EventAttendance attendance;
  private final DeadLetters deadLetters;
  private final JsonMapper json;

  record Envelope(String messageId, String type, Integer schemaVersion, String occurredAt, String producer,
      String eventId, String actorUserId, Payload payload) {}

  record Payload(String userId, String checkedInAt) {}

  private record CheckIn(UUID messageId, UUID userId, UUID eventId, Instant checkedInAt) {}

  AttendanceListener(EventAttendance attendance, DeadLetters deadLetters, JsonMapper json) {
    this.attendance = attendance;
    this.deadLetters = deadLetters;
    this.json = json.rebuild()
        .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, DeserializationFeature.ACCEPT_FLOAT_AS_INT)
        .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS).build();
  }

  @RabbitListener(queues = QUEUE)
  void receive(Message message) {
    try (var ignored = MDC.putCloseable("correlationId", ReportListener.correlationId(message))) {
      CheckIn scan;
      try {
        scan = read(json.readValue(message.getBody(), Envelope.class));
      } catch (JacksonException | IllegalArgumentException | DateTimeParseException invalid) {
        deadLetters.invalid(message, invalid);
        return;
      }
      if (scan == null) {
        return;
      }
      // Let database failures reach the normal broker retry and recovery policy.
      var outcome = attendance.apply(scan.messageId(), scan.userId(), scan.eventId(), scan.checkedInAt());
      log.atInfo().addKeyValue("outcome", outcome.name()).log("Event attendance badge (US-57)");
    }
  }

  private static CheckIn read(Envelope event) {
    if (event == null || !"events".equals(event.producer()) || !Integer.valueOf(1).equals(event.schemaVersion())
        || event.occurredAt() == null || event.actorUserId() == null || event.payload() == null) {
      throw new IllegalArgumentException("Invalid Events envelope");
    }
    // EventChanged shares this queue. Badge counts need no copy of event details.
    if ("EventChanged".equals(event.type())) {
      return null;
    }
    var payload = event.payload();
    if (!"CheckInRecorded".equals(event.type()) || !event.actorUserId().equals(payload.userId())
        || payload.checkedInAt() == null) {
      throw new IllegalArgumentException("Invalid attendance");
    }
    Instant.parse(event.occurredAt());
    return new CheckIn(id(event.messageId()), id(payload.userId()), id(event.eventId()),
        Instant.parse(payload.checkedInAt()));
  }

  private static UUID id(String text) {
    if (text == null) {
      throw new IllegalArgumentException("Missing identifier");
    }
    var value = UUID.fromString(text);
    if (!value.toString().equals(text)) {
      throw new IllegalArgumentException("Invalid identifier");
    }
    return value;
  }
}
