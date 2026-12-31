package pt.isep.labdsof.authusers.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import pt.isep.labdsof.authusers.application.MemberAudit.Refusal;
import pt.isep.labdsof.authusers.application.MyMemberships.Status;
import pt.isep.labdsof.authusers.domain.AccountStatus;
import pt.isep.labdsof.authusers.domain.EventMembership;
import pt.isep.labdsof.authusers.domain.EventRole;
import pt.isep.labdsof.authusers.domain.MembershipChange;
import pt.isep.labdsof.authusers.domain.UserAccount;

/** US-15: an EventAdmin gives a member of the event another role, with the ports faked. */
class ChangeMemberRoleServiceTest {

  private static final Instant NOW = Instant.parse("2027-04-30T10:15:30.123456Z");

  private final InMemoryPorts ports = new InMemoryPorts();
  private final Clock clock = Clock.fixed(NOW.plusNanos(789), ZoneOffset.UTC);
  private final ChangeMemberRoleService service = new ChangeMemberRoleService(
      new EventAdmins(ports, ports, clock), ports, ports, ports, ports, ports, clock);
  private final UUID event = UUID.randomUUID();
  private final UUID team = UUID.randomUUID();
  private final UUID sofia = UUID.randomUUID();
  private final UUID rita = UUID.randomUUID();

  @BeforeEach
  void anEventWithOneAdminAndOneMember() {
    ports.eventCopy(event, "Queima das Fitas 2027", Status.Published);
    account(sofia, "Sofia Organiser", AccountStatus.Active);
    account(rita, "Rita Participante", AccountStatus.Active);
    ports.member(new EventMembership(event, sofia, EventRole.EventAdmin, List.of(), 1));
    ports.member(new EventMembership(event, rita, EventRole.RegularUser, List.of(team), 3));
  }

  private void account(UUID userId, String name, AccountStatus status) {
    ports.accounts.put(userId,
        new UserAccount(userId, userId + "@farol.test", true, name, status, 1, NOW, NOW));
  }

  private void ritaIsEventAdmin() {
    ports.member(new EventMembership(event, rita, EventRole.EventAdmin, List.of(team), 4));
  }

  private EventRole roleOf(UUID userId) {
    return ports.find(event, userId).orElseThrow().role();
  }

  private void nothingWasWritten() {
    assertThat(ports.roleWrites).isEmpty();
    assertThat(ports.outbox).isEmpty();
    assertThat(ports.roleChanges).isEmpty();
    assertThat(ports.auditedRoles).isEmpty();
  }

  @Test
  @DisplayName("US-15 AC-1 a RegularUser made EventAdmin keeps their teams, and the change is published and recorded")
  void aRegularUserIsMadeEventAdmin() {
    var changed = service.change(sofia, event, rita, EventRole.EventAdmin);

    var expected = new EventMembership(event, rita, EventRole.EventAdmin, List.of(team), 4);
    assertThat(changed).isEqualTo(new ChangeMemberRoleService.Changed(expected, "Rita Participante"));
    assertThat(ports.find(event, rita)).contains(expected);
    assertThat(ports.lockedAccounts).containsExactly(rita); // US-05 D24
    assertThat(ports.locked).containsExactly(rita);
    assertThat(ports.outbox).singleElement().satisfies(sent -> {
      assertThat(sent.type()).isEqualTo("MembershipChanged");
      assertThat(sent.payload()).containsEntry("role", "EventAdmin").containsEntry("userId", rita.toString());
    });
    assertThat(ports.roleChanges).containsExactly(
        new MembershipChange(event, rita, EventRole.EventAdmin, sofia, "Sofia Organiser", NOW));
    assertThat(ports.auditedRoles).containsExactly(
        new InMemoryPorts.RoleChanged(sofia, event, rita, EventRole.EventAdmin, NOW));
  }

