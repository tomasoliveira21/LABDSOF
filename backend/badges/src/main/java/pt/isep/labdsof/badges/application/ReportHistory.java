package pt.isep.labdsof.badges.application;

import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.isep.labdsof.badges.domain.BadgeProgress.Tier;
import pt.isep.labdsof.badges.domain.ReportCredit;

@Service
public class ReportHistory {

  public interface Store {
    boolean recordMessage(UUID messageId);
    void lockAccount(UUID userId);
    boolean applyIfNewer(ReportCredit credit);
    int confirmedCount(UUID userId);
    void saveHistory(UUID userId, int count, Tier tier);
    void removeHistory(UUID userId);
  }

  public enum Outcome { DUPLICATE, STALE, UPDATED }

  private final Store store;

  public ReportHistory(Store store) {
    this.store = store;
  }

  @Transactional
  public Outcome apply(UUID messageId, ReportCredit credit) {
    if (!store.recordMessage(messageId)) {
      return Outcome.DUPLICATE;
    }
    // Different reports for the same account can arrive concurrently on different consumers.
    var userId = credit.userId();
    store.lockAccount(userId);
    if (!store.applyIfNewer(credit)) {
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
