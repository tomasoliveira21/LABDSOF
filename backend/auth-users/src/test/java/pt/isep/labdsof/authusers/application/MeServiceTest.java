package pt.isep.labdsof.authusers.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import pt.isep.labdsof.authusers.application.InMemoryPorts.MutableClock;
import pt.isep.labdsof.authusers.domain.AccountStatus;
import pt.isep.labdsof.authusers.domain.BootstrapAdmin;
import pt.isep.labdsof.authusers.domain.GlobalRole;
import pt.isep.labdsof.authusers.domain.TermsAcceptance;
import pt.isep.labdsof.authusers.domain.UserAccount;

class MeServiceTest {

  private static final UUID USER = UUID.fromString("11111111-2222-3333-4444-555555555555");
  private static final Instant START = Instant.parse("2026-11-17T10:00:00.123456789Z");
  private static final Instant START_MICROS = Instant.parse("2026-11-17T10:00:00.123456Z");

  private final InMemoryPorts ports = new InMemoryPorts();
  private final MutableClock clock = new MutableClock(START);
  private final MeService service = serviceWithBootstrap("daniel@farol.test");

  private MeService serviceWithBootstrap(String setting) {
    return new MeService(ports, ports, ports, ports, clock, BootstrapAdmin.of(setting), ports);
  }

  private static Identity identity(String email, Boolean verified, String name) {
    return new Identity(USER, email, verified, name);
  }

  private static Identity identity(String name, Instant issuedAt) {
    return new Identity(USER, "ana@farol.test", true, name, null, issuedAt);
  }

  private static final TermsAcceptance TERMS = new TermsAcceptance("2026-12-16", Instant.parse("2026-12-16T00:00:00Z"));

  private static Identity identityWithTerms(TermsAcceptance terms) {
    return new Identity(USER, "ana@farol.test", true, "Ana", terms);
  }

  private UserAccount stored(String email, AccountStatus status) {
    return stored(USER, email, true, status);
  }

  private UserAccount stored(UUID userId, String email, boolean emailVerified, AccountStatus status) {
    var account = new UserAccount(userId, email, emailVerified, "Ana", status, 1, START_MICROS, START_MICROS);
    ports.accounts.put(userId, account);
    return account;
  }

  private void assertNothingWritten(UserAccount accountBefore) {
    assertThat(ports.accounts).isEqualTo(accountBefore == null ? java.util.Map.of() : java.util.Map.of(USER, accountBefore));
    assertThat(ports.outbox).isEmpty();
    assertThat(ports.roles).isEmpty();
    assertThat(ports.emailUpdates).isZero();
    assertThat(ports.releasedEmails).isEmpty();
  }

  @Test
  @DisplayName("191 AC-5 a first call creates the account from the token and writes UserProfileChanged to the outbox")
  void firstCallCreatesAccountAndWritesEvent() {
    var result = service.me(identity("ana@farol.test", true, "Ana Silva"));

    var expected = new UserAccount(USER, "ana@farol.test", true, "Ana Silva", AccountStatus.Active, 1, START_MICROS,
        START_MICROS);
    assertThat(result.account()).isEqualTo(expected);
    assertThat(result.globalRoles()).isEmpty();
    assertThat(ports.accounts).containsExactly(java.util.Map.entry(USER, expected));
    assertThat(ports.outbox).hasSize(1);
    var event = ports.outbox.get(0);
    assertThat(event.type()).isEqualTo("UserProfileChanged");
    assertThat(event.exchange()).isEqualTo("farol.auth-users");
    assertThat(event.routingKey()).isEqualTo("user-profile.changed");
    assertThat(event.actorUserId()).isEqualTo(USER.toString());
    assertThat(event.occurredAt()).isEqualTo(START_MICROS);
    assertThat(event.payload()).isEqualTo(
        java.util.Map.of("userId", USER.toString(), "displayName", "Ana Silva", "version", 1L));
    assertThat(ports.roles).isEmpty();
  }

  @Test
  @DisplayName("191 AC-5 a second call returns the same account and writes no event")
  void secondCallWritesNoEvent() {
    var first = service.me(identity("ana@farol.test", true, "Ana Silva"));
    clock.advance(Duration.ofHours(1));

    var second = service.me(identity("ana@farol.test", true, "Ana Silva"));

    assertThat(second).isEqualTo(first);
    assertThat(ports.insertAttempts).as("only the first call tries to insert").isEqualTo(1);
    assertThat(ports.outbox).hasSize(1);
    assertThat(ports.emailUpdates).isZero();
    assertThat(ports.accounts).hasSize(1);
  }

