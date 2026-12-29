package pt.isep.labdsof.badges.application;

import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.isep.labdsof.badges.domain.AccountStatus;
import pt.isep.labdsof.badges.domain.BadgeProgress.Tier;
import pt.isep.labdsof.badges.domain.BadgeProgress.Track;
import pt.isep.labdsof.badges.domain.BadgeSettings;

/** US-57. A replay can have the same message ID or a fresh ID for the same attendance. */
@Service
public class EventAttendance {
  public interface Store {
    boolean recordMessage(UUID messageId);
    void lockAccount(UUID userId);
    BadgeSettings settings(UUID userId);
    boolean creditAttendance(UUID userId, UUID eventId);
    int attendanceCount(UUID userId);
    void saveProgress(UUID userId, Track track, UUID eventId, int count, Tier tier);
  }

  public enum Outcome { DUPLICATE, DELETED_ACCOUNT, DISABLED, ALREADY_COUNTED, UPDATED }

  private final Store store;
  private final AccountStatuses accounts;

  public EventAttendance(Store store, AccountStatuses accounts) {
    this.store = store;
    this.accounts = accounts;
  }

  @Transactional
  public Outcome apply(UUID messageId, UUID userId, UUID eventId, Instant checkedInAt) {
    if (!store.recordMessage(messageId)) {
      return Outcome.DUPLICATE;
    }
    // Serialize with opt-in, deletion and other check-ins, including deliveries from a different queue.
    store.lockAccount(userId);
    if (accounts.find(userId).filter(AccountStatus.Deleted::equals).isPresent()) {
      return Outcome.DELETED_ACCOUNT;
    }
    if (!store.settings(userId).accepts(checkedInAt)) {
      return Outcome.DISABLED;
    }
    if (!store.creditAttendance(userId, eventId)) {
      return Outcome.ALREADY_COUNTED;
    }
    int count = store.attendanceCount(userId);
    store.saveProgress(userId, Track.EventAttendance, null, count, Tier.forCount(count));
    return Outcome.UPDATED;
  }
}
