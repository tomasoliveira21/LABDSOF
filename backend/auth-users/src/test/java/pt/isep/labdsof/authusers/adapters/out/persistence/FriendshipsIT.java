package pt.isep.labdsof.authusers.adapters.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import pt.isep.labdsof.authusers.IntegrationTest;
import pt.isep.labdsof.authusers.application.FriendCodes;
import pt.isep.labdsof.authusers.application.FriendLinks;
import pt.isep.labdsof.authusers.application.Friendships;
import pt.isep.labdsof.authusers.domain.Friendship;

/** The friend links and the friendships through their ports (US-61 F2). */
class FriendshipsIT extends IntegrationTest {

  private static final Instant AT = Instant.now().truncatedTo(ChronoUnit.MICROS);

  @Autowired Friendships friendships;
  @Autowired FriendLinks links;
  @Autowired FriendCodes codes;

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
    var bruno = person("bruno");
    var ana = person("Ana");
    var older = person("Carla");
    var newer = person("Duarte");
    var asked = person("Eva");
    var withBruno = friends(rita, bruno);
    friends(ana, rita);
    request(older, rita, AT);
    request(newer, rita, AT.plusSeconds(1));
    request(rita, asked, AT);

    var lists = friendships.listFor(rita);

    assertThat(names(lists.friends())).containsExactly("Ana", "bruno");
    assertThat(names(lists.received())).containsExactly("Duarte", "Carla");
    assertThat(names(lists.sent())).containsExactly("Eva");
    assertThat(lists.friends().get(1).friendshipId()).isEqualTo(withBruno.friendshipId());

    jdbc.sql("UPDATE user_account SET display_name = 'Bruno Costa' WHERE user_id = :user")
        .param("user", bruno).update();

    assertThat(names(friendships.listFor(rita).friends())).containsExactly("Ana", "Bruno Costa");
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
}
