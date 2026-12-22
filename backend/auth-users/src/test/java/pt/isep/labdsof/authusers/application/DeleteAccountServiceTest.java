package pt.isep.labdsof.authusers.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import pt.isep.labdsof.authusers.Correlation;
import pt.isep.labdsof.authusers.application.DeleteAccountService.Outcome;
import pt.isep.labdsof.authusers.application.IdentityProviderUsers.AlreadyGone;
import pt.isep.labdsof.authusers.application.IdentityProviderUsers.Unavailable;
import pt.isep.labdsof.authusers.application.InMemoryPorts.DeletionStep;
import pt.isep.labdsof.authusers.application.InMemoryPorts.MutableClock;
import pt.isep.labdsof.authusers.application.MyMemberships.Status;
import pt.isep.labdsof.authusers.domain.AccountStatus;
import pt.isep.labdsof.authusers.domain.EventMembership;
import pt.isep.labdsof.authusers.domain.EventRole;
import pt.isep.labdsof.authusers.domain.GlobalRole;
import pt.isep.labdsof.authusers.domain.UserAccount;

/** US-05: deleting an account, with every port faked (spec §8, D23 to D28). */
class DeleteAccountServiceTest {

  private static final Instant NOW = Instant.parse("2027-04-30T10:15:30.123456Z");
  private static final String REQUEST = "request-that-asked";
  /** A token and a deletion, each 2 s to connect and 3 s to answer (D25). */
  private static final Duration LONGEST_CALL = Duration.ofSeconds(10);

  private final InMemoryPorts ports = new InMemoryPorts();
  private final MutableClock clock = new MutableClock(NOW.plusNanos(789));
  private final DeleteAccountService service = new DeleteAccountService(ports, ports, ports, ports, ports,
      ports.transactions, clock);
  private final UUID rita = UUID.randomUUID();
  private final UUID sofia = UUID.randomUUID();
  private final UUID event = UUID.randomUUID();

  @BeforeEach
  void aRequestHasACorrelationId() {
    MDC.put(Correlation.MDC_KEY, REQUEST);
  }

  @AfterEach
  void clearTheCorrelationId() {
    MDC.clear();
  }

  private UserAccount account(UUID userId, AccountStatus status) {
    var account = new UserAccount(userId, userId + "@farol.test", true, "Rita", status, 4, NOW, NOW);
    ports.accounts.put(userId, account);
    return account;
  }

  private void eventAdmin(UUID eventId, UUID userId) {
    ports.member(new EventMembership(eventId, userId, EventRole.EventAdmin, List.of(), 1));
  }

  private Outcome delete(UUID userId) {
    return service.delete(userId, NOW);
  }

  /** An account whose deletion began and could not reach Keycloak: one attempt recorded, the next in 15 s. */
  private void pending(UUID userId) {
    account(userId, AccountStatus.Active);
    ports.identityAnswer = new Unavailable("503");
    assertThat(delete(userId)).isEqualTo(Outcome.PENDING);
    ports.deletionSteps.clear();
    ports.identityDeletions.clear();
    ports.identityAnswer = new IdentityProviderUsers.Deleted();
  }

  private void assertNothingWritten(UserAccount before) {
    assertThat(ports.accounts.get(before.userId())).isEqualTo(before);
    assertThat(ports.outboxHistory).isEmpty();
    assertThat(ports.pendingDeletions).isEmpty();
    assertThat(ports.tombstones).isEmpty();
    assertThat(ports.identityDeletions).isEmpty();
  }

