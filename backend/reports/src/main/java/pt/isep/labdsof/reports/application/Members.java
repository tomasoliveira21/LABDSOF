package pt.isep.labdsof.reports.application;

import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import pt.isep.labdsof.reports.application.AccessAudit.Refusal;
import pt.isep.labdsof.reports.domain.EventAccess;
import pt.isep.labdsof.reports.domain.Membership;

/** What a member may do in an event, from the local copies; a non-member is refused with 404 and recorded (US-14). */
final class Members {

  private Members() {}

  static EventAccess access(LocalCopies copies, AccessAudit audit, Clock clock, UUID eventId, String userId) {
    return access(copies.membership(eventId, userId), copies, audit, clock, eventId, userId);
  }

  static EventAccess access(Optional<Membership> membership, LocalCopies copies, AccessAudit audit, Clock clock,
      UUID eventId, String userId) {
    var teams = membership.map(m -> copies.teams(eventId, m.teamIds())).orElse(List.of());
    return EventAccess.of(membership.orElse(null), teams)
        .orElseThrow(() -> {
          audit.refused(userId, eventId, clock.instant(), Refusal.NOT_A_MEMBER);
          return new NotFoundException();
        });
  }
}
