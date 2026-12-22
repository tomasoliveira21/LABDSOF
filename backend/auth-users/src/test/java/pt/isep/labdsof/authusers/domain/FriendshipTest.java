package pt.isep.labdsof.authusers.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** US-61: one row per pair, and what it is for each of the two (D4, D6, D7). */
class FriendshipTest {

  private static final UUID ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
  private static final UUID RITA = UUID.fromString("22222222-2222-2222-2222-222222222222");
  private static final UUID JOAO = UUID.fromString("33333333-3333-3333-3333-333333333333");
  private static final UUID OTHER = UUID.fromString("44444444-4444-4444-4444-444444444444");
  private static final Instant ASKED = Instant.parse("2026-12-22T10:00:00Z");
  private static final Instant ACCEPTED = Instant.parse("2026-12-22T11:00:00Z");

  private static Friendship pending() {
    return Friendship.request(ID, RITA, JOAO, ASKED);
  }

  private static Friendship accepted() {
    return new Friendship(ID, RITA, JOAO, ASKED, ACCEPTED);
  }

  @Test
  @DisplayName("US-61 D4 a pending request reads as sent for one and received for the other")
  void aPendingRequestReadsAsSentAndReceived() {
    var request = pending();

    assertThat(request).isEqualTo(new Friendship(ID, RITA, JOAO, ASKED, null));
    assertThat(request.isAccepted()).isFalse();
    assertThat(request.relationFor(RITA)).isEqualTo(Relation.RequestSent);
    assertThat(request.relationFor(JOAO)).isEqualTo(Relation.RequestReceived);
  }

  @Test
  @DisplayName("US-61 AC-1 an accepted one reads as friends for both")
  void anAcceptedOneReadsAsFriendsForBoth() {
    var friendship = accepted();

    assertThat(friendship.isAccepted()).isTrue();
    assertThat(friendship.relationFor(RITA)).isEqualTo(Relation.Friends);
    assertThat(friendship.relationFor(JOAO)).isEqualTo(Relation.Friends);
  }

  @Test
  @DisplayName("US-61 D7 only its addressee is awaited, and only while it is pending")
  void onlyTheAddresseeOfAPendingOneIsAwaited() {
    assertThat(pending().awaits(JOAO)).isTrue();
    assertThat(pending().awaits(RITA)).isFalse();
    assertThat(pending().awaits(OTHER)).isFalse();
    assertThat(accepted().awaits(JOAO)).isFalse();
    assertThat(accepted().awaits(RITA)).isFalse();
  }

  @Test
  @DisplayName("US-61 D6 nobody is a friend of themselves")
  void nobodyIsAFriendOfThemselves() {
    assertThatThrownBy(() -> Friendship.request(ID, RITA, RITA, ASKED))
        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("two people");
    assertThatThrownBy(() -> new Friendship(ID, RITA, UUID.fromString(RITA.toString()), ASKED, ACCEPTED))
        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("two people");
  }

  @Test
  @DisplayName("US-61 D4 a third person has no relation in it")
  void aThirdPersonHasNoRelationInIt() {
    assertThatThrownBy(() -> pending().relationFor(OTHER)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> accepted().relationFor(OTHER)).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @DisplayName("US-61 D4 a friendship without its parts is not one; only the time of the acceptance may be missing")
  void aFriendshipNeedsItsParts() {
    assertThatThrownBy(() -> new Friendship(null, RITA, JOAO, ASKED, null))
        .isInstanceOf(NullPointerException.class).hasMessage("friendshipId");
    assertThatThrownBy(() -> new Friendship(ID, null, JOAO, ASKED, null))
        .isInstanceOf(NullPointerException.class).hasMessage("requesterId");
    assertThatThrownBy(() -> new Friendship(ID, RITA, null, ASKED, null))
        .isInstanceOf(NullPointerException.class).hasMessage("addresseeId");
    assertThatThrownBy(() -> new Friendship(ID, RITA, JOAO, null, null))
        .isInstanceOf(NullPointerException.class).hasMessage("requestedAt");
  }
}