  @Test
  @DisplayName("191 AC-5 a second call refreshes the e-mail from the token and keeps the display name when the token has "
      + "no iat (US-04 D4)")
  void secondCallRefreshesEmailAndKeepsName() {
    service.me(identity("ana@farol.test", true, "Ana Silva"));
    clock.advance(Duration.ofHours(1));

    var second = service.me(identity("ana.new@farol.test", true, "Another Name"));

    assertThat(second.account().email()).isEqualTo("ana.new@farol.test");
    assertThat(second.account().displayName()).isEqualTo("Ana Silva");
    assertThat(second.account().version()).isEqualTo(1);
    assertThat(second.account().createdAt()).isEqualTo(START_MICROS);
    assertThat(second.account().updatedAt()).isEqualTo(START_MICROS.plus(Duration.ofHours(1)));
    assertThat(ports.accounts.get(USER)).isEqualTo(second.account());
    assertThat(ports.emailUpdates).isEqualTo(1);
    assertThat(ports.outbox).hasSize(1);
  }

  @Test
  @DisplayName("US-04 AC-1 a later token with another name renames the account, publishes UserProfileChanged with "
      + "version 2 and audits it")
  void aLaterTokenRenamesTheAccount() {
    stored("ana@farol.test", AccountStatus.Active);
    var iat = START_MICROS.plusSeconds(30);

    var result = service.me(identity("Conceição Gonçalves", iat));

    assertThat(result.account().displayName()).isEqualTo("Conceição Gonçalves");
    assertThat(result.account().version()).isEqualTo(2);
    assertThat(result.account().displayNameAt()).isEqualTo(iat);
    assertThat(ports.accounts.get(USER)).isEqualTo(result.account());
    assertThat(ports.outbox).hasSize(1);
    var event = ports.outbox.get(0);
    assertThat(event.type()).isEqualTo("UserProfileChanged");
    assertThat(event.actorUserId()).isEqualTo(USER.toString());
    assertThat(event.payload()).isEqualTo(
        java.util.Map.of("userId", USER.toString(), "displayName", "Conceição Gonçalves", "version", 2L));
    assertThat(ports.renamedNames).containsExactly(new InMemoryPorts.Renamed(USER, 2));
  }

  @ParameterizedTest(name = "iat is the stored time minus {0} s")
  @ValueSource(longs = {0, 1})
  @DisplayName("US-04 D4 a token issued at or before the stored name's time keeps the name and publishes nothing")
  void aTokenNotAfterTheNameKeepsIt(long secondsBefore) {
    var account = stored("ana@farol.test", AccountStatus.Active);

    var result = service.me(identity("Another Name", account.displayNameAt().minusSeconds(secondsBefore)));

    assertThat(result.account()).isEqualTo(account);
    assertNothingWritten(account);
    assertThat(ports.renamedNames).isEmpty();
  }

  @Test
  @DisplayName("US-04 D4 a token without iat keeps the name and publishes nothing")
  void aTokenWithoutIatKeepsTheName() {
    var account = stored("ana@farol.test", AccountStatus.Active);

    var result = service.me(identity("Another Name", null));

    assertThat(result.account()).isEqualTo(account);
    assertNothingWritten(account);
    assertThat(ports.renamedNames).isEmpty();
  }

  @ParameterizedTest(name = "name [{0}]")
  @NullAndEmptySource
  @ValueSource(strings = {"  ", " \t"})
  @DisplayName("US-04 D4 a missing or blank name is followed as the e-mail's local part, as at provisioning, and a "
      + "later token without a name changes nothing once that is the stored name")
  void aMissingOrBlankNameIsFollowedAsTheEmailsLocalPart(String name) {
    stored("ana@farol.test", AccountStatus.Active);
    var iat = START_MICROS.plusSeconds(30);

    var result = service.me(identity(name, iat));
    var later = service.me(identity(name, iat.plusSeconds(30)));

    assertThat(result.account().displayName()).isEqualTo("ana")
        .isEqualTo(UserAccount.displayNameFrom(name, "ana@farol.test"));
    assertThat(result.account().version()).isEqualTo(2);
    assertThat(later.account()).isEqualTo(result.account());
    assertThat(ports.accounts.get(USER)).isEqualTo(result.account());
    assertThat(ports.outbox).hasSize(1);
    assertThat(ports.outbox.get(0).payload()).isEqualTo(
        java.util.Map.of("userId", USER.toString(), "displayName", "ana", "version", 2L));
    assertThat(ports.renamedNames).containsExactly(new InMemoryPorts.Renamed(USER, 2));
  }

