package pt.isep.labdsof.events.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * The status of an entrance with when it was set and by whom (US-59 AC-1). The member is kept here and written to the
 * log, and is never in an answer of the API.
 */
public record EntranceStatus(EntranceState state, Instant updatedAt, UUID updatedBy) {

  public EntranceStatus {
    Objects.requireNonNull(state, "state");
    Objects.requireNonNull(updatedAt, "updatedAt");
    Objects.requireNonNull(updatedBy, "updatedBy");
  }
}
