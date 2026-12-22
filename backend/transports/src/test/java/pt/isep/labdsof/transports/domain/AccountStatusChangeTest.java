package pt.isep.labdsof.transports.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AccountStatusChangeTest {

  private static final UUID USER = UUID.randomUUID();

  @Test
  @DisplayName("US-05 D7 an account status change is Active or Disabled, by a version of at least 1")
  void activeOrDisabled() {
    assertThat(new AccountStatusChange(USER, AccountStatus.Active, 1).status()).isEqualTo(AccountStatus.Active);
    assertThat(new AccountStatusChange(USER, AccountStatus.Disabled, 2).version()).isEqualTo(2);
  }

  @Test
  @DisplayName("US-05 D7 an account status change needs a user, a status other than Deleted and a version")
  void refusesWhatIsNotAStatusChange() {
    assertThatThrownBy(() -> new AccountStatusChange(null, AccountStatus.Active, 1))
        .isInstanceOf(NullPointerException.class).hasMessage("userId");
    assertThatThrownBy(() -> new AccountStatusChange(USER, null, 1))
        .isInstanceOf(IllegalArgumentException.class).hasMessage("status must be Active or Disabled, not null");
    assertThatThrownBy(() -> new AccountStatusChange(USER, AccountStatus.Deleted, 1))
        .isInstanceOf(IllegalArgumentException.class).hasMessage("status must be Active or Disabled, not Deleted");
    assertThatThrownBy(() -> new AccountStatusChange(USER, AccountStatus.Active, 0))
        .isInstanceOf(IllegalArgumentException.class).hasMessage("version must be at least 1");
  }
}