  @Test
  @DisplayName("US-04 D4 a name of more than 100 characters with a NUL is stored cut and cleaned, as at provisioning, "
      + "and neither the same token nor a later one with that name updates it again")
  void aLongNameWithANulIsStoredCutAndCleaned() {
    stored("ana@farol.test", AccountStatus.Active);
    var iat = START_MICROS.plusSeconds(30);
    var emoji = "😀"; // one character, two UTF-16 units
    var claim = "  Ana\0 " + emoji.repeat(120);
    var expected = "Ana " + emoji.repeat(96);

    var result = service.me(identity(claim, iat));
    var again = service.me(identity(claim, iat));
    var later = service.me(identity(claim, iat.plusSeconds(30)));

    assertThat(expected.codePointCount(0, expected.length())).isEqualTo(UserAccount.MAX_DISPLAY_NAME);
    assertThat(result.account().displayName()).isEqualTo(expected).doesNotContain("\0");
    assertThat(result.account().version()).isEqualTo(2);
    assertThat(ports.accounts.get(USER).displayName()).isEqualTo(expected);
    assertThat(again.account()).isEqualTo(result.account());
    assertThat(later.account()).isEqualTo(result.account());
    assertThat(ports.outbox).hasSize(1);
    assertThat(ports.renamedNames).containsExactly(new InMemoryPorts.Renamed(USER, 2));
  }

  @Test
  @DisplayName("US-04 D4 a rename lost to another call answers the stored account and publishes nothing")
  void aRenameLostToAnotherCallPublishesNothing() {
    stored("ana@farol.test", AccountStatus.Active);
    var winner = new UserAccount(USER, "ana@farol.test", true, "Winner", AccountStatus.Active, 2, START_MICROS,
        START_MICROS.plusSeconds(60), null, START_MICROS.plusSeconds(60));
    ports.renameWinner = winner;

    var result = service.me(identity("Loser", START_MICROS.plusSeconds(30)));

    assertThat(result.account()).isEqualTo(winner);
    assertThat(ports.accounts).isEqualTo(java.util.Map.of(USER, winner));
    assertThat(ports.outbox).isEmpty();
    assertThat(ports.renamedNames).isEmpty();
  }

  @Test
  @DisplayName("US-04 D4 two changes arriving in reverse order end on the later name")
  void changesInReverseOrderEndOnTheLaterName() {
    stored("ana@farol.test", AccountStatus.Active);

    service.me(identity("Name B", START_MICROS.plusSeconds(2)));
    var result = service.me(identity("Name A", START_MICROS.plusSeconds(1)));

    assertThat(result.account().displayName()).isEqualTo("Name B");
    assertThat(result.account().version()).isEqualTo(2);
    assertThat(ports.outbox).hasSize(1);
    assertThat(ports.renamedNames).containsExactly(new InMemoryPorts.Renamed(USER, 2));
  }

  @Test
  @DisplayName("US-04 D4 a disabled, pending-deletion or tombstoned account with a new name changes nothing")
  void unavailableAccountsAreNotRenamed() {
    var later = START_MICROS.plusSeconds(30);
    var disabled = stored("ana@farol.test", AccountStatus.Disabled);
    assertThatThrownBy(() -> service.me(identity("New", later))).isInstanceOf(AccountDisabledException.class);
    assertThat(ports.accounts.get(USER)).isEqualTo(disabled);

    var pending = stored("ana@farol.test", AccountStatus.DeletionPending);
    assertThatThrownBy(() -> service.me(identity("New", later))).isInstanceOf(AccountUnavailableException.class);
    assertThat(ports.accounts.get(USER)).isEqualTo(pending);

    ports.accounts.clear();
    ports.tombstones.add(USER);
    assertThatThrownBy(() -> service.me(identity("New", later))).isInstanceOf(AccountUnavailableException.class);

    assertThat(ports.accounts).isEmpty();
    assertThat(ports.outbox).isEmpty();
    assertThat(ports.renamedNames).isEmpty();
  }

  @Test
  @DisplayName("US-04 D5 the first call stores the token's iat as the name's time, and the same token later "
      + "changes nothing")
  void theFirstCallStoresTheIatAsTheNamesTime() {
    var iat = START_MICROS.minusSeconds(45);

    var first = service.me(identity("Ana Silva", iat));
    var again = service.me(identity("Ana Silva", iat));

    assertThat(first.account().displayNameAt()).isEqualTo(iat);
    assertThat(again).isEqualTo(first);
    assertThat(ports.outbox).hasSize(1);
    assertThat(ports.renamedNames).isEmpty();
  }

