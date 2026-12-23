package pt.isep.labdsof.authusers.adapters.out.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pt.isep.labdsof.authusers.application.Friendships;
import pt.isep.labdsof.authusers.domain.Friendship;

/** {@code friendship} (V7): one row per pair, which the unique index {@code friendship_pair} keeps (US-61 D4). */
@Repository
class JdbcFriendships implements Friendships {

  private static final String ROW = """
      SELECT friendship_id, requester_id, addressee_id, requested_at, accepted_at FROM friendship
      """;

  /** A request that this addressee may still answer (D7). */
  private static final String PENDING_FOR = """
      WHERE friendship_id = :id AND addressee_id = :addressee AND accepted_at IS NULL
      """;

  private final JdbcClient jdbc;

  JdbcFriendships(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public Lists listFor(UUID userId) {
    var lists = new Lists(new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
    // One statement, so a request accepted meanwhile is never on two lists, nor on none. The first sort key orders
    // the requests and is null for friends; the second orders the friends and is null for requests
    jdbc.sql("""
        SELECT f.friendship_id, a.display_name, f.accepted_at IS NOT NULL AS accepted,
               f.addressee_id = :user AS received
        FROM friendship f
        JOIN user_account a
          ON a.user_id = CASE WHEN f.requester_id = :user THEN f.addressee_id ELSE f.requester_id END
        WHERE (f.requester_id = :user OR f.addressee_id = :user) AND a.status = 'Active'
        ORDER BY CASE WHEN f.accepted_at IS NULL THEN f.requested_at END DESC,
                 CASE WHEN f.accepted_at IS NOT NULL THEN lower(a.display_name) END,
                 f.friendship_id
        """)
        .param("user", userId)
        .query(row -> {
          var entry = new Entry(row.getObject("friendship_id", UUID.class), row.getString("display_name"));
          if (row.getBoolean("accepted")) {
            lists.friends().add(entry);
          } else if (row.getBoolean("received")) {
            lists.received().add(entry);
          } else {
            lists.sent().add(entry);
          }
        });
    return lists;
  }

  @Override
  public Optional<Friendship> find(UUID friendshipId) {
    return jdbc.sql(ROW + "WHERE friendship_id = :id")
        .param("id", friendshipId)
        .query(JdbcFriendships::friendship)
        .optional();
  }

  @Override
  public Optional<Friendship> between(UUID one, UUID other) {
    // The expressions of friendship_pair, so the index serves both directions
    return jdbc.sql(ROW + """
        WHERE LEAST(requester_id, addressee_id) = LEAST(CAST(:one AS uuid), CAST(:other AS uuid))
          AND GREATEST(requester_id, addressee_id) = GREATEST(CAST(:one AS uuid), CAST(:other AS uuid))
        """)
        .param("one", one).param("other", other)
        .query(JdbcFriendships::friendship)
        .optional();
  }

  @Override
  public boolean insertIfAbsent(Friendship request) {
    return jdbc.sql("""
        INSERT INTO friendship (friendship_id, requester_id, addressee_id, requested_at)
        VALUES (:id, :requester, :addressee, :at)
        ON CONFLICT DO NOTHING
        """)
        .param("id", request.friendshipId()).param("requester", request.requesterId())
        .param("addressee", request.addresseeId()).param("at", Timestamp.from(request.requestedAt()))
        .update() == 1;
  }

  @Override
  public boolean accept(UUID friendshipId, UUID addresseeId, Instant at) {
    return jdbc.sql("UPDATE friendship SET accepted_at = :at " + PENDING_FOR)
        .param("at", Timestamp.from(at)).param("id", friendshipId).param("addressee", addresseeId)
        .update() == 1;
  }

  @Override
  public boolean decline(UUID friendshipId, UUID addresseeId) {
    return jdbc.sql("DELETE FROM friendship " + PENDING_FOR)
        .param("id", friendshipId).param("addressee", addresseeId)
        .update() == 1;
  }

  @Override
  public boolean remove(UUID friendshipId, UUID userId) {
    return jdbc.sql("""
        DELETE FROM friendship
        WHERE friendship_id = :id AND accepted_at IS NOT NULL AND :user IN (requester_id, addressee_id)
        """)
        .param("id", friendshipId).param("user", userId)
        .update() == 1;
  }

  private static Friendship friendship(ResultSet row, int number) throws SQLException {
    var acceptedAt = row.getTimestamp("accepted_at");
    return new Friendship(row.getObject("friendship_id", UUID.class), row.getObject("requester_id", UUID.class),
        row.getObject("addressee_id", UUID.class), row.getTimestamp("requested_at").toInstant(),
        acceptedAt == null ? null : acceptedAt.toInstant());
  }
}
