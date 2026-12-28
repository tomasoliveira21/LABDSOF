package pt.isep.labdsof.reports.application;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import pt.isep.labdsof.reports.domain.ReportTask;

/**
 * Port: the Verify field tasks of Reports' own database, each with its community report (spec US-52). A cancel ends
 * live tasks only (Open or Accepted), so an answer is never lost, and returns how many it ended.
 */
public interface ReportTasks {

  /** Saves a new Open task, and who sent it; a report has at most one live task (D4). */
  void dispatch(ReportTask task, String dispatchedBy);

  /** The task of the event; empty for an unknown one, one of another event or a help request's. */
  Optional<ReportTask> findCheck(UUID eventId, UUID taskId);

  /** The live tasks of these teams whose report still needs a check at {@code now}, oldest dispatch first (D6). */
  List<ReportTask> liveChecks(UUID eventId, Collection<UUID> teamIds, Instant now);

  /** The last task sent for each of these reports, by report; none for a report never sent (D8). */
  Map<UUID, ReportTask> latestChecks(UUID eventId, Collection<UUID> reportIds);

  /** Saves an accept or an answer over the status it was read in; false when it has changed since (D10). */
  boolean save(ReportTask changed, ReportTask.Status from);

  /** The report was decided, or is sent to another team. */
  int cancelOfReport(UUID eventId, UUID reportId, Instant at);

  /** The team was deleted or lost Reports.Respond (D9). */
  int cancelOfTeam(UUID eventId, UUID teamId, Instant at);

  /** The tasks the member accepted in teams other than {@code teamIds}, the ones they are in now (D9). */
  int cancelAcceptedOutside(UUID eventId, String userId, Collection<UUID> teamIds, Instant at);

  /**
   * The tasks a deleted or disabled account accepted, in every event (D9). Account-wide: a deliberate exception to
   * ADR-003's per-event filter (decision 3), run only by the {@code UserDeleted} and {@code UserStatusChanged} handlers
   * (decision 5).
   */
  int cancelAcceptedBy(String userId, Instant at);

  /**
   * The tasks whose report is no longer Pending, in every event: it expired or was anonymised (D9). Run by the expiry
   * job and the {@code UserDeleted} handler, never from a member's request.
   */
  int cancelOfEndedReports(Instant at);
}