  @Test
  @DisplayName("191 AC-5 a second call with the same e-mail changes nothing")
  void secondCallWithSameEmailChangesNothing() {
    var account = stored("ana@farol.test", AccountStatus.Active);

    var result = service.me(identity("ana@farol.test", true, "A New Name"));

    assertThat(result.account()).isEqualTo(account);
    assertNothingWritten(account);
  }

  @Test
  @DisplayName("191 AC-5 a call that loses the race to create the account returns the winner's account and "
      + "writes no event")
  void losingTheRaceReturnsTheWinnersAccount() {
    var winner = new UserAccount(USER, "ana@farol.test", true, "Winner", AccountStatus.Active, 1,
        START_MICROS.minusSeconds(1), START_MICROS.minusSeconds(1));
    ports.concurrentWinner = winner;

    var result = service.me(identity("ana@farol.test", true, "Loser"));

    assertThat(result.account()).isEqualTo(winner);
    assertThat(ports.accounts).isEqualTo(java.util.Map.of(USER, winner));
    assertThat(ports.outbox).isEmpty();
    assertThat(ports.roles).isEmpty();
    assertThat(ports.emailUpdates).isZero();
  }

  @Test
  @DisplayName("191 AC-5 an insert refused without any account for the subject is an error, not a silent answer")
  void anInsertRefusedWithoutAnAccountIsAnError() {
    // Only an e-mail conflict can do this, and an e-mail alone must never select an account (spec D5)
    ports.insertConflictsWithoutAnAccount = true;

    assertThatThrownBy(() -> service.me(identity("ana@farol.test", true, "Ana")))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("conflicted without a matching subject");
    assertThat(ports.accounts).isEmpty();
    assertThat(ports.outbox).isEmpty();
  }

  @ParameterizedTest(name = "e-mail [{0}]")
  @NullAndEmptySource
  @ValueSource(strings = "  ")
  @DisplayName("191 AC-5 a token without e-mail is refused and creates nothing")
  void tokenWithoutEmailIsRefused(String email) {
    assertThatThrownBy(() -> service.me(identity(email, true, "Ana")))
        .isInstanceOf(MissingEmailException.class);

    assertNothingWritten(null);
  }

  @Test
  @DisplayName("191 AC-6 the first call with the verified bootstrap e-mail grants FarolAdmin and writes "
      + "GlobalRoleChanged")
  void bootstrapEmailGetsFarolAdmin() {
    var result = service.me(identity("daniel@farol.test", true, "Daniel"));

    assertThat(result.globalRoles()).containsExactly(GlobalRole.FarolAdmin);
    assertThat(ports.roles).containsOnlyKeys(USER);
    assertThat(ports.roles.get(USER)).containsExactly(GlobalRole.FarolAdmin);
    assertThat(ports.outbox).hasSize(2);
    assertThat(ports.outbox.get(0).type()).isEqualTo("UserProfileChanged");
    var granted = ports.outbox.get(1);
    assertThat(granted.type()).isEqualTo("GlobalRoleChanged");
    assertThat(granted.exchange()).isEqualTo("farol.auth-users");
    assertThat(granted.routingKey()).isEqualTo("global-role.changed");
    assertThat(granted.actorUserId()).isEmpty();
    assertThat(granted.occurredAt()).isEqualTo(START_MICROS);
    assertThat(granted.payload()).isEqualTo(java.util.Map.of("userId", USER.toString(), "role", "FarolAdmin",
        "granted", true, "version", 1L));
    assertThat(ports.outbox.get(0).messageId()).isNotEqualTo(granted.messageId());
  }

  @Test
  @DisplayName("191 AC-6 the bootstrap e-mail in another case or with spaces, verified, grants FarolAdmin")
  void bootstrapEmailMatchesIgnoringCaseAndSpaces() {
    var result = serviceWithBootstrap("  Daniel@Farol.TEST ").me(identity(" DANIEL@farol.test ", true, "Daniel"));

    assertThat(result.globalRoles()).containsExactly(GlobalRole.FarolAdmin);
    assertThat(ports.outbox).extracting(OutgoingEvent::type)
        .containsExactly("UserProfileChanged", "GlobalRoleChanged");
  }

