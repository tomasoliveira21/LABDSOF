package pt.isep.labdsof.reports.adapters.in.scheduling;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pt.isep.labdsof.reports.IntegrationTest;
import pt.isep.labdsof.reports.application.EventRetention;
import pt.isep.labdsof.reports.application.Outbox;
import pt.isep.labdsof.reports.application.OutgoingEvent;
import pt.isep.labdsof.reports.domain.EventState;
import pt.isep.labdsof.reports.domain.EventState.Status;

/**
 * The retention after the event (#346) on the real database, with the job's clock fixed. Each test's rows are rolled
 * back, so the totals of a run are its own. Everything is dated 2025: no other test's data has an end date that old.
 */
@Transactional
class EventRetentionIT extends IntegrationTest {

  private static final LocalDate END = LocalDate.parse("2025-05-09");
  private static final Instant DURING = Instant.parse("2025-05-08T22:00:00Z");
  /** Midnight in Lisbon, an hour ahead of UTC: 9 June, day 31, starts. */
  private static final Instant DUE = Instant.parse("2025-06-08T23:00:00Z");

  private final UUID event = UUID.randomUUID();
  private final UUID team = UUID.randomUUID();
  private final String requester = "participant-" + UUID.randomUUID();
  private final String member = "nurse-" + UUID.randomUUID();

  @Autowired EventRetention retention;
  @Autowired Outbox outbox;

  private void runAt(Instant now) {
    new EventRetentionJob(retention, Clock.fixed(now, ZoneOffset.UTC)).run();
  }

  /** The job's log lines while {@code run} runs. */
  private static List<ILoggingEvent> logOf(Runnable run) {
    var logger = (Logger) LoggerFactory.getLogger(EventRetentionJob.class);
    var appender = new ListAppender<ILoggingEvent>();
    appender.start();
    logger.addAppender(appender);
    try {
      run.run();
      return List.copyOf(appender.list);
    } finally {
      logger.detachAppender(appender);
    }
  }

  private void ends(UUID eventId, LocalDate end, long version) {
    copies.upsertIfNewer(new EventState(eventId, Status.Published, end, null, version));
  }

  /** A request with its triage, a history entry, an accepted task and its published message. */
  private UUID request(UUID eventId, String status, Instant at) {
    var id = UUID.randomUUID();
    jdbc.sql("""
        INSERT INTO help_request (id, event_id, requester_id, client_request_id, description, map_version, x, y,
            category, priority, status, default_team_id, routed_team_id, submitted_at, updated_at, version,
            location_source, location_accuracy_metres)
        VALUES (:id, :event, :requester, :key, 'Friend fainted', 3, 0.4, 0.7, 'Health', 'High', :status, :team, :team,
            :at, :at, 4, 'Gps', 12)
        """).param("id", id).param("event", eventId).param("requester", requester).param("key", UUID.randomUUID())
        .param("status", status).param("team", team).param("at", Timestamp.from(at)).update();
    jdbc.sql("""
        INSERT INTO triage_suggestion (request_id, event_id, state, suggested_category, suggested_priority,
            suggested_reason, updated_at)
        VALUES (:id, :event, 'Accepted', 'Health', 'Critical', 'Someone lost consciousness', :at)
        """).param("id", id).param("event", eventId).param("at", Timestamp.from(at)).update();
    jdbc.sql("""
        INSERT INTO help_request_change (request_id, event_id, actor_user_id, actor_name, changed_at, field, new_value)
        VALUES (:id, :event, :member, 'Rita Costa', :at, 'priority', 'High')
        """).param("id", id).param("event", eventId).param("member", member).param("at", Timestamp.from(at)).update();
    task(eventId, "help_request_id", id, "Assist", at);
    message(eventId, "HelpRequestSubmitted", requester, Map.of("requestId", id.toString()), at, true);
    return id;
  }

  private UUID report(UUID eventId, String status, Instant at) {
    var id = UUID.randomUUID();
    jdbc.sql("""
        INSERT INTO community_report (id, event_id, reporter_id, client_request_id, type, map_version, x, y, status,
            submitted_at, updated_at)
        VALUES (:id, :event, :reporter, :key, 'Hazard', 3, 0.4, 0.7, :status, :at, :at)
        """).param("id", id).param("event", eventId).param("reporter", requester).param("key", UUID.randomUUID())
        .param("status", status).param("at", Timestamp.from(at)).update();
    jdbc.sql("""
        INSERT INTO community_report_change (report_id, event_id, actor_user_id, actor_name, changed_at, old_status,
            new_status)
        VALUES (:id, :event, :member, 'Rita Costa', :at, 'Pending', :status)
        """).param("id", id).param("event", eventId).param("member", member).param("status", status)
        .param("at", Timestamp.from(at)).update();
    task(eventId, "report_id", id, "Verify", at);
    return id;
  }

