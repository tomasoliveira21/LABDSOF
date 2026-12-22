package pt.isep.labdsof.authusers.adapters.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import pt.isep.labdsof.authusers.IntegrationTest;
import pt.isep.labdsof.authusers.application.AccountDeletionPendingException;
import pt.isep.labdsof.authusers.application.AccountUnavailableException;
import pt.isep.labdsof.authusers.application.FriendCodes;
import pt.isep.labdsof.authusers.application.FriendLinks;
import pt.isep.labdsof.authusers.application.FriendRequestNotFoundException;
import pt.isep.labdsof.authusers.application.FriendService;
import pt.isep.labdsof.authusers.application.FriendshipNotFoundException;
import pt.isep.labdsof.authusers.application.Friendships;
import pt.isep.labdsof.authusers.domain.Friendship;
import pt.isep.labdsof.authusers.domain.Relation;

/** The friend links and the friendships through their ports (US-61 F2), and the races of the use case (F3). */
class FriendshipsIT extends IntegrationTest {

  private static final Instant AT = Instant.now().truncatedTo(ChronoUnit.MICROS);

  @Autowired Friendships friendships;
  @Autowired FriendLinks links;
  @Autowired FriendCodes codes;
  @Autowired FriendService service;

  private UUID person(String displayName) {
    var userId = UUID.randomUUID();
    seedAccount(userId, displayName);
    return userId;
  }

  private Friendship request(UUID from, UUID to, Instant at) {
    var request = Friendship.request(UUID.randomUUID(), from, to, at);
    assertThat(friendships.insertIfAbsent(request)).isTrue();
    return request;
  }

  private Friendship friends(UUID from, UUID to) {
    var request = request(from, to, AT);
    assertThat(friendships.accept(request.friendshipId(), to, AT)).isTrue();
    return request;
  }

  private void status(UUID userId, String status) {
    jdbc.sql("UPDATE user_account SET status = :status WHERE user_id = :user")
        .param("status", status).param("user", userId).update();
  }

  private static List<String> names(List<Friendships.Entry> entries) {
    return entries.stream().map(Friendships.Entry::displayName).toList();
  }

  @Test
  @DisplayName("US-61 D8 the lists show each person once, on the right side, with their name now")
  void theListsShowEachPersonOnceOnTheRightSideWithTheirNameNow() {
    var rita = person("Rita");
    var bruno = person("Bruno");
    var ana = person("ana"); // after "Bruno" by bytes, before it by name
    var older = person("Carla");
    var newer = person("Duarte");
    var asked = person("Eva");
    var askedLater = person("Filipe");
    var withBruno = friends(rita, bruno);
    friends(ana, rita);
    request(older, rita, AT);
    request(newer, rita, AT.plusSeconds(1));
    request(rita, asked, AT);
    request(rita, askedLater, AT.plusSeconds(1));

    var lists = friendships.listFor(rita);

    assertThat(names(lists.friends())).containsExactly("ana", "Bruno");
    assertThat(names(lists.received())).containsExactly("Duarte", "Carla");
    assertThat(names(lists.sent())).containsExactly("Filipe", "Eva");
    assertThat(lists.friends().get(1).friendshipId()).isEqualTo(withBruno.friendshipId());

    jdbc.sql("UPDATE user_account SET display_name = 'Bruno Costa' WHERE user_id = :user")
        .param("user", bruno).update();

    assertThat(names(friendships.listFor(rita).friends())).containsExactly("ana", "Bruno Costa");
  }

  @Test
  @DisplayName("US-61 D8 people whose account is not Active are left out")
  void peopleWhoseAccountIsNotActiveAreLeftOut() {
    var rita = person("Rita");
    for (var status : List.of("Disabled", "DeletionPending")) {
      var friend = person("Friend " + status);
      var asker = person("Asker " + status);
      var asked = person("Asked " + status);
      friends(rita, friend);
      request(asker, rita, AT);
      request(rita, asked, AT);
      status(friend, status);
      status(asker, status);
      status(asked, status);
    }

    var lists = friendships.listFor(rita);

    assertThat(lists.friends()).isEmpty();
    assertThat(lists.received()).isEmpty();
    assertThat(lists.sent()).isEmpty();
  }

