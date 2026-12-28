package pt.isep.labdsof.badges.application;

import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.isep.labdsof.badges.domain.AccountDeletion;
import pt.isep.labdsof.badges.domain.AccountStatus;
import pt.isep.labdsof.badges.domain.AccountStatusChange;

/**
 * Applies what Auth &amp; Users says about an account (spec US-05 D3, D6, D20), each message once: its status, and its
 * deletion, which takes every badge and report credit of the account and its badge preferences, earning or paused.
 */
@Service
public class AccountService {

  public interface Store {
    boolean recordMessage(UUID messageId);
    void lockAccount(UUID userId);
    /** Every badge of the account, in every event; the number deleted. */
    int deleteProgress(UUID userId);
    /** Every report credit of the account, in every event; the number deleted. */
    int deleteCredits(UUID userId);
    /** The account's preferences and, by cascade, US-57 attendance keys. Returns the preference row count. */
    int deletePreferences(UUID userId);
  }

  /** {@code DELETED_ACCOUNT}: a status that came after the deletion, so it was dropped (spec US-05 D4). */
  public enum Outcome { APPLIED, STALE, DUPLICATE, DELETED_ACCOUNT }

  /** What one UserDeleted changed: its outcome and the counts of the listener's log line (spec US-05 D6). */
  public record Result(Outcome outcome, int badges, int credits, int preferences) {}

  private final Store store;
  private final AccountStatuses statuses;

  public AccountService(Store store, AccountStatuses statuses) {
    this.store = store;
    this.statuses = statuses;
  }

  @Transactional
  public Outcome apply(UUID messageId, AccountStatusChange change) {
    if (!store.recordMessage(messageId)) {
      return Outcome.DUPLICATE;
    }
    if (statuses.upsertIfNewer(change, Instant.now())) {
      return Outcome.APPLIED;
    }
    return statuses.find(change.userId()).filter(AccountStatus.Deleted::equals).isPresent()
        ? Outcome.DELETED_ACCOUNT : Outcome.STALE;
  }

  @Transactional
  public Result apply(UUID messageId, AccountDeletion deletion) {
    if (!store.recordMessage(messageId)) {
      return new Result(Outcome.DUPLICATE, 0, 0, 0);
    }
    var userId = deletion.userId();
    // Both badge listeners and BadgePreferencesService take the same lock: what is in progress ends first and is deleted
    // here, and what comes later finds the tombstone. One comes by another queue and the other by HTTP, so only the
    // lock orders them.
    store.lockAccount(userId);
    statuses.markDeleted(userId, deletion.version(), deletion.deletedAt());
    return new Result(Outcome.APPLIED, store.deleteProgress(userId), store.deleteCredits(userId),
        store.deletePreferences(userId));
  }
}
