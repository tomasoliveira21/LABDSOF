package pt.isep.labdsof.authusers.application;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import pt.isep.labdsof.authusers.domain.UserAccount;

/** Port: what the deletion of an account reads and writes (US-05 D23 to D27). Every call needs a transaction. */
public interface AccountDeletions {

  /** An event the account's deletion would leave without an EventAdmin; no name while there is no copy of it. */
  record LeftEvent(UUID eventId, String name) {}

  /**
   * A deletion that has begun and not finished: the version the account took when it began, the attempts so far, and
   * the correlation id of the request that asked for it.
   */
  record Pending(UUID userId, long version, int attempts, String correlationId) {}

  /** The account, locked for the rest of the transaction. */
  Optional<UserAccount> lock(UUID userId);

  /**
   * The events with no other EventAdmin whose account is {@code Active}, by name. The EventAdmins of every event the
   * account administers stay locked, so of two deleting at once the second sees the first one gone (D23).
   */
  List<LeftEvent> eventsLeftWithoutAdmin(UUID userId);

  /** True when the account is a FarolAdmin and no other {@code Active} one is; the grants stay locked, as above. */
  boolean isLastFarolAdmin(UUID userId);

  /**
   * Stores the account as {@code DeletionPending} with no attempt yet, and the correlation id of the request (D24).
   * The caller records the first attempt in the same transaction.
   */
  void begin(UserAccount pending);

  /** The account's deletion, locked for the rest of the transaction; empty once it finished, or if none began. */
  Optional<Pending> lockPending(UUID userId);

  /** Up to {@code limit} deletions due by {@code now}, locked; those another instance holds are skipped (D27). */
  List<Pending> claimDue(int limit, Instant now);

  void recordAttempt(UUID userId, int attempts, Instant nextAttemptAt);

  /**
   * Deletes the account with all that hangs from it and every outbox row about the user, published or not, and
   * leaves the tombstone (D26).
   */
  void delete(UUID userId, Instant deletedAt);
}