  @Test
  @DisplayName("US-61 D4 one row per pair, found by its id and from either side")
  void oneRowPerPairFoundByItsIdAndFromEitherSide() {
    var rita = person("Rita");
    var bruno = person("Bruno");
    var request = request(rita, bruno, AT);

    var theOtherWay = Friendship.request(UUID.randomUUID(), bruno, rita, AT);

    assertThat(friendships.insertIfAbsent(theOtherWay)).isFalse();
    assertThat(friendships.find(theOtherWay.friendshipId())).isEmpty();
    assertThat(friendships.find(request.friendshipId())).contains(request);
    assertThat(friendships.between(rita, bruno)).contains(request);
    assertThat(friendships.between(bruno, rita)).contains(request);
    assertThat(friendships.between(rita, person("Carla"))).isEmpty();
  }

  @Test
  @DisplayName("US-61 D7 accept and decline need the addressee and a pending request")
  void acceptAndDeclineNeedTheAddresseeAndAPendingRequest() {
    var rita = person("Rita");
    var bruno = person("Bruno");
    var carla = person("Carla");
    var request = request(rita, bruno, AT);
    var id = request.friendshipId();

    for (var notTheAddressee : List.of(rita, carla)) {
      assertThat(friendships.accept(id, notTheAddressee, AT)).isFalse();
      assertThat(friendships.decline(id, notTheAddressee)).isFalse();
      assertThat(friendships.find(id)).contains(request);
    }

    assertThat(friendships.accept(id, bruno, AT.plusSeconds(1))).isTrue();
    var accepted = new Friendship(id, rita, bruno, AT, AT.plusSeconds(1));
    assertThat(friendships.find(id)).contains(accepted);

    assertThat(friendships.accept(id, bruno, AT.plusSeconds(2))).isFalse();
    assertThat(friendships.decline(id, bruno)).isFalse();
    assertThat(friendships.find(id)).contains(accepted);

    var declined = request(carla, bruno, AT);
    assertThat(friendships.decline(declined.friendshipId(), bruno)).isTrue();
    assertThat(friendships.find(declined.friendshipId())).isEmpty();
  }

  @Test
  @DisplayName("US-61 D3 replacing a link leaves one code and frees the old one")
  void replacingALinkLeavesOneCodeAndFreesTheOldOne() {
    var rita = person("Rita");
    var first = codes.next();
    var second = codes.next();
    assertThat(links.codeOf(rita)).isEmpty();

    links.replace(rita, first, AT);
    assertThat(links.codeOf(rita)).contains(first);
    assertThat(links.ownerOf(first)).contains(rita);

    links.replace(rita, second, AT.plusSeconds(1));

    assertThat(links.codeOf(rita)).contains(second);
    assertThat(links.ownerOf(second)).contains(rita);
    assertThat(links.ownerOf(first)).isEmpty();
  }

  private long rowsOf(UUID userId) {
    return jdbc.sql("SELECT count(*) FROM friendship WHERE requester_id = :user OR addressee_id = :user")
        .param("user", userId).query(Long.class).single();
  }

  private long linksOf(UUID userId) {
    return jdbc.sql("SELECT count(*) FROM friend_link WHERE user_id = :user")
        .param("user", userId).query(Long.class).single();
  }

  @Test
  @DisplayName("US-61 D11 two people who ask each other at once end as friends, with one row")
  void twoPeopleWhoAskEachOtherAtOnceEndAsFriends() throws Exception {
    var rita = person("Rita");
    var bruno = person("Bruno");
    var ritaCode = service.renewLink(rita);
    var brunoCode = service.renewLink(bruno);

    var second = waitingFor(() -> service.send(rita, brunoCode), () -> service.send(bruno, ritaCode));

    assertThat(second).isEqualTo(new FriendService.Sent(new FriendService.Person("Rita", Relation.Friends), false));
    assertThat(rowsOf(rita)).isOne();
    assertThat(names(friendships.listFor(rita).friends())).containsExactly("Bruno");
    assertThat(names(friendships.listFor(bruno).friends())).containsExactly("Rita");
  }

