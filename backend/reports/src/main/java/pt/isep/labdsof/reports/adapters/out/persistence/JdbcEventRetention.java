package pt.isep.labdsof.reports.adapters.out.persistence;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import pt.isep.labdsof.reports.application.EventRetention;

/** The retention after the event (spec 346 D1 to D12). */
@Repository
class JdbcEventRetention implements EventRetention {

  /** The help requests {@code r} whose time has passed: the event's end date (D1) and their own age (D4). */
  private static final String EXPIRED_REQUEST =
      " r.event_id = e.event_id AND e.end_date < :day AND r.submitted_at < :start ";

  private final JdbcClient jdbc;

  JdbcEventRetention(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  @Transactional
  public Deleted deleteEndedBefore(LocalDate firstDayKept, Instant now) {
    var limits = Map.of("day", firstDayKept,
        "start", Timestamp.from(firstDayKept.atStartOfDay(ZONE).toInstant()));
    // The triage, then the request, then its task: the order every other writer locks them in
    jdbc.sql("UPDATE triage_suggestion t SET suggested_reason = NULL FROM help_request r, event_copy e "
        + "WHERE t.request_id = r.id AND t.suggested_reason IS NOT NULL AND" + EXPIRED_REQUEST)
        .params(limits).update();
    // One statement, so the whole-or-anonymised checks (V12, V13) see every content column go at once; each CASE reads
    // the status as it was (D9)
    var helpRequests = jdbc.sql("""
        UPDATE help_request r SET
            updated_at = CASE WHEN r.status = 'Closed' THEN r.updated_at ELSE :now END,
            version = CASE WHEN r.status = 'Closed' THEN r.version ELSE r.version + 1 END,
            status = 'Closed', requester_id = NULL, client_request_id = NULL, description = NULL, map_version = NULL,
            x = NULL, y = NULL, location_source = NULL, location_accuracy_metres = NULL, requester_deleted_at = :now
        FROM event_copy e WHERE r.requester_id IS NOT NULL AND""" + EXPIRED_REQUEST)
        .params(limits).param("now", Timestamp.from(now)).update();
    // Also of the requests anonymised before (US-05): both name accounts that still exist (D8)
    jdbc.sql("DELETE FROM field_task c USING help_request r, event_copy e WHERE c.help_request_id = r.id AND"
        + EXPIRED_REQUEST).params(limits).update();
    jdbc.sql("DELETE FROM help_request_change c USING help_request r, event_copy e WHERE c.request_id = r.id AND"
        + EXPIRED_REQUEST).params(limits).update();
    // Their history and their checks go by cascade (V10, V14)
    var reports = jdbc.sql("DELETE FROM community_report r USING event_copy e WHERE" + EXPIRED_REQUEST)
        .params(limits).update();
    // The envelope names the account that asked or decided. A report event still to be sent is a badge credit (D11)
    var messages = jdbc.sql("""
        DELETE FROM outbox o USING event_copy e
        WHERE o.body->>'eventId' = e.event_id::text AND e.end_date < :day
          AND CAST(o.body->>'occurredAt' AS timestamptz) < :start
          AND (o.published_at IS NOT NULL OR o.type = 'HelpRequestSubmitted')
        """).params(limits).update();
    return new Deleted(helpRequests, reports, messages);
  }
}
