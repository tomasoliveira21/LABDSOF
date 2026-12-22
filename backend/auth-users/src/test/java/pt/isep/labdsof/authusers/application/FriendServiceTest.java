package pt.isep.labdsof.authusers.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import pt.isep.labdsof.authusers.domain.AccountStatus;
import pt.isep.labdsof.authusers.domain.Friendship;
import pt.isep.labdsof.authusers.domain.Relation;
import pt.isep.labdsof.authusers.domain.UserAccount;

/** US-61 F3: the link, the lookup, sending, accepting, declining and the list, with the ports faked. */
class FriendServiceTest {

  private static final Instant NOW = Instant.parse("2027-04-30T10:15:30.123456Z");

  private final InMemoryPorts ports = new InMemoryPorts();
  private final InMemoryFriends friends = new InMemoryFriends(ports);
  private final InMemoryPorts.MutableClock clock = new InMemoryPorts.MutableClock(NOW.plusNanos(789));
  private final FriendService service = new FriendService(ports, friends, friends, friends, friends, clock);

  private final UUID rita = account("Rita");
  private final UUID bruno = account("Bruno");
  private final UUID carla = account("Carla");

  private UUID account(String name) {
    var userId = UUID.randomUUID();
    ports.accounts.put(userId, UserAccount.provision(userId, name + "@farol.test", true, name, NOW));
    return userId;
  }

  private void status(UUID userId, AccountStatus status) {
    var account = ports.accounts.get(userId);
    ports.accounts.put(userId, new UserAccount(userId, account.email(), true, account.displayName(), status,
        1, NOW, NOW));
  }

  /** Rita asks Bruno through his link; answers the request. */
  private UUID ritaAsksBruno() {
    var code = service.renewLink(bruno);
    service.send(rita, code);
    return friends.between(rita, bruno).orElseThrow().friendshipId();
  }

  private void forgetWhatHappened() {
    friends.lines.clear();
    friends.lockedAtWrite.clear();
    ports.lockedAccounts.clear();
  }

  private static InMemoryFriends.Line line(String event, UUID actor) {
    return new InMemoryFriends.Line(event, actor, NOW);
  }

  private static List<String> names(List<Friendships.Entry> entries) {
    return entries.stream().map(Friendships.Entry::displayName).toList();
  }

  private static List<UUID> inOrder(UUID one, UUID other) {
    return one.compareTo(other) < 0 ? List.of(one, other) : List.of(other, one);
  }

  private void refusedAs(Class<? extends RuntimeException> type, String reason, UUID actor, ThrowingCallable call) {
    var before = List.copyOf(friends.rows.values());
    friends.lines.clear();

    assertThatThrownBy(call).isExactlyInstanceOf(type);

    assertThat(friends.lines).containsExactly(line(reason, actor));
    assertThat(friends.rows.values()).containsExactlyElementsOf(before);
  }

  @Test
  @DisplayName("US-61 AC-1 an accepted request puts each in the other's list")
  void anAcceptedRequestPutsEachInTheOthersList() {
    var request = ritaAsksBruno();
    assertThat(names(service.overview(rita).lists().sent())).containsExactly("Bruno");
    assertThat(names(service.overview(bruno).lists().received())).containsExactly("Rita");

    service.accept(bruno, request);

    assertThat(service.overview(rita).lists().friends())
        .containsExactly(new Friendships.Entry(request, "Bruno"));
    assertThat(service.overview(bruno).lists().friends()).containsExactly(new Friendships.Entry(request, "Rita"));
    assertThat(service.overview(rita).lists().sent()).isEmpty();
    assertThat(service.overview(bruno).lists().received()).isEmpty();
  }

  @Test
  @DisplayName("US-61 AC-2 a declined one puts neither")
  void aDeclinedOnePutsNeither() {
    service.decline(bruno, ritaAsksBruno());

    for (var person : List.of(rita, bruno)) {
      var lists = service.overview(person).lists();
      assertThat(lists.friends()).isEmpty();
      assertThat(lists.received()).isEmpty();
      assertThat(lists.sent()).isEmpty();
    }
  }

  @Test
  @DisplayName("US-61 D3 the list has no link until its owner creates one, and then the latest")
  void theListHasNoLinkUntilItsOwnerCreatesOne() {
    assertThat(service.overview(rita).linkCode()).isNull();

    var first = service.renewLink(rita);
    var second = service.renewLink(rita);

    assertThat(second).isNotEqualTo(first);
    assertThat(service.overview(rita).linkCode()).isEqualTo(second);
  }

