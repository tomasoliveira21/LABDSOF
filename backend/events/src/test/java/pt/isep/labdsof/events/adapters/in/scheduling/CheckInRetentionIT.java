package pt.isep.labdsof.events.adapters.in.scheduling;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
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
  private static final LocalDate END = LocalDate.parse("2025-03-15");
  private static final Instant DURING = Instant.parse("2025-03-15T12:00:00Z");
  /** Midnight in Lisbon after the March clock change: 15 April, day 31, starts. */
  private static final Instant DUE = Instant.parse("2025-04-14T23:00:00Z");
  private final UUID user = UUID.randomUUID();

  @Autowired CheckInRetention retention;
  @Autowired CheckIns checkIns;
  @Autowired Outbox outbox;

  private void runAt(Instant now) {
    new CheckInRetentionJob(retention, Clock.fixed(now, ZoneOffset.UTC)).run();
  }

  /** An event with a check-in at {@code at}; its last change is today's, so no closure is 30 days old. */
  private UUID event(String status, LocalDate end, Instant at) {
    var id = insertEvent(status, status.equals("Suspended") ? "Published" : null, UUID.randomUUID().toString());
    jdbc.sql("UPDATE event SET start_date = :end, end_date = :end WHERE event_id = :id")
        .param("end", end).param("id", id).update();
    member(id, user, Role.RegularUser, Status.Active, 1);
    checkIns.recordOnce(id, user, at);
    message(id, "CheckInRecorded", false, at);
    return id;
  }

  private void message(UUID event, String type, boolean published, Instant at) {
    var id = UUID.randomUUID();
    outbox.add(new OutgoingEvent(id, OutgoingEvent.EXCHANGE, "farol.test", type, 1, at, event,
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
  @DisplayName("346 AC-4 check-ins stay through day 30 after the end date and go once on day 31")
  void expiresBothCopiesAfterThirtyDaysAndOnlyOnce(CapturedOutput output) {
    var ended = event("Closed", END, DURING);
    message(ended, "CheckInRecorded", true, DURING);
    message(ended, "EventChanged", true, DURING);
    runAt(DUE.minusNanos(1000));
    assertRows(ended, 1, 2);
    runAt(DUE);
    assertRows(ended, 0, 0);
    runAt(DUE.plusSeconds(60));
    assertRows(ended, 0, 0);
    assertThat(jdbc.sql("SELECT type FROM outbox WHERE body->>'eventId' = :id")
        .param("id", ended.toString()).query(String.class).single()).isEqualTo("EventChanged");
    assertThat(copies.membership(ended, user)).isPresent();
    assertThat(logLines(output)).filteredOn(line -> "Expired venue check-ins (NFR-19)".equals(line.get("message")))
        .singleElement().satisfies(line -> assertThat(line).containsEntry("attendances", 1)
            .containsEntry("messages", 2).containsKey("correlationId").doesNotContainKeys("userId", "eventId"));
    // A leftover message expires on its own
    message(ended, "CheckInRecorded", false, DURING);
    runAt(DUE);
    assertRows(ended, 0, 0);
  }

  @Test
  @DisplayName("346 AC-4 an event that was never closed follows its end date")
  void theEndDateDecides() {
    var closed = event("Closed", END, DURING);
    var published = event("Published", END, DURING);
    var suspended = event("Suspended", END.minusDays(40), DURING.minusSeconds(86_400 * 40));
    var recent = event("Closed", END.plusDays(1), DURING);
    // Its end date was brought forward after the check-in, which keeps its own 30 days
    var broughtForward = event("Published", END, DURING.plusSeconds(86_400));
    runAt(DUE);
    assertRows(closed, 0, 0);
    assertRows(published, 0, 0);
    assertRows(suspended, 0, 0);
    assertRows(recent, 1, 1);
    assertRows(broughtForward, 1, 1);
  }

  @Test
  @DisplayName("346 AC-4 an event closed before its end date counts from the closure, as the terms say")
  void closedEarly() {
    var closedEarly = event("Closed", END.plusDays(200), DURING);
    var onlyChanged = event("Published", END.plusDays(200), DURING); // its last change is no closure
    for (var id : List.of(closedEarly, onlyChanged)) {
      jdbc.sql("UPDATE event SET updated_at = :at WHERE event_id = :id")
          .param("at", Timestamp.from(DURING.plusSeconds(60))).param("id", id).update();
    }
    runAt(DUE.minusNanos(1000));
    assertRows(closedEarly, 1, 1);
    runAt(DUE);
    assertRows(closedEarly, 0, 0);
    assertRows(onlyChanged, 1, 1);
  }
}