  @Test
  @DisplayName("US-05 AC-1 the account, its roles, memberships and outbox rows go, and only the tombstone stays")
  void deletesTheAccountAndLeavesTheTombstone() {
    account(rita, AccountStatus.Active);
    account(sofia, AccountStatus.Active);
    ports.member(new EventMembership(event, rita, EventRole.RegularUser, List.of(UUID.randomUUID()), 3));
    ports.member(new EventMembership(event, sofia, EventRole.RegularUser, List.of(), 1));

    assertThat(delete(rita)).isEqualTo(Outcome.DELETED);

    assertThat(ports.accounts).containsOnlyKeys(sofia);
    assertThat(ports.memberships).containsOnlyKeys(List.of(List.of(event, sofia)));
    assertThat(ports.tombstones).containsExactly(rita);
    assertThat(ports.tombstoneTimes).containsEntry(rita, NOW);
    assertThat(ports.outbox).extracting(OutgoingEvent::type).containsExactly("UserDeleted");
    assertThat(ports.identityDeletions).containsExactly(rita);
    assertThat(ports.deletionSteps).extracting(DeletionStep::name)
        .containsExactly("requested", "identity-deleted", "finished");
    assertThat(ports.deletionSteps).allSatisfy(step -> assertThat(step.userId()).isEqualTo(rita));
  }

  @Test
  @DisplayName("US-05 D9 UserStatusChanged carries the new version and UserDeleted the one after it, by the user")
  void publishesTheStatusAndThenTheDeletion() {
    account(rita, AccountStatus.Active);

    delete(rita);

    assertThat(ports.outboxHistory).hasSize(2);
    var status = ports.outboxHistory.getFirst();
    assertThat(status.type()).isEqualTo("UserStatusChanged");
    assertThat(status.payload()).isEqualTo(
        Map.of("userId", rita.toString(), "status", "Disabled", "version", 5L));
    assertThat(status.occurredAt()).isEqualTo(NOW);
    var deleted = ports.outboxHistory.getLast();
    assertThat(deleted.type()).isEqualTo("UserDeleted");
    assertThat(deleted.payload()).isEqualTo(
        Map.of("userId", rita.toString(), "deletedAt", NOW.toString(), "version", 6L));
    assertThat(ports.outboxHistory).allSatisfy(published ->
        assertThat(published.actorUserId()).isEqualTo(rita.toString()));
  }

  @Test
  @DisplayName("US-05 D24 the account is DeletionPending, with its first attempt, before Keycloak is called")
  void keycloakIsCalledAfterTheCommit() {
    account(rita, AccountStatus.Active);
    ports.whenTheIdentityIsDeleted = () -> {
      assertThat(ports.transactions.active()).isFalse();
      assertThat(ports.transactions.committed()).isEqualTo(1);
      var pending = ports.accounts.get(rita);
      assertThat(pending.status()).isEqualTo(AccountStatus.DeletionPending);
      assertThat(pending.version()).isEqualTo(5);
      assertThat(pending.updatedAt()).isEqualTo(NOW);
      assertThat(ports.pendingDeletions.get(rita).attempts()).isEqualTo(1);
      assertThat(ports.nextAttempts).containsEntry(rita, NOW.plusSeconds(15));
      assertThat(ports.outbox).extracting(OutgoingEvent::type).containsExactly("UserStatusChanged");
    };

    assertThat(delete(rita)).isEqualTo(Outcome.DELETED);
    assertThat(ports.identityDeletions).containsExactly(rita);
    assertThat(ports.transactions.committed()).isEqualTo(2);
  }

  @Test
  @DisplayName("US-05 AC-3 the last EventAdmin of two events is told both, and nothing changes")
  void theLastEventAdminIsTold() {
    var before = account(rita, AccountStatus.Active);
    account(sofia, AccountStatus.Active);
    var second = UUID.randomUUID();
    var shared = UUID.randomUUID();
    eventAdmin(event, rita);
    ports.member(new EventMembership(event, sofia, EventRole.RegularUser, List.of(), 1)); // a member is no admin
    eventAdmin(second, rita);
    eventAdmin(shared, rita);
    eventAdmin(shared, sofia);
    ports.eventCopy(event, "Queima das Fitas 2027", Status.Published);
    ports.eventCopy(second, "Arraial 2027", Status.Closed);
    ports.eventCopy(shared, "Semana Académica", Status.Published);

    assertThatThrownBy(() -> delete(rita)).isInstanceOfSatisfying(LastEventAdminException.class, refused ->
        assertThat(refused.events()).containsExactly(
            new AccountDeletions.LeftEvent(second, "Arraial 2027"),
            new AccountDeletions.LeftEvent(event, "Queima das Fitas 2027")));

    assertNothingWritten(before);
    assertThat(ports.deletionSteps).containsExactly(new DeletionStep("refused LAST_EVENT_ADMIN", rita, 2, null, null));
  }