  @ParameterizedTest(name = "email_verified {0}")
  @NullSource
  @ValueSource(booleans = false)
  @DisplayName("191 AC-6 an unverified bootstrap e-mail, or one without email_verified, gets no role and no "
      + "GlobalRoleChanged")
  void unverifiedBootstrapEmailGetsNoRole(Boolean verified) {
    var result = service.me(identity("daniel@farol.test", verified, "Daniel"));

    assertThat(result.globalRoles()).isEmpty();
    assertThat(ports.roles).isEmpty();
    assertThat(ports.outbox).extracting(OutgoingEvent::type).containsExactly("UserProfileChanged");
  }

  @Test
  @DisplayName("191 AC-6 an empty bootstrap setting grants nobody")
  void emptyBootstrapSettingGrantsNobody() {
    var result = serviceWithBootstrap("").me(identity("daniel@farol.test", true, "Daniel"));

    assertThat(result.globalRoles()).isEmpty();
    assertThat(ports.roles).isEmpty();
    assertThat(ports.outbox).extracting(OutgoingEvent::type).containsExactly("UserProfileChanged");
  }

  @Test
  @DisplayName("191 review the bootstrap account that verified its e-mail after its first call gets FarolAdmin on "
      + "the next one, or the deployment would have no admin")
  void bootstrapVerifiedAfterTheFirstCallGetsTheRoleLater() {
    var first = service.me(identity("daniel@farol.test", false, "Daniel"));
    assertThat(first.globalRoles()).isEmpty();
    assertThat(ports.outbox).extracting(OutgoingEvent::type).containsExactly("UserProfileChanged");
    clock.advance(Duration.ofHours(2));

    var second = service.me(identity("daniel@farol.test", true, "Daniel"));

    assertThat(second.globalRoles()).containsExactly(GlobalRole.FarolAdmin);
    assertThat(ports.roles.get(USER)).containsExactly(GlobalRole.FarolAdmin);
    assertThat(ports.outbox).extracting(OutgoingEvent::type)
        .containsExactly("UserProfileChanged", "GlobalRoleChanged");
    var granted = ports.outbox.get(1);
    assertThat(granted.actorUserId()).isEmpty();
    assertThat(granted.occurredAt()).isEqualTo(START_MICROS.plus(Duration.ofHours(2)));
    assertThat(granted.payload()).isEqualTo(java.util.Map.of("userId", USER.toString(), "role", "FarolAdmin",
        "granted", true, "version", 1L));
  }

  @Test
  @DisplayName("191 review an account whose unverified e-mail matches the bootstrap e-mail gets no role")
  void unverifiedBootstrapEmailOnALaterCallGetsNoRole() {
    stored(USER, "daniel@farol.test", false, AccountStatus.Active);

    var result = service.me(identity("daniel@farol.test", false, "Daniel"));

    assertThat(result.globalRoles()).isEmpty();
    assertThat(ports.roles).isEmpty();
    assertThat(ports.outbox).isEmpty();
  }

  @Test
  @DisplayName("191 review a verified e-mail that another account already holds as verified takes it over, so the "
      + "US-06 lookup can never find two accounts")
  void aVerifiedEmailIsTakenFromTheStaleAccount() {
    var other = UUID.fromString("99999999-8888-7777-6666-555555555555");
    stored(other, "ana@farol.test", true, AccountStatus.Active);

    service.me(identity("ana@farol.test", true, "Ana"));

    assertThat(ports.releasedEmails).containsExactly("ana@farol.test");
    assertThat(ports.accounts.get(other).emailVerified()).as("the stale copy gives the address up").isFalse();
    assertThat(ports.accounts.get(other).email()).isEqualTo("ana@farol.test");
    assertThat(ports.accounts.get(USER).emailVerified()).isTrue();
  }

  @Test
  @DisplayName("191 review an unverified token never replaces the stored e-mail: it could take over another account")
  void anUnverifiedTokenDoesNotRefreshTheEmail() {
    var account = stored("ana@farol.test", AccountStatus.Active);

    var result = service.me(identity("victim@farol.test", false, "Ana"));

    assertThat(result.account()).isEqualTo(account);
    assertThat(result.account().email()).isEqualTo("ana@farol.test");
    assertThat(ports.accounts.get(USER)).isEqualTo(account);
    assertThat(ports.emailUpdates).isZero();
    assertThat(ports.releasedEmails).isEmpty();
  }

