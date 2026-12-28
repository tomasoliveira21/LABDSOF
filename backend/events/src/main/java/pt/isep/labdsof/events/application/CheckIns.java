package pt.isep.labdsof.events.application;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import pt.isep.labdsof.events.domain.Event;
import pt.isep.labdsof.events.domain.Membership;

public interface CheckIns {
  /** Hold the event and membership versions checked by EventReader through commit. */
  Optional<UUID> lockVenueCode(Event event, Membership member);

  boolean alreadyRecorded(UUID eventId, UUID userId);

  /** True only for the first check-in of this account at this event. */
  boolean recordOnce(UUID eventId, UUID userId, Instant at);
}
