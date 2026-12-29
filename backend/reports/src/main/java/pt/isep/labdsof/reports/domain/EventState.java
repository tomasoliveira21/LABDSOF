package pt.isep.labdsof.reports.domain;

import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/**
 * Local copy of an event's status, from EventChanged (API outline §7.4; spec US-47 D6), and of its end date, a local
 * date in Europe/Lisbon that the retention counts from (spec 346 D5); null when it is not known.
 */
public record EventState(UUID eventId, Status status, LocalDate endDate, long version) {

  // The constants are the contract values (API, events, database, JSON Schemas), so they keep its PascalCase.
  @SuppressWarnings("java:S115")
  public enum Status { Draft, Published, Suspended, Closed }

  public EventState {
    Objects.requireNonNull(eventId, "eventId");
    Objects.requireNonNull(status, "status");
    if (version < 1) {
      throw new IllegalArgumentException("version must be at least 1");
    }
  }

  /** An event whose end date is not known: nothing of it is deleted (spec 346 D6). */
  public EventState(UUID eventId, Status status, long version) {
    this(eventId, status, null, version);
  }
}