  private void task(UUID eventId, String target, UUID id, String purpose, Instant at) {
    jdbc.sql("INSERT INTO field_task (id, event_id, " + target + ", team_id, purpose, status, accepted_by, "
        + "dispatched_at, updated_at, version) "
        + "VALUES (:task, :event, :id, :team, :purpose, 'Accepted', :member, :at, :at, 2)")
        .param("task", UUID.randomUUID()).param("event", eventId).param("id", id).param("team", team)
        .param("purpose", purpose).param("member", member).param("at", Timestamp.from(at)).update();
  }

  private void message(UUID eventId, String type, String actor, Map<String, Object> payload, Instant at,
      boolean published) {
    var id = UUID.randomUUID();
    outbox.add(new OutgoingEvent(id, OutgoingEvent.REPORTS_EXCHANGE, "retention.test", type, 1, at, eventId, actor,
        payload));
    if (published) {
      jdbc.sql("UPDATE outbox SET published_at = now() WHERE message_id = :id").param("id", id).update();
    }
  }

  private Map<String, Object> row(UUID request) {
    return jdbc.sql("""
        SELECT r.*, t.state, t.suggested_category, t.suggested_priority, t.suggested_reason
        FROM help_request r JOIN triage_suggestion t ON t.request_id = r.id WHERE r.id = :id
        """).param("id", request).query().singleRow();
  }

  private boolean whole(UUID request) {
    return "Friend fainted".equals(row(request).get("description"));
  }

  private long count(String table, UUID eventId) {
    return jdbc.sql("SELECT count(*) FROM " + table + " WHERE event_id = :event").param("event", eventId)
        .query(Long.class).single();
  }

  private List<String> messages(UUID eventId) {
    return jdbc.sql("SELECT type FROM outbox WHERE body->>'eventId' = :event ORDER BY id")
        .param("event", eventId.toString()).query(String.class).list();
  }

  // ---- AC-1: help requests

  @Test
  @DisplayName("346 AC-1 the content stays through day 30 after the end date and goes on day 31")
  void limit() {
    ends(event, END, 1);
    var request = request(event, "Closed", DURING);
    report(event, "Confirmed", DURING);

    for (var kept : List.of(DURING, Instant.parse("2025-06-08T12:00:00Z"), DUE.minusNanos(1000))) {
      runAt(kept);
      assertThat(whole(request)).as(kept.toString()).isTrue();
      assertThat(count("community_report", event)).as(kept.toString()).isEqualTo(1);
      assertThat(messages(event)).containsExactly("HelpRequestSubmitted");
    }
    runAt(DUE);
    assertThat(whole(request)).isFalse();
    assertThat(count("community_report", event)).isZero();
    assertThat(messages(event)).isEmpty();
  }

  @ParameterizedTest
  @EnumSource(value = Status.class, names = {"Published", "Suspended", "Closed"})
  @DisplayName("346 AC-1 an event that was never closed, or is suspended, follows its end date too")
  void anyStatus(Status status) {
    copies.upsertIfNewer(new EventState(event, status, END, null, 5));
    var request = request(event, "Closed", DURING);
    report(event, "Rejected", DURING);
    runAt(DUE.plusSeconds(86_400 * 90)); // switched off for months: the first run catches up
    assertThat(whole(request)).isFalse();
    assertThat(count("community_report", event)).isZero();
  }

  @Test
  @DisplayName("346 AC-1 an event closed before its end date counts from the closure")
  void closedEarly() {
    // Planned until 30 September, closed on 9 May at the last microsecond of the day in Lisbon
    copies.upsertIfNewer(new EventState(event, Status.Closed, LocalDate.parse("2025-09-30"),
        Instant.parse("2025-05-09T22:59:59.999999Z"), 5));
    copies.upsertIfNewer(new EventState(event, Status.Closed, null, DUE, 6)); // the first closure stays
    var closedNextDay = UUID.randomUUID();
    copies.upsertIfNewer(new EventState(closedNextDay, Status.Closed, LocalDate.parse("2025-09-30"),
        Instant.parse("2025-05-09T23:00:00Z"), 5));
    var request = request(event, "Seen", DURING);
    report(event, "Confirmed", DURING);
    var kept = request(closedNextDay, "Seen", DURING);
    runAt(DUE.minusNanos(1000));
    assertThat(whole(request)).isTrue();
    runAt(DUE);
    assertThat(whole(request)).isFalse();
    assertThat(count("community_report", event)).isZero();
    assertThat(messages(event)).isEmpty();
    assertThat(whole(kept)).isTrue();
    assertThat(messages(closedNextDay)).hasSize(1);
  }

