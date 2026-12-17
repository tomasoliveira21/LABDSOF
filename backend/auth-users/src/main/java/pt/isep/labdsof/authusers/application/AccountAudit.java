package pt.isep.labdsof.authusers.application;

import java.time.Instant;
import java.util.UUID;

/** The audit trail of an account's own events: pseudonymous values only (M-10). */
public interface AccountAudit {

  /** The accepted terms were stored on the account (US-03 D8). */
  void termsRecorded(UUID userId, String termsVersion, Instant acceptedAt);
}