  @Test
  @DisplayName("US-61 AC-3 an unknown code, a replaced one and the link of an account that is not Active are the"
      + " same refusal")
  void everyLinkThatDoesNotWorkIsTheSameRefusal() {
    var replaced = service.renewLink(bruno);
    service.renewLink(bruno);
    var disabled = service.renewLink(carla);
    status(carla, AccountStatus.Disabled);
    var dora = account("Dora");
    var deleting = service.renewLink(dora);
    status(dora, AccountStatus.DeletionPending);

    for (var code : List.of("code-nobody-has", replaced, disabled, deleting)) {
      refusedAs(FriendLinkNotFoundException.class, "LINK_UNAVAILABLE", rita, () -> service.open(rita, code));
      refusedAs(FriendLinkNotFoundException.class, "LINK_UNAVAILABLE", rita, () -> service.send(rita, code));
    }
    assertThat(friends.rows).isEmpty();
  }

  @ParameterizedTest
  @EnumSource(value = AccountStatus.class, names = {"Disabled", "DeletionPending"})
  @DisplayName("US-61 D8 an account that stops being Active as a request is sent to it gets none")
  void anOwnerWhoStopsBeingActiveBeforeTheLockGetsNoRequest(AccountStatus status) {
    var code = service.renewLink(bruno);
    ports.deletionAfterTheRead = () -> status(bruno, status);

    refusedAs(FriendLinkNotFoundException.class, "LINK_UNAVAILABLE", rita, () -> service.send(rita, code));
  }

  @Test
  @DisplayName("US-61 D11 an account deleted as a request is sent to it gets none")
  void anOwnerDeletedBeforeTheLockGetsNoRequest() {
    var code = service.renewLink(bruno);
    ports.deletionAfterTheRead = () -> ports.accounts.remove(bruno);

    refusedAs(FriendLinkNotFoundException.class, "LINK_UNAVAILABLE", rita, () -> service.send(rita, code));
  }

  @ParameterizedTest
  @EnumSource(value = AccountStatus.class, names = {"Disabled", "DeletionPending"})
  @DisplayName("US-61 D8 the request of an account that is not Active is not listed or accepted, and can be declined")
  void theRequestOfAnAccountThatIsNotActive(AccountStatus status) {
    var request = ritaAsksBruno();
    status(rita, status);

    assertThat(service.overview(bruno).lists().received()).isEmpty();
    refusedAs(FriendRequestNotFoundException.class, "REQUEST_UNAVAILABLE", bruno,
        () -> service.accept(bruno, request));

    service.decline(bruno, request);
    assertThat(friends.rows).isEmpty();
  }

  @Test
  @DisplayName("US-61 D11 a request of an account deleted before the lock is not accepted")
  void aRequestOfAnAccountDeletedBeforeTheLockIsNotAccepted() {
    var request = ritaAsksBruno();
    ports.deletionAfterTheRead = () -> ports.accounts.remove(rita);

    refusedAs(FriendRequestNotFoundException.class, "REQUEST_UNAVAILABLE", bruno,
        () -> service.accept(bruno, request));
  }

  @Test
  @DisplayName("US-61 AC-4 the sender, a third account and an unknown id are the same refusal")
  void onlyTheAddresseeAnswersARequest() {
    var request = ritaAsksBruno();
    forgetWhatHappened();

    record Attempt(UUID actor, UUID friendshipId) {}
    for (var attempt : List.of(new Attempt(rita, request), new Attempt(carla, request),
        new Attempt(bruno, UUID.randomUUID()))) {
      for (Consumer<Attempt> answer : List.<Consumer<Attempt>>of(
          a -> service.accept(a.actor(), a.friendshipId()), a -> service.decline(a.actor(), a.friendshipId()))) {
        refusedAs(FriendRequestNotFoundException.class, "REQUEST_UNAVAILABLE", attempt.actor(),
            () -> answer.accept(attempt));
      }
    }
    assertThat(ports.lockedAccounts).isEmpty();
  }