  @Test
  @DisplayName("US-15 AC-2 an EventAdmin made RegularUser again keeps their teams, and is refused from then on")
  void anEventAdminIsMadeRegularUserAgain() {
    ritaIsEventAdmin();

    var changed = service.change(sofia, event, rita, EventRole.RegularUser);

    assertThat(changed.membership())
        .isEqualTo(new EventMembership(event, rita, EventRole.RegularUser, List.of(team), 5));
    assertThat(ports.outbox).hasSize(1);
    assertThat(ports.roleChanges).singleElement()
        .satisfies(change -> assertThat(change.role()).isEqualTo(EventRole.RegularUser));
    assertThatThrownBy(() -> service.change(rita, event, sofia, EventRole.RegularUser))
        .isInstanceOf(NotAnEventAdminException.class);
    assertThat(roleOf(sofia)).isEqualTo(EventRole.EventAdmin);
  }

  @Test
  @DisplayName("US-15 AC-3 the last EventAdmin cannot remove their own role, and the refusal names the event")
  void theLastEventAdminKeepsTheRole() {
    var refused = catchThrowableOfType(LastEventAdminException.class,
        () -> service.change(sofia, event, sofia, EventRole.RegularUser));

    assertThat(refused.events()).containsExactly(new AccountDeletions.LeftEvent(event, "Queima das Fitas 2027"));
    assertThat(roleOf(sofia)).isEqualTo(EventRole.EventAdmin);
    assertThat(ports.refusals).containsExactly(
        new InMemoryPorts.Refused(sofia, event, Refusal.LAST_EVENT_ADMIN, NOW));
    nothingWasWritten();
  }

  @ParameterizedTest
  @EnumSource(value = AccountStatus.class, names = "Active", mode = EnumSource.Mode.EXCLUDE)
  @DisplayName("US-15 AC-3 an EventAdmin whose account is not active does not count")
  void anEventAdminWhoIsNotActiveDoesNotCount(AccountStatus status) {
    ritaIsEventAdmin();
    account(rita, "Rita Participante", status);

    assertThatThrownBy(() -> service.change(sofia, event, sofia, EventRole.RegularUser))
        .isInstanceOf(LastEventAdminException.class);
    nothingWasWritten();
  }

  @Test
  @DisplayName("US-15 AC-3 an EventAdmin of another event does not count, and an event with no copy has no name")
  void anEventAdminOfAnotherEventDoesNotCount() {
    ports.member(new EventMembership(UUID.randomUUID(), rita, EventRole.EventAdmin, List.of(), 1));
    ports.eventCopies.clear();

    var refused = catchThrowableOfType(LastEventAdminException.class,
        () -> service.change(sofia, event, sofia, EventRole.RegularUser));

    assertThat(refused.events()).containsExactly(new AccountDeletions.LeftEvent(event, null));
  }

  @Test
  @DisplayName("US-15 AC-3 with another EventAdmin, one may remove their own role")
  void anEventAdminMayLeaveTheRoleToAnother() {
    ritaIsEventAdmin();

    service.change(sofia, event, sofia, EventRole.RegularUser);

    assertThat(roleOf(sofia)).isEqualTo(EventRole.RegularUser);
  }

  @ParameterizedTest
  @EnumSource(EventRole.class)
  @DisplayName("US-15 D4 the role the member already has changes, publishes and records nothing")
  void theSameRoleChangesNothing(EventRole role) {
    var member = role == EventRole.EventAdmin ? sofia : rita;
    var before = ports.find(event, member).orElseThrow();

    assertThat(service.change(sofia, event, member, role).membership()).isEqualTo(before);
    nothingWasWritten();
  }

