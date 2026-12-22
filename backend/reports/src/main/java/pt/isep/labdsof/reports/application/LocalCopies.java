package pt.isep.labdsof.reports.application;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import pt.isep.labdsof.reports.domain.EventState;
import pt.isep.labdsof.reports.domain.Membership;
import pt.isep.labdsof.reports.domain.Team;

/** Port: the local copies of other services' data (ADR-004 decision 2). */
public interface LocalCopies {

  Optional<Membership> membership(UUID eventId, String userId);

  /**
   * As {@link #membership}, its copy locked for share until the transaction ends (SELECT ... FOR SHARE), for a use case
   * that writes: it commits wholly before a UserDeleted's statements run, or waits for the deletion and finds no
   * membership (spec US-05 D14); a MembershipChanged applied meanwhile waits for it, and one in flight is waited for and
   * read (#278 review). Not in a read-only transaction, where PostgreSQL refuses a row lock.
   */
  Optional<Membership> membershipForShare(UUID eventId, String userId);

  List<Team> teams(UUID eventId, Collection<UUID> teamIds);

  /** Whether a TeamChanged of the event was applied after {@code since} (spec US-34-default-team D6). */
  boolean teamsChangedSince(UUID eventId, Instant since);

  /** Every team of the event, deleted ones included. */
  List<Team> teams(UUID eventId);

  /**
   * The event's team, its copy locked against a TeamChanged until the transaction ends (SELECT ... FOR SHARE), so a
   * route never dispatches a task to a team being deleted (US-29 D5). Empty for an unknown or other event's team.
   */
  Optional<Team> teamForShare(UUID eventId, UUID teamId);

  /** Inserts or replaces the copy; false when the copy already has this or a newer version. */
  boolean upsertIfNewer(Membership membership);

  /**
   * Locks the account's membership copies, in every event, until the transaction ends (SELECT ... FOR UPDATE), before
   * the steps of a UserDeleted (spec US-05 D14): a write that holds one of them finishes first, and one that comes later
   * waits for the deletion. Account-wide, as {@link #deleteMemberships}, and run only by the same handler.
   */
  void lockMemberships(String userId);

  /**
   * Deletes the account's membership copies, in every event (spec US-05 D14 step 7); the number deleted.
   * Account-wide: a deliberate exception to ADR-003's per-event filter (decision 3), run only by the
   * {@code UserDeleted} handler (decision 5), never from a member's request.
   */
  int deleteMemberships(String userId);

  /** Inserts or replaces the copy; false when the copy already has this or a newer version. */
  boolean upsertIfNewer(Team team);

  /** The event's status, from EventChanged; empty until Reports has received one (spec US-47 D6). */
  Optional<EventState> event(UUID eventId);

  /** Inserts or replaces the copy; false when the copy already has this or a newer version. */
  boolean upsertIfNewer(EventState event);
}
