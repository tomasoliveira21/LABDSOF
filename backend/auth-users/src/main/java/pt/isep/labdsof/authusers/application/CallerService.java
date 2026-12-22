package pt.isep.labdsof.authusers.application;

import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Whether the caller of any operation may act at all. A deleted account, one being deleted and a disabled one are
 * refused before the operation runs, whatever it is (API outline §1.5, US-05 D28), so no operation has to remember to
 * ask. A caller with no account yet passes: {@code GET /me} creates it, and the rest have their own answer.
 */
@Service
public class CallerService {

  private final UserAccounts accounts;
  private final Tombstones tombstones;

  CallerService(UserAccounts accounts, Tombstones tombstones) {
    this.accounts = accounts;
    this.tombstones = tombstones;
  }

  @Transactional(readOnly = true)
  public void requireUsable(UUID userId) {
    // The account first and the tombstone after it, as in MeService
    var account = accounts.findById(userId);
    account.ifPresent(ActiveAccount::require);
    if (account.isEmpty() && tombstones.exists(userId)) {
      throw new AccountUnavailableException();
    }
  }
}
