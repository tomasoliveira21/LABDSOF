package pt.isep.labdsof.events.application;

import java.time.LocalDate;
import java.time.ZoneId;

/**
 * NFR-19, privacy assessment §7. Both local copies expire together, including unpublished messages, 30 days after the
 * event's end date (spec 346 D1). Reports applies the same rule to help requests and reports.
 */
public interface CheckInRetention {
  /** An event's dates are local dates here (spec 346 D2). */
  ZoneId ZONE = ZoneId.of("Europe/Lisbon");

  /** The end date's day is not counted: day 30 after it is still kept. */
  int DAYS = 30;

  record Deleted(int attendances, int messages) {}

  /**
   * For every event that ended before {@code firstDayKept}, in any status (spec 346 D3). A check-in made on or after
   * that day stays, whatever the end date (D4).
   */
  Deleted deleteEndedBefore(LocalDate firstDayKept);
}
