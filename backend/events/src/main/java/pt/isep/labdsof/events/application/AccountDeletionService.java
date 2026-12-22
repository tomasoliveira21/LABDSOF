package pt.isep.labdsof.events.application;

import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.isep.labdsof.events.application.LocalCopyService.Outcome;
import pt.isep.labdsof.events.domain.AccountDeletion;

/**
 * Applies UserDeleted (spec US-05 D6, D18): in one transaction with its processed_message row, the tombstone, then the
 * user's membership copies in every event and the copy of their FarolAdmin grant. A second UserDeleted for the account
 * finds nothing left to change. There are no check-ins or name copies yet: US-57 and the first consumer of
 * UserProfileChanged add their deletion here.
 */
@Service
public class AccountDeletionService {

  /** What one UserDeleted changed: its outcome and the counts of the listener's log line (spec US-05 D6). */
  public record Result(Outcome outcome, int membershipCopies, int globalRoleCopies) {}

  private final ProcessedMessages processed;
  private final AccountStatuses accounts;
  private final LocalCopies copies;
  private final GlobalRoles globalRoles;

  public AccountDeletionService(ProcessedMessages processed, AccountStatuses accounts, LocalCopies copies,
      GlobalRoles globalRoles) {
    this.processed = processed;
    this.accounts = accounts;
    this.copies = copies;
    this.globalRoles = globalRoles;
  }

  @Transactional
  public Result apply(UUID messageId, AccountDeletion deletion) {
    if (!processed.markProcessed(messageId)) {
      return new Result(Outcome.DUPLICATE, 0, 0);
    }
    var userId = deletion.userId();
    // The tombstone first: a MembershipChanged, GlobalRoleChanged or UserStatusChanged that comes later is dropped
    accounts.markDeleted(userId, deletion.version(), deletion.deletedAt());
    return new Result(Outcome.APPLIED, copies.deleteMemberships(userId), globalRoles.deleteGrants(userId));
  }
}
