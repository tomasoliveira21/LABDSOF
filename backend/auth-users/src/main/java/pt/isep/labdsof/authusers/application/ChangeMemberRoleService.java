package pt.isep.labdsof.authusers.application;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.isep.labdsof.authusers.application.MemberAudit.Refusal;
import pt.isep.labdsof.authusers.domain.AccountStatus;
import pt.isep.labdsof.authusers.domain.EventMembership;
import pt.isep.labdsof.authusers.domain.EventRole;
import pt.isep.labdsof.authusers.domain.MembershipChange;
import pt.isep.labdsof.authusers.domain.UserAccount;

/**
 * An EventAdmin makes a member of their event EventAdmin, or RegularUser again (US-15). Unlike
 * {@link NameEventAdminService}, which is the FarolAdmin's, it never creates a membership: whoever has not joined the
 * event is the same {@code 404} as an unknown event (spec D1).
 */
@Service
public class ChangeMemberRoleService {

  /** The membership as it now reads, and the name the back office shows with it. */
  public record Changed(EventMembership membership, String displayName) {}

  private final EventAdmins admins;
  private final UserAccounts accounts;
  private final EventCopies events;
  private final EventMemberships memberships;
  private final Outbox outbox;
  private final MemberAudit audit;
  private final Clock clock;

  ChangeMemberRoleService(EventAdmins admins, UserAccounts accounts, EventCopies events,
      EventMemberships memberships, Outbox outbox, MemberAudit audit, Clock clock) {
    this.admins = admins;
    this.accounts = accounts;
    this.events = events;
    this.memberships = memberships;
    this.outbox = outbox;
    this.audit = audit;
    this.clock = clock;
  }

  /**
   * Gives the member the role, unless the event is suspended or closed (D9). A role they already have changes, publishes and records nothing (D4).
   *
   * <p>The locks go in the order the deletion of an account takes them, account and then memberships (US-05 D23).
   * The caller is checked again once the event's EventAdmins are locked: of two EventAdmins who remove each other at
   * once, the second is no longer one when its turn comes, and is refused (D2, D3).
   */
  @Transactional
  public Changed change(UUID actorUserId, UUID eventId, UUID userId, EventRole role) {
    admins.require(actorUserId, eventId);
    events.requireOpen(eventId);
    if (role == EventRole.EventAdmin) {
      requireActive(actorUserId, eventId, userId);
    }
    memberships.lockEventAdmins(eventId);
    admins.require(actorUserId, eventId);

    var held = memberships.lockForUpdate(eventId, userId).orElseThrow(() -> noSuchMember(actorUserId, eventId));
    var updated = held.withRole(role);
    if (updated != held) {
      if (held.isEventAdmin()) {
        requireAnotherEventAdmin(actorUserId, eventId, userId);
      }
      store(actorUserId, updated);
    }
    return new Changed(updated, nameOf(userId));
  }

  /** An account being deleted, or disabled, takes no new role, and its deletion waits for this (US-05 D24). */
  private void requireActive(UUID actorUserId, UUID eventId, UUID userId) {
    if (accounts.lockShared(userId).filter(account -> account.status() == AccountStatus.Active).isEmpty()) {
      throw noSuchMember(actorUserId, eventId);
    }
  }

  /** AC-3. An EventAdmin whose account is not active cannot manage the event, so it does not count (US-05 AC-3). */
  private void requireAnotherEventAdmin(UUID actorUserId, UUID eventId, UUID userId) {
    if (!memberships.hasOtherActiveEventAdmin(eventId, userId)) {
      audit.refused(actorUserId, eventId, Refusal.LAST_EVENT_ADMIN, now());
      throw new LastEventAdminException(List.of(new AccountDeletions.LeftEvent(eventId,
          events.find(eventId).map(EventCopies.Copy::name).orElse(null))));
    }
  }

  /** The role, its {@code MembershipChanged} and the record with the actor's name and the time, together (AC-1). */
  private void store(UUID actorUserId, EventMembership updated) {
    var at = now();
    memberships.upsertRole(updated, actorUserId, at);
    outbox.add(OutgoingEvent.membershipChanged(UUID.randomUUID(), updated, at, actorUserId.toString()));
    memberships.recordRoleChange(MembershipChange.of(updated, actorUserId, nameOf(actorUserId), at));
    audit.roleChanged(actorUserId, updated.eventId(), updated.userId(), updated.role(), at);
  }

  private String nameOf(UUID userId) {
    return accounts.findById(userId).map(UserAccount::displayName).orElse(null);
  }

  private EventNotFoundException noSuchMember(UUID actorUserId, UUID eventId) {
    audit.refused(actorUserId, eventId, Refusal.NO_SUCH_MEMBER, now());
    return new EventNotFoundException();
  }

  /** To the microsecond, as the database stores it and the events carry it. */
  private Instant now() {
    return clock.instant().truncatedTo(ChronoUnit.MICROS);
  }
}
