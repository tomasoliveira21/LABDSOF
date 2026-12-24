package pt.isep.labdsof.events.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import pt.isep.labdsof.events.application.AccountDeletionService.Result;
import pt.isep.labdsof.events.application.LocalCopyService.Outcome;
import pt.isep.labdsof.events.domain.AccountDeletion;
import pt.isep.labdsof.events.domain.AccountStatus;
import pt.isep.labdsof.events.domain.AccountStatusChange;
import pt.isep.labdsof.events.domain.GlobalRole;
import pt.isep.labdsof.events.domain.GlobalRoleGrant;
import pt.isep.labdsof.events.domain.Membership;
import pt.isep.labdsof.events.domain.Membership.Role;
import pt.isep.labdsof.events.domain.Membership.Status;

class AccountDeletionServiceTest {

  private static final Instant DELETED_AT = Instant.parse("2027-05-08T23:14:05Z");
  private static final UUID USER = UUID.randomUUID();
  private static final UUID OTHER = UUID.randomUUID();
  private static final UUID FIRST = UUID.randomUUID();
  private static final UUID SECOND = UUID.randomUUID();

  private final InMemoryPorts ports = new InMemoryPorts();
  private final AccountDeletionService service = new AccountDeletionService(ports, ports, ports, ports, ports);

  private void member(UUID eventId, UUID userId, Role role) {
    ports.upsertIfNewer(new Membership(eventId, userId, role, Status.Active, Set.of(), 1));
  }

  private void farolAdmin(UUID userId) {
    ports.upsertIfNewer(new GlobalRoleGrant(userId, GlobalRole.FarolAdmin, true, 1));
  }

  @Test
  @DisplayName("US-05 AC-1 a deleted member of two events and FarolAdmin loses the copies of both memberships and "
      + "the grant, and the account is tombstoned")
  void theCopiesAreDeletedAndTheAccountTombstoned() {
    member(FIRST, USER, Role.EventAdmin);
    member(SECOND, USER, Role.RegularUser);
    farolAdmin(USER);
    var message = UUID.randomUUID();
    ports.add(new OutgoingEvent(UUID.randomUUID(), OutgoingEvent.EXCHANGE, "check-in.recorded", "CheckInRecorded",
        1, DELETED_AT.minusSeconds(1), FIRST, USER.toString(), java.util.Map.of("userId", USER.toString())));

    assertThat(service.apply(message, new AccountDeletion(USER, DELETED_AT, 4)))
        .isEqualTo(new Result(Outcome.APPLIED, 2, 1));

    assertThat(ports.membership(FIRST, USER)).isEmpty();
    assertThat(ports.membership(SECOND, USER)).isEmpty();
    assertThat(ports.isFarolAdmin(USER)).isFalse();
    assertThat(ports.statuses.get(USER)).isEqualTo(new InMemoryPorts.StoredStatus(AccountStatus.Deleted, 4,
        DELETED_AT));
    assertThat(ports.processed).containsExactly(message);
    assertThat(ports.published).isEmpty();
  }

  @Test
  @DisplayName("US-05 AC-iso another member's copies are untouched")
  void anotherMembersCopiesAreUntouched() {
    member(FIRST, USER, Role.EventAdmin);
    member(FIRST, OTHER, Role.EventAdmin);
    farolAdmin(OTHER);

    service.apply(UUID.randomUUID(), new AccountDeletion(USER, DELETED_AT, 4));

    assertThat(ports.membership(FIRST, OTHER)).isPresent();
    assertThat(ports.isFarolAdmin(OTHER)).isTrue();
    assertThat(ports.find(OTHER)).isEmpty();
  }

  @Test
  @DisplayName("US-05 D6 a second UserDeleted changes nothing")
  void aSecondUserDeletedChangesNothing() {
    var message = UUID.randomUUID();
    service.apply(message, new AccountDeletion(USER, DELETED_AT, 4));
    member(FIRST, USER, Role.RegularUser); // only to see that a duplicate deletes nothing

    assertThat(service.apply(message, new AccountDeletion(USER, DELETED_AT.plusSeconds(60), 5)))
        .isEqualTo(new Result(Outcome.DUPLICATE, 0, 0));

    assertThat(ports.membership(FIRST, USER)).isPresent();
    assertThat(ports.statuses.get(USER).version()).isEqualTo(4);
    assertThat(ports.statuses.get(USER).changedAt()).isEqualTo(DELETED_AT);
  }

  @Test
  @DisplayName("US-05 D6 a user Events never saw is tombstoned, so a later message about them is dropped")
  void aUserNeverSeenIsTombstoned() {
    assertThat(service.apply(UUID.randomUUID(), new AccountDeletion(USER, DELETED_AT, 1)))
        .isEqualTo(new Result(Outcome.APPLIED, 0, 0));

    assertThat(ports.find(USER)).contains(AccountStatus.Deleted);
  }

  @Test
  @DisplayName("US-05 D3 a disabled account is deleted with the larger version kept")
  void aDisabledAccountIsDeleted() {
    ports.upsertIfNewer(new AccountStatusChange(USER, AccountStatus.Disabled, 6), DELETED_AT.minusSeconds(5));

    service.apply(UUID.randomUUID(), new AccountDeletion(USER, DELETED_AT, 4));

    assertThat(ports.statuses.get(USER)).isEqualTo(new InMemoryPorts.StoredStatus(AccountStatus.Deleted, 6,
        DELETED_AT));
  }
}
