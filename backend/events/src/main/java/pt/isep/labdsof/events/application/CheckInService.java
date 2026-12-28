package pt.isep.labdsof.events.application;

import java.time.Clock;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.isep.labdsof.events.domain.EventStatus;

@Service
public class CheckInService {
  public enum Outcome { RECORDED, REPEAT, REPEAT_OUTSIDE_WINDOW }

  private static final ZoneId VENUE_ZONE = ZoneId.of("Europe/Lisbon");

  private final EventReader reader;
  private final CheckIns checkIns;
  private final Outbox outbox;
  private final Clock clock;

  CheckInService(EventReader reader, CheckIns checkIns, Outbox outbox, Clock clock) {
    this.reader = reader;
    this.checkIns = checkIns;
    this.outbox = outbox;
    this.clock = clock;
  }

  @Transactional
  public UUID venueCode(UUID userId, UUID eventId) {
    var admin = reader.administrator(userId, eventId);
    if (admin.event().status() != EventStatus.Published) {
      throw new EventNotOpenException();
    }
    return codeFor(admin);
  }

  @Transactional
  public Outcome checkIn(UUID userId, UUID eventId, UUID venueCode) {
    var member = reader.of(userId, eventId);
    if (!codeFor(member).equals(venueCode)) {
      throw new ForbiddenException();
    }

    var now = clock.instant().truncatedTo(ChronoUnit.MICROS);
    var today = now.atZone(VENUE_ZONE).toLocalDate();
    var dates = member.event().dates();
    if (member.event().status() != EventStatus.Published || today.isBefore(dates.start()) || today.isAfter(dates.end())) {
      // The window limits new attendance. A valid repeat still confirms the original record.
      if (checkIns.alreadyRecorded(eventId, userId)) {
        return Outcome.REPEAT_OUTSIDE_WINDOW;
      }
      throw new EventNotRunningException();
    }

    if (!checkIns.recordOnce(eventId, userId, now)) {
      return Outcome.REPEAT;
    }
    outbox.add(new OutgoingEvent(UUID.randomUUID(), OutgoingEvent.EXCHANGE, "check-in.recorded", "CheckInRecorded",
        1, now, eventId, userId.toString(), Map.of("userId", userId.toString(), "checkedInAt", now.toString())));
    return Outcome.RECORDED;
  }

  private UUID codeFor(EventReader.Reader member) {
    return checkIns.lockVenueCode(member.event(), member.membership()).orElseThrow(EventNotFoundException::new);
  }
}
