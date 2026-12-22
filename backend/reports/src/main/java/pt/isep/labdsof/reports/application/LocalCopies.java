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
   * The member's copy, locked for share until the transaction ends: a MembershipChanged applied meanwhile waits for it,
   * and one in flight is waited for and read (#278 review).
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

  /** Inserts or replaces the copy; false when the copy already has this or a newer version. */
  boolean upsertIfNewer(Team team);

  /** The event's status, from EventChanged; empty until Reports has received one (spec US-47 D6). */
  Optional<EventState> event(UUID eventId);

  /** Inserts or replaces the copy; false when the copy already has this or a newer version. */
  boolean upsertIfNewer(EventState event);
}
