package pt.isep.labdsof.badges.application;

import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.isep.labdsof.badges.domain.AccountStatus;
import pt.isep.labdsof.badges.domain.BadgeSettings;
import pt.isep.labdsof.badges.domain.BadgeSettings.Visibility;

@Service
public class BadgePreferencesService {

  public interface Store {
    void lockAccount(UUID userId);
    BadgeSettings settings(UUID userId);
    void saveSettings(UUID userId, boolean enabled, Visibility visibility);
  }

  private final Store store;
  private final AccountStatuses accounts;

  public BadgePreferencesService(Store store, AccountStatuses accounts) {
    this.store = store;
    this.accounts = accounts;
  }

  public BadgeSettings get(UUID userId) {
    return store.settings(userId);
  }

  @Transactional
  public BadgeSettings replace(UUID userId, boolean enabled, Visibility visibility) {
    // The listener takes the same transaction lock before deciding whether to award credit.
    store.lockAccount(userId);
    // A deletion may have ended while this call waited: writing would bring back what it erased (US-05 D22).
    if (accounts.find(userId).filter(AccountStatus.Deleted::equals).isPresent()) {
      throw new DeletedAccountException();
    }
    var current = store.settings(userId);
    if (enabled == current.earningEnabled() && visibility == current.visibility()) {
      return current;
    }
    store.saveSettings(userId, enabled, visibility);
    return store.settings(userId);
  }
}
