package pt.isep.labdsof.reports.application;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import pt.isep.labdsof.reports.domain.ReportTask;

/**
 * Port: the Verify and Fix field tasks of Reports' own database, each with its community report (specs US-52, US-53).
 * A cancel ends live tasks only (Open or Accepted), so an answer is never lost, and returns how many it ended.
 */
public interface ReportTasks {

  /** Saves a new Open task, and who sent it; a report has at most one live task (D4). */
  void dispatch(ReportTask task, String dispatchedBy);

  /** The task of the event; empty for an unknown one, one of another event or a help request's. */
  Optional<ReportTask> findTask(UUID eventId, UUID taskId);

  /** The live tasks of these teams whose report still needs them at {@code now}, oldest dispatch first (D6). */
  List<ReportTask> liveTasks(UUID eventId, Collection<UUID> teamIds, Instant now);

  /** The last task of each purpose sent for each of these reports; none for a report never sent (D8; US-53 D5). */
  List<ReportTask> latestTasks(UUID eventId, Collection<UUID> reportIds);

  /** Saves an accept, an answer or a resolve over the status it was read in; false when it has changed since (D10). */
  boolean save(ReportTask changed, ReportTask.Status from);

  /** The report was decided, or is sent to another team: its live task, whatever the purpose. */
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
   * The tasks whose report no longer needs them, in every event: it expired or was anonymised, so a check has no
   * Pending report and a fix no Confirmed one (D9; US-53 D4). An accepted fix goes on when its report expires, and ends
   * only when it is anonymised. Run by the expiry job and the {@code UserDeleted} handler, never from a member's request.
   */
  int cancelOfEndedReports(Instant at);
}
