package pt.isep.labdsof.badges.adapters.in.messaging;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.amqp.core.Message;
import pt.isep.labdsof.badges.application.EventAttendance;
import tools.jackson.databind.json.JsonMapper;

class AttendanceListenerTest {
  private static final UUID ID = UUID.randomUUID();
  private static final UUID EVENT = UUID.randomUUID();
  private static final UUID USER = UUID.randomUUID();
  private static final Instant AT = Instant.parse("2027-05-01T22:30:00Z");
  private static final String VALID = """
      {"messageId":"%s","type":"CheckInRecorded","schemaVersion":1,"occurredAt":"%s","producer":"events",
       "eventId":"%s","actorUserId":"%s","payload":{"userId":"%s","checkedInAt":"%s","futureField":true}}
      """.formatted(ID, AT, EVENT, USER, USER, AT);

  private final EventAttendance attendance = mock(EventAttendance.class);
  private final DeadLetters letters = mock(DeadLetters.class);
  private final AttendanceListener listener = new AttendanceListener(attendance, letters, new JsonMapper());

  private static Message message(String body) {
    return new Message(body.getBytes(StandardCharsets.UTF_8));
  }

  @ParameterizedTest
  @ValueSource(strings = {"messageId", "producer", "type", "schemaVersion", "occurredAt", "eventId",
      "actorUserId", "payload", "userId", "checkedInAt"})
  void missingFieldsAreRejected(String field) {
    refused(VALID.replace("\"" + field + "\"", "\"missing\""));
  }

  @Test
  void invalidValues() {
    refused("null");
    refused("not json");
    refused(VALID.replace("events", "reports"));
    refused(VALID.replace("Version\":1", "Version\":1.2"));
    refused(VALID.replace(AT.toString(), "not a timestamp"));
    refused(VALID.replace(USER.toString(), "1-1-1-1-1"));
    refused(VALID.replace(EVENT.toString(), "no event"));
    refused(VALID.replace("CheckInRecorded", "ReportConfirmed"));
  }

  private void refused(String body) {
    var delivery = message(body);
    listener.receive(delivery);
    verify(letters).invalid(eq(delivery), any());
    verifyNoInteractions(attendance);
  }

  @Test
  void eventDetailsHaveNoEffect() {
    listener.receive(message(VALID.replace("CheckInRecorded", "EventChanged")));
    verifyNoInteractions(attendance, letters);
  }

  @Test
  void validReplayUsesTheBodyAndStorageFailuresReachTheRetryPolicy() {
    when(attendance.apply(ID, USER, EVENT, AT)).thenThrow(new IllegalStateException("storage unavailable"));
    assertThatThrownBy(() -> listener.receive(message(VALID))).isInstanceOf(IllegalStateException.class);
    verifyNoInteractions(letters);
  }
}