  @Test
  @DisplayName("US-05 D23 a fellow EventAdmin whose own deletion has begun counts as gone")
  void aFellowAdminBeingDeletedCountsAsGone() {
    var before = account(rita, AccountStatus.Active);
    account(sofia, AccountStatus.DeletionPending);
    eventAdmin(event, rita);
    eventAdmin(event, sofia);

    assertThatThrownBy(() -> delete(rita)).isInstanceOfSatisfying(LastEventAdminException.class, refused ->
        // no copy of the event yet, so its name is not known
        assertThat(refused.events()).containsExactly(new AccountDeletions.LeftEvent(event, null)));

    assertNothingWritten(before);
  }

  @Test
  @DisplayName("US-05 AC-iso an EventAdmin of an event that keeps another one is deleted, and the other stays")
  void anEventAdminWithAnActiveFellowIsDeleted() {
    account(rita, AccountStatus.Active);
    account(sofia, AccountStatus.Active);
    eventAdmin(event, rita);
    eventAdmin(event, sofia);

    assertThat(delete(rita)).isEqualTo(Outcome.DELETED);

    assertThat(ports.find(event, sofia)).isPresent();
    assertThat(ports.find(event, rita)).isEmpty();
  }

  @Test
  @DisplayName("US-05 AC-4 the last FarolAdmin is refused, and nothing changes")
  void theLastFarolAdminIsRefused() {
    var before = account(rita, AccountStatus.Active);
    account(sofia, AccountStatus.DeletionPending);
    ports.grantBySystem(rita, GlobalRole.FarolAdmin, NOW);
    ports.grantBySystem(sofia, GlobalRole.FarolAdmin, NOW);

    assertThatThrownBy(() -> delete(rita)).isInstanceOf(LastFarolAdminException.class);

    assertNothingWritten(before);
    assertThat(ports.deletionSteps).containsExactly(new DeletionStep("refused LAST_FAROL_ADMIN", rita, 0, null, null));
  }

  @Test
  @DisplayName("US-05 AC-4 a FarolAdmin is deleted, grant included, while another Active one stays")
  void aFarolAdminWithAnActiveFellowIsDeleted() {
    account(rita, AccountStatus.Active);
    account(sofia, AccountStatus.Active);
    ports.grantBySystem(rita, GlobalRole.FarolAdmin, NOW);
    ports.grantBySystem(sofia, GlobalRole.FarolAdmin, NOW);

    assertThat(delete(rita)).isEqualTo(Outcome.DELETED);

    assertThat(ports.roles).containsOnlyKeys(sofia);
  }

  @Test
  @DisplayName("US-05 AC-6 a login more than 300 s old, or of unknown age, is asked for again and nothing changes")
  void anOldLoginIsAskedForAgain() {
    var before = account(rita, AccountStatus.Active);
    eventAdmin(event, rita); // asked before the events are told

    for (var authenticatedAt : new Instant[] {null, clock.instant().minusSeconds(300).minusNanos(1)}) {
      assertThatThrownBy(() -> service.delete(rita, authenticatedAt))
          .isInstanceOf(ReauthenticationRequiredException.class);
    }

    assertNothingWritten(before);
    assertThat(ports.deletionSteps).isEmpty();
  }

