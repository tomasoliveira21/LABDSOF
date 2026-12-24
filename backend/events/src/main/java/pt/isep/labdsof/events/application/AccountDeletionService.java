package pt.isep.labdsof.events.application;

import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.isep.labdsof.events.application.LocalCopyService.Outcome;
import pt.isep.labdsof.events.domain.AccountDeletion;

/**
 * Applies UserDeleted (spec US-05 D6, D18): in one transaction with its processed_message row, the tombstone, then the
 * user's membership copies in every event and the copy of their FarolAdmin grant. A second UserDeleted for the account
 * finds nothing left to change. Deleting the membership copies also deletes the user’s check-ins (US-58, V8).
 */
@Service
public class AccountDeletionService {

  /** What one UserDeleted changed: its outcome and the counts of the listener's log line (spec US-05 D6). */
  public record Result(Outcome outcome, int membershipCopies, int globalRoleCopies) {}

  private final ProcessedMessages processed;
  private final AccountStatuses accounts;
  private final LocalCopies copies;
  private final GlobalRoles globalRoles;
  private final Outbox outbox;

  public AccountDeletionService(ProcessedMessages processed, AccountStatuses accounts, LocalCopies copies,
      GlobalRoles globalRoles, Outbox outbox) {
    this.processed = processed;
    this.accounts = accounts;
    this.copies = copies;
    this.globalRoles = globalRoles;
    this.outbox = outbox;
  }

  @Transactional
  public Result apply(UUID messageId, AccountDeletion deletion) {
    if (!processed.markProcessed(messageId)) {
      return new Result(Outcome.DUPLICATE, 0, 0);
    }
    var userId = deletion.userId();
    // The tombstone first: a MembershipChanged, GlobalRoleChanged or UserStatusChanged that comes later is dropped
    accounts.markDeleted(userId, deletion.version(), deletion.deletedAt());
    // A check-in holds a shared membership lock until its outbox insert commits.
    // Wait for that writer before deleting its messages, across every event.
    int memberships = copies.deleteMemberships(userId);
    outbox.deleteCheckIns(userId);
    return new Result(Outcome.APPLIED, memberships, globalRoles.deleteGrants(userId));
  }
}
