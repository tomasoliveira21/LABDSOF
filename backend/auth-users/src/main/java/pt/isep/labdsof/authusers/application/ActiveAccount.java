package pt.isep.labdsof.authusers.application;

import pt.isep.labdsof.authusers.domain.AccountStatus;
import pt.isep.labdsof.authusers.domain.UserAccount;

/** The one rule for an account that may not act: disabled, or being deleted (#191 D7, US-05 D28). */
final class ActiveAccount {

  private ActiveAccount() {}

  static void require(UserAccount account) {
    if (account.status() == AccountStatus.Disabled) {
      throw new AccountDisabledException();
    }
    if (account.status() == AccountStatus.DeletionPending) {
      throw new AccountDeletionPendingException();
    }
  }
}
