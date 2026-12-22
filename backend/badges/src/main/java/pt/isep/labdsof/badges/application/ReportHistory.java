package pt.isep.labdsof.badges.application;

import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.isep.labdsof.badges.domain.AccountStatus;
import pt.isep.labdsof.badges.domain.BadgeProgress.Tier;
import pt.isep.labdsof.badges.domain.ReportCredit;

@Service
public class ReportHistory {

  public interface Store extends BadgePreferencesService.Store {
    boolean recordMessage(UUID messageId);
    boolean withdrawExisting(ReportCredit credit);
    boolean applyIfNewer(ReportCredit credit);
    int confirmedCount(UUID userId);
    void saveHistory(UUID userId, int count, Tier tier);
    void removeHistory(UUID userId);
  }

  /** {@code DELETED_ACCOUNT}: the reporter's account is deleted, so the decision earns nothing (spec US-05 D21). */
  public enum Outcome { DUPLICATE, DISABLED, DELETED_ACCOUNT, STALE, UPDATED }

  private final Store store;
  private final AccountStatuses accounts;

  public ReportHistory(Store store, AccountStatuses accounts) {
    this.accounts = accounts;
    this.store = store;
  }

  @Transactional
  public Outcome apply(UUID messageId, ReportCredit credit, Instant decidedAt) {
    if (!store.recordMessage(messageId)) {
      return Outcome.DUPLICATE;
    }
    var userId = credit.userId();
    store.lockAccount(userId);
    // A decision can wait in badges.reports-events while UserDeleted arrives on another queue.
    if (accounts.find(userId).filter(AccountStatus.Deleted::equals).isPresent()) {
      return Outcome.DELETED_ACCOUNT;
    }
    if (!store.settings(userId).accepts(decidedAt)) {
      // A paused account can lose an existing credit. Never create a new report link while paused.
      if (credit.confirmed() || !store.withdrawExisting(credit)) {
        return Outcome.DISABLED;
      }
    } else if (!store.applyIfNewer(credit)) {
      return Outcome.STALE;
    }
    int count = store.confirmedCount(userId);
    if (count == 0) {
      store.removeHistory(userId);
    } else {
      store.saveHistory(userId, count, Tier.forCount(count));
    }
    return Outcome.UPDATED;
  }
}
