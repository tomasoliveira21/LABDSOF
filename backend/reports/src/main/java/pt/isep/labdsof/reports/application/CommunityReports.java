package pt.isep.labdsof.reports.application;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import pt.isep.labdsof.reports.domain.CommunityReport;
import pt.isep.labdsof.reports.domain.ReportType;

/** Port: the community reports of Reports' own database. Every read is filtered by event (ADR-003 decision 3). */
public interface CommunityReports {

  /** Saves a new report; false when the same reporter already sent this clientRequestId to the event. */
  boolean insertIfNew(CommunityReport report);

  Optional<CommunityReport> findReport(UUID eventId, String reporterId, UUID clientRequestId);

  /** Locks the reporter's submits to the event until the transaction ends (spec US-48 D6). */
  void lockReporter(UUID eventId, String reporterId);

  /** When the reporter's saved reports to the event were submitted, those strictly after {@code from} (US-48 D3, D4). */
  List<Instant> reportedSince(UUID eventId, String reporterId, Instant from);

  /**
   * What one member may see of the event's reports, in order of arrival (submittedAt, then id) (spec US-47 D3, D5):
   * their own, whatever their status; the reports of the {@code types} they review while Pending and not past their
   * expiry at {@code now}, and, when {@code since} is not null, also those that left Pending and changed after it.
   */
  List<CommunityReport> visible(UUID eventId, String userId, Set<ReportType> types, Instant since, Instant now);
}