  @Test
  @DisplayName("US-05 AC-6 a login of exactly 300 s, or by a clock ahead of this one, is fresh")
  void aLoginOfThreeHundredSecondsIsFresh() {
    account(rita, AccountStatus.Active);
    account(sofia, AccountStatus.Active);

    assertThat(service.delete(rita, clock.instant().minusSeconds(300))).isEqualTo(Outcome.DELETED);
    assertThat(service.delete(sofia, clock.instant().plusSeconds(5))).isEqualTo(Outcome.DELETED);
  }

  @Test
  @DisplayName("US-05 AC-7 with Keycloak unavailable the account stays pending, with the first attempt recorded")
  void keycloakUnavailableLeavesTheDeletionPending() {
    account(rita, AccountStatus.Active);
    ports.identityAnswer = new Unavailable("ConnectException");

    assertThat(delete(rita)).isEqualTo(Outcome.PENDING);

    assertThat(ports.accounts.get(rita).status()).isEqualTo(AccountStatus.DeletionPending);
    assertThat(ports.tombstones).isEmpty();
    assertThat(ports.outbox).extracting(OutgoingEvent::type).containsExactly("UserStatusChanged");
    assertThat(ports.pendingDeletions.get(rita).attempts()).isEqualTo(1);
    assertThat(ports.nextAttempts).containsEntry(rita, NOW.plusSeconds(15));
    assertThat(ports.deletionSteps).extracting(DeletionStep::name).containsExactly("requested", "postponed");
    assertThat(ports.deletionSteps.getLast())
        .isEqualTo(new DeletionStep("postponed", rita, 1, NOW.plusSeconds(15), "ConnectException"));
  }

  @Test
  @DisplayName("US-05 D25 a user Keycloak no longer has counts as deleted")
  void aUserAlreadyGoneFromKeycloakIsDeleted() {
    account(rita, AccountStatus.Active);
    ports.identityAnswer = new AlreadyGone();

    assertThat(delete(rita)).isEqualTo(Outcome.DELETED);

    assertThat(ports.tombstones).containsExactly(rita);
    assertThat(ports.deletionSteps).extracting(DeletionStep::name)
        .containsExactly("requested", "identity-already-gone", "finished");
  }

  @Test
  @DisplayName("US-05 D28 asking again while pending runs only the last two steps, whatever the login's age")
  void askingAgainWhilePendingFinishesTheDeletion() {
    pending(rita);
    MDC.put(Correlation.MDC_KEY, "second-request");

    assertThat(service.delete(rita, null)).isEqualTo(Outcome.DELETED);

    assertThat(ports.accounts).isEmpty();
    assertThat(ports.outboxHistory).extracting(OutgoingEvent::type)
        .containsExactly("UserStatusChanged", "UserDeleted");
    assertThat(ports.outboxCorrelations).containsExactly(REQUEST, REQUEST); // the request that asked for it (D26)
    assertThat(ports.deletionSteps).extracting(DeletionStep::name).containsExactly("identity-deleted", "finished");
    assertThat(MDC.get(Correlation.MDC_KEY)).isEqualTo("second-request"); // for the rest of this request's lines
  }

  @Test
  @DisplayName("US-05 D28 asking again while pending with Keycloak still away answers pending and puts the job off")
  void askingAgainWhileKeycloakIsAwayStaysPending() {
    pending(rita);
    clock.advance(Duration.ofSeconds(1));
    ports.identityAnswer = new Unavailable("503");

    assertThat(delete(rita)).isEqualTo(Outcome.PENDING);

    assertThat(ports.pendingDeletions.get(rita).attempts()).isEqualTo(2);
    assertThat(ports.nextAttempts).containsEntry(rita, NOW.plusSeconds(1 + 15));
  }

  @Test
  @DisplayName("US-05 D28 asking again after the deletion reads as done and writes nothing")
  void askingAgainAfterTheDeletionReadsAsDone() {
    ports.tombstones.add(rita);

    assertThat(service.delete(rita, null)).isEqualTo(Outcome.DELETED);

    assertThat(ports.outboxHistory).isEmpty();
    assertThat(ports.identityDeletions).isEmpty();
    assertThat(ports.deletionSteps).isEmpty();
  }

