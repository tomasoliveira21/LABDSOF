package pt.isep.labdsof.events.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import pt.isep.labdsof.events.domain.EventStatus;

/**
 * Port. US-11 D7: a status change of an event is recorded with who made it and when. The event row keeps
 * {@code updated_by} and {@code updated_at} and {@code EventChanged} carries the new state; this writes the line
 * that makes it visible in the logs — with the pseudonymous {@code userId} only, never a name or an e-mail
 * (M-10), and **never the join code**.
 */
public interface EventAudit {

  void published(UUID userId, UUID eventId, Instant at, EventStatus status, long version);

  /**
   * US-09 D7: the FarolAdmin suspended or reactivated an event. One method for both, because the line's new
   * status already says which — {@code Suspended} for the first, the restored status for the second.
   */
  void statusChanged(UUID userId, UUID eventId, Instant at, EventStatus status, long version);

  /**
   * US-10 D7: an EventAdmin edited the event's details. The line names the fields the request asked to change and
   * never their values — {@link #created} already holds that the name is not logged, and the decision which
   * fields are safe to log is one this service does not want to keep taking as new ones are added.
   */
  void edited(UUID userId, UUID eventId, Instant at, List<String> fields, long version);

  /** US-06: the FarolAdmin created an event. The name is never logged (M-10), only the id. */
  void created(UUID userId, UUID eventId, Instant at);

  /**
   * US-06 AC-2 and US-07: a caller who is not the FarolAdmin was refused a platform operation. There is no event
   * to key it on, so this is the one refusal {@link AccessAudit} cannot record.
   */
  void notPlatformAdmin(UUID userId, Instant at, String operation);
}