  @Test
  @DisplayName("US-61 D6 each relation as open and send answer it")
  void eachRelationAsOpenAndSendAnswerIt() {
    var ritaCode = service.renewLink(rita);
    var brunoCode = service.renewLink(bruno);

    assertThat(service.open(rita, brunoCode)).isEqualTo(new FriendService.Person("Bruno", Relation.None));
    assertThat(service.send(rita, brunoCode))
        .isEqualTo(new FriendService.Sent(new FriendService.Person("Bruno", Relation.RequestSent), true));
    var request = friends.between(rita, bruno).orElseThrow();
    assertThat(request).isEqualTo(Friendship.request(request.friendshipId(), rita, bruno, NOW));

    assertThat(service.open(rita, brunoCode)).isEqualTo(new FriendService.Person("Bruno", Relation.RequestSent));
    assertThat(service.open(bruno, ritaCode))
        .isEqualTo(new FriendService.Person("Rita", Relation.RequestReceived));

    assertThat(service.send(bruno, ritaCode))
        .isEqualTo(new FriendService.Sent(new FriendService.Person("Rita", Relation.Friends), false));
    assertThat(friends.rows.values()).containsExactly(
        new Friendship(request.friendshipId(), rita, bruno, NOW, NOW));
    assertThat(service.open(rita, brunoCode)).isEqualTo(new FriendService.Person("Bruno", Relation.Friends));
    assertThat(service.open(rita, ritaCode)).isEqualTo(new FriendService.Person("Rita", Relation.Own));
  }

  @Test
  @DisplayName("US-61 D6 a request sent to my own link is refused and stores nothing")
  void aRequestToMyOwnLinkIsRefused() {
    var code = service.renewLink(rita);

    refusedAs(OwnFriendLinkException.class, "OWN_LINK", rita, () -> service.send(rita, code));
    assertThat(friends.rows).isEmpty();
  }

  @Test
  @DisplayName("US-61 D6 the same request sent twice, or again when already friends, changes nothing")
  void sendingAgainChangesNothing() {
    var code = service.renewLink(bruno);
    service.send(rita, code);
    var request = List.copyOf(friends.rows.values());
    forgetWhatHappened();
    clock.advance(Duration.ofSeconds(5));

    assertThat(service.send(rita, code))
        .isEqualTo(new FriendService.Sent(new FriendService.Person("Bruno", Relation.RequestSent), false));
    assertThat(friends.rows.values()).containsExactlyElementsOf(request);

    service.accept(bruno, request.getFirst().friendshipId());
    var friendship = List.copyOf(friends.rows.values());
    friends.lines.clear();

    assertThat(service.send(rita, code))
        .isEqualTo(new FriendService.Sent(new FriendService.Person("Bruno", Relation.Friends), false));
    assertThat(friends.rows.values()).containsExactlyElementsOf(friendship);
    assertThat(friends.lines).isEmpty();
  }

  @Test
  @DisplayName("US-61 D11 a writer locks the accounts in one order before it touches a row")
  void aWriterLocksTheAccountsInOneOrderBeforeItTouchesARow() {
    for (var pair : List.of(List.of(rita, bruno), List.of(bruno, rita))) {
      var from = pair.get(0);
      var to = pair.get(1);
      friends.rows.clear();
      var code = service.renewLink(to);
      forgetWhatHappened();

      service.send(from, code);

      assertThat(ports.lockedAccounts).containsExactlyElementsOf(inOrder(from, to));
      assertThat(friends.lockedAtWrite).containsExactly(inOrder(from, to));

      var request = friends.between(from, to).orElseThrow().friendshipId();
      forgetWhatHappened();

      service.accept(to, request);

      assertThat(ports.lockedAccounts).containsExactlyElementsOf(inOrder(from, to));
      assertThat(friends.lockedAtWrite).containsExactly(inOrder(from, to));
    }

    forgetWhatHappened();
    service.renewLink(rita);
    assertThat(ports.lockedAccounts).containsExactly(rita);
    assertThat(friends.lockedAtWrite).containsExactly(List.of(rita));

    var request = ritaAsksCarla();
    forgetWhatHappened();
    service.decline(carla, request);
    assertThat(ports.lockedAccounts).isEmpty();
  }

  private UUID ritaAsksCarla() {
    service.send(rita, service.renewLink(carla));
    return friends.between(rita, carla).orElseThrow().friendshipId();
  }

  @Test
  @DisplayName("US-61 D11 a request declined while it is sent again becomes a new one")
  void aRequestDeclinedWhileItIsSentAgainBecomesANewOne() {
    var code = service.renewLink(bruno);
    friends.insertsThatMeetADeclinedRow = 1;
    forgetWhatHappened();

    var sent = service.send(rita, code);

    assertThat(sent.created()).isTrue();
    assertThat(sent.person().relation()).isEqualTo(Relation.RequestSent);
    assertThat(friends.rows).hasSize(1);
    assertThat(friends.lines).containsExactly(line("requestSent", rita));
  }