  @Test
  @DisplayName("US-05 D28 a disabled account is refused, and so is a caller with no account")
  void unusableAccountsAreRefused() {
    var disabled = account(rita, AccountStatus.Disabled);

    assertThatThrownBy(() -> delete(rita)).isInstanceOf(AccountDisabledException.class);
    assertThatThrownBy(() -> delete(sofia)).isInstanceOf(AccountUnavailableException.class);

    assertNothingWritten(disabled);
  }

  @Test
  @DisplayName("US-05 D26 a last step that fails leaves the account pending, and the next attempt finishes it")
  void aFailedLastStepIsRetried() {
    account(rita, AccountStatus.Active);
    ports.whenTheAccountIsDeleted = () -> {
      throw new IllegalStateException("with a name in the message", new java.sql.SQLException("deadlock"));
    };

    assertThat(delete(rita)).isEqualTo(Outcome.PENDING);
    assertThat(ports.accounts.get(rita).status()).isEqualTo(AccountStatus.DeletionPending);
    assertThat(ports.deletionSteps.getLast())
        .isEqualTo(new DeletionStep("postponed", rita, 1, NOW.plusSeconds(15), "SQLException"));

    ports.whenTheAccountIsDeleted = () -> {};
    ports.identityAnswer = new AlreadyGone();
    clock.advance(Duration.ofSeconds(15));

    assertThat(service.retryDue(10)).isEqualTo(1);
    assertThat(ports.tombstones).containsExactly(rita);
  }

  @Test
  @DisplayName("US-05 D27 when the retry job finishes the deletion first, the request reads as done, with one UserDeleted")
  void theJobMayFinishFirst() {
    account(rita, AccountStatus.Active);
    ports.whenTheIdentityIsDeleted = () -> {
      ports.whenTheIdentityIsDeleted = () -> {};
      clock.advance(Duration.ofSeconds(15));
      assertThat(service.retryDue(10)).isEqualTo(1);
      ports.identityAnswer = new Unavailable("SocketTimeoutException");
    };
    assertThat(delete(rita)).isEqualTo(Outcome.DELETED);

    account(sofia, AccountStatus.Active);
    ports.identityAnswer = new IdentityProviderUsers.Deleted();
    ports.whenTheIdentityIsDeleted = () -> {
      ports.whenTheIdentityIsDeleted = () -> {};
      clock.advance(Duration.ofSeconds(15));
      assertThat(service.retryDue(10)).isEqualTo(1);
    };
    assertThat(service.delete(sofia, clock.instant())).isEqualTo(Outcome.DELETED);

    assertThat(ports.outbox).filteredOn(published -> published.type().equals("UserDeleted")).hasSize(2);
    assertThat(ports.deletionSteps).filteredOn(step -> step.name().equals("finished")).hasSize(2);
    assertThat(ports.deletionSteps).extracting(DeletionStep::name).doesNotContain("postponed");
  }

  @Test
  @DisplayName("US-05 D27 the job leaves alone an account whose request, first or repeated, is still calling Keycloak")
  void theJobLeavesARequestInProgressAlone() {
    account(rita, AccountStatus.Active);
    account(sofia, AccountStatus.Active);
    Runnable theJobRuns = () -> {
      ports.whenTheIdentityIsDeleted = () -> {};
      clock.advance(LONGEST_CALL);
      assertThat(service.retryDue(10)).isZero();
    };

    ports.whenTheIdentityIsDeleted = theJobRuns;
    assertThat(delete(rita)).isEqualTo(Outcome.DELETED);

    ports.identityAnswer = new Unavailable("503");
    assertThat(service.delete(sofia, clock.instant())).isEqualTo(Outcome.PENDING);
    clock.advance(Duration.ofSeconds(15)); // due again, when the user asks once more
    ports.identityAnswer = new IdentityProviderUsers.Deleted();
    ports.whenTheIdentityIsDeleted = theJobRuns;
    assertThat(service.delete(sofia, null)).isEqualTo(Outcome.DELETED);

    assertThat(ports.identityDeletions).containsExactly(rita, sofia, sofia);
    assertThat(ports.deletionSteps).extracting(DeletionStep::name).containsExactly("requested", "identity-deleted",
        "finished", "requested", "postponed", "identity-deleted", "finished");
  }

