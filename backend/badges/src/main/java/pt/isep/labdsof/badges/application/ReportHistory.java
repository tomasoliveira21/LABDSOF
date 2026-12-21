package pt.isep.labdsof.badges.application;

import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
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

  public enum Outcome { DUPLICATE, DISABLED, STALE, UPDATED }

  private final Store store;
  private final boolean earningEnabled;

  public ReportHistory(Store store, @Value("${farol.badges.earning-enabled:false}") boolean earningEnabled) {
    this.earningEnabled = earningEnabled;
    this.store = store;
  }

  @Transactional
  public Outcome apply(UUID messageId, ReportCredit credit) {
    if (!store.recordMessage(messageId)) {
      return Outcome.DUPLICATE;
    }
    // Until US-56, consume once without linking an account to a report unless explicitly enabled.
    if (!earningEnabled) {
      return Outcome.DISABLED;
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
