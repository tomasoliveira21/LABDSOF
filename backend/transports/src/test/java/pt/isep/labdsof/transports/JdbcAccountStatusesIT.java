package pt.isep.labdsof.transports;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import pt.isep.labdsof.transports.application.AccountStatuses;
import pt.isep.labdsof.transports.domain.AccountStatus;
import pt.isep.labdsof.transports.domain.AccountStatusChange;
import pt.isep.labdsof.transports.domain.Membership;
import pt.isep.labdsof.transports.domain.Membership.Role;
import pt.isep.labdsof.transports.domain.Membership.Status;

/** The status copy and tombstone, and the account-wide delete of the membership copies, in SQL (US-05 D3). */
class JdbcAccountStatusesIT extends IntegrationTest {

  static final Instant AT = Instant.parse("2027-05-08T23:14:05Z");

  @Autowired AccountStatuses accounts;

  final UUID user = UUID.randomUUID();

  long version(UUID userId) {
    return jdbc.sql("SELECT version FROM account_status_copy WHERE user_id = :id").param("id", userId)
        .query(Long.class).single();
  }

  @Test
  @DisplayName("US-05 D3 a status is upserted by version, and a user with no row has no status")
  void upsertedByVersion() {
    assertThat(accounts.find(user)).isEmpty();

    assertThat(accounts.upsertIfNewer(new AccountStatusChange(user, AccountStatus.Disabled, 2), AT)).isTrue();
    assertThat(accounts.find(user)).contains(AccountStatus.Disabled);
    assertThat(accounts.upsertIfNewer(new AccountStatusChange(user, AccountStatus.Active, 2), AT)).isFalse();
    assertThat(accounts.upsertIfNewer(new AccountStatusChange(user, AccountStatus.Active, 1), AT)).isFalse();
    assertThat(accounts.find(user)).contains(AccountStatus.Disabled);

    assertThat(accounts.upsertIfNewer(new AccountStatusChange(user, AccountStatus.Active, 3), AT)).isTrue();
    assertThat(accounts.find(user)).contains(AccountStatus.Active);
    assertThat(version(user)).isEqualTo(3);
  }

  @Test
  @DisplayName("US-05 D3 Deleted never goes back in the database")
  void deletedNeverGoesBack() {
    accounts.markDeleted(user, 3, AT);

    assertThat(accounts.upsertIfNewer(new AccountStatusChange(user, AccountStatus.Active, 9), AT)).isFalse();

    assertThat(accounts.find(user)).contains(AccountStatus.Deleted);
    assertThat(version(user)).isEqualTo(3);
    assertThat(jdbc.sql("SELECT changed_at FROM account_status_copy WHERE user_id = :id").param("id", user)
        .query(Instant.class).single()).isEqualTo(AT);
  }

  @Test
  @DisplayName("US-05 D3 markDeleted over an existing row keeps the larger version")
  void markDeletedKeepsTheLargerVersion() {
    var higherStored = UUID.randomUUID();
    accounts.upsertIfNewer(new AccountStatusChange(higherStored, AccountStatus.Disabled, 5), AT);
    accounts.markDeleted(higherStored, 2, AT);
    assertThat(accounts.find(higherStored)).contains(AccountStatus.Deleted);
    assertThat(version(higherStored)).isEqualTo(5);

    var higherMessage = UUID.randomUUID();
    accounts.upsertIfNewer(new AccountStatusChange(higherMessage, AccountStatus.Active, 2), AT);
    accounts.markDeleted(higherMessage, 7, AT);
    assertThat(accounts.find(higherMessage)).contains(AccountStatus.Deleted);
    assertThat(version(higherMessage)).isEqualTo(7);
  }

  @Test
  @DisplayName("US-05 AC-iso the account-wide delete takes only that user's membership copies, in every event")
  void accountWideDeleteTakesOnlyThatUser() {
    var other = UUID.randomUUID();
    var first = UUID.randomUUID();
    var second = UUID.randomUUID();
    copies.upsertIfNewer(new Membership(first, user, Role.EventAdmin, Status.Active, Set.of(), 1));
    copies.upsertIfNewer(new Membership(second, user, Role.RegularUser, Status.Removed, Set.of(), 2));
    copies.upsertIfNewer(new Membership(first, other, Role.RegularUser, Status.Active, Set.of(), 1));

    assertThat(copies.deleteMemberships(user)).isEqualTo(2);

    assertThat(copies.membership(first, user)).isEmpty();
    assertThat(copies.membership(second, user)).isEmpty();
    assertThat(copies.membership(first, other)).isPresent();
    assertThat(copies.deleteMemberships(user)).isZero();
  }
}
