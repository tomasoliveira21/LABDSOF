package pt.isep.labdsof.transports.domain;

import java.time.Duration;
import java.time.Instant;

/**
 * A departure of a shuttle (domain model, {@code TransportDeparture}): where it goes and when it is due.
 * {@code expectedAt} is this departure's own delay (spec #331 D1): null while it is on time.
 */
public record Departure(String destination, Instant scheduledAt, Instant expectedAt) {

  public Departure(String destination, Instant scheduledAt) {
    this(destination, scheduledAt, null);
  }

  /** Whether both are the same departure: the destination and the time tell a shuttle's apart (US-37 D4). */
  public boolean isSameAs(Departure other) {
    return destination.equals(other.destination) && scheduledAt.equals(other.scheduledAt);
  }

  /** This departure {@code minutes} after its scheduled time, whatever delay it had; 0 puts it back on time. */
  Departure delayedBy(int minutes) {
    return new Departure(destination, scheduledAt, minutes == 0 ? null : scheduledAt.plusSeconds(minutes * 60L));
  }

  /** How late it is, 0 while it is on time. */
  int delayMinutes() {
    return expectedAt == null ? 0 : (int) Duration.between(scheduledAt, expectedAt).toMinutes();
  }
}
