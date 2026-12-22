package pt.isep.labdsof.events.adapters.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import pt.isep.labdsof.events.IntegrationTest;
import pt.isep.labdsof.events.application.AccountStatuses;
import pt.isep.labdsof.events.application.GlobalRoles;
import pt.isep.labdsof.events.domain.AccountStatus;
import pt.isep.labdsof.events.domain.AccountStatusChange;
import pt.isep.labdsof.events.domain.GlobalRole;
import pt.isep.labdsof.events.domain.GlobalRoleGrant;
import pt.isep.labdsof.events.domain.Membership;

/** The status copy and tombstone, and the account-wide deletes of the copies, on the real database (US-05 D3). */
class JdbcAccountStatusesIT extends IntegrationTest {

  static final Instant AT = Instant.parse("2027-05-08T23:14:05Z");

  @Autowired AccountStatuses accounts;
  @Autowired GlobalRoles roles;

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
  @DisplayName("US-05 AC-iso the account-wide deletes take only that user's copies, in every event")
  void accountWideDeletesTakeOnlyThatUser() {
    var other = UUID.randomUUID();
    var first = UUID.randomUUID();
    var second = UUID.randomUUID();
    member(first, user, Membership.Role.EventAdmin, Membership.Status.Active, 1);
    member(second, user, Membership.Role.RegularUser, Membership.Status.Removed, 2);
    member(first, other, Membership.Role.RegularUser, Membership.Status.Active, 1);
    roles.upsertIfNewer(new GlobalRoleGrant(user, GlobalRole.FarolAdmin, true, 1));
    roles.upsertIfNewer(new GlobalRoleGrant(other, GlobalRole.FarolAdmin, true, 1));

    assertThat(copies.deleteMemberships(user)).isEqualTo(2);
    assertThat(roles.deleteGrants(user)).isEqualTo(1);

    assertThat(copies.membership(first, user)).isEmpty();
    assertThat(copies.membership(second, user)).isEmpty();
    assertThat(roles.isFarolAdmin(user)).isFalse();
    assertThat(copies.membership(first, other)).isPresent();
    assertThat(roles.isFarolAdmin(other)).isTrue();
    assertThat(copies.deleteMemberships(user)).isZero();
    assertThat(roles.deleteGrants(user)).isZero();
  }
}