  @Test
  @DisplayName("US-61 D11 sending to who asked me answers what another call has just done to their request")
  void sendingToWhoAskedMeAfterAnotherCallAnsweredTheirRequest() {
    var request = ritaAsksBruno();
    var ritaCode = service.renewLink(rita);
    friends.beforeTheNextAccept = () -> friends.rows.put(request, new Friendship(request, rita, bruno, NOW, NOW));
    forgetWhatHappened();

    assertThat(service.send(bruno, ritaCode))
        .isEqualTo(new FriendService.Sent(new FriendService.Person("Rita", Relation.Friends), false));
    assertThat(friends.lines).isEmpty();

    friends.rows.put(request, Friendship.request(request, rita, bruno, NOW));
    friends.beforeTheNextAccept = () -> friends.rows.remove(request);

    assertThat(service.send(bruno, ritaCode))
        .isEqualTo(new FriendService.Sent(new FriendService.Person("Rita", Relation.RequestSent), true));
    assertThat(friends.lines).containsExactly(line("requestSent", bruno));
  }

  @Test
  @DisplayName("US-61 D7 accepting what another call has just accepted is done, and what it has just declined is"
      + " refused")
  void acceptingWhatAnotherCallHasJustAnswered() {
    var request = ritaAsksBruno();
    friends.beforeTheNextAccept = () -> friends.rows.put(request, new Friendship(request, rita, bruno, NOW, NOW));
    forgetWhatHappened();

    service.accept(bruno, request);

    assertThat(friends.lines).isEmpty();

    friends.rows.put(request, Friendship.request(request, rita, bruno, NOW));
    friends.beforeTheNextAccept = () -> friends.rows.remove(request);

    assertThatThrownBy(() -> service.accept(bruno, request))
        .isExactlyInstanceOf(FriendRequestNotFoundException.class);
    assertThat(friends.lines).containsExactly(line("REQUEST_UNAVAILABLE", bruno));
  }

  private List<ThrowingCallable> allButTheList(UUID userId, String code) {
    return List.of(() -> service.renewLink(userId), () -> service.open(userId, code),
        () -> service.send(userId, code), () -> service.accept(userId, UUID.randomUUID()),
        () -> service.decline(userId, UUID.randomUUID()));
  }

  @Test
  @DisplayName("US-61 D10 a caller with no account is refused by all but the list")
  void aCallerWithNoAccountIsRefusedByAllButTheList() {
    var stranger = UUID.randomUUID();
    var code = service.renewLink(bruno);
    forgetWhatHappened();

    for (var used : List.of(code, "code-nobody-has")) {
      for (var call : allButTheList(stranger, used)) {
        assertThatThrownBy(call).isExactlyInstanceOf(AccountUnavailableException.class);
      }
    }
    var overview = service.overview(stranger);
    assertThat(overview.linkCode()).isNull();
    assertThat(overview.lists()).isEqualTo(new Friendships.Lists(List.of(), List.of(), List.of()));
    assertThat(friends.lines).isEmpty();
    assertThat(friends.codes).containsOnlyKeys(bruno);
  }

  @ParameterizedTest
  @EnumSource(value = AccountStatus.class, names = {"Disabled", "DeletionPending"})
  @DisplayName("US-61 D11 a caller who is not Active is refused by all six")
  void aCallerWhoIsNotActiveIsRefusedByAllSix(AccountStatus status) {
    var type = status == AccountStatus.Disabled
        ? AccountDisabledException.class
        : AccountDeletionPendingException.class;
    var code = service.renewLink(bruno);
    status(rita, status);
    forgetWhatHappened();

    for (var call : allButTheList(rita, code)) {
      assertThatThrownBy(call).isExactlyInstanceOf(type);
    }
    assertThatThrownBy(() -> service.overview(rita)).isExactlyInstanceOf(type);
    assertThat(friends.lines).isEmpty();
    assertThat(friends.rows).isEmpty();
    assertThat(friends.codes).containsOnlyKeys(bruno);
  }