  @Test
  @DisplayName("346 AC-1 a help request keeps only its anonymous statistics")
  void statistics() {
    ends(event, END, 1);
    var request = request(event, "Closed", DURING);
    var before = row(request);
    runAt(DUE);
    var after = row(request);
    for (var column : List.of("requester_id", "client_request_id", "description", "map_version", "x", "y",
        "location_source", "location_accuracy_metres", "suggested_reason")) {
      assertThat(before.get(column)).as(column).isNotNull();
      assertThat(after).as(column).containsEntry(column, null);
    }
    for (var column : List.of("id", "event_id", "category", "priority", "status", "default_team_id", "routed_team_id",
        "submitted_at", "updated_at", "version", "state", "suggested_category", "suggested_priority")) {
      assertThat(after).as(column).containsEntry(column, before.get(column));
    }
    // No column is left out of the two lists above but the time it was anonymised
    assertThat(after).hasSize(9 + 13 + 1);
    assertThat(count("help_request_change", event)).isZero();
    assertThat(count("field_task", event)).isZero();
    assertThat(messages(event)).isEmpty();
  }

  @Test
  @DisplayName("346 AC-1 an open request is closed, and an earlier anonymisation keeps its time")
  void openAndAnonymised() {
    ends(event, END, 1);
    var open = request(event, "OnTheWay", DURING);
    var closed = request(event, "Closed", DURING);
    var deletedAccount = request(event, "Closed", DURING);
    jdbc.sql("""
        UPDATE help_request SET requester_id = NULL, client_request_id = NULL, description = NULL, map_version = NULL,
            x = NULL, y = NULL, location_source = NULL, location_accuracy_metres = NULL, requester_deleted_at = :at
        WHERE id = :id
        """).param("id", deletedAccount).param("at", Timestamp.from(DURING)).update();

    runAt(DUE);

    assertThat(row(open)).containsEntry("status", "Closed").containsEntry("version", 5L)
        .containsEntry("updated_at", Timestamp.from(DUE)).containsEntry("requester_deleted_at", Timestamp.from(DUE));
    assertThat(row(closed)).containsEntry("version", 4L).containsEntry("updated_at", Timestamp.from(DURING))
        .containsEntry("requester_deleted_at", Timestamp.from(DUE));
    assertThat(row(deletedAccount)).containsEntry("requester_deleted_at", Timestamp.from(DURING))
        .containsEntry("suggested_reason", null);
    assertThat(count("field_task", event)).isZero();
    assertThat(count("help_request_change", event)).isZero();
  }

  @Test
  @DisplayName("346 AC-1 a second run changes nothing and logs nothing")
  void repeated() {
    ends(event, END, 1);
    var request = request(event, "Seen", DURING);
    report(event, "Pending", DURING);
    assertThat(logOf(() -> runAt(DUE))).hasSize(1);
    var after = row(request);
    assertThat(logOf(() -> runAt(DUE.plusSeconds(600)))).isEmpty();
    assertThat(row(request)).isEqualTo(after);
  }

  @Test
  @DisplayName("346 AC-1 a run logs totals and a correlation id only")
  void logged() {
    ends(event, END, 1);
    request(event, "Closed", DURING);
    request(event, "Seen", DURING);
    report(event, "Pending", DURING);
    assertThat(logOf(() -> runAt(DUE))).singleElement().satisfies(line -> {
      assertThat(line.getFormattedMessage()).isEqualTo("Retention after the event (NFR-19): "
          + "2 help requests anonymised, 1 reports and 2 messages deleted");
      assertThat(line.getMDCPropertyMap()).containsOnlyKeys("correlationId");
    });
  }

  @Test
  @Transactional(propagation = Propagation.NOT_SUPPORTED) // the run's own transaction is what is tested
  @DisplayName("346 AC-1 a run that fails deletes nothing")
  void failure() {
    ends(event, END, 1);
    var request = request(event, "Closed", DURING);
    report(event, "Pending", DURING);
    jdbc.sql("""
        CREATE FUNCTION retention_test_fails() RETURNS trigger LANGUAGE plpgsql AS
        $$ BEGIN RAISE EXCEPTION 'retention test'; END $$
        """).update();
    jdbc.sql("CREATE TRIGGER retention_test BEFORE DELETE ON outbox EXECUTE FUNCTION retention_test_fails()").update();
    try {
      assertThatThrownBy(() -> runAt(DUE)).hasMessageContaining("retention test");
      assertThat(whole(request)).isTrue();
      assertThat(count("community_report", event)).isEqualTo(1);
      assertThat(count("help_request_change", event)).isEqualTo(1);
    } finally {
      jdbc.sql("DROP TRIGGER retention_test ON outbox").update();
      jdbc.sql("DROP FUNCTION retention_test_fails()").update();
    }
    runAt(DUE); // the next run does it all
    assertThat(whole(request)).isFalse();
    assertThat(count("community_report", event)).isZero();
    assertThat(messages(event)).isEmpty();
  }

