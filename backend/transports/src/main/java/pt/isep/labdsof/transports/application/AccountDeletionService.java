package pt.isep.labdsof.transports.application;

import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.isep.labdsof.transports.application.LocalCopyService.Outcome;
import pt.isep.labdsof.transports.domain.AccountDeletion;

/**
 * Applies UserDeleted (spec US-05 D6, D19): in one transaction with its processed_message row, the tombstone, then the
 * user's membership copies in every event. A second UserDeleted for the account finds nothing left to change. The
 * {@code last_updated_by} of a transport option the user edited stays: a bare sub, it names no one.
 */
@Service
public class AccountDeletionService {

  /** What one UserDeleted changed: its outcome and the count of the listener's log line (spec US-05 D6). */
  public record Result(Outcome outcome, int membershipCopies) {}

  private final ProcessedMessages processed;
  private final AccountStatuses accounts;
  private final LocalCopies copies;

  public AccountDeletionService(ProcessedMessages processed, AccountStatuses accounts, LocalCopies copies) {
    this.processed = processed;
    this.accounts = accounts;
    this.copies = copies;
  }

  @Transactional
  public Result apply(UUID messageId, AccountDeletion deletion) {
    if (!processed.markProcessed(messageId)) {
      return new Result(Outcome.DUPLICATE, 0);
    }
    var userId = deletion.userId();
    // The tombstone first: a MembershipChanged or UserStatusChanged that comes later is dropped
    accounts.markDeleted(userId, deletion.version(), deletion.deletedAt());
    return new Result(Outcome.APPLIED, copies.deleteMemberships(userId));
  }
}
