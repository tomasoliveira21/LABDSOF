package pt.isep.labdsof.authusers.adapters.out.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pt.isep.labdsof.authusers.Correlation;
import pt.isep.labdsof.authusers.application.AccountDeletions;
import pt.isep.labdsof.authusers.domain.UserAccount;

/**
 * The deletion's locks and writes (US-05 D23 to D27). The locks are always taken in one order, account, memberships,
 * FarolAdmin grants, friendships, and the rows of each table by key, so two deletions wait for each other and never
 * deadlock. Each lock is a statement of its own before the one that reads: a statement sees what was committed when it
 * began, so a single one would count an EventAdmin whose deletion committed while it waited.
 */
@Repository
class JdbcAccountDeletions implements AccountDeletions {

  private static final String USER = "user";

  private static final String PENDING = """
      SELECT user_id, version, deletion_attempts, deletion_correlation_id
      FROM user_account WHERE status = 'DeletionPending'
      """;

  private final JdbcClient jdbc;

  JdbcAccountDeletions(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public Optional<UserAccount> lock(UUID userId) {
    return jdbc.sql(JdbcUserAccounts.SELECT + "WHERE user_id = :user FOR UPDATE")
        .param(USER, userId)
        .query(JdbcUserAccounts::account)
        .optional();
  }

  @Override
  public List<LeftEvent> eventsLeftWithoutAdmin(UUID userId) {
    jdbc.sql("""
        SELECT 1 FROM event_membership
        WHERE role = 'EventAdmin'
          AND event_id IN (SELECT event_id FROM event_membership WHERE user_id = :user AND role = 'EventAdmin')
        ORDER BY event_id, user_id
        FOR UPDATE
        """).param(USER, userId).query(Integer.class).list();
    return jdbc.sql("""
        SELECT mine.event_id, c.name
        FROM event_membership mine LEFT JOIN event_copy c ON c.event_id = mine.event_id
        WHERE mine.user_id = :user AND mine.role = 'EventAdmin'
          AND NOT EXISTS (SELECT 1 FROM event_membership other JOIN user_account a ON a.user_id = other.user_id
                          WHERE other.event_id = mine.event_id AND other.role = 'EventAdmin'
                            AND other.user_id <> mine.user_id AND a.status = 'Active')
        ORDER BY c.name NULLS LAST, mine.event_id
        """)
        .param(USER, userId)
        .query((rs, row) -> new LeftEvent(rs.getObject("event_id", UUID.class), rs.getString("name")))
        .list();
  }

  @Override
  public boolean isLastFarolAdmin(UUID userId) {
    jdbc.sql("SELECT 1 FROM global_role_grant WHERE role = 'FarolAdmin' ORDER BY user_id FOR UPDATE")
        .query(Integer.class).list();
    return jdbc.sql("""
        SELECT EXISTS (SELECT 1 FROM global_role_grant WHERE user_id = :user AND role = 'FarolAdmin')
           AND NOT EXISTS (SELECT 1 FROM global_role_grant g JOIN user_account a ON a.user_id = g.user_id
                           WHERE g.role = 'FarolAdmin' AND g.user_id <> :user AND a.status = 'Active')
        """).param(USER, userId).query(Boolean.class).single();
  }

  @Override
  public void begin(UserAccount pending) {
    jdbc.sql("""
        UPDATE user_account
        SET status = :status, version = :version, updated_at = :at, deletion_requested_at = :at,
            deletion_attempts = 0, deletion_next_attempt_at = :at, deletion_correlation_id = :correlationId
        WHERE user_id = :user
        """)
        .param("status", pending.status().name())
        .param("version", pending.version())
        .param("at", Timestamp.from(pending.updatedAt()))
        .param("correlationId", MDC.get(Correlation.MDC_KEY))
        .param(USER, pending.userId())
        .update();
  }

  @Override
  public Optional<Pending> lockPending(UUID userId) {
    return jdbc.sql(PENDING + "AND user_id = :user FOR UPDATE")
        .param(USER, userId)
        .query(JdbcAccountDeletions::pending)
        .optional();
  }

  @Override
  public List<Pending> claimDue(int limit, Instant now) {
    return jdbc.sql(PENDING + """
        AND deletion_next_attempt_at <= :now
        ORDER BY deletion_next_attempt_at, user_id
        LIMIT :limit
        FOR UPDATE SKIP LOCKED
        """)
        .param("now", Timestamp.from(now))
        .param("limit", limit)
        .query(JdbcAccountDeletions::pending)
        .list();
  }

  private static Pending pending(ResultSet rs, int row) throws SQLException {
    return new Pending(rs.getObject("user_id", UUID.class), rs.getLong("version"), rs.getInt("deletion_attempts"),
        rs.getString("deletion_correlation_id"));
  }

  @Override
  public void recordAttempt(UUID userId, int attempts, Instant nextAttemptAt) {
    jdbc.sql("""
        UPDATE user_account SET deletion_attempts = :attempts, deletion_next_attempt_at = :next WHERE user_id = :user
        """)
        .param("attempts", attempts)
        .param("next", Timestamp.from(nextAttemptAt))
        .param(USER, userId)
        .update();
  }

  /**
   * The grant, the memberships, the team assignments, the friend link and the friendships go with the account, by
   * their foreign keys. The memberships and then the friendships are locked first, because the cascade takes them in
   * no given order (US-61 D12). The outbox is cleaned last: these locks wait for a team change in progress, whose row
   * is in the outbox only then.
   *
   * <p>The role changes this account decided (US-08, {@code event_membership_change}) are not deleted: the record is
   * append-only and belongs to the event, not to the member who wrote it. Only the display name copied into it goes
   * (US-08 D7, assessment §7.4), which leaves the opaque {@code actor_user_id} and the time. No deletion touches
   * another's rows, so this takes no lock of its own.
   */
  @Override
  public void delete(UUID userId, Instant deletedAt) {
    jdbc.sql("SELECT 1 FROM event_membership WHERE user_id = :user ORDER BY event_id FOR UPDATE")
        .param(USER, userId).query(Integer.class).list();
    jdbc.sql("""
        SELECT 1 FROM friendship WHERE requester_id = :user OR addressee_id = :user
        ORDER BY friendship_id FOR UPDATE
        """).param(USER, userId).query(Integer.class).list();
    jdbc.sql("""
        UPDATE event_membership_change SET actor_name = NULL
        WHERE actor_user_id = :user AND actor_name IS NOT NULL
        """).param(USER, userId).update();
    jdbc.sql("DELETE FROM user_account WHERE user_id = :user").param(USER, userId).update();
    jdbc.sql("DELETE FROM outbox WHERE body -> 'payload' ->> 'userId' = :user")
        .param(USER, userId.toString()).update();
    jdbc.sql("INSERT INTO user_tombstone (user_id, deleted_at) VALUES (:user, :at) ON CONFLICT DO NOTHING")
        .param(USER, userId).param("at", Timestamp.from(deletedAt)).update();
  }
}
