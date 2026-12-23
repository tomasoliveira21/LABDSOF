package pt.isep.labdsof.transports.application;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import pt.isep.labdsof.transports.application.AccessAudit.Refusal;
import pt.isep.labdsof.transports.domain.EventAccess;
import pt.isep.labdsof.transports.domain.EventCopy;
import pt.isep.labdsof.transports.domain.Membership;
import pt.isep.labdsof.transports.domain.Team;

/**
 * Who may change an event's transport (spec US-41 D3), and so read its source status (US-43 D2): the access check of
 * {@link EventAccess#canEditTransport} with the US-14 audit of a refusal. An outsider never learns more than 404.
 */
final class TransportEditAccess {

  private TransportEditAccess() {}

  /**
   * The event's copy, when the user may change its transport.
   *
   * @throws EventNotFoundException audited {@code NOT_A_MEMBER} or {@code NOT_VISIBLE} when the event exists, or
   *     ForbiddenException audited {@code MISSING_PERMISSION}
   */
  static EventCopy require(LocalCopies copies, AccessAudit audit, Instant now, UUID eventId, UUID userId) {
    var event = copies.event(eventId);
    var membership = copies.membership(eventId, userId);
    return switch (EventAccess.canEditTransport(membership, event, teams(copies, membership))) {
      case NOT_FOUND -> {
        if (event.isPresent()) {
          var refusal = EventAccess.isActiveMemberOf(eventId, membership) ? Refusal.NOT_VISIBLE : Refusal.NOT_A_MEMBER;
          audit.refused(userId, eventId, now, refusal);
        }
        throw new EventNotFoundException();
      }
      case FORBIDDEN -> {
        audit.refused(userId, eventId, now, Refusal.MISSING_PERMISSION);
        throw new ForbiddenException();
      }
      case ALLOWED -> event.orElseThrow();
    };
  }

  /**
   * Whether a caller who already reads the event may also change its transport (US-39 D4). Never audited: a
   * participant reading the list asks for nothing they are refused.
   */
  static boolean isAllowed(LocalCopies copies, EventReadAccess.Reader reader) {
    var membership = Optional.of(reader.membership());
    return EventAccess.canEditTransport(membership, Optional.of(reader.event()), teams(copies, membership))
        == EventAccess.Edit.ALLOWED;
  }

  private static List<Team> teams(LocalCopies copies, Optional<Membership> membership) {
    return membership
        .map(m -> m.teamIds().stream().map(copies::team).flatMap(Optional::stream).toList())
        .orElse(List.of());
  }
}