  @ParameterizedTest(name = "email_verified {0}")
  @NullSource
  @ValueSource(booleans = false)
  @DisplayName("191 review an unverified e-mail is stored as unverified on the first call, and claims nothing")
  void anUnverifiedFirstCallStoresAnUnverifiedEmail(Boolean verified) {
    var result = service.me(identity("ana@farol.test", verified, "Ana"));

    assertThat(result.account().emailVerified()).isFalse();
    assertThat(ports.accounts.get(USER).emailVerified()).isFalse();
    assertThat(ports.releasedEmails).as("an unverified e-mail never takes an address from another account").isEmpty();
  }

  @Test
  @DisplayName("191 review a token whose e-mail is verified later sets the stored flag without a new event")
  void aVerifiedTokenLaterMarksTheStoredEmailVerified() {
    service.me(identity("ana@farol.test", false, "Ana"));
    clock.advance(Duration.ofHours(1));

    var second = service.me(identity("ana@farol.test", true, "Ana"));

    assertThat(second.account().emailVerified()).isTrue();
    assertThat(second.account().email()).isEqualTo("ana@farol.test");
    assertThat(ports.emailUpdates).isEqualTo(1);
    assertThat(ports.outbox).extracting(OutgoingEvent::type).containsExactly("UserProfileChanged");
  }

  @ParameterizedTest(name = "e-mail [{0}]")
  @ValueSource(strings = {"\0", "an\0a@farol.test", "ana@farol.test\0"})
  @DisplayName("191 review an e-mail with a NUL is refused with 401: no PostgreSQL text column accepts it")
  void anEmailWithNulIsRefused(String email) {
    assertThatThrownBy(() -> service.me(identity(email, true, "Ana")))
        .isInstanceOf(MissingEmailException.class);

    assertNothingWritten(null);
  }

  @Test
  @DisplayName("191 review the e-mail is stored stripped, so the same address is one value for the lookup")
  void theEmailIsStoredStripped() {
    var result = service.me(identity("  ana@farol.test\t", true, "Ana"));

    assertThat(result.account().email()).isEqualTo("ana@farol.test");
    assertThat(ports.releasedEmails).containsExactly("ana@farol.test");
  }

  @Test
  @DisplayName("191 AC-6 a FarolAdmin keeps the role on later calls without a new event")
  void farolAdminKeepsTheRoleOnLaterCalls() {
    service.me(identity("daniel@farol.test", true, "Daniel"));
    clock.advance(Duration.ofMinutes(5));

    var second = service.me(identity("daniel@farol.test", true, "Daniel"));

    assertThat(second.globalRoles()).isEqualTo(Set.of(GlobalRole.FarolAdmin));
    assertThat(ports.outbox).hasSize(2);
    assertThat(ports.roles.get(USER)).containsExactly(GlobalRole.FarolAdmin);
  }

  @Test
  @DisplayName("191 AC-7 a deleted account (tombstone) is refused as unauthenticated and nothing is created")
  void tombstoneIsRefusedAsUnauthenticated() {
    ports.tombstones.add(USER);

    assertThatThrownBy(() -> service.me(identity("ana@farol.test", true, "Ana")))
        .isInstanceOf(AccountUnavailableException.class);

    assertNothingWritten(null);
  }

  @Test
  @DisplayName("191 AC-7 an account pending deletion is refused as unauthenticated and nothing changes")
  void deletionPendingIsRefusedAsUnauthenticated() {
    var account = stored("ana@farol.test", AccountStatus.DeletionPending);

    assertThatThrownBy(() -> service.me(identity("changed@farol.test", true, "Ana")))
        .isInstanceOf(AccountUnavailableException.class);

    assertNothingWritten(account);
  }

  @Test
  @DisplayName("191 AC-7 a disabled account is refused as forbidden and nothing changes")
  void disabledIsRefusedAsForbidden() {
    var account = stored("ana@farol.test", AccountStatus.Disabled);

    assertThatThrownBy(() -> service.me(identity("changed@farol.test", true, "Ana")))
        .isInstanceOf(AccountDisabledException.class);

    assertNothingWritten(account);
  }

  @Test
  @DisplayName("US-03 AC-1 the first call stores the token's terms and records them once")
  void firstCallStoresTheTermsAndRecordsThem() {
    var result = service.me(identityWithTerms(TERMS));

    assertThat(result.account().terms()).isEqualTo(TERMS);
    assertThat(ports.accounts.get(USER).terms()).isEqualTo(TERMS);
    assertThat(ports.termsRecords)
        .containsExactly(new InMemoryPorts.TermsRecord(USER, "2026-12-16", TERMS.acceptedAt()));
    assertThat(ports.termsWrites).isZero();
    assertThat(ports.outbox).hasSize(1);
    assertThat(ports.outbox.get(0).type()).isEqualTo("UserProfileChanged");
  }

