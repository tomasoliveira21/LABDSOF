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
    return of(copies, audit, clock, eventId, userId, copies.membership(eventId, userId));
  }

  /**
   * As {@link #access}, for a use case that writes: the membership is read locked, so the write runs wholly before or
   * wholly after a UserDeleted of the account (spec US-05 D14), which then anonymises it or finds it refused here.
   */
  static EventAccess accessToWrite(LocalCopies copies, AccessAudit audit, Clock clock, UUID eventId, String userId) {
    return of(copies, audit, clock, eventId, userId, copies.membershipForShare(eventId, userId));
  }

  private static EventAccess of(LocalCopies copies, AccessAudit audit, Clock clock, UUID eventId, String userId,
      Optional<Membership> membership) {
    var teams = membership.map(m -> copies.teams(eventId, m.teamIds())).orElse(List.of());
    return EventAccess.of(membership.orElse(null), teams)
        .orElseThrow(() -> {
          audit.refused(userId, eventId, clock.instant(), Refusal.NOT_A_MEMBER);
          return new NotFoundException();
        });
  }
}
