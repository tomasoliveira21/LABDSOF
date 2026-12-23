package pt.isep.labdsof.transports.adapters.out.persistence;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pt.isep.labdsof.transports.application.AccountStatuses;
import pt.isep.labdsof.transports.domain.AccountStatus;
import pt.isep.labdsof.transports.domain.AccountStatusChange;

/** The status copy and tombstone of each account (spec US-05 D3), as Reports and Events keep it. */
@Repository
class JdbcAccountStatuses implements AccountStatuses {

  private static final String USER_ID = "userId";
  private static final String VERSION = "version";

  private final JdbcClient jdbc;

  JdbcAccountStatuses(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public Optional<AccountStatus> find(UUID userId) {
    return jdbc.sql("SELECT status FROM account_status_copy WHERE user_id = :userId")
        .param(USER_ID, userId)
        .query((rs, row) -> AccountStatus.valueOf(rs.getString("status")))
        .optional();
  }

  @Override
  public boolean upsertIfNewer(AccountStatusChange change, Instant at) {
    return jdbc.sql("""
        INSERT INTO account_status_copy (user_id, status, version, changed_at)
        VALUES (:userId, :status, :version, :at)
        ON CONFLICT (user_id) DO UPDATE
          SET status = excluded.status, version = excluded.version, changed_at = excluded.changed_at
          WHERE account_status_copy.version < excluded.version AND account_status_copy.status <> 'Deleted'
        """)
        .param(USER_ID, change.userId())
        .param("status", change.status().name())
        .param(VERSION, change.version())
        .param("at", Timestamp.from(at))
        .update() == 1;
  }

  @Override
  public void markDeleted(UUID userId, long version, Instant deletedAt) {
    jdbc.sql("""
        INSERT INTO account_status_copy (user_id, status, version, changed_at)
        VALUES (:userId, 'Deleted', :version, :at)
        ON CONFLICT (user_id) DO UPDATE
          SET status = 'Deleted', changed_at = excluded.changed_at,
              version = GREATEST(account_status_copy.version, excluded.version)
        """)
        .param(USER_ID, userId)
        .param(VERSION, version)
        .param("at", Timestamp.from(deletedAt))
        .update();
  }
}
