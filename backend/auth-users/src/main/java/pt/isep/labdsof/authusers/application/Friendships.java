package pt.isep.labdsof.authusers.application;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import pt.isep.labdsof.authusers.domain.Friendship;

/** Port: the requests and friendships, one row per pair of people (US-61 D4). */
public interface Friendships {

  /** The other person of a row, as a list shows them: the display name, never the account id (D8). */
  record Entry(UUID friendshipId, String displayName) {}

  /** Friends by name; the requests, received and sent, with the newest first (D10). */
  record Lists(List<Entry> friends, List<Entry> received, List<Entry> sent) {}

  /** The three lists of one account, read at once; only people whose account is Active are in them (D8). */
  Lists listFor(UUID userId);

  Optional<Friendship> find(UUID friendshipId);

  /** The row of the two people, whoever asked. */
  Optional<Friendship> between(UUID one, UUID other);

  /**
   * Stores a request and answers true when it did: nothing is stored when the pair already has a row, whichever way
   * round, so two people asking each other at once leave one (D11).
   */
  boolean insertIfAbsent(Friendship request);

  /** Makes the request a friendship; false when it is not pending for this addressee (D7). */
  boolean accept(UUID friendshipId, UUID addresseeId, Instant at);

  /** Deletes the request, on the same condition as {@link #accept} (D5, D7). */
  boolean decline(UUID friendshipId, UUID addresseeId);

  /** Deletes the friendship; false when it is not one of this user's, or is still a request (US-62 D3). */
  boolean remove(UUID friendshipId, UUID userId);
}
