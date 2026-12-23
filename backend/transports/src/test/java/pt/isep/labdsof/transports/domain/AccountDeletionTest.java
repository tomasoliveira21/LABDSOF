package pt.isep.labdsof.transports.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AccountDeletionTest {

  private static final UUID USER = UUID.randomUUID();
  private static final Instant AT = Instant.parse("2027-05-08T23:14:05Z");

  @Test
  @DisplayName("US-05 D7 an account deletion has a user, a time and a version of at least 1")
  void aDeletion() {
    assertThat(new AccountDeletion(USER, AT, 1)).isEqualTo(new AccountDeletion(USER, AT, 1));
  }

  @Test
  @DisplayName("US-05 D7 an account deletion needs a user, a time and a version")
  void refusesWhatIsNotADeletion() {
    assertThatThrownBy(() -> new AccountDeletion(null, AT, 1))
        .isInstanceOf(NullPointerException.class).hasMessage("userId");
    assertThatThrownBy(() -> new AccountDeletion(USER, null, 1))
        .isInstanceOf(NullPointerException.class).hasMessage("deletedAt");
    assertThatThrownBy(() -> new AccountDeletion(USER, AT, 0))
        .isInstanceOf(IllegalArgumentException.class).hasMessage("version must be at least 1");
  }
}
