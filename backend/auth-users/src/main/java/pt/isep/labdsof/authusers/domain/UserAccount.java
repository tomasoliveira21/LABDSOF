package pt.isep.labdsof.authusers.domain;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

/** A Farol account, created the first time its token reaches {@code GET /me} (ADR-006 decision 6, spec D5). */
public record UserAccount(UUID userId, String email, boolean emailVerified, String displayName, AccountStatus status,
    long version, Instant createdAt, Instant updatedAt, TermsAcceptance terms, Instant displayNameAt) {

  public static final int MAX_DISPLAY_NAME = 100;

  /**
   * An account without recorded terms: one created before sign-up existed, or from a token that carried none. It sets
   * {@code displayNameAt = createdAt}, so it is for tests and for rows from before US-04 only (V4 backfilled them so);
   * any other account passes the name's time to the canonical constructor (US-04 D5).
   */
  public UserAccount(UUID userId, String email, boolean emailVerified, String displayName, AccountStatus status,
      long version, Instant createdAt, Instant updatedAt) {
    this(userId, email, emailVerified, displayName, status, version, createdAt, updatedAt, null);
  }

  /**
   * An account whose name was taken when it was created: it sets {@code displayNameAt = createdAt}, so it is for tests
   * and for rows from before US-04 only (V4 backfilled them so); any other account passes the name's time to the
   * canonical constructor (US-04 D5).
   */
  public UserAccount(UUID userId, String email, boolean emailVerified, String displayName, AccountStatus status,
      long version, Instant createdAt, Instant updatedAt, TermsAcceptance terms) {
    this(userId, email, emailVerified, displayName, status, version, createdAt, updatedAt, terms, createdAt);
  }

  public UserAccount {
    Objects.requireNonNull(userId, "userId");
    Objects.requireNonNull(email, "email");
    Objects.requireNonNull(displayName, "displayName");
    Objects.requireNonNull(status, "status");
    Objects.requireNonNull(createdAt, "createdAt");
    Objects.requireNonNull(updatedAt, "updatedAt");
    Objects.requireNonNull(displayNameAt, "displayNameAt");
  }

  public static UserAccount provision(UUID userId, String email, boolean emailVerified, String name, Instant now) {
    return provision(userId, email, emailVerified, name, now, null);
  }

  public static UserAccount provision(UUID userId, String email, boolean emailVerified, String name, Instant now,
      TermsAcceptance terms) {
    return provision(userId, email, emailVerified, name, now, terms, null);
  }

  /** {@code nameIssuedAt} is the {@code iat} of the token the name came from: the name's time (D5), or null. */
  public static UserAccount provision(UUID userId, String email, boolean emailVerified, String name, Instant now,
      TermsAcceptance terms, Instant nameIssuedAt) {
    var stored = now.truncatedTo(ChronoUnit.MICROS);
    return new UserAccount(userId, email, emailVerified, displayNameFrom(name, email), AccountStatus.Active, 1, stored,
        stored, terms, nameIssuedAt == null ? stored : nameIssuedAt);
  }

  /**
   * The {@code name} claim, trimmed and cut to 100 characters, or the part of the e-mail before {@code @}. Never
   * blank, because {@code display_name} is published in {@code UserProfileChanged} and its column refuses a blank
   * value; and never with a NUL, which PostgreSQL text columns reject (it would make every {@code GET /me} a 500).
   */
  public static String displayNameFrom(String name, String email) {
    var fromName = withoutNul(name);
    var candidate = fromName.isEmpty() ? localPart(email) : fromName;
    int length = candidate.codePointCount(0, candidate.length());
    return candidate.substring(0, candidate.offsetByCodePoints(0, Math.min(length, MAX_DISPLAY_NAME)));
  }

  /** The name this account would hold for the {@code name} claim: the claim, or the e-mail's local part. */
  public String nameFrom(String nameClaim) {
    return displayNameFrom(nameClaim, email);
  }

  /** True when a token issued after the stored name carries a name that derives to another one (D4). */
  public boolean follows(String nameClaim, Instant issuedAt) {
    return issuedAt != null && issuedAt.isAfter(displayNameAt) && !nameFrom(nameClaim).equals(displayName);
  }

  /** The account after following a token's name: a new version, because UserProfileChanged is published (D4). */
  public UserAccount renamed(String newName, Instant issuedAt, long newVersion, Instant now) {
    return new UserAccount(userId, email, emailVerified, newName, status, newVersion, createdAt,
        now.truncatedTo(ChronoUnit.MICROS), terms, issuedAt);
  }

  /** An e-mail change publishes nothing (UserProfileChanged carries only the display name), so the version stays. */
  public UserAccount withEmail(String newEmail, boolean verified, Instant now) {
    return new UserAccount(userId, newEmail, verified, displayName, status, version, createdAt,
        now.truncatedTo(ChronoUnit.MICROS), terms, displayNameAt);
  }

  /** The account once its deletion has begun: a new version, because UserStatusChanged is published (US-05 D24). */
  public UserAccount pendingDeletion(Instant now) {
    return new UserAccount(userId, email, emailVerified, displayName, AccountStatus.DeletionPending, version + 1,
        createdAt, now.truncatedTo(ChronoUnit.MICROS), terms, displayNameAt);
  }

  /** Recording the terms publishes nothing either (D8), so the version stays. */
  public UserAccount withTerms(TermsAcceptance accepted, Instant now) {
    return new UserAccount(userId, email, emailVerified, displayName, status, version, createdAt,
        now.truncatedTo(ChronoUnit.MICROS), accepted, displayNameAt);
  }

  /**
   * The part before the last {@code @}, or the whole e-mail when there is nothing before it ({@code @farol.test}).
   * Never blank for an e-mail that is not blank itself, which {@code MeService} refuses before this is reached: the
   * e-mail is stripped first, so anything left before the {@code @} starts with a character that is not a space.
   */
  private static String localPart(String email) {
    var cleaned = withoutNul(email);
    int at = cleaned.lastIndexOf('@');
    return at > 0 ? withoutNul(cleaned.substring(0, at)) : cleaned;
  }

  private static String withoutNul(String value) {
    return value == null ? "" : value.replace("\0", "").strip();
  }
}