  @Test
  @DisplayName("US-61 D11 an accept that waits for a decline is refused")
  void anAcceptThatWaitsForADeclineIsRefused() {
    var rita = person("Rita");
    var bruno = person("Bruno");
    var id = request(rita, bruno, AT).friendshipId();

    assertThatThrownBy(() -> waitingFor(() -> service.decline(bruno, id), () -> {
      service.accept(bruno, id);
      return null;
    })).isInstanceOf(ExecutionException.class).hasCauseExactlyInstanceOf(FriendRequestNotFoundException.class);

    assertThat(friendships.find(id)).isEmpty();
  }

  @Test
  @DisplayName("US-61 D11 a decline that waits for an accept is refused")
  void aDeclineThatWaitsForAnAcceptIsRefused() {
    var rita = person("Rita");
    var bruno = person("Bruno");
    var id = request(rita, bruno, AT).friendshipId();

    assertThatThrownBy(() -> waitingFor(() -> service.accept(bruno, id), () -> {
      service.decline(bruno, id);
      return null;
    })).isInstanceOf(ExecutionException.class).hasCauseExactlyInstanceOf(FriendRequestNotFoundException.class);

    assertThat(friendships.find(id)).get().extracting(Friendship::isAccepted).isEqualTo(true);
  }

  @Test
  @DisplayName("US-61 D11 asking again waits for the decline and makes a new request")
  void askingAgainWaitsForTheDeclineAndMakesANewRequest() throws Exception {
    var rita = person("Rita");
    var bruno = person("Bruno");
    var brunoCode = service.renewLink(bruno);
    var declined = request(rita, bruno, AT).friendshipId();

    var sent = waitingFor(() -> service.decline(bruno, declined), () -> service.send(rita, brunoCode));

    assertThat(sent.created()).isTrue();
    assertThat(rowsOf(rita)).isOne();
    assertThat(friendships.between(rita, bruno)).get().satisfies(row -> {
      assertThat(row.friendshipId()).isNotEqualTo(declined);
      assertThat(row.awaits(bruno)).isTrue();
    });
  }

  @Test
  @DisplayName("US-61 D3 of two new links at once the last one is the link")
  void ofTwoNewLinksAtOnceTheLastOneIsTheLink() throws Exception {
    var rita = person("Rita");
    var first = new AtomicReference<String>();

    var second = waitingFor(() -> first.set(service.renewLink(rita)), () -> service.renewLink(rita));

    assertThat(second).isNotEqualTo(first.get());
    assertThat(links.codeOf(rita)).contains(second);
    assertThat(service.overview(rita).linkCode()).isEqualTo(second);
    assertThat(linksOf(rita)).isOne();
  }

  @Test
  @DisplayName("US-61 D11 a link waits for a deletion that has begun and is then refused")
  void aLinkWaitsForADeletionThatHasBegun() {
    var rita = person("Rita");

    assertThatThrownBy(() -> waitingFor(() -> status(rita, "DeletionPending"), () -> service.renewLink(rita)))
        .isInstanceOf(ExecutionException.class).hasCauseExactlyInstanceOf(AccountDeletionPendingException.class);

    assertThat(linksOf(rita)).isZero();
  }

  @Test
  @DisplayName("US-61 D11 a link waits for a deletion that ends and is then refused")
  void aLinkWaitsForADeletionThatEnds() {
    var rita = person("Rita");

    assertThatThrownBy(() -> waitingFor(
        () -> jdbc.sql("DELETE FROM user_account WHERE user_id = :user").param("user", rita).update(),
        () -> service.renewLink(rita)))
        .isInstanceOf(ExecutionException.class).hasCauseExactlyInstanceOf(AccountUnavailableException.class);

    assertThat(linksOf(rita)).isZero();
  }