  @Test
  @DisplayName("US-03 D8 a first call without terms creates the account without them and records nothing")
  void firstCallWithoutTermsRecordsNothing() {
    var result = service.me(identityWithTerms(null));

    assertThat(result.account().terms()).isNull();
    assertThat(ports.accounts.get(USER).terms()).isNull();
    assertThat(ports.termsRecords).isEmpty();
    assertThat(ports.termsWrites).isZero();
  }

  @Test
  @DisplayName("US-03 D8 an account without terms stores them at the first call that has them")
  void accountWithoutTermsStoresThemLater() {
    stored("ana@farol.test", AccountStatus.Active);
    clock.advance(Duration.ofHours(1).plusNanos(789)); // .123456789 + 789 ns = .123457578, cut to .123457

    var result = service.me(identityWithTerms(TERMS));

    assertThat(result.account().terms()).isEqualTo(TERMS);
    assertThat(result.account().version()).isEqualTo(1);
    assertThat(result.account().updatedAt()).isEqualTo(Instant.parse("2026-11-17T11:00:00.123457Z"));
    assertThat(ports.accounts.get(USER)).isEqualTo(result.account());
    assertThat(ports.termsRecords).hasSize(1);
    assertThat(ports.outbox).isEmpty();
  }

  @Test
  @DisplayName("US-03 D8 an account with terms never changes them")
  void accountWithTermsNeverChangesThem() {
    var account = stored("ana@farol.test", AccountStatus.Active).withTerms(TERMS, START_MICROS);
    ports.accounts.put(USER, account);

    var result = service.me(identityWithTerms(
        new TermsAcceptance("2027-01-01", Instant.parse("2027-01-01T00:00:00Z"))));

    assertThat(result.account()).isEqualTo(account);
    assertThat(ports.accounts.get(USER)).isEqualTo(account);
    assertThat(ports.termsRecords).isEmpty();
    assertThat(ports.termsWrites).isZero();
  }

  @Test
  @DisplayName("US-03 D8 an account without terms and a call without them stays as it is")
  void accountWithoutTermsAndCallWithoutThemStays() {
    var account = stored("ana@farol.test", AccountStatus.Active);

    service.me(identityWithTerms(null));

    assertThat(ports.accounts.get(USER)).isEqualTo(account);
    assertThat(ports.termsWrites).isZero();
    assertThat(ports.termsRecords).isEmpty();
  }

  @Test
  @DisplayName("US-03 D8 a disabled, pending-deletion or tombstoned account records nothing")
  void unavailableAccountsRecordNothing() {
    stored("ana@farol.test", AccountStatus.Disabled);
    assertThatThrownBy(() -> service.me(identityWithTerms(TERMS))).isInstanceOf(AccountDisabledException.class);

    stored("ana@farol.test", AccountStatus.DeletionPending);
    assertThatThrownBy(() -> service.me(identityWithTerms(TERMS))).isInstanceOf(AccountUnavailableException.class);

    ports.accounts.clear();
    ports.tombstones.add(USER);
    assertThatThrownBy(() -> service.me(identityWithTerms(TERMS))).isInstanceOf(AccountUnavailableException.class);

    assertThat(ports.termsWrites).isZero();
    assertThat(ports.termsRecords).isEmpty();
  }

  @Test
  @DisplayName("US-03 D8 the call that loses the race records the token's terms when the winner's account has none")
  void losingTheRaceRecordsTheTerms() {
    var winner = new UserAccount(USER, "ana@farol.test", true, "Winner", AccountStatus.Active, 1,
        START_MICROS.minusSeconds(1), START_MICROS.minusSeconds(1));
    ports.concurrentWinner = winner;

    var result = service.me(identityWithTerms(TERMS));

    assertThat(result.account().terms()).isEqualTo(TERMS);
    assertThat(result.account().displayName()).isEqualTo("Winner");
    assertThat(ports.accounts.get(USER)).isEqualTo(result.account());
    assertThat(ports.termsRecords).hasSize(1);
    assertThat(ports.outbox).isEmpty();
  }

  @Test
  @DisplayName("US-03 D8 the call that loses the race to a winner with terms records nothing")
  void losingTheRaceToAWinnerWithTermsRecordsNothing() {
    var winner = new UserAccount(USER, "ana@farol.test", true, "Winner", AccountStatus.Active, 1,
        START_MICROS.minusSeconds(1), START_MICROS.minusSeconds(1), TERMS);
    ports.concurrentWinner = winner;

    var result = service.me(identityWithTerms(
        new TermsAcceptance("2027-01-01", Instant.parse("2027-01-01T00:00:00Z"))));

    assertThat(result.account()).isEqualTo(winner);
    assertThat(ports.termsRecords).isEmpty();
  }

