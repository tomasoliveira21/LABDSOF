package pt.isep.labdsof.authusers.application;

import java.time.Instant;
import java.util.UUID;

/** The audit trail of an account's own events: pseudonymous values only (M-10). */
public interface AccountAudit {

  /** The accepted terms were stored on the account (US-03 D8). */
  void termsRecorded(UUID userId, String termsVersion, Instant acceptedAt);

  /** The account followed a later name in the token (US-04 D4); the name itself is never recorded. */
  void displayNameChanged(UUID userId, long version);

  /** Why an account may not be deleted (US-05 D23). */
  enum DeletionRefusal { LAST_EVENT_ADMIN, LAST_FAROL_ADMIN }

  /** The deletion was refused; {@code events} is how many events it would leave without an EventAdmin. */
  void deletionRefused(UUID userId, DeletionRefusal refusal, int events);

  /** The deletion began and the account is refused from now on (US-05 D24). */
  void deletionRequested(UUID userId, long version);

  /** The identity provider no longer has the user (US-05 D25). */
  void identityDeleted(UUID userId, boolean alreadyGone);

  /** The {@code attempts}-th attempt failed and the deletion is tried again (US-05 D27). */
  void deletionPostponed(UUID userId, int attempts, Instant nextAttemptAt, String reason);

  /** The account is gone and only the tombstone is left (US-05 D26). */
  void deletionFinished(UUID userId, long version);
}