  @Test
  @DisplayName("US-61 D11 nobody becomes a friend of an account whose deletion has begun")
  void nobodyBecomesAFriendOfAnAccountWhoseDeletionHasBegun() {
    var rita = person("Rita");
    var bruno = person("Bruno");
    var request = request(rita, bruno, AT);

    assertThatThrownBy(() -> waitingFor(() -> status(rita, "DeletionPending"), () -> {
      service.accept(bruno, request.friendshipId());
      return null;
    })).isInstanceOf(ExecutionException.class).hasCauseExactlyInstanceOf(FriendRequestNotFoundException.class);

    assertThat(friendships.find(request.friendshipId())).contains(request);
  }

  @Test
  @DisplayName("US-62 D3 remove needs one of the two people and a friendship")
  void removeNeedsOneOfTheTwoAndAFriendship() {
    var rita = person("Rita");
    var bruno = person("Bruno");
    var carla = person("Carla");
    var pending = request(rita, carla, AT);
    var asked = friends(rita, bruno).friendshipId();

    assertThat(friendships.remove(asked, carla)).isFalse();
    assertThat(friendships.remove(UUID.randomUUID(), rita)).isFalse();
    assertThat(friendships.remove(pending.friendshipId(), rita)).isFalse();
    assertThat(friendships.remove(pending.friendshipId(), carla)).isFalse();
    assertThat(friendships.find(asked)).get().extracting(Friendship::isAccepted).isEqualTo(true);

    assertThat(friendships.remove(asked, rita)).isTrue();
    assertThat(friendships.find(asked)).isEmpty();
    assertThat(friendships.remove(asked, rita)).isFalse();
    assertThat(friendships.find(pending.friendshipId())).contains(pending);

    var again = friends(rita, bruno).friendshipId();
    assertThat(friendships.remove(again, bruno)).isTrue();
    assertThat(friendships.find(again)).isEmpty();
  }

  @Test
  @DisplayName("US-62 D4 of two friends who remove each other at once, the second is refused")
  void ofTwoFriendsWhoRemoveEachOtherAtOnceTheSecondIsRefused() {
    var rita = person("Rita");
    var bruno = person("Bruno");
    var id = friends(rita, bruno).friendshipId();

    assertThatThrownBy(() -> waitingFor(() -> service.remove(rita, id), () -> {
      service.remove(bruno, id);
      return null;
    })).isInstanceOf(ExecutionException.class).hasCauseExactlyInstanceOf(FriendshipNotFoundException.class);

    assertThat(rowsOf(rita)).isZero();
  }

  @Test
  @DisplayName("US-62 D5 asking again waits for the removal and makes a new request")
  void askingAgainWaitsForTheRemovalAndMakesANewRequest() throws Exception {
    var rita = person("Rita");
    var bruno = person("Bruno");
    var brunoCode = service.renewLink(bruno);
    var removed = friends(rita, bruno).friendshipId();

    var sent = waitingFor(() -> service.remove(bruno, removed), () -> service.send(rita, brunoCode));

    assertThat(sent.created()).isTrue();
    assertThat(rowsOf(rita)).isOne();
    assertThat(friendships.between(rita, bruno)).get().satisfies(row -> {
      assertThat(row.friendshipId()).isNotEqualTo(removed);
      assertThat(row.awaits(bruno)).isTrue();
    });
  }

  @Test
  @DisplayName("US-62 D4 a removal waits for the deletion of the friend's account and is then refused")
  void aRemovalWaitsForTheDeletionOfTheFriendsAccount() {
    var rita = person("Rita");
    var bruno = person("Bruno");
    var id = friends(rita, bruno).friendshipId();

    assertThatThrownBy(() -> waitingFor(
        () -> jdbc.sql("DELETE FROM user_account WHERE user_id = :user").param("user", bruno).update(), () -> {
          service.remove(rita, id);
          return null;
        })).isInstanceOf(ExecutionException.class).hasCauseExactlyInstanceOf(FriendshipNotFoundException.class);

    assertThat(rowsOf(rita)).isZero();
  }
}
