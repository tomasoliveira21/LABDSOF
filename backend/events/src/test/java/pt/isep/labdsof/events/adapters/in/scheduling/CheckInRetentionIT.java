package pt.isep.labdsof.events.adapters.in.scheduling;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.transaction.annotation.Transactional;
import pt.isep.labdsof.events.IntegrationTest;
import pt.isep.labdsof.events.application.CheckInRetention;
import pt.isep.labdsof.events.application.CheckIns;
import pt.isep.labdsof.events.application.Outbox;
import pt.isep.labdsof.events.application.OutgoingEvent;
import pt.isep.labdsof.events.domain.Membership.Role;
import pt.isep.labdsof.events.domain.Membership.Status;

@Transactional
class CheckInRetentionIT extends IntegrationTest {
  private static final Instant CLOSED = Instant.parse("2025-03-15T12:00:00Z");
  private static final Instant DUE = Instant.parse("2025-04-14T12:00:00Z");
  private final UUID user = UUID.randomUUID();

  @Autowired CheckInRetention retention;
  @Autowired CheckIns checkIns;
  @Autowired Outbox outbox;

  private void runAt(Instant now) {
    new CheckInRetentionJob(retention, Clock.fixed(now, ZoneOffset.UTC)).run();
  }

  private UUID event(String status, Instant updated) {
    var id = insertEvent(status, status.equals("Suspended") ? "Published" : null, UUID.randomUUID().toString());
    jdbc.sql("UPDATE event SET updated_at = :at WHERE event_id = :id")
        .param("at", Timestamp.from(updated)).param("id", id).update();
    member(id, user, Role.RegularUser, Status.Active, 1);
    checkIns.recordOnce(id, user, CLOSED.minusSeconds(3600));
    message(id, "CheckInRecorded", false);
    return id;
  }

  private void message(UUID event, String type, boolean published) {
    var id = UUID.randomUUID();
    outbox.add(new OutgoingEvent(id, OutgoingEvent.EXCHANGE, "farol.test", type, 1, CLOSED, event,
        user.toString(), Map.of("userId", user.toString())));
    if (published) {
      jdbc.sql("UPDATE outbox SET published_at = now() WHERE message_id = :id").param("id", id).update();
    }
  }

  private void assertRows(UUID event, int attendances, int messages) {
    assertThat(jdbc.sql("SELECT count(*) FROM attendance_check_in WHERE event_id = :id")
        .param("id", event).query(Integer.class).single()).isEqualTo(attendances);
    assertThat(jdbc.sql("SELECT count(*) FROM outbox WHERE body->>'eventId' = :id AND type = 'CheckInRecorded'")
        .param("id", event.toString()).query(Integer.class).single()).isEqualTo(messages);
  }

  @Test
  @ExtendWith(OutputCaptureExtension.class)
  void expiresBothCopiesAtThirtyDaysAndOnlyOnce(CapturedOutput output) {
    var closed = event("Closed", CLOSED);
    message(closed, "CheckInRecorded", true);
    message(closed, "EventChanged", true);
    runAt(DUE.minusNanos(1000));
    assertRows(closed, 1, 2);
    runAt(DUE);
    assertRows(closed, 0, 0);
    runAt(DUE.plusSeconds(60));
    assertRows(closed, 0, 0);
    assertThat(jdbc.sql("SELECT type FROM outbox WHERE body->>'eventId' = :id")
        .param("id", closed.toString()).query(String.class).single()).isEqualTo("EventChanged");
    assertThat(copies.membership(closed, user)).isPresent();
    assertThat(logLines(output)).filteredOn(line -> "Expired venue check-ins (NFR-19)".equals(line.get("message")))
        .singleElement().satisfies(line -> assertThat(line).containsEntry("attendances", 1)
            .containsEntry("messages", 2).containsKey("correlationId").doesNotContainKeys("userId", "eventId"));
  }

  @Test
  void catchesUpAfterDowntimeWithoutTouchingOtherEvents() {
    var expired = event("Closed", CLOSED.minusSeconds(3600));
    var recent = event("Closed", CLOSED.plusSeconds(1));
    var published = event("Published", CLOSED.minusSeconds(3600));
    var suspended = event("Suspended", CLOSED.minusSeconds(3600));
    runAt(DUE);
    assertRows(expired, 0, 0);
    assertRows(recent, 1, 1);
    assertRows(published, 1, 1);
    assertRows(suspended, 1, 1);
    message(expired, "CheckInRecorded", false);
    runAt(DUE);
    assertRows(expired, 0, 0);
  }
}
