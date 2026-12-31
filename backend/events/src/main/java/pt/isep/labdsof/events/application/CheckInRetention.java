package pt.isep.labdsof.events.application;

import java.time.LocalDate;
import java.time.ZoneId;

/**
 * NFR-19, privacy assessment §7. Both local copies expire together, including unpublished messages, 30 days after the
 * event's end date, or after its closure if that came first, as the sign-up terms say (spec 346 D1, D13). Reports counts
 * from the end date for help requests and reports.
 */
public interface CheckInRetention {
  /** An event's dates are local dates here (spec 346 D2). */
  ZoneId ZONE = ZoneId.of("Europe/Lisbon");

  /** The end date's day is not counted: day 30 after it is still kept. */
  int DAYS = 30;

  record Deleted(int attendances, int messages) {}

  /**
   * For every event that ended, or was closed, before {@code firstDayKept} (spec 346 D3, D13). A check-in made on or
   * after that day stays, whatever the end date (D4).
   */
  Deleted deleteEndedBefore(LocalDate firstDayKept);
}