  @Test
  @DisplayName("US-03 D8 a lost recordTerms leaves the account as read and records nothing")
  void lostRecordTermsRecordsNothing() {
    var account = stored("ana@farol.test", AccountStatus.Active);
    var racing = new MeService(new UserAccountsThatLoseTerms(ports), ports, ports, ports, clock,
        BootstrapAdmin.of("daniel@farol.test"), ports);

    var result = racing.me(identityWithTerms(TERMS));

    assertThat(result.account()).isEqualTo(account);
    assertThat(ports.termsRecords).isEmpty();
  }

  @Test
  @DisplayName("US-05 D24 a call whose e-mail, terms or name write finds the deletion begun is refused and writes nothing")
  void aWriteThatFindsTheDeletionBegunIsRefused() {
    var later = START_MICROS.plusSeconds(30);
    var calls = List.of(
        identity("changed@farol.test", true, "Ana"), identityWithTerms(TERMS), identity("New", later));
    for (var call : calls) {
      stored("ana@farol.test", AccountStatus.Active);
      var pending = new java.util.concurrent.atomic.AtomicReference<UserAccount>();
      ports.deletionBeforeTheWrite = () -> pending.set(stored("ana@farol.test", AccountStatus.DeletionPending));

      assertThatThrownBy(() -> service.me(call)).isInstanceOf(AccountUnavailableException.class);

      assertThat(ports.deletionBeforeTheWrite).as("the write was attempted").isNull();
      assertThat(ports.accounts.get(USER)).isEqualTo(pending.get());
    }
    assertThat(ports.outbox).isEmpty();
    assertThat(ports.termsRecords).isEmpty();
    assertThat(ports.renamedNames).isEmpty();
  }

  @Test
  @DisplayName("US-05 AC-5 a deletion that ends between the call's two reads never brings the account back")
  void aDeletionThatEndsBetweenTheReadsBringsNothingBack() {
    stored("ana@farol.test", AccountStatus.Active);
    ports.deletionAfterTheRead = () -> {
      ports.accounts.clear();
      ports.tombstones.add(USER);
    };

    service.me(identity("ana@farol.test", true, "Ana"));

    assertThat(ports.insertAttempts).isZero();
    assertThat(ports.accounts).isEmpty();
    assertThat(ports.outbox).isEmpty();
  }

  @Test
  @DisplayName("US-05 AC-5 a call whose write finds the account already deleted is refused and creates nothing")
  void aWriteThatFindsTheAccountDeletedIsRefused() {
    stored("ana@farol.test", AccountStatus.Active);
    ports.deletionBeforeTheWrite = () -> {
      ports.accounts.clear();
      ports.tombstones.add(USER);
    };

    assertThatThrownBy(() -> service.me(identity("changed@farol.test", true, "Ana")))
        .isInstanceOf(AccountUnavailableException.class);

    assertThat(ports.accounts).isEmpty();
    assertThat(ports.outbox).isEmpty();
  }

  /** The accounts port when another call wrote the terms between the read and the write. */
  private record UserAccountsThatLoseTerms(InMemoryPorts delegate) implements UserAccounts {
    @Override
    public java.util.Optional<UserAccount> findById(UUID userId) {
      return delegate.findById(userId);
    }

    @Override
    public java.util.Optional<UserAccount> findByEmail(String email) {
      return delegate.findByEmail(email);
    }

    @Override
    public boolean insertIfAbsent(UserAccount account) {
      return delegate.insertIfAbsent(account);
    }

    @Override
    public boolean updateEmail(UserAccount account) {
      return delegate.updateEmail(account);
    }

    @Override
    public java.util.Optional<UserAccount> lockShared(UUID userId) {
      return delegate.lockShared(userId);
    }

    @Override
    public int releaseVerifiedEmail(String email, UUID keep, Instant at) {
      return delegate.releaseVerifiedEmail(email, keep, at);
    }

    @Override
    public boolean recordTerms(UUID userId, TermsAcceptance terms, Instant updatedAt) {
      return false;
    }

    @Override
    public java.util.OptionalLong rename(UUID userId, String displayName, Instant issuedAt, Instant updatedAt) {
      return delegate.rename(userId, displayName, issuedAt, updatedAt);
    }
  }
}
