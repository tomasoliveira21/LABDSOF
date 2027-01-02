package pt.isep.labdsof.authusers.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionOperations;
import pt.isep.labdsof.authusers.Correlation;
import pt.isep.labdsof.authusers.application.EventCopies.Copy;
import pt.isep.labdsof.authusers.application.MyMemberships.Status;
import pt.isep.labdsof.authusers.domain.AccountStatus;
import pt.isep.labdsof.authusers.domain.EventMembership;
import pt.isep.labdsof.authusers.domain.EventRole;
import pt.isep.labdsof.authusers.domain.GlobalRole;
import pt.isep.labdsof.authusers.domain.MembershipChange;
import pt.isep.labdsof.authusers.domain.TermsAcceptance;
import pt.isep.labdsof.authusers.domain.UserAccount;

/** Fakes of every port, for the use-case tests. */
final class InMemoryPorts implements UserAccounts, Tombstones, GlobalRoleGrants, Outbox, EventMemberships,
    TeamCopies, MemberAudit, AccountAudit, MyMemberships, EventCopies, AccountDeletions, IdentityProviderUsers {

  /** What a test asserts about a team assignment that was stored (US-18 D8). */
  record Assignment(UUID eventId, UUID userId, UUID teamId, UUID actorUserId, Instant at, boolean added) {}

  /** What a test asserts about a refusal that was recorded (US-14). */
  record Refused(UUID actorUserId, UUID eventId, Refusal refusal, Instant at) {}

  final Map<UUID, UserAccount> accounts = new HashMap<>();
  final Set<UUID> tombstones = new HashSet<>();
  final Map<UUID, EnumSet<GlobalRole>> roles = new HashMap<>();
  final List<OutgoingEvent> outbox = new ArrayList<>();
  final List<String> releasedEmails = new ArrayList<>();
  /** The memberships of every event, by event and user, as the database holds them. */
  final Map<List<UUID>, EventMembership> memberships = new HashMap<>();
  /** The live teams of each event (the copies of #241); a deleted team is simply not here. */
  final Map<UUID, UUID> liveTeams = new HashMap<>();
  /** What the repository stored, and what the audit logged: one list each, so a test can tell them apart. */
  final List<Assignment> assignments = new ArrayList<>();
  /** Every insertIfAbsent that was attempted (US-12), whether it stored anything or not. */
  final List<Assignment> insertedMemberships = new ArrayList<>();
  final List<Assignment> audited = new ArrayList<>();
  /** The rows a {@code DELETE} cleared without a version (the leftovers of a deleted team; review of #255). */
  final List<List<UUID>> cleared = new ArrayList<>();
  final List<Refused> refusals = new ArrayList<>();
  /** What {@code GET /me/memberships} answers, whoever asks (US-01). */
  final List<Entry> myMemberships = new ArrayList<>();
  /** The event copies, as the EventChanged consumer keeps them (US-12 reads them, #241 writes them). */
  final Map<UUID, Copy> eventCopies = new HashMap<>();
  /** The joins the audit recorded (US-12). */
  final List<Refused> joins = new ArrayList<>();
  /** US-06: the roles written, the e-mail lookups recorded and the EventAdmins named. */
  final List<Assignment> roleWrites = new ArrayList<>();
  final List<Lookup> lookups = new ArrayList<>();
  final List<Assignment> namings = new ArrayList<>();

  /** An e-mail lookup as US-06 D7 records it: the hash, never the address. */
  record Lookup(UUID actorUserId, String emailHash, boolean found, Instant at) {}
  final List<UUID> locked = new ArrayList<>();
  /** The accounts read under a shared lock before they are given something new (US-05 D24). */
  final List<UUID> lockedAccounts = new ArrayList<>();
  /** When set, runs just before the next guarded write of GET /me, which then stores nothing (US-05 D24). */
  Runnable deletionBeforeTheWrite;
  /** When set, runs just after the next read of an account or a tombstone, as a deletion that ends there (US-05). */
  Runnable deletionAfterTheRead;
  int emailUpdates;
  /** US-03 D8: every recordTerms attempted, and the terms the audit logged. */
  int termsWrites;
  final List<TermsRecord> termsRecords = new ArrayList<>();

  /** A terms record as the audit logs it: the user, the version and the time accepted. */
  record TermsRecord(UUID userId, String version, Instant acceptedAt) {}

  /** A rename as the audit logs it: the user and the new version (US-04 AC-3). */
  record Renamed(UUID userId, long version) {}
  final List<Renamed> renamedNames = new ArrayList<>();
  int insertAttempts;

  /** A step of a deletion as the audit records it (US-05 AC-8): {@code number} is a count of events or attempts. */
  record DeletionStep(String name, UUID userId, long number, Instant next, String reason) {}

  final List<DeletionStep> deletionSteps = new ArrayList<>();
  final Map<UUID, Pending> pendingDeletions = new HashMap<>();
  final Map<UUID, Instant> nextAttempts = new HashMap<>();
  final Map<UUID, Instant> tombstoneTimes = new HashMap<>();
  /** Every event ever added, also those a deletion then removed, and the correlation id each was added under. */
  final List<OutgoingEvent> outboxHistory = new ArrayList<>();
  final List<String> outboxCorrelations = new ArrayList<>();
  /** What Keycloak answers, and the users it was asked to delete. */
  IdentityProviderUsers.Result identityAnswer = new IdentityProviderUsers.Deleted();
  final List<UUID> identityDeletions = new ArrayList<>();
  Runnable whenTheIdentityIsDeleted = () -> {};
  Runnable whenTheAccountIsDeleted = () -> {};
  final Transactions transactions = new Transactions();
  /** When set, the next insert loses the race: this account is stored as if another call just committed it. */
  UserAccount concurrentWinner;
  /** When set, the next rename loses the race: this account is stored as if another call just renamed it. */
  UserAccount renameWinner;
  /** When set, the next insert is refused but stores nothing: the conflict was on the e-mail, not the subject. */
  boolean insertConflictsWithoutAnAccount;
  /** When set, the next join loses the race: this membership is stored as if another scan had just committed it. */
  EventMembership concurrentJoinWinner;
  /** When set, the next join is refused and stores nothing — the row the use case then looks for is not there. */
  boolean joinConflictsWithoutAMembership;

  @Override
  public Optional<UserAccount> findById(UUID userId) {
    var account = Optional.ofNullable(accounts.get(userId));
    deletedAfterTheRead();
    return account;
  }

  private void deletedAfterTheRead() {
    if (deletionAfterTheRead != null) {
      deletionAfterTheRead.run();
      deletionAfterTheRead = null;
    }
  }

  @Override
  public Optional<UserAccount> findByEmail(String email) {
    return accounts.values().stream()
        .filter(account -> account.email() != null && account.email().equalsIgnoreCase(email))
        .findFirst();
  }

  @Override
  public boolean insertIfAbsent(UserAccount account) {
    insertAttempts++;
    if (insertConflictsWithoutAnAccount) {
      return false;
    }
    if (concurrentWinner != null) {
      accounts.put(concurrentWinner.userId(), concurrentWinner);
      concurrentWinner = null;
      return false;
    }
    return accounts.putIfAbsent(account.userId(), account) == null;
  }

  /** As a deletion that committed between the use case's read and this write: the guard refuses it (US-05 D24). */
  private boolean deletedMeanwhile() {
    if (deletionBeforeTheWrite == null) {
      return false;
    }
    deletionBeforeTheWrite.run();
    deletionBeforeTheWrite = null;
    return true;
  }

  @Override
  public Optional<UserAccount> lockShared(UUID userId) {
    lockedAccounts.add(userId);
    return findById(userId);
  }

  @Override
  public boolean updateEmail(UserAccount account) {
    if (deletedMeanwhile()) {
      return false;
    }
    emailUpdates++;
    accounts.put(account.userId(), account);
    return true;
  }

  @Override
  public boolean recordTerms(UUID userId, TermsAcceptance terms, Instant updatedAt) {
    termsWrites++;
    if (deletedMeanwhile()) {
      return false;
    }
    var account = accounts.get(userId);
    if (account == null || account.terms() != null) {
      return false;
    }
    accounts.put(userId, account.withTerms(terms, updatedAt));
    return true;
  }

  @Override
  public OptionalLong rename(UUID userId, String displayName, Instant issuedAt, Instant updatedAt) {
    if (deletedMeanwhile()) {
      return OptionalLong.empty();
    }
    if (renameWinner != null) {
      accounts.put(renameWinner.userId(), renameWinner);
      renameWinner = null;
      return OptionalLong.empty();
    }
    var account = accounts.get(userId);
    if (account == null || !account.displayNameAt().isBefore(issuedAt)) {
      return OptionalLong.empty();
    }
    accounts.put(userId, account.renamed(displayName, issuedAt, account.version() + 1, updatedAt));
    return OptionalLong.of(account.version() + 1);
  }

  @Override
  public void termsRecorded(UUID userId, String termsVersion, Instant acceptedAt) {
    termsRecords.add(new TermsRecord(userId, termsVersion, acceptedAt));
  }

  @Override
  public void displayNameChanged(UUID userId, long version) {
    renamedNames.add(new Renamed(userId, version));
  }

  @Override
  public int releaseVerifiedEmail(String email, UUID keep, Instant at) {
    releasedEmails.add(email);
    var released = accounts.values().stream()
        .filter(account -> account.emailVerified() && !account.userId().equals(keep)
            && account.email().equalsIgnoreCase(email))
        .toList();
    released.forEach(account -> accounts.put(account.userId(), account.withEmail(account.email(), false, at)));
    return released.size();
  }

  @Override
  public boolean exists(UUID userId) {
    boolean exists = tombstones.contains(userId);
    deletedAfterTheRead();
    return exists;
  }

  @Override
  public void grantBySystem(UUID userId, GlobalRole role, Instant at) {
    roles.computeIfAbsent(userId, id -> EnumSet.noneOf(GlobalRole.class)).add(role);
  }

  @Override
  public Set<GlobalRole> rolesOf(UUID userId) {
    return roles.getOrDefault(userId, EnumSet.noneOf(GlobalRole.class));
  }

  @Override
  public void add(OutgoingEvent event) {
    outbox.add(event);
    outboxHistory.add(event);
    outboxCorrelations.add(MDC.get(Correlation.MDC_KEY));
  }

  @Override
  public List<Entry> findForUser(UUID userId) {
    return List.copyOf(myMemberships);
  }

  // US-18

  void member(EventMembership membership) {
    memberships.put(List.of(membership.eventId(), membership.userId()), membership);
  }

  void liveTeam(UUID eventId, UUID teamId) {
    liveTeams.put(teamId, eventId);
  }

  void eventCopy(UUID eventId, String name, Status status) {
    eventCopies.put(eventId, new Copy(eventId, name, status));
  }

  @Override
  public void event(UUID eventId, String name, Status status, long version) {
    eventCopy(eventId, name, status);
  }

  @Override
  public void team(UUID eventId, UUID teamId, String payload, long version) {
    // Not read by any use-case test: the team copies are queried through TeamCopies
  }

  @Override
  public Optional<Copy> find(UUID eventId) {
    return Optional.ofNullable(eventCopies.get(eventId));
  }

  @Override
  public boolean insertIfAbsent(EventMembership membership, UUID actorUserId, Instant at) {
    insertedMemberships.add(new Assignment(membership.eventId(), membership.userId(), null, actorUserId, at, true));
    if (joinConflictsWithoutAMembership) {
      return false;
    }
    if (concurrentJoinWinner != null) {
      member(concurrentJoinWinner);
      concurrentJoinWinner = null;
      return false;
    }
    if (memberships.containsKey(List.of(membership.eventId(), membership.userId()))) {
      return false;
    }
    member(membership);
    return true;
  }

  @Override
  public Optional<EventMembership> find(UUID eventId, UUID userId) {
    return Optional.ofNullable(memberships.get(List.of(eventId, userId)));
  }

  @Override
  public Optional<EventMembership> lockForUpdate(UUID eventId, UUID userId) {
    locked.add(userId);
    return find(eventId, userId);
  }

  /** US-15 D2: the events whose EventAdmins were locked; the hook runs then, as a change that committed first. */
  final List<UUID> lockedEvents = new ArrayList<>();
  Runnable changeBeforeTheLock = () -> {};

  @Override
  public void lockEventAdmins(UUID eventId) {
    lockedEvents.add(eventId);
    changeBeforeTheLock.run();
  }

  @Override
  public boolean hasOtherActiveEventAdmin(UUID eventId, UUID userId) {
    if (!lockedEvents.contains(eventId)) {
      throw new IllegalStateException("counted without the lock");
    }
    return memberships.values().stream().anyMatch(other -> other.eventId().equals(eventId)
        && other.isEventAdmin() && !other.userId().equals(userId) && isActive(other.userId()));
  }

  @Override
  public void upsertRole(EventMembership updated, UUID actorUserId, Instant at) {
    member(updated);
    roleWrites.add(new Assignment(updated.eventId(), updated.userId(), null, actorUserId, at, true));
  }

  /** US-08 D2: the records of the role changes that happened, in order. */
  final List<MembershipChange> roleChanges = new ArrayList<>();

  @Override
  public void recordRoleChange(MembershipChange change) {
    roleChanges.add(change);
  }

  @Override
  public void addToTeam(EventMembership updated, UUID teamId, UUID actorUserId, Instant at) {
    member(updated);
    assignments.add(new Assignment(updated.eventId(), updated.userId(), teamId, actorUserId, at, true));
  }

  @Override
  public void removeFromTeam(EventMembership updated, UUID teamId, UUID actorUserId, Instant at) {
    member(updated);
    assignments.add(new Assignment(updated.eventId(), updated.userId(), teamId, actorUserId, at, false));
  }

  @Override
  public void clearAssignment(UUID eventId, UUID userId, UUID teamId) {
    cleared.add(List.of(eventId, userId, teamId));
  }

  @Override
  public List<Member> list(UUID eventId, pt.isep.labdsof.authusers.domain.EventRole role, UUID teamId) {
    return memberships.values().stream()
        .filter(membership -> membership.eventId().equals(eventId))
        .filter(membership -> role == null || membership.role() == role)
        .filter(membership -> teamId == null || membership.isIn(teamId))
        .map(membership -> new Member(membership.userId(),
            accounts.containsKey(membership.userId()) ? accounts.get(membership.userId()).displayName() : "?",
            membership.role(), membership.teamIds()))
        .sorted(Comparator.comparing(Member::displayName).thenComparing(Member::userId))
        .toList();
  }

  @Override
  public boolean isLiveTeamOf(UUID eventId, UUID teamId) {
    return eventId.equals(liveTeams.get(teamId));
  }

  @Override
  public void joined(UUID userId, UUID eventId, Instant at) {
    joins.add(new Refused(userId, eventId, null, at));
  }

  @Override
  public void accountLookedUp(UUID actorUserId, String emailHash, boolean found, Instant at) {
    lookups.add(new Lookup(actorUserId, emailHash, found, at));
  }

  @Override
  public void namedEventAdmin(UUID actorUserId, UUID eventId, UUID userId, Instant at) {
    namings.add(new Assignment(eventId, userId, null, actorUserId, at, true));
  }

  /** US-15: a role change as the audit logs it. */
  record RoleChanged(UUID actorUserId, UUID eventId, UUID userId, EventRole role, Instant at) {}
  final List<RoleChanged> auditedRoles = new ArrayList<>();

  @Override
  public void roleChanged(UUID actorUserId, UUID eventId, UUID userId, EventRole role, Instant at) {
    auditedRoles.add(new RoleChanged(actorUserId, eventId, userId, role, at));
  }

  @Override
  public void teamAssigned(UUID actorUserId, UUID eventId, UUID userId, UUID teamId, Instant at) {
    audited.add(new Assignment(eventId, userId, teamId, actorUserId, at, true));
  }

  @Override
  public void teamUnassigned(UUID actorUserId, UUID eventId, UUID userId, UUID teamId, Instant at) {
    audited.add(new Assignment(eventId, userId, teamId, actorUserId, at, false));
  }

  @Override
  public void refused(UUID actorUserId, UUID eventId, Refusal refusal, Instant at) {
    refusals.add(new Refused(actorUserId, eventId, refusal, at));
  }

  // US-05

  @Override
  public Optional<UserAccount> lock(UUID userId) {
    transactions.require();
    return Optional.ofNullable(accounts.get(userId));
  }

  @Override
  public List<LeftEvent> eventsLeftWithoutAdmin(UUID userId) {
    transactions.require();
    return memberships.values().stream()
        .filter(mine -> mine.userId().equals(userId) && mine.role() == EventRole.EventAdmin)
        .map(EventMembership::eventId)
        .filter(eventId -> memberships.values().stream().noneMatch(other -> other.eventId().equals(eventId)
            && other.role() == EventRole.EventAdmin && !other.userId().equals(userId) && isActive(other.userId())))
        .map(eventId -> new LeftEvent(eventId, find(eventId).map(Copy::name).orElse(null)))
        .sorted(Comparator.comparing(LeftEvent::name, Comparator.nullsLast(Comparator.naturalOrder())))
        .toList();
  }

  @Override
  public boolean isLastFarolAdmin(UUID userId) {
    transactions.require();
    return rolesOf(userId).contains(GlobalRole.FarolAdmin) && roles.keySet().stream().noneMatch(
        other -> !other.equals(userId) && rolesOf(other).contains(GlobalRole.FarolAdmin) && isActive(other));
  }

  private boolean isActive(UUID userId) {
    return accounts.get(userId).status() == AccountStatus.Active;
  }

  @Override
  public void begin(UserAccount account) {
    transactions.require();
    accounts.put(account.userId(), account);
    nextAttempts.put(account.userId(), account.updatedAt());
    pendingDeletions.put(account.userId(),
        new Pending(account.userId(), account.version(), 0, MDC.get(Correlation.MDC_KEY)));
  }

  @Override
  public Optional<Pending> lockPending(UUID userId) {
    transactions.require();
    return Optional.ofNullable(pendingDeletions.get(userId));
  }

  @Override
  public List<Pending> claimDue(int limit, Instant now) {
    transactions.require();
    return pendingDeletions.values().stream()
        .filter(pending -> !nextAttempts.get(pending.userId()).isAfter(now)).limit(limit).toList();
  }

  @Override
  public void recordAttempt(UUID userId, int attempts, Instant nextAttemptAt) {
    transactions.require();
    pendingDeletions.computeIfPresent(userId,
        (id, pending) -> new Pending(id, pending.version(), attempts, pending.correlationId()));
    nextAttempts.put(userId, nextAttemptAt);
  }

  @Override
  public void delete(UUID userId, Instant deletedAt) {
    transactions.require();
    whenTheAccountIsDeleted.run();
    accounts.remove(userId);
    roles.remove(userId);
    memberships.keySet().removeIf(key -> key.get(1).equals(userId));
    pendingDeletions.remove(userId);
    outbox.removeIf(event -> userId.toString().equals(event.payload().get("userId")));
    tombstones.add(userId);
    tombstoneTimes.put(userId, deletedAt);
  }

  @Override
  public IdentityProviderUsers.Result delete(UUID userId) {
    identityDeletions.add(userId);
    whenTheIdentityIsDeleted.run();
    return identityAnswer;
  }

  @Override
  public void deletionRequested(UUID userId, long version) {
    deletionSteps.add(new DeletionStep("requested", userId, version, null, null));
  }

  @Override
  public void deletionRefused(UUID userId, DeletionRefusal refusal, int events) {
    deletionSteps.add(new DeletionStep("refused " + refusal, userId, events, null, null));
  }

  @Override
  public void identityDeleted(UUID userId, boolean alreadyGone) {
    deletionSteps.add(
        new DeletionStep(alreadyGone ? "identity-already-gone" : "identity-deleted", userId, 0, null, null));
  }

  @Override
  public void deletionPostponed(UUID userId, int attempts, Instant nextAttemptAt, String reason) {
    deletionSteps.add(new DeletionStep("postponed", userId, attempts, nextAttemptAt, reason));
  }

  @Override
  public void deletionFinished(UUID userId, long version) {
    deletionSteps.add(new DeletionStep("finished", userId, version, null, null));
  }

  /** Runs each transaction at once, and knows whether one is open and how many have committed. */
  static final class Transactions implements TransactionOperations {

    private boolean active;
    private int committed;

    boolean active() {
      return active;
    }

    int committed() {
      return committed;
    }

    void require() {
      if (!active) {
        throw new IllegalStateException("called outside a transaction");
      }
    }

    @Override
    public <T> T execute(TransactionCallback<T> action) {
      active = true;
      try {
        var result = action.doInTransaction(new SimpleTransactionStatus());
        committed++;
        return result;
      } finally {
        active = false;
      }
    }
  }

  static final class MutableClock extends Clock {

    private Instant now;

    MutableClock(Instant now) {
      this.now = now;
    }

    void advance(Duration duration) {
      now = now.plus(duration);
    }

    @Override
    public Instant instant() {
      return now;
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }
  }
}
