package pt.isep.labdsof.reports.application;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import pt.isep.labdsof.reports.domain.Actor;
import pt.isep.labdsof.reports.domain.CommunityReport;
import pt.isep.labdsof.reports.domain.ReportStatus;
import pt.isep.labdsof.reports.domain.ReportType;

/**
 * Port: the community reports of Reports' own database. Every read is filtered by event (ADR-003 decision 3), but for
 * the account-wide statements of a deleted account (spec US-05 D14), which only the {@code UserDeleted} handler runs.
 */
public interface CommunityReports {

  /** Saves a new report; false when the same reporter already sent this clientRequestId to the event. */
  boolean insertIfNew(CommunityReport report);

  Optional<CommunityReport> findReport(UUID eventId, String reporterId, UUID clientRequestId);

  /** The report, locked until the transaction ends, so two reviewers never decide it at once (spec US-50 D5). */
  Optional<CommunityReport> findReportForUpdate(UUID eventId, UUID reportId);

  /**
   * Saves a decision on a report read with {@link #findReportForUpdate}: its status, updatedAt and version, and who
   * moved it from {@code from}, and when (spec US-50 D9).
   */
  void saveReview(CommunityReport decided, ReportStatus from, Actor reviewer);

  /** Locks the reporter's submits to the event until the transaction ends (spec US-48 D6). */
  void lockReporter(UUID eventId, String reporterId);

  /** When the reporter's saved reports to the event were submitted, those strictly after {@code from} (US-48 D3, D4). */
  List<Instant> reportedSince(UUID eventId, String reporterId, Instant from);

  /**
   * What one member may see of the event's reports, in order of arrival (submittedAt, then id) (spec US-47 D3, D5):
   * their own, whatever their status; the reports of the {@code types} they review while Pending and not past their
   * expiry at {@code now}, and, when {@code since} is not null, also those that left Pending and changed after it; and
   * every Confirmed report not past its expiry at {@code now}, of any type (spec US-49 D1).
   */
  List<CommunityReport> visible(UUID eventId, String userId, Set<ReportType> types, Instant since, Instant now);

  /**
   * Every Pending or Confirmed report, in every event, whose expiry is at or before {@code now} becomes Expired at
   * {@code now}, one version later, with one change by the system; a report locked by a decision is skipped (spec US-49
   * D3). The number expired.
   */
  int expireDue(Instant now);

  /** Whether the report was ever confirmed, from its record of changes (spec US-49 D4). */
  boolean wasConfirmed(UUID eventId, UUID reportId);

  /**
   * Anonymises every report of the reporter, in every event (spec US-05 D12, D14 step 5): the reporter, the point and
   * the retry key go, and {@code deletedAt} is when the account was deleted. A Pending or Confirmed report, which can
   * no longer be drawn, becomes Expired at {@code now}, when Reports applies the deletion, one version later, so the
   * reviewers' list drops it at their next poll however late the deletion arrives (D16); the others keep their status
   * and times. The number of reports anonymised.
   * Account-wide: a deliberate exception to ADR-003's per-event filter (decision 3), run only by the
   * {@code UserDeleted} handler (decision 5), never from a member's request.
   */
  int anonymiseReporter(String reporterId, Instant deletedAt, Instant now);

  /**
   * The member's name leaves the decisions on reports they recorded, which keep their user ID (spec US-05 D10, D14
   * step 6). The number of rows changed.
   * Account-wide: a deliberate exception to ADR-003's per-event filter (decision 3), run only by the
   * {@code UserDeleted} handler (decision 5), never from a member's request.
   */
  int forgetActorName(String userId);
}
