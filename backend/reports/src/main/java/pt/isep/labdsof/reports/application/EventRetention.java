package pt.isep.labdsof.reports.application;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * NFR-19 and assessment §7: what Reports keeps of an event goes 30 days after its end date, or after its closure if
 * that came first (spec 346). Events applies the same rule to the check-ins (D13).
 */
public interface EventRetention {

  /** An event's dates are local dates here (D2). */
  ZoneId ZONE = ZoneId.of("Europe/Lisbon");

  /** The day of the end date or of the closure is not counted: day 30 after it is still kept (D2). */
  int DAYS = 30;

  /** Help requests anonymised, community reports deleted and outbox rows deleted. */
  record Deleted(int helpRequests, int reports, int messages) {}

  /**
   * In one transaction, for every event that ended or was closed before {@code firstDayKept} (D3, D13): its help
   * requests keep only their statistics (D8, D9), and its reports (D10) and outbox rows (D11) are deleted. A record made on or
   * after {@code firstDayKept} stays, whatever the end date (D4); so does every record of an event with neither date
   * known (D6).
   */
  Deleted deleteEndedBefore(LocalDate firstDayKept, Instant now);
}
