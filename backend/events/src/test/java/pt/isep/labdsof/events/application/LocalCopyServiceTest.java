package pt.isep.labdsof.events.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import pt.isep.labdsof.events.application.LocalCopyService.Outcome;
import pt.isep.labdsof.events.domain.AccountStatus;
import pt.isep.labdsof.events.domain.AccountStatusChange;
import pt.isep.labdsof.events.domain.GlobalRole;
import pt.isep.labdsof.events.domain.GlobalRoleGrant;
import pt.isep.labdsof.events.domain.Membership;
import pt.isep.labdsof.events.domain.Membership.Role;
import pt.isep.labdsof.events.domain.Membership.Status;

class LocalCopyServiceTest {

  private static final UUID EVENT = UUID.randomUUID();
  private static final UUID USER = UUID.randomUUID();

  private static final Instant NOW = Instant.parse("2027-05-08T23:14:05Z");

  private final InMemoryPorts ports = new InMemoryPorts();
  private final LocalCopyService service =
      new LocalCopyService(ports, ports, ports, ports, Clock.fixed(NOW, ZoneOffset.UTC));

  private static Membership membership(Role role, Status status, Set<UUID> teams, long version) {
    return new Membership(EVENT, USER, role, status, teams, version);
  }

  private Membership stored() {
    return ports.membership(EVENT, USER).orElseThrow();
  }

  @Test
  @DisplayName("192 AC-6 a MembershipChanged is applied, a duplicate messageId changes nothing")
  void appliedAndDuplicate() {
    var message = UUID.randomUUID();

    assertThat(service.apply(message, membership(Role.RegularUser, Status.Active, Set.of(), 1)))
        .isEqualTo(Outcome.APPLIED);
    assertThat(service.apply(message, membership(Role.EventAdmin, Status.Active, Set.of(), 2)))
        .isEqualTo(Outcome.DUPLICATE);

    assertThat(stored().role()).isEqualTo(Role.RegularUser);
    assertThat(stored().version()).isEqualTo(1);
    assertThat(ports.processed).containsExactly(message);
  }

  @Test
  @DisplayName("192 AC-6 an older or equal MembershipChanged version changes nothing")
  void olderOrEqualVersionChangesNothing() {
    service.apply(UUID.randomUUID(), membership(Role.RegularUser, Status.Active, Set.of(), 5));

    assertThat(service.apply(UUID.randomUUID(), membership(Role.EventAdmin, Status.Removed, Set.of(), 4)))
        .isEqualTo(Outcome.STALE);
    assertThat(service.apply(UUID.randomUUID(), membership(Role.EventAdmin, Status.Removed, Set.of(), 5)))
        .isEqualTo(Outcome.STALE);

    assertThat(stored()).isEqualTo(membership(Role.RegularUser, Status.Active, Set.of(), 5));
  }

  @Test
  @DisplayName("192 AC-6 a removed membership stays removed when an older Active version arrives late")
  void removedStaysRemoved() {
    service.apply(UUID.randomUUID(), membership(Role.RegularUser, Status.Removed, Set.of(), 3));

    var late = service.apply(UUID.randomUUID(), membership(Role.RegularUser, Status.Active, Set.of(), 2));

    assertThat(late).isEqualTo(Outcome.STALE);
    assertThat(stored().status()).isEqualTo(Status.Removed);
    assertThat(stored().isActive()).isFalse();
  }

  @Test
  @DisplayName("192 AC-6 a newer version replaces the role, status and teams")
  void newerVersionReplaces() {
    var team = UUID.randomUUID();
    service.apply(UUID.randomUUID(), membership(Role.RegularUser, Status.Active, Set.of(), 1));

    var outcome = service.apply(UUID.randomUUID(), membership(Role.EventAdmin, Status.Removed, Set.of(team), 2));

    assertThat(outcome).isEqualTo(Outcome.APPLIED);
    assertThat(stored()).isEqualTo(membership(Role.EventAdmin, Status.Removed, Set.of(team), 2));
  }

  @Test
  @DisplayName("US-06 AC-2 a GlobalRoleChanged makes the caller a FarolAdmin, and a duplicate changes nothing")
  void aGlobalRoleChangedGrantsTheRole() {
    var message = UUID.randomUUID();

    assertThat(service.apply(message, grant(true, 1))).isEqualTo(Outcome.APPLIED);
    assertThat(ports.isFarolAdmin(USER)).isTrue();

    // The same messageId again: processed_message decides, so the revoke in it is never applied
    assertThat(service.apply(message, grant(false, 2))).isEqualTo(Outcome.DUPLICATE);
    assertThat(ports.isFarolAdmin(USER)).isTrue();
  }

