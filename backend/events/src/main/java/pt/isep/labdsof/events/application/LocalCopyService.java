package pt.isep.labdsof.events.application;

import java.time.Clock;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.isep.labdsof.events.domain.AccountStatus;
import pt.isep.labdsof.events.domain.AccountStatusChange;
import pt.isep.labdsof.events.domain.GlobalRoleGrant;
import pt.isep.labdsof.events.domain.Membership;

/**
 * Applies the events of Auth &amp; Users to the local copies: idempotent and by version (ADR-004).
 * MembershipChanged keeps who is in which event and team (#192 D2); GlobalRoleChanged keeps who holds a platform
 * role, which is the only thing that makes a caller the FarolAdmin of US-06 and US-07 (US-06 D1); UserStatusChanged
 * keeps each account's status (spec US-05 D3). A message about a deleted account is marked processed and applies
 * nothing (spec US-05 D4); the listener writes its one log line.
 */
@Service
public class LocalCopyService {

  /** {@code DELETED_ACCOUNT}: the message is about an account that is deleted, so it was dropped (spec US-05 D4). */
  public enum Outcome { APPLIED, STALE, DUPLICATE, DELETED_ACCOUNT }

  private final ProcessedMessages processed;
  private final LocalCopies copies;
  private final GlobalRoles globalRoles;
  private final AccountStatuses accounts;
  private final Clock clock;

  public LocalCopyService(ProcessedMessages processed, LocalCopies copies, GlobalRoles globalRoles,
      AccountStatuses accounts, Clock clock) {
    this.processed = processed;
    this.copies = copies;
    this.globalRoles = globalRoles;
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
  public Outcome apply(UUID messageId, GlobalRoleGrant grant) {
    if (!processed.markProcessed(messageId)) {
      return Outcome.DUPLICATE;
    }
    if (isDeleted(grant.userId())) {
      return Outcome.DELETED_ACCOUNT;
    }
    return globalRoles.upsertIfNewer(grant) ? Outcome.APPLIED : Outcome.STALE;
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
   * consumer of events.auth-users-events in the one instance of this service: a message is applied wholly before the
   * deletion, which then deletes its copy, or after it, and is dropped here. A second instance needs a lock.
   */
  private boolean isDeleted(UUID userId) {
    return accounts.find(userId).filter(AccountStatus.Deleted::equals).isPresent();
  }
}
