package pt.isep.labdsof.reports.domain;

import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * What one user may do in one event, decided from the local copies only (ADR-006 decision 4).
 * No copy, a Removed membership, or a team of another event means no access.
 */
public final class EventAccess {

  private final Membership membership;
  private final List<Team> teams;

  private EventAccess(Membership membership, List<Team> teams) {
    this.membership = membership;
    this.teams = teams;
  }

  /** Empty when the user is not an active member of the event. */
  public static Optional<EventAccess> of(Membership membership, Collection<Team> teams) {
    if (membership == null || membership.status() != Membership.Status.Active) {
      return Optional.empty();
    }
    var ownTeams = teams.stream()
        .filter(team -> team.eventId().equals(membership.eventId()))
        .filter(team -> membership.teamIds().contains(team.teamId()))
        .toList();
    return Optional.of(new EventAccess(membership, ownTeams));
  }

  /** An EventAdmin has every permission of the event; a RegularUser those of their teams. */
  public boolean has(Permission permission) {
    return membership.role() == Membership.Role.EventAdmin
        || teams.stream().anyMatch(team -> team.grants(permission));
  }

  /**
   * The report types the member reviews: every type for an EventAdmin, else the types of Reports.Review on their teams
   * that are not deleted; a code Reports does not know is left out (spec US-47 D3).
   */
  public Set<ReportType> reviewedTypes() {
    var codes = membership.role() == Membership.Role.EventAdmin ? null : teams.stream()
        .filter(team -> !team.deleted())
        .flatMap(team -> team.permissions().stream())
        .filter(p -> p.permission() == Permission.REPORTS_REVIEW)
        .flatMap(p -> p.reportTypes().stream())
        .collect(Collectors.toSet());
    return Arrays.stream(ReportType.values()).filter(t -> codes == null || codes.contains(t.name()))
        .collect(Collectors.toSet());
  }

  /** The member's own teams that take routed requests; an EventAdmin's role adds none (spec US-31 D1). */
  public List<UUID> respondingTeamIds() {
    return ownTeamIds(Permission.HELP_REQUESTS_RESPOND);
  }

  /** As {@link #respondingTeamIds}, for the reports sent to be checked on site (spec US-52 D6). */
  public List<UUID> checkingTeamIds() {
    return ownTeamIds(Permission.REPORTS_RESPOND);
  }

  /** Whether the member is on some field team, of requests or of reports: both have one task list (spec US-52 D6). */
  public boolean isResponder() {
    return has(Permission.HELP_REQUESTS_RESPOND) || has(Permission.REPORTS_RESPOND);
  }

  private List<UUID> ownTeamIds(Permission permission) {
    return teams.stream().filter(team -> team.grants(permission)).map(Team::teamId).toList();
  }
}