  @Test
  @DisplayName("US-06 AC-2 a revoke takes the role away, and an older grant arriving late does not give it back")
  void aRevokeTakesTheRoleAwayAndAnOlderGrantDoesNotGiveItBack() {
    service.apply(UUID.randomUUID(), grant(true, 1));

    assertThat(service.apply(UUID.randomUUID(), grant(false, 2))).isEqualTo(Outcome.APPLIED);
    assertThat(ports.isFarolAdmin(USER)).isFalse();

    // The row is kept on a revoke (D2), which is what lets the version reject this late grant
    assertThat(service.apply(UUID.randomUUID(), grant(true, 1))).isEqualTo(Outcome.STALE);
    assertThat(service.apply(UUID.randomUUID(), grant(true, 2))).isEqualTo(Outcome.STALE);
    assertThat(ports.isFarolAdmin(USER)).isFalse();
  }

  @Test
  @DisplayName("US-06 AC-2 a user no GlobalRoleChanged ever mentioned is not a FarolAdmin")
  void aUserWithNoGrantIsNotAFarolAdmin() {
    assertThat(ports.isFarolAdmin(USER)).isFalse();
    assertThat(ports.isFarolAdmin(UUID.randomUUID())).isFalse();
  }

  @Test
  @DisplayName("US-05 AC-5 a MembershipChanged for a deleted user is dropped, and its message is processed")
  void aMembershipOfADeletedUserIsDropped() {
    ports.markDeleted(USER, 4, NOW);
    var message = UUID.randomUUID();

    assertThat(service.apply(message, membership(Role.EventAdmin, Status.Active, Set.of(), 9)))
        .isEqualTo(Outcome.DELETED_ACCOUNT);

    assertThat(ports.membership(EVENT, USER)).isEmpty();
    assertThat(ports.processed).containsExactly(message);
    assertThat(service.apply(message, membership(Role.EventAdmin, Status.Active, Set.of(), 9)))
        .isEqualTo(Outcome.DUPLICATE);
  }

  @Test
  @DisplayName("US-05 AC-5 a GlobalRoleChanged for a deleted user is dropped, and its message is processed")
  void aGrantOfADeletedUserIsDropped() {
    ports.markDeleted(USER, 4, NOW);
    var message = UUID.randomUUID();

    assertThat(service.apply(message, grant(true, 9))).isEqualTo(Outcome.DELETED_ACCOUNT);

    assertThat(ports.isFarolAdmin(USER)).isFalse();
    assertThat(ports.grants).isEmpty();
    assertThat(ports.processed).containsExactly(message);
    assertThat(service.apply(message, grant(true, 9))).isEqualTo(Outcome.DUPLICATE);
  }

  @Test
  @DisplayName("US-05 D4 only a deleted account drops a message: a disabled one still gets its copies")
  void onlyADeletedAccountDropsAMessage() {
    ports.upsertIfNewer(new AccountStatusChange(USER, AccountStatus.Disabled, 2), NOW);

    assertThat(service.apply(UUID.randomUUID(), membership(Role.RegularUser, Status.Active, Set.of(), 1)))
        .isEqualTo(Outcome.APPLIED);
    assertThat(service.apply(UUID.randomUUID(), grant(true, 1))).isEqualTo(Outcome.APPLIED);

    assertThat(ports.membership(EVENT, USER)).isPresent();
    assertThat(ports.isFarolAdmin(USER)).isTrue();
  }

  @Test
  @DisplayName("US-05 D3 a UserStatusChanged is applied by version, at the time it is applied")
  void aStatusChangeIsAppliedByVersion() {
    var message = UUID.randomUUID();

    assertThat(service.apply(message, status(AccountStatus.Disabled, 2))).isEqualTo(Outcome.APPLIED);
    assertThat(ports.find(USER)).contains(AccountStatus.Disabled);
    assertThat(ports.statuses.get(USER).changedAt()).isEqualTo(NOW);

    assertThat(service.apply(message, status(AccountStatus.Active, 3))).isEqualTo(Outcome.DUPLICATE);
    assertThat(service.apply(UUID.randomUUID(), status(AccountStatus.Active, 2))).isEqualTo(Outcome.STALE);
    assertThat(service.apply(UUID.randomUUID(), status(AccountStatus.Active, 1))).isEqualTo(Outcome.STALE);
    assertThat(ports.find(USER)).contains(AccountStatus.Disabled);

    assertThat(service.apply(UUID.randomUUID(), status(AccountStatus.Active, 3))).isEqualTo(Outcome.APPLIED);
    assertThat(ports.find(USER)).contains(AccountStatus.Active);
    assertThat(ports.processed).hasSize(4);
  }

  @Test
  @DisplayName("US-05 D3 Deleted never goes back: a later UserStatusChanged for a deleted user is dropped")
  void deletedNeverGoesBack() {
    ports.markDeleted(USER, 4, NOW);

    assertThat(service.apply(UUID.randomUUID(), status(AccountStatus.Active, 9)))
        .isEqualTo(Outcome.DELETED_ACCOUNT);

    assertThat(ports.find(USER)).contains(AccountStatus.Deleted);
    assertThat(ports.statuses.get(USER).version()).isEqualTo(4);
  }

  private static AccountStatusChange status(AccountStatus status, long version) {
    return new AccountStatusChange(USER, status, version);
  }

  private static GlobalRoleGrant grant(boolean granted, long version) {
    return new GlobalRoleGrant(USER, GlobalRole.FarolAdmin, granted, version);
  }
}
