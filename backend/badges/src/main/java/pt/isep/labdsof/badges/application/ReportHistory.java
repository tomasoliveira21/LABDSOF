package pt.isep.labdsof.badges.application;

import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.isep.labdsof.badges.domain.AccountStatus;
import pt.isep.labdsof.badges.domain.BadgeProgress.Tier;
import pt.isep.labdsof.badges.domain.BadgeProgress.Track;
import pt.isep.labdsof.badges.domain.ReportCredit;

@Service
public class ReportHistory {

  public record Counts(int total, int inEvent) {}

  public interface Store extends BadgePreferencesService.Store {
    boolean recordMessage(UUID messageId);
    boolean withdrawExisting(ReportCredit credit);
    boolean applyIfNewer(ReportCredit credit);
    Counts confirmedCounts(UUID userId, UUID eventId);
    void saveProgress(UUID userId, Track track, UUID eventId, int count, Tier tier);
    void removeProgress(UUID userId, Track track, UUID eventId);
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
    var counts = store.confirmedCounts(userId, credit.eventId());
    update(userId, Track.ReportHistory, null, counts.total());
    update(userId, Track.EventReporter, credit.eventId(), counts.inEvent());
    return Outcome.UPDATED;
  }

  private void update(UUID userId, Track track, UUID eventId, int count) {
    if (count == 0) {
      store.removeProgress(userId, track, eventId);
    } else {
      store.saveProgress(userId, track, eventId, count, Tier.forCount(count));
    }
  }
}
