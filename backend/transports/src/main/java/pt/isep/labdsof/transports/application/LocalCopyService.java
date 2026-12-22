package pt.isep.labdsof.transports.application;

import java.time.Clock;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.isep.labdsof.transports.domain.AccountStatus;
import pt.isep.labdsof.transports.domain.AccountStatusChange;
import pt.isep.labdsof.transports.domain.EventCopy;
import pt.isep.labdsof.transports.domain.Membership;
import pt.isep.labdsof.transports.domain.Team;

/**
 * Applies the consumed events to the local copies: idempotent by messageId and by version (ADR-004, spec D3).
 * UserStatusChanged keeps each account's status (spec US-05 D3). A MembershipChanged about a deleted account is marked
 * processed and applies nothing (spec US-05 D4).
 */
@Service
public class LocalCopyService {

  /**
   * {@code OTHER_EVENT}: a TeamChanged for a team stored under another event (#214 D7), a producer bug.
   * {@code DELETED_ACCOUNT}: the message is about an account that is deleted, so it was dropped (spec US-05 D4).
   */
  public enum Outcome { APPLIED, STALE, DUPLICATE, OTHER_EVENT, DELETED_ACCOUNT }

  private final ProcessedMessages processed;
  private final LocalCopies copies;
  private final AccountStatuses accounts;
  private final Clock clock;

  public LocalCopyService(ProcessedMessages processed, LocalCopies copies, AccountStatuses accounts, Clock clock) {
    this.processed = processed;
    this.copies = copies;
    this.accounts = accounts;
    this.clock = clock;
  }

  @Transactional
  public Outcome apply(UUID messageId, Membership membership) {
    if (!processed.markProcessed(messageId)) {
      return Outcome.DUPLICATE;
    }
    if (isDeleted(membership.userId())) {
      return Outcome.DELETED_ACCOUNT;
    }
    return copies.upsertIfNewer(membership) ? Outcome.APPLIED : Outcome.STALE;
  }

  @Transactional
  public Outcome apply(UUID messageId, EventCopy event) {
    if (!processed.markProcessed(messageId)) {
      return Outcome.DUPLICATE;
    }
    return copies.upsertIfNewer(event) ? Outcome.APPLIED : Outcome.STALE;
  }

  @Transactional
  public Outcome apply(UUID messageId, Team team) {
    if (!processed.markProcessed(messageId)) {
      return Outcome.DUPLICATE;
    }
    var stored = copies.team(team.teamId());
    if (stored.isPresent() && !stored.get().eventId().equals(team.eventId())) {
      return Outcome.OTHER_EVENT;
    }
    return copies.upsertIfNewer(team) ? Outcome.APPLIED : Outcome.STALE;
  }

  /** By version, and never for an account already Deleted (spec US-05 D3). */
  @Transactional
  public Outcome apply(UUID messageId, AccountStatusChange change) {
    if (!processed.markProcessed(messageId)) {
      return Outcome.DUPLICATE;
    }
    if (accounts.upsertIfNewer(change, clock.instant())) {
      return Outcome.APPLIED;
    }
    return isDeleted(change.userId()) ? Outcome.DELETED_ACCOUNT : Outcome.STALE;
  }

  /**
   * Spec US-05 D4: read in the transaction of the write it guards. The order against UserDeleted comes from the one
   * consumer of transports.auth-users-events in the one instance of this service: a message is applied wholly before
   * the deletion, which then deletes its copy, or after it, and is dropped here. A second instance needs a lock.
   */
  private boolean isDeleted(UUID userId) {
    return accounts.find(userId).filter(AccountStatus.Deleted::equals).isPresent();
  }
}
