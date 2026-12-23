package pt.isep.labdsof.authusers.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * The one row of a pair of people (US-61 D4): a request while {@code acceptedAt} is null, a friendship after. Who
 * asked and who was asked never change.
 */
public record Friendship(UUID friendshipId, UUID requesterId, UUID addresseeId, Instant requestedAt,
    Instant acceptedAt) {

  public Friendship {
    Objects.requireNonNull(friendshipId, "friendshipId");
    Objects.requireNonNull(requesterId, "requesterId");
    Objects.requireNonNull(addresseeId, "addresseeId");
    Objects.requireNonNull(requestedAt, "requestedAt");
    if (requesterId.equals(addresseeId)) {
      throw new IllegalArgumentException("A friendship is between two people");
    }
  }

  /** A request that nobody has answered yet. */
  public static Friendship request(UUID friendshipId, UUID requesterId, UUID addresseeId, Instant at) {
    return new Friendship(friendshipId, requesterId, addresseeId, at, null);
  }

  public boolean isAccepted() {
    return acceptedAt != null;
  }

  /** Whether this is a request that this user, and nobody else, may accept or decline (D7). */
  public boolean awaits(UUID userId) {
    return !isAccepted() && addresseeId.equals(userId);
  }

  /** What this is for one of its two people; a third person has no relation in it. */
  public Relation relationFor(UUID userId) {
    if (!requesterId.equals(userId) && !addresseeId.equals(userId)) {
      throw new IllegalArgumentException("Not one of the two people of the friendship");
    }
    if (isAccepted()) {
      return Relation.Friends;
    }
    return requesterId.equals(userId) ? Relation.RequestSent : Relation.RequestReceived;
  }
}