  @Test
  @DisplayName("US-05 D27 an attempt is never due again while it can still run, and the wait grows up to 60 s")
  void theWaitCoversACallAndGrows() {
    account(rita, AccountStatus.Active);
    ports.identityAnswer = new Unavailable("503");
    delete(rita);

    for (int seconds : new int[] {15, 15, 15, 16, 32, 60, 60}) {
      assertThat(ports.nextAttempts.get(rita)).as("attempt %d", ports.pendingDeletions.get(rita).attempts())
          .isEqualTo(clock.instant().truncatedTo(ChronoUnit.MICROS).plusSeconds(seconds));
      clock.advance(Duration.ofSeconds(seconds));
      assertThat(service.retryDue(10)).isZero();
    }
    assertThat(ports.pendingDeletions.get(rita).attempts()).isEqualTo(8);
  }

  @Test
  @DisplayName("US-05 D27 the job takes only the accounts that are due, and records the attempt before the call")
  void theJobRecordsTheAttemptBeforeTheCall() {
    pending(rita);
    clock.advance(Duration.ofSeconds(14));
    assertThat(service.retryDue(10)).isZero();
    assertThat(ports.identityDeletions).isEmpty();

    clock.advance(Duration.ofSeconds(1));
    MDC.clear();
    ports.whenTheIdentityIsDeleted = () -> {
      assertThat(ports.transactions.active()).isFalse();
      assertThat(ports.pendingDeletions.get(rita).attempts()).isEqualTo(2);
      assertThat(ports.nextAttempts).containsEntry(rita, NOW.plusSeconds(15 + 15));
      assertThat(MDC.get(Correlation.MDC_KEY)).isEqualTo(REQUEST);
    };

    assertThat(service.retryDue(10)).isEqualTo(1);

    assertThat(ports.outboxCorrelations).containsExactly(REQUEST, REQUEST);
    assertThat(MDC.get(Correlation.MDC_KEY)).isNull();
    assertThat(ports.outbox).extracting(OutgoingEvent::type).containsExactly("UserDeleted");
  }

  @Test
  @DisplayName("US-05 D27 an account that fails does not stop the others, and its failure is recorded once")
  void aFailureDoesNotStopTheOthers() {
    pending(rita);
    pending(sofia);
    clock.advance(Duration.ofSeconds(15));
    ports.whenTheIdentityIsDeleted = () -> {
      ports.whenTheIdentityIsDeleted = () -> {};
      throw new IllegalStateException("the first one breaks");
    };

    assertThat(service.retryDue(10)).isEqualTo(1);

    assertThat(ports.identityDeletions).containsExactlyInAnyOrder(rita, sofia);
    assertThat(ports.accounts).hasSize(1);
    assertThat(ports.deletionSteps).filteredOn(step -> step.name().equals("postponed")).singleElement()
        .satisfies(step -> {
          assertThat(ports.accounts).containsOnlyKeys(step.userId());
          assertThat(step.number()).isEqualTo(2);
          assertThat(step.next()).isEqualTo(NOW.plusSeconds(15 + 15));
          assertThat(step.reason()).isEqualTo("IllegalStateException");
        });
  }

  @Test
  @DisplayName("US-05 D27 one run of the job takes no more accounts than its batch")
  void theJobTakesNoMoreThanItsBatch() {
    pending(rita);
    pending(sofia);
    clock.advance(Duration.ofSeconds(15));

    assertThat(service.retryDue(1)).isEqualTo(1);
    assertThat(ports.accounts).hasSize(1);
    assertThat(service.retryDue(1)).isEqualTo(1);
    assertThat(ports.accounts).isEmpty();
  }
}
