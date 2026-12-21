package pt.isep.labdsof.authusers.application;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.isep.labdsof.authusers.domain.AccountStatus;
import pt.isep.labdsof.authusers.domain.BootstrapAdmin;
import pt.isep.labdsof.authusers.domain.GlobalRole;
import pt.isep.labdsof.authusers.domain.TermsAcceptance;
import pt.isep.labdsof.authusers.domain.UserAccount;

/** {@code GET /me}: the caller's account, created from the token on the first call (spec D5-D7). */
@Service
public class MeService {

  private final UserAccounts accounts;
  private final Tombstones tombstones;
  private final GlobalRoleGrants grants;
  private final Outbox outbox;
  private final Clock clock;
  private final BootstrapAdmin bootstrap;
  private final AccountAudit audit;

  public MeService(UserAccounts accounts, Tombstones tombstones, GlobalRoleGrants grants, Outbox outbox,
      Clock clock, BootstrapAdmin bootstrap, AccountAudit audit) {
    this.accounts = accounts;
    this.tombstones = tombstones;
    this.grants = grants;
    this.outbox = outbox;
    this.clock = clock;
    this.bootstrap = bootstrap;
    this.audit = audit;
  }

  @Transactional
  public MyAccount me(Identity identity) {
    var email = emailOf(identity);
    boolean verified = Boolean.TRUE.equals(identity.emailVerified());
    // The account first and the tombstone after it: the deletion swaps one for the other in a single transaction, so
    // in this order a deletion that ends between the two reads is always seen and no account is created again (US-05)
    var existing = accounts.findById(identity.userId());
    if (existing.isPresent()) {
      return existing(existing.get(), email, verified, identity);
    }
    if (tombstones.exists(identity.userId())) {
      throw new AccountUnavailableException();
    }
    if (verified) {
      accounts.releaseVerifiedEmail(email, identity.userId(), now());
    }
    var account = UserAccount.provision(identity.userId(), email, verified, identity.name(), clock.instant(),
        identity.terms(), identity.issuedAt());
    if (!accounts.insertIfAbsent(account)) {
      // Another first call may have created this subject. An e-mail conflict alone cannot select an account.
      var concurrent = accounts.findById(identity.userId())
          .orElseThrow(() -> new IllegalStateException("Account insert conflicted without a matching subject"));
      return existing(concurrent, email, verified, identity);
    }
    if (account.terms() != null) {
      audit.termsRecorded(account.userId(), account.terms().version(), account.terms().acceptedAt());
    }
    outbox.add(OutgoingEvent.userProfileChanged(UUID.randomUUID(), account, identity.userId().toString()));
    if (!bootstrap.grants(email, identity.emailVerified())) {
      return new MyAccount(account, Set.of());
    }
    grantFarolAdmin(account.userId(), account.createdAt());
    return new MyAccount(account, Set.of(GlobalRole.FarolAdmin));
  }

  /** A token without a usable e-mail gets {@code 401}: NUL included, which no PostgreSQL text column accepts. */
  private static String emailOf(Identity identity) {
    var email = identity.email();
    if (email == null || email.isBlank() || email.indexOf('\0') >= 0) {
      throw new MissingEmailException();
    }
    return email.strip();
  }

  private MyAccount existing(UserAccount account, String email, boolean verified, Identity identity) {
    requireActive(account);
    var current = followName(recordTerms(refreshEmail(account, email, verified), identity.terms()), identity);
    var roles = grants.rolesOf(account.userId());
    if (roles.contains(GlobalRole.FarolAdmin) || !bootstrap.grants(email, verified)) {
      return new MyAccount(current, roles);
    }
    // The bootstrap account's first call can happen before the e-mail is verified (D6): without this, no later call
    // would grant the role and the deployment would have no FarolAdmin at all
    grantFarolAdmin(account.userId(), now());
    var granted = EnumSet.of(GlobalRole.FarolAdmin);
    granted.addAll(roles);
    return new MyAccount(current, granted);
  }

  private static void requireActive(UserAccount account) {
    if (account.status() == AccountStatus.Disabled) {
      throw new AccountDisabledException();
    }
    if (account.status() == AccountStatus.DeletionPending) {
      throw new AccountUnavailableException();
    }
  }

  /**
   * The account as another call left it, after a write of this one stored nothing. Its deletion may have begun, or
   * even ended, since the first read (US-05 D24): the call is then refused like any other.
   */
  private UserAccount readAgain(UUID userId) {
    var current = accounts.findById(userId).orElseThrow(AccountUnavailableException::new);
    requireActive(current);
    return current;
  }

  /**
   * Keycloak owns the e-mail, but only a verified claim is written (D5): an unverified token must never replace what
   * is stored, or it could take over another account's address and US-06's lookup would find the wrong account.
   */
  private UserAccount refreshEmail(UserAccount account, String email, boolean verified) {
    if (!verified || (account.email().equals(email) && account.emailVerified())) {
      return account;
    }
    var now = now();
    accounts.releaseVerifiedEmail(email, account.userId(), now);
    var current = account.withEmail(email, true, now);
    return accounts.updateEmail(current) ? current : readAgain(account.userId());
  }

  /** The terms are stored once, at the first call that has them, and never overwritten (US-03 D8). */
  private UserAccount recordTerms(UserAccount account, TermsAcceptance terms) {
    if (account.terms() != null || terms == null) {
      return account;
    }
    var now = now();
    if (!accounts.recordTerms(account.userId(), terms, now)) {
      return readAgain(account.userId());
    }
    audit.termsRecorded(account.userId(), terms.version(), terms.acceptedAt());
    return account.withTerms(terms, now);
  }

  /** Keycloak's name is the only source of the name: a token issued after the stored one's wins (US-04 D4). */
  private UserAccount followName(UserAccount account, Identity identity) {
    if (!account.follows(identity.name(), identity.issuedAt())) {
      return account;
    }
    var name = account.nameFrom(identity.name());
    var now = now();
    var version = accounts.rename(account.userId(), name, identity.issuedAt(), now);
    if (version.isEmpty()) {
      // Another call stored the same or a later name between the read and the write: its event is the one that counts
      return readAgain(account.userId());
    }
    var renamed = account.renamed(name, identity.issuedAt(), version.getAsLong(), now);
    outbox.add(OutgoingEvent.userProfileChanged(UUID.randomUUID(), renamed, account.userId().toString()));
    audit.displayNameChanged(account.userId(), version.getAsLong());
    return renamed;
  }

  private void grantFarolAdmin(UUID userId, Instant at) {
    grants.grantBySystem(userId, GlobalRole.FarolAdmin, at);
    // A system grant: empty actor (§7.1) and no granting user in the table
    outbox.add(OutgoingEvent.globalRoleChanged(UUID.randomUUID(), userId, GlobalRole.FarolAdmin, true, 1, at, ""));
  }

  /** To the microsecond, as the database stores it and the events carry it. */
  private Instant now() {
    return clock.instant().truncatedTo(ChronoUnit.MICROS);
  }
}
