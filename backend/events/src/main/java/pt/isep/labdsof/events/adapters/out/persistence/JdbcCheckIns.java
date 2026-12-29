package pt.isep.labdsof.events.adapters.out.persistence;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import pt.isep.labdsof.events.application.CheckInRetention;
import pt.isep.labdsof.events.application.CheckIns;
import pt.isep.labdsof.events.domain.Event;
import pt.isep.labdsof.events.domain.Membership;

@Repository
class JdbcCheckIns implements CheckIns, CheckInRetention {
  /**
   * The event {@code e} ended before the first day kept: by its end date or, when it was closed earlier, by its closure.
   * Closed is terminal, and only the transition into it sets updated_at for a closed event (US-13).
   */
  private static final String ENDED =
      " (e.end_date < :day OR (e.status = 'Closed' AND e.updated_at < :start)) ";

  private final JdbcClient jdbc;

  JdbcCheckIns(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public Optional<UUID> lockVenueCode(Event event, Membership member) {
    // Shared locks let participants scan concurrently while a closure or removal waits for commit.
    return jdbc.sql("""
        SELECT e.venue_code FROM event e JOIN membership_copy m ON m.event_id = e.event_id
        WHERE e.event_id = ? AND e.version = ? AND m.user_id = ? AND m.version = ?
        FOR SHARE OF e, m
        """).params(event.eventId(), event.version(), member.userId(), member.version())
        .query(UUID.class).optional();
  }

  @Override
  @Transactional
  public Deleted deleteEndedBefore(LocalDate firstDayKept) {
    var start = Timestamp.from(firstDayKept.atStartOfDay(ZONE).toInstant());
    int attendances = jdbc.sql("""
        DELETE FROM attendance_check_in a USING event e
        WHERE a.event_id = e.event_id AND a.checked_in_at < :start AND""" + ENDED)
        .param("day", firstDayKept).param("start", start).update();
    // Use the envelope's event ID independently so a leftover message also expires on its own.
    int messages = jdbc.sql("""
        DELETE FROM outbox o USING event e
        WHERE o.type = 'CheckInRecorded' AND o.body->>'eventId' = e.event_id::text
          AND CAST(o.body->>'occurredAt' AS timestamptz) < :start AND""" + ENDED)
        .param("day", firstDayKept).param("start", start).update();
    return new Deleted(attendances, messages);
  }

  @Override
  public boolean alreadyRecorded(UUID eventId, UUID userId) {
    return jdbc.sql("SELECT EXISTS (SELECT 1 FROM attendance_check_in WHERE event_id = ? AND user_id = ?)")
        .params(eventId, userId).query(Boolean.class).single();
  }

  @Override
  public boolean recordOnce(UUID eventId, UUID userId, Instant at) {
    return jdbc.sql("""
        INSERT INTO attendance_check_in (event_id, user_id, checked_in_at) VALUES (?, ?, ?)
        ON CONFLICT (event_id, user_id) DO NOTHING
        """).params(eventId, userId, Timestamp.from(at)).update() == 1;
  }
}
