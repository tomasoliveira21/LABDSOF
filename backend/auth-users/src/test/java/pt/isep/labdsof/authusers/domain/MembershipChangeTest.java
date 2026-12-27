package pt.isep.labdsof.authusers.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/** Spec US-08 AC-2, D2, D3: the record of a change of a membership's role. */
class MembershipChangeTest {

  private static final Instant AT = Instant.parse("2027-05-08T23:14:05Z");
  private static final UUID EVENT = UUID.fromString("0b6f3c1e-5a3b-4f0e-9d0e-6a1b2c3d4e5f");
  private static final UUID USER = UUID.fromString("7c9e6679-7425-40de-944b-e07fc1f90ae7");
  private static final UUID ACTOR = UUID.fromString("3f2504e0-4f89-41d3-9a0c-0305e82c3301");

  private static EventMembership membership() {
    return new EventMembership(EVENT, USER, EventRole.EventAdmin, List.of(), 1);
  }

  @Test
  @DisplayName("US-08 AC-2 the record carries the membership, the actor, their name and the time")
  void recorded() {
    var change = MembershipChange.of(membership(), ACTOR, " Daniel Platform ", AT);

    assertThat(change.eventId()).isEqualTo(EVENT);
    assertThat(change.userId()).isEqualTo(USER);
    assertThat(change.role()).isEqualTo(EventRole.EventAdmin);
    assertThat(change.actorUserId()).isEqualTo(ACTOR);
    assertThat(change.actorName()).isEqualTo("Daniel Platform");
    assertThat(change.occurredAt()).isEqualTo(AT);
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {"   ", "\t"})
  @DisplayName("US-08 D3 an actor with no usable name is recorded by their id alone")
  void noName(String actorName) {
    assertThat(MembershipChange.of(membership(), ACTOR, actorName, AT).actorName()).isNull();
  }

  @Test
  @DisplayName("US-08 D2 the record keeps the role the membership now has, promotion included")
  void promotion() {
    var promoted = new EventMembership(EVENT, USER, EventRole.EventAdmin, List.of(UUID.randomUUID()), 2);

    assertThat(MembershipChange.of(promoted, ACTOR, "Daniel Platform", AT).role())
        .isEqualTo(EventRole.EventAdmin);
  }
}