  @ParameterizedTest
  @EnumSource(value = AccountStatus.class, names = "Active", mode = EnumSource.Mode.EXCLUDE)
  @DisplayName("US-15 D5 an account that is not active is not made EventAdmin, but loses the role")
  void anAccountThatIsNotActiveOnlyLosesTheRole(AccountStatus status) {
    account(rita, "Rita Participante", status);

    assertThatThrownBy(() -> service.change(sofia, event, rita, EventRole.EventAdmin))
        .isInstanceOf(EventNotFoundException.class);
    assertThat(ports.refusals).containsExactly(
        new InMemoryPorts.Refused(sofia, event, Refusal.NO_SUCH_MEMBER, NOW));
    nothingWasWritten();

    ritaIsEventAdmin();
    service.change(sofia, event, rita, EventRole.RegularUser);
    assertThat(roleOf(rita)).isEqualTo(EventRole.RegularUser);
  }

  @ParameterizedTest
  @EnumSource(EventRole.class)
  @DisplayName("US-15 D1 a user who has not joined the event is a 404, and no membership is created")
  void whoHasNotJoinedIsNotFound(EventRole role) {
    var stranger = UUID.randomUUID();
    account(stranger, "Not A Member", AccountStatus.Active);

    assertThatThrownBy(() -> service.change(sofia, event, stranger, role))
        .isInstanceOf(EventNotFoundException.class);

    assertThat(ports.find(event, stranger)).isEmpty();
    assertThat(ports.refusals).extracting(InMemoryPorts.Refused::refusal).containsExactly(Refusal.NO_SUCH_MEMBER);
    nothingWasWritten();
  }

  @Test
  @DisplayName("US-15 AC-1 a RegularUser and a stranger change nothing, and take no lock")
  void onlyAnEventAdminChangesARole() {
    assertThatThrownBy(() -> service.change(rita, event, rita, EventRole.EventAdmin))
        .isInstanceOf(NotAnEventAdminException.class);
    assertThatThrownBy(() -> service.change(UUID.randomUUID(), event, rita, EventRole.EventAdmin))
        .isInstanceOf(EventNotFoundException.class);

    assertThat(ports.lockedEvents).isEmpty();
    assertThat(ports.lockedAccounts).isEmpty();
    nothingWasWritten();
  }

  @ParameterizedTest
  @EnumSource(value = Status.class, names = {"Suspended", "Closed"})
  @DisplayName("US-15 D9 a suspended or closed event takes no change of role, and nothing is locked")
  void aSuspendedOrClosedEventTakesNoChange(Status status) {
    ports.eventCopy(event, "Queima das Fitas 2027", status);

    for (var role : EventRole.values()) {
      assertThatThrownBy(() -> service.change(sofia, event, rita, role)).isInstanceOf(EventNotOpenException.class);
    }
    assertThatThrownBy(() -> service.change(rita, event, rita, EventRole.EventAdmin))
        .isInstanceOf(NotAnEventAdminException.class);

    assertThat(ports.lockedEvents).isEmpty();
    assertThat(ports.lockedAccounts).isEmpty();
    nothingWasWritten();
  }

  @Test
  @DisplayName("US-15 D9 a draft takes a change of role, and so does an event with no copy yet")
  void aDraftTakesAChange() {
    ports.eventCopy(event, "Queima das Fitas 2027", Status.Draft);
    service.change(sofia, event, rita, EventRole.EventAdmin);
    assertThat(roleOf(rita)).isEqualTo(EventRole.EventAdmin);

    ports.eventCopies.clear();
    service.change(sofia, event, rita, EventRole.RegularUser);
    assertThat(roleOf(rita)).isEqualTo(EventRole.RegularUser);
  }

  @Test
  @DisplayName("US-15 D3 a caller who lost the role while waiting for the lock is refused")
  void aCallerWhoLostTheRoleMeanwhileIsRefused() {
    ritaIsEventAdmin();
    ports.changeBeforeTheLock =
        () -> ports.member(new EventMembership(event, sofia, EventRole.RegularUser, List.of(), 2));

    assertThatThrownBy(() -> service.change(sofia, event, rita, EventRole.RegularUser))
        .isInstanceOf(NotAnEventAdminException.class);

    assertThat(roleOf(rita)).isEqualTo(EventRole.EventAdmin);
    nothingWasWritten();
  }
}
