package pt.isep.labdsof.transports.domain;

import java.time.Instant;

/**
 * A departure of a shuttle (domain model, {@code TransportDeparture}): where it goes and when it is due.
 * {@code expectedAt} is set when the shuttle is marked delayed (US-38) and is null until then.
 */
public record Departure(String destination, Instant scheduledAt, Instant expectedAt) {

  public Departure(String destination, Instant scheduledAt) {
    this(destination, scheduledAt, null);
  }
}
