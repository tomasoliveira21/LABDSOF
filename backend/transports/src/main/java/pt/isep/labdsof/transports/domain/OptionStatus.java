package pt.isep.labdsof.transports.domain;

import java.time.Instant;

/**
 * Whether a shuttle runs, is delayed or was cancelled, with the time that was last decided (spec US-38 D1, AC-1).
 * {@code delayMinutes} is set only while it is delayed, the {@code note} is the team's and is never logged (D3, D7),
 * and {@code changedAt} is null only for an option whose status has never been decided.
 */
public record OptionStatus(ShuttleStatus status, Integer delayMinutes, String note, Instant changedAt) {

  /** What an option carries before anyone decides anything, and what a bus route always carries (D2). */
  public static OptionStatus scheduled() {
    return new OptionStatus(ShuttleStatus.Scheduled, null, null, null);
  }

  public boolean isCancelled() {
    return status == ShuttleStatus.Cancelled;
  }
}
