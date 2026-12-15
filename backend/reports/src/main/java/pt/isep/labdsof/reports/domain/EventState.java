package pt.isep.labdsof.reports.domain;

import java.util.Objects;
import java.util.UUID;

/** Local copy of an event's status, from EventChanged (API outline §7.4; spec US-47 D6). */
public record EventState(UUID eventId, Status status, long version) {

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
}
