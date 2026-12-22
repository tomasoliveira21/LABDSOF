package pt.isep.labdsof.authusers.application;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import pt.isep.labdsof.authusers.domain.AccountStatus;
import pt.isep.labdsof.authusers.domain.UserAccount;

/** US-05 D28: who is refused before any operation runs. */
class CallerServiceTest {

  private static final Instant NOW = Instant.parse("2027-04-30T10:15:30Z");

  private final InMemoryPorts ports = new InMemoryPorts();
  private final CallerService service = new CallerService(ports, ports);
  private final UUID rita = UUID.randomUUID();

  private void account(AccountStatus status) {
    ports.accounts.put(rita, new UserAccount(rita, "rita@farol.test", true, "Rita", status, 1, NOW, NOW));
  }

  @Test
  @DisplayName("US-05 D28 an Active account and a caller with no account yet pass")
  void usableCallersPass() {
    assertThatCode(() -> service.requireUsable(rita)).doesNotThrowAnyException();
    account(AccountStatus.Active);
    assertThatCode(() -> service.requireUsable(rita)).doesNotThrowAnyException();
  }

  @Test
  @DisplayName("US-05 D28 a disabled account, one being deleted and a deleted one are refused, each as itself")
  void unusableCallersAreRefused() {
    account(AccountStatus.Disabled);
    assertThatThrownBy(() -> service.requireUsable(rita)).isInstanceOf(AccountDisabledException.class);
    account(AccountStatus.DeletionPending);
    assertThatThrownBy(() -> service.requireUsable(rita)).isInstanceOf(AccountDeletionPendingException.class);
    ports.accounts.clear();
    ports.tombstones.add(rita);
    assertThatThrownBy(() -> service.requireUsable(rita)).isExactlyInstanceOf(AccountUnavailableException.class);
  }

  @Test
  @DisplayName("US-05 AC-5 a deletion that ends between the two reads is seen")
  void aDeletionThatEndsBetweenTheReadsIsSeen() {
    ports.deletionAfterTheRead = () -> ports.tombstones.add(rita);

    assertThatThrownBy(() -> service.requireUsable(rita)).isInstanceOf(AccountUnavailableException.class);
  }
}
