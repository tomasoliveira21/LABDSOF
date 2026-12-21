package pt.isep.labdsof.authusers.application;

import java.time.Instant;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import pt.isep.labdsof.authusers.domain.TermsAcceptance;
import pt.isep.labdsof.authusers.domain.UserAccount;

public interface UserAccounts {

  Optional<UserAccount> findById(UUID userId);

  /**
   * The account, locked against a change until the transaction ends (US-05 D24). For a write that gives the account
   * something new: a deletion that has begun is waited for and then seen, and none can begin under the write.
   */
  Optional<UserAccount> lockShared(UUID userId);

  /**
   * The one account holding this e-mail, matched <em>exactly</em> but case-insensitively, as
   * {@link #releaseVerifiedEmail} already treats an address (US-06 D7). Exactness is the point: a prefix or
   * fuzzy search would turn the lookup into a directory of every account on the platform.
   */
  Optional<UserAccount> findByEmail(String email);

  /** False when a uniqueness conflict prevents the insert. */
  boolean insertIfAbsent(UserAccount account);

  /**
   * Writes the e-mail, whether it is verified, and the update time of {@code account}. False, with nothing written,
   * when the account is not {@code Active} any more (US-05 D24).
   */
  boolean updateEmail(UserAccount account);

  /**
   * Marks the e-mail as unverified on every account other than {@code keep} that holds it, and answers how many.
   * Keycloak keeps verified e-mails unique, so such a row is a copy left by an earlier token and must give the
   * address up before {@code keep} claims it as verified (D5).
   */
  int releaseVerifiedEmail(String email, UUID keep, Instant at);

  /**
   * Stores the accepted terms only when the account has none, so they are never overwritten (US-03 D8); the
   * version of the account is unchanged. True when this call wrote them; false also when the account is not
   * {@code Active} any more (US-05 D24).
   */
  boolean recordTerms(UUID userId, TermsAcceptance terms, Instant updatedAt);

  /**
   * Stores the name of a token issued at {@code issuedAt} only when the stored name is older than that, and answers
   * the new version when this call wrote it (US-04 D4); empty when another call or a later token got there first, or the
   * account is not {@code Active} any more (US-05 D24).
   */
  OptionalLong rename(UUID userId, String displayName, Instant issuedAt, Instant updatedAt);
}