  @Test
  @DisplayName("346 AC-1 a long run does not hold the outbox or the expiry job")
  void ownThread(@Autowired ThreadPoolTaskScheduler scheduler) {
    assertThat(scheduler.getScheduledThreadPoolExecutor().getCorePoolSize()).isEqualTo(4);
  }

  // ---- AC-2: community reports

  @Test
  @DisplayName("346 AC-2 reports are deleted with their history and checks")
  void reports() {
    ends(event, END, 1);
    for (var status : List.of("Pending", "Confirmed", "Rejected", "Expired", "Resolved", "Unconfirmed")) {
      report(event, status, DURING);
    }
    assertThat(count("field_task", event)).isEqualTo(6);
    runAt(DUE);
    for (var table : List.of("community_report", "community_report_change", "field_task")) {
      assertThat(count(table, event)).as(table).isZero();
    }
  }

  @Test
  @DisplayName("346 AC-2 a confirmation still to be sent stays until it is published")
  void unpublished() {
    ends(event, END, 1);
    message(event, "ReportConfirmed", member, Map.of(), DURING, true);
    message(event, "ReportUnconfirmed", member, Map.of(), DURING, false);
    message(event, "HelpRequestSubmitted", requester, Map.of(), DURING, false);
    runAt(DUE);
    assertThat(messages(event)).containsExactly("ReportUnconfirmed");
    jdbc.sql("UPDATE outbox SET published_at = now() WHERE body->>'eventId' = :event").param("event", event.toString())
        .update();
    runAt(DUE.plusSeconds(600));
    assertThat(messages(event)).isEmpty();
  }

  // ---- AC-3: what is not due

  @Test
  @DisplayName("346 AC-3 what was sent after the event ended keeps its own 30 days")
  void late() {
    ends(event, END, 1); // over, and never closed: it still takes help requests
    var day40 = Instant.parse("2025-06-18T20:00:00Z"); // 18 June in Lisbon, so day 31 starts on 19 July
    var old = request(event, "Closed", DURING);
    var late = request(event, "Submitted", day40);
    report(event, "Pending", day40);
    runAt(day40.plusSeconds(600));
    assertThat(whole(old)).isFalse();
    runAt(Instant.parse("2025-07-18T22:59:59Z"));
    assertThat(whole(late)).isTrue();
    assertThat(row(late)).containsEntry("status", "Submitted");
    assertThat(count("field_task", event)).isEqualTo(2);
    assertThat(count("community_report", event)).isEqualTo(1);
    assertThat(messages(event)).hasSize(1);
    runAt(Instant.parse("2025-07-18T23:00:00Z"));
    assertThat(whole(late)).isFalse();
    assertThat(count("community_report", event)).isZero();
    assertThat(messages(event)).isEmpty();
  }

  @Test
  @DisplayName("346 AC-3 an event inside the 30 days, or with no known end date, is untouched")
  void otherEvents() {
    ends(event, END, 1);
    request(event, "Closed", DURING);
    var recent = UUID.randomUUID();
    ends(recent, END.plusDays(1), 1);
    var unknown = UUID.randomUUID();
    copies.upsertIfNewer(new EventState(unknown, Status.Closed, 3));
    var uncopied = UUID.randomUUID();
    for (var other : List.of(recent, unknown, uncopied)) {
      request(other, "Seen", DURING);
      report(other, "Pending", DURING);
    }
    runAt(DUE);
    for (var other : List.of(recent, unknown, uncopied)) {
      assertThat(jdbc.sql("SELECT count(*) FROM help_request WHERE event_id = :event AND description IS NOT NULL")
          .param("event", other).query(Long.class).single()).isEqualTo(1);
      assertThat(count("community_report", other)).isEqualTo(1);
      assertThat(count("help_request_change", other)).isEqualTo(1);
      assertThat(count("field_task", other)).isEqualTo(2);
      assertThat(messages(other)).hasSize(1);
    }
  }

  @Test
  @DisplayName("346 AC-3 a changed end date moves the limit")
  void changedEndDate() {
    ends(event, END, 1);
    var request = request(event, "Closed", DURING);
    ends(event, END.plusDays(10), 2); // extended before the limit
    runAt(DUE);
    assertThat(whole(request)).isTrue();
    ends(event, END.minusDays(1), 3); // and brought forward
    runAt(DUE);
    assertThat(whole(request)).isFalse();
    ends(event, END.plusDays(60), 4); // extended after the deletion: nothing comes back (D7)
    runAt(DUE);
    assertThat(whole(request)).isFalse();
  }
}
