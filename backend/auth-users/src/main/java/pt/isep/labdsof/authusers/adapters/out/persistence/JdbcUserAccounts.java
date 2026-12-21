package pt.isep.labdsof.authusers.adapters.out.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pt.isep.labdsof.authusers.application.UserAccounts;
import pt.isep.labdsof.authusers.domain.AccountStatus;
import pt.isep.labdsof.authusers.domain.TermsAcceptance;
import pt.isep.labdsof.authusers.domain.UserAccount;

@Repository
class JdbcUserAccounts implements UserAccounts {

  private final JdbcClient jdbc;

  JdbcUserAccounts(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /** Exact but case-insensitive, the same way {@link #releaseVerifiedEmail} treats an address (US-06 D7). */
  @Override
  public Optional<UserAccount> findByEmail(String email) {
    return jdbc.sql("""
        SELECT user_id, email, email_verified, display_name, status, version, created_at, updated_at,
            terms_version, terms_accepted_at, display_name_at
        FROM user_account WHERE lower(email) = lower(:email)
        """)
        .param("email", email)
        .query(JdbcUserAccounts::account)
        .optional();
  }

  @Override
  public Optional<UserAccount> findById(UUID userId) {
    return jdbc.sql("""
        SELECT user_id, email, email_verified, display_name, status, version, created_at, updated_at,
            terms_version, terms_accepted_at, display_name_at
        FROM user_account WHERE user_id = :userId
        """)
        .param("userId", userId)
        .query(JdbcUserAccounts::account)
        .optional();
  }

  @Override
  public Optional<UserAccount> lockShared(UUID userId) {
    return jdbc.sql("""
        SELECT user_id, email, email_verified, display_name, status, version, created_at, updated_at,
            terms_version, terms_accepted_at, display_name_at
        FROM user_account WHERE user_id = :userId
        FOR SHARE
        """)
        .param("userId", userId)
        .query(JdbcUserAccounts::account)
        .optional();
  }

  private static UserAccount account(ResultSet rs, int row) throws SQLException {
    return new UserAccount(rs.getObject("user_id", UUID.class), rs.getString("email"),
        rs.getBoolean("email_verified"), rs.getString("display_name"),
        AccountStatus.valueOf(rs.getString("status")), rs.getLong("version"),
        rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("updated_at").toInstant(), terms(rs),
        rs.getTimestamp("display_name_at").toInstant());
  }

  private static TermsAcceptance terms(ResultSet rs) throws SQLException {
    var version = rs.getString("terms_version");
    return version == null ? null : new TermsAcceptance(version, rs.getTimestamp("terms_accepted_at").toInstant());
  }

  @Override
  public boolean insertIfAbsent(UserAccount account) {
    // Concurrent calls for the same sub can collide on both the primary key and the verified-email index (D5).
    return jdbc.sql("""
        INSERT INTO user_account (user_id, email, email_verified, display_name, status, version, created_at,
            updated_at, terms_version, terms_accepted_at, display_name_at)
        VALUES (:userId, :email, :emailVerified, :displayName, :status, :version, :createdAt, :updatedAt,
            :termsVersion, :termsAcceptedAt, :displayNameAt)
        ON CONFLICT DO NOTHING
        """)
        .param("userId", account.userId())
        .param("email", account.email())
        .param("emailVerified", account.emailVerified())
        .param("displayName", account.displayName())
        .param("status", account.status().name())
        .param("version", account.version())
        .param("createdAt", Timestamp.from(account.createdAt()))
        .param("updatedAt", Timestamp.from(account.updatedAt()))
        .param("termsVersion", account.terms() == null ? null : account.terms().version(), Types.VARCHAR)
        .param("termsAcceptedAt", account.terms() == null ? null : account.terms().acceptedAt().atOffset(ZoneOffset.UTC),
            Types.TIMESTAMP_WITH_TIMEZONE)
        .param("displayNameAt", Timestamp.from(account.displayNameAt()))
        .update() == 1;
  }

  @Override
  public OptionalLong rename(UUID userId, String displayName, Instant issuedAt, Instant updatedAt) {
    return jdbc.sql("""
        UPDATE user_account
        SET display_name = :displayName, display_name_at = :issuedAt, version = version + 1, updated_at = :updatedAt
        WHERE user_id = :userId AND display_name_at < :issuedAt AND status = 'Active'
        RETURNING version
        """)
        .param("displayName", displayName)
        .param("issuedAt", Timestamp.from(issuedAt))
        .param("updatedAt", Timestamp.from(updatedAt))
        .param("userId", userId)
        .query(Long.class)
        .optional()
        .map(OptionalLong::of)
        .orElseGet(OptionalLong::empty);
  }

  @Override
  public boolean recordTerms(UUID userId, TermsAcceptance terms, Instant updatedAt) {
    return jdbc.sql("""
        UPDATE user_account SET terms_version = :version, terms_accepted_at = :acceptedAt, updated_at = :updatedAt
        WHERE user_id = :userId AND terms_version IS NULL AND status = 'Active'
        """)
        .param("version", terms.version())
        .param("acceptedAt", Timestamp.from(terms.acceptedAt()))
        .param("updatedAt", Timestamp.from(updatedAt))
        .param("userId", userId)
        .update() == 1;
  }

  @Override
  public boolean updateEmail(UserAccount account) {
    return jdbc.sql("""
        UPDATE user_account SET email = :email, email_verified = :emailVerified, updated_at = :updatedAt
        WHERE user_id = :userId AND status = 'Active'
        """)
        .param("email", account.email())
        .param("emailVerified", account.emailVerified())
        .param("updatedAt", Timestamp.from(account.updatedAt()))
        .param("userId", account.userId())
        .update() == 1;
  }

  @Override
  public int releaseVerifiedEmail(String email, UUID keep, Instant at) {
    // Matches the unique index user_account_verified_email, so this is the only row that could collide with it
    return jdbc.sql("""
        UPDATE user_account SET email_verified = false, updated_at = :at
        WHERE lower(email) = lower(:email) AND user_id <> :keep AND email_verified
        """)
        .param("email", email)
        .param("keep", keep)
        .param("at", Timestamp.from(at))
        .update();
  }
}