  @Test
  @DisplayName("US-61 D11 a caller deleted before the lock writes nothing")
  void aCallerDeletedBeforeTheLockWritesNothing() {
    var code = service.renewLink(bruno);
    var request = ritaAsksCarla();
    var account = ports.accounts.get(carla);
    List<ThrowingCallable> writes = List.of(() -> service.renewLink(carla), () -> service.send(carla, code),
        () -> service.accept(carla, request));
    for (var write : writes) {
      ports.accounts.put(carla, account);
      ports.deletionAfterTheRead = () -> ports.accounts.remove(carla);
      forgetWhatHappened();

      assertThatThrownBy(write).isExactlyInstanceOf(AccountUnavailableException.class);

      assertThat(friends.lockedAtWrite).isEmpty();
      assertThat(friends.lines).isEmpty();
    }
  }

  @Test
  @DisplayName("US-61 AC-7 each change is audited once, with who and when")
  void eachChangeIsAuditedOnce() {
    var code = service.renewLink(bruno);
    service.send(rita, code);
    service.send(rita, code);
    var request = friends.between(rita, bruno).orElseThrow().friendshipId();
    service.accept(bruno, request);
    service.accept(bruno, request);
    service.open(rita, code);
    service.overview(rita);
    service.decline(carla, ritaAsksCarla());

    assertThat(friends.lines).containsExactly(line("linkCreated", bruno), line("requestSent", rita),
        line("accepted", bruno), line("linkCreated", carla), line("requestSent", rita), line("declined", carla));

    var ritaCode = service.renewLink(rita);
    var dora = account("Dora");
    service.send(dora, ritaCode);
    friends.lines.clear();

    service.send(rita, service.renewLink(dora));

    assertThat(friends.lines).containsExactly(line("linkCreated", dora), line("accepted", rita));
  }

  /** Rita asked Bruno and he accepted; answers the friendship. */
  private UUID ritaAndBrunoAreFriends() {
    var request = ritaAsksBruno();
    service.accept(bruno, request);
    return request;
  }

  @Test
  @DisplayName("US-62 AC-1 whoever of the two removes the friend, neither is in the other's list")
  void whoeverRemovesNeitherIsInTheOthersList() {
    for (var actor : List.of(rita, bruno)) {
      var friendship = ritaAndBrunoAreFriends();
      var other = ritaAsksCarla();
      service.accept(carla, other);
      forgetWhatHappened();

      service.remove(actor, friendship);

      assertThat(names(service.overview(rita).lists().friends())).containsExactly("Carla");
      assertThat(service.overview(bruno).lists().friends()).isEmpty();
      assertThat(friends.rows).containsOnlyKeys(other);
      assertThat(friends.lines).containsExactly(line("removed", actor));
      assertThat(ports.lockedAccounts).isEmpty();
      friends.rows.clear();
    }
  }

  @Test
  @DisplayName("US-62 AC-2 a third account, an unknown id and a friendship already removed are the same refusal")
  void onlyTheTwoFriendsRemoveTheirFriendship() {
    var friendship = ritaAndBrunoAreFriends();

    refusedAs(FriendshipNotFoundException.class, "FRIENDSHIP_UNAVAILABLE", carla,
        () -> service.remove(carla, friendship));
    refusedAs(FriendshipNotFoundException.class, "FRIENDSHIP_UNAVAILABLE", rita,
        () -> service.remove(rita, UUID.randomUUID()));

    service.remove(rita, friendship);
    for (var actor : List.of(rita, bruno)) {
      refusedAs(FriendshipNotFoundException.class, "FRIENDSHIP_UNAVAILABLE", actor,
          () -> service.remove(actor, friendship));
    }
  }

  @Test
  @DisplayName("US-62 D3 a request still pending is not removed, by its sender or by the person asked")
  void aPendingRequestIsNotRemoved() {
    var request = ritaAsksBruno();

    for (var actor : List.of(rita, bruno)) {
      refusedAs(FriendshipNotFoundException.class, "FRIENDSHIP_UNAVAILABLE", actor,
          () -> service.remove(actor, request));
    }
  }

  @Test
  @DisplayName("US-62 D1 an account that does not exist or is not Active removes nothing")
  void aCallerWhoIsNotActiveRemovesNothing() {
    var friendship = ritaAndBrunoAreFriends();
    forgetWhatHappened();

    assertThatThrownBy(() -> service.remove(UUID.randomUUID(), friendship))
        .isExactlyInstanceOf(AccountUnavailableException.class);
    status(rita, AccountStatus.DeletionPending);
    assertThatThrownBy(() -> service.remove(rita, friendship))
        .isExactlyInstanceOf(AccountDeletionPendingException.class);

    assertThat(friends.rows).containsOnlyKeys(friendship);
    assertThat(friends.lockedAtWrite).isEmpty();
    assertThat(friends.lines).isEmpty();
  }
}
