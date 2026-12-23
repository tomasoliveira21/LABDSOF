package pt.isep.labdsof.transports.application;

import java.time.Instant;
import java.util.UUID;
import pt.isep.labdsof.transports.application.AccessAudit.Refusal;
import pt.isep.labdsof.transports.domain.EventAccess;
import pt.isep.labdsof.transports.domain.EventCopy;
import pt.isep.labdsof.transports.domain.Membership;

/**
 * Who may read an event's transport, its buses (spec US-41 D5) and its options (US-39 D3): the access check of
 * {@link EventAccess#canRead} with the US-14 audit of a refusal. An outsider never learns more than 404.
 */
final class EventReadAccess {

  /** The caller's membership and the event's copy, once both allow the read. */
  record Reader(Membership membership, EventCopy event) {}

  private EventReadAccess() {}

  /**
   * @throws EventNotFoundException when the caller may not read the event, audited {@code NOT_A_MEMBER} or {@code
   *     NOT_VISIBLE} when it exists
   */
  static Reader require(LocalCopies copies, AccessAudit audit, Instant now, UUID eventId, UUID userId) {
    var membership = copies.membership(eventId, userId);
    var event = copies.event(eventId);
    if (!EventAccess.canRead(membership, event)) {
      if (event.isPresent()) {
        var refusal = EventAccess.isActiveMemberOf(eventId, membership) ? Refusal.NOT_VISIBLE : Refusal.NOT_A_MEMBER;
        audit.refused(userId, eventId, now, refusal);
      }
      throw new EventNotFoundException();
    }
    return new Reader(membership.orElseThrow(), event.orElseThrow());
  }
}
