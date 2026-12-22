package pt.isep.labdsof.authusers.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;
import pt.isep.labdsof.authusers.Correlation;
import pt.isep.labdsof.authusers.application.AccountAudit.DeletionRefusal;
import pt.isep.labdsof.authusers.application.AccountDeletions.Pending;
import pt.isep.labdsof.authusers.application.IdentityProviderUsers.AlreadyGone;
import pt.isep.labdsof.authusers.application.IdentityProviderUsers.Unavailable;
import pt.isep.labdsof.authusers.domain.AccountStatus;

/**
 * Deleting the caller's account (US-05, spec §8). Four steps: the checks (D23), the account marked
 * {@code DeletionPending} (D24), the user deleted in Keycloak (D25), and the account replaced by its tombstone (D26).
 *
 * <p>The first two commit together before Keycloak is called, so the account is refused from then on whatever
 * happens next, and no transaction is open during an HTTP call. That is why the transactions are explicit here and
 * not annotations. If one of the last two steps fails, the account stays pending and {@link #retryDue} finishes it.
 */
@Service
public class DeleteAccountService {

  public enum Outcome { DELETED, PENDING }

  /** The oldest login that may delete the account, as Keycloak's own profile and password pages (D29). */
  public static final Duration MAX_LOGIN_AGE = Duration.ofMinutes(5);

  /**
   * The shortest wait between two attempts, longer than one can take: a token and a deletion, each up to 5 s (D25).
   * An account is therefore not due again while the attempt that recorded it may still be calling Keycloak (D27).
   */
  static final Duration SHORTEST_WAIT = Duration.ofSeconds(15);

  /** An attempt as it was recorded, and when the next one is due if it fails. */
  private record Attempt(Pending deletion, int number, Instant next) {}

  private final AccountDeletions deletions;
  private final Tombstones tombstones;
  private final IdentityProviderUsers identities;
  private final Outbox outbox;
  private final AccountAudit audit;
  private final TransactionOperations tx;
  private final Clock clock;

  DeleteAccountService(AccountDeletions deletions, Tombstones tombstones, IdentityProviderUsers identities,
      Outbox outbox, AccountAudit audit, TransactionOperations tx, Clock clock) {
    this.deletions = deletions;
    this.tombstones = tombstones;
    this.identities = identities;
    this.outbox = outbox;
    this.audit = audit;
    this.tx = tx;
    this.clock = clock;
  }

  /**
   * Deletes the account, or leaves it pending when Keycloak cannot be reached. Asking again never fails: a deletion
   * that began goes on from where it stopped, and one that ended reads as done (D28).
   *
   * @param authenticatedAt when the user last typed the password, or null when the token does not say
   */
  public Outcome delete(UUID userId, Instant authenticatedAt) {
    var begun = tx.execute(status -> begin(userId, authenticatedAt).map(this::recordAttempt));
    if (begun.isEmpty()) {
      return Outcome.DELETED;
    }
    var attempt = begun.get();
    return Correlation.with(attempt.deletion().correlationId(), () -> {
      var failure = finish(userId);
      // Nothing pending any more: another call finished it while this one was failing
      if (failure.isEmpty() || tx.execute(status -> deletions.lockPending(userId)).isEmpty()) {
        return Outcome.DELETED;
      }
      postponed(attempt, failure.get());
      return Outcome.PENDING;
    });
  }

  /**
   * Tries again up to {@code limit} deletions that are due, and answers how many ended (D27). Each attempt is
   * recorded and committed before Keycloak is called, as the request's own is, so the job does not take an account
   * that a request is still working on.
   */
  public int retryDue(int limit) {
    var claimed = tx.execute(status ->
        deletions.claimDue(limit, now()).stream().map(this::recordAttempt).toList());
    int finished = 0;
    for (var attempt : claimed) {
      finished += Correlation.with(attempt.deletion().correlationId(), () -> {
        var failure = finish(attempt.deletion().userId());
        failure.ifPresent(reason -> postponed(attempt, reason));
        return failure.isEmpty() ? 1 : 0;
      });
    }
    return finished;
  }

