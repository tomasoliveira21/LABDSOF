package pt.isep.labdsof.authusers.application;

import java.time.Instant;
import java.util.UUID;

/** The audit trail of an account's own events: pseudonymous values only (M-10). */
public interface AccountAudit {

  /** The accepted terms were stored on the account (US-03 D8). */
  void termsRecorded(UUID userId, String termsVersion, Instant acceptedAt);

  /** The account followed a later name in the token (US-04 D4); the name itself is never recorded. */
  void displayNameChanged(UUID userId, long version);
}
