package pt.isep.labdsof.authusers.adapters.out.persistence;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pt.isep.labdsof.authusers.application.FriendLinks;

/** {@code friend_link} (V7): the key on the account keeps one link each (US-61 D2, D3). */
@Repository
class JdbcFriendLinks implements FriendLinks {

  private final JdbcClient jdbc;

  JdbcFriendLinks(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public Optional<String> codeOf(UUID userId) {
    return jdbc.sql("SELECT code FROM friend_link WHERE user_id = :user")
        .param("user", userId)
        .query(String.class)
        .optional();
  }

  @Override
  public Optional<UUID> ownerOf(String code) {
    return jdbc.sql("SELECT user_id FROM friend_link WHERE code = :code")
        .param("code", code)
        .query(UUID.class)
        .optional();
  }

  @Override
  public void replace(UUID userId, String code, Instant at) {
    // One statement, so two creations at once leave the code of the later one and no error (D11)
    jdbc.sql("""
        INSERT INTO friend_link (user_id, code, created_at)
        VALUES (:user, :code, :at)
        ON CONFLICT (user_id) DO UPDATE SET code = excluded.code, created_at = excluded.created_at
        """)
        .param("user", userId).param("code", code).param("at", Timestamp.from(at))
        .update();
  }
}