  /** Steps 1 and 2: the deletion as it now stands, or empty when the account is already gone. */
  private Optional<Pending> begin(UUID userId, Instant authenticatedAt) {
    // The account first and the tombstone after it, as in MeService: a deletion ending in between is always seen
    var account = deletions.lock(userId).orElse(null);
    if (account == null) {
      if (tombstones.exists(userId)) {
        return Optional.empty();
      }
      throw new AccountUnavailableException();
    }
    if (account.status() == AccountStatus.Disabled) {
      throw new AccountDisabledException();
    }
    if (account.status() == AccountStatus.Active) {
      requireRecentLogin(authenticatedAt);
      requireAnotherEventAdmin(userId);
      requireAnotherFarolAdmin(userId);
      var pending = account.pendingDeletion(now());
      deletions.begin(pending);
      outbox.add(OutgoingEvent.userStatusChanged(UUID.randomUUID(), pending, userId.toString()));
      audit.deletionRequested(userId, pending.version());
    }
    return deletions.lockPending(userId);
  }

  private void requireRecentLogin(Instant authenticatedAt) {
    if (authenticatedAt == null || authenticatedAt.isBefore(clock.instant().minus(MAX_LOGIN_AGE))) {
      throw new ReauthenticationRequiredException();
    }
  }

  private void requireAnotherEventAdmin(UUID userId) {
    var events = deletions.eventsLeftWithoutAdmin(userId);
    if (!events.isEmpty()) {
      audit.deletionRefused(userId, DeletionRefusal.LAST_EVENT_ADMIN, events.size());
      throw new LastEventAdminException(events);
    }
  }

  private void requireAnotherFarolAdmin(UUID userId) {
    if (deletions.isLastFarolAdmin(userId)) {
      audit.deletionRefused(userId, DeletionRefusal.LAST_FAROL_ADMIN, 0);
      throw new LastFarolAdminException();
    }
  }

  /**
   * Steps 3 and 4: empty when the account is gone, or why it is not. Whatever fails, the account is already refused
   * everywhere and the job tries again, so an error of the last step is an attempt that failed and not an error of
   * the caller's request. Only the class of the error is kept: a database message can quote the row (M-10).
   */
  private Optional<String> finish(UUID userId) {
    try {
      var result = identities.delete(userId);
      if (result instanceof Unavailable unavailable) {
        return Optional.of(unavailable.reason());
      }
      audit.identityDeleted(userId, result instanceof AlreadyGone);
      tx.executeWithoutResult(status -> deletions.lockPending(userId).ifPresent(this::replaceWithTombstone));
      return Optional.empty();
    } catch (RuntimeException e) {
      return Optional.of(NestedExceptionUtils.getMostSpecificCause(e).getClass().getSimpleName());
    }
  }

  private void replaceWithTombstone(Pending deletion) {
    var at = now();
    long version = deletion.version() + 1;
    deletions.delete(deletion.userId(), at);
    outbox.add(OutgoingEvent.userDeleted(UUID.randomUUID(), deletion.userId(), version, at));
    audit.deletionFinished(deletion.userId(), version);
  }

  private Attempt recordAttempt(Pending deletion) {
    int number = deletion.attempts() + 1;
    var backoff = OutboxBackoff.after(number);
    var next = now().plus(backoff.compareTo(SHORTEST_WAIT) < 0 ? SHORTEST_WAIT : backoff);
    deletions.recordAttempt(deletion.userId(), number, next);
    return new Attempt(deletion, number, next);
  }

  private void postponed(Attempt attempt, String reason) {
    audit.deletionPostponed(attempt.deletion().userId(), attempt.number(), attempt.next(), reason);
  }

  /** To the microsecond, as the database stores it and the events carry it. */
  private Instant now() {
    return clock.instant().truncatedTo(ChronoUnit.MICROS);
  }
}
