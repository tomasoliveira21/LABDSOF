package pt.isep.labdsof.authusers.application;

import java.util.UUID;

/** Port: the users of the identity provider, where the login and the password are (ADR-006). */
public interface IdentityProviderUsers {

  /** What became of the user there (US-05 D25). */
  sealed interface Result {}

  record Deleted() implements Result {}

  /** It was not there: an earlier attempt deleted it, so this counts as done. */
  record AlreadyGone() implements Result {}

  /** Nothing is known to have been deleted; {@code reason} is for the log and names no person. */
  record Unavailable(String reason) implements Result {}

  /** Deletes the user, which also ends the user's sessions. One try: the caller owns the retries (D27). */
  Result delete(UUID userId);
}
