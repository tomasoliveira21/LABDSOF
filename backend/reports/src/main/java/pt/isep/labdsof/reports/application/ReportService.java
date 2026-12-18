package pt.isep.labdsof.reports.application;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.isep.labdsof.reports.domain.CommunityReport;
import pt.isep.labdsof.reports.domain.EventState;
import pt.isep.labdsof.reports.domain.Location;
import pt.isep.labdsof.reports.domain.ReportType;
import pt.isep.labdsof.reports.domain.SubmitLimit;

/**
 * Use cases on community reports (spec US-47): a member reports a problem at a point of the map, and the live list
 * shows each member the pending reports of the types they review and their own. The reporter is never shown or
 * logged (D4).
 */
@Service
public class ReportService {

  private static final Logger log = LoggerFactory.getLogger(ReportService.class);

  private final CommunityReports reports;
  private final LocalCopies copies;
  private final AccessAudit audit;
  private final SubmitLimit limit;
  private final Clock clock;

  public ReportService(CommunityReports reports, LocalCopies copies, AccessAudit audit,
      @Qualifier("reportLimit") SubmitLimit limit, Clock clock) {
    this.reports = reports;
    this.copies = copies;
    this.audit = audit;
    this.limit = limit;
    this.clock = clock;
  }

  /** The report, and whether this call created it (false: a retry with the same clientRequestId). */
  public record Submitted(CommunityReport report, boolean created) {}

  /** The reports of one poll, and the serverTime to send as updatedSince next time. */
  public record Changes(List<CommunityReport> items, Instant serverTime) {}

  /**
   * Saves a Pending report. Checks, in order: membership (404), then under a lock per account and event: a retry of a
   * saved report (answered even once the event is closed or at the limit), the event's status (422), the limit L-3
   * (429), then saves it (specs US-47 D6, D7; US-48 D3 to D6).
   */
  @Transactional
  public Submitted submit(UUID eventId, String userId, UUID clientRequestId, ReportType type, Location location) {
    Members.access(copies, audit, clock, eventId, userId);
    // The lock first, then the clock: two submits cannot both pass the limit (US-48 D6)
    reports.lockReporter(eventId, userId);
    var saved = reports.findReport(eventId, userId, clientRequestId);
    if (saved.isPresent()) {
      return retried(saved.get(), type, location);
    }
    if (copies.event(eventId).filter(e -> e.status() == EventState.Status.Published).isEmpty()) {
      throw new EventNotOpenException();
    }
    // To the microsecond, as the database keeps it, so the answer and every later read are the same
    var now = clock.instant().truncatedTo(ChronoUnit.MICROS);
    var wait = limit.retryAfter(reports.reportedSince(eventId, userId, limit.since(now)), now);
    if (wait.isPresent()) {
      throw new TooManyReportsException(wait.get());
    }
    var report = CommunityReport.submit(UUID.randomUUID(), eventId, userId, clientRequestId, type, location, now);
    // Defensive: under the lock a retry of the same ID is found above; kept for a caller without it (US-47 D7)
    if (!reports.insertIfNew(report)) {
      return retried(reports.findReport(eventId, userId, clientRequestId).orElseThrow(), type, location);
    }
    log.info("Report {} submitted: {}", report.id(), type);
    return new Submitted(report, true);
  }

  /** A reused id with other content is a client bug: refuse it rather than drop the new report (D7). */
  private static Submitted retried(CommunityReport saved, ReportType type, Location location) {
    if (!saved.sameContent(type, location)) {
      throw new ClientRequestConflictException("report");
    }
    return new Submitted(saved, false);
  }

  /**
   * The live list (D3, D5): on every poll, the caller's own reports and the pending reports of the types they review
   * now, so a change of their teams or membership shows at once; a reviewed report past its expiry is left out. With
   * {@code since}, also the reviewed reports that left Pending and changed after it, so each is sent once more. Any
   * member; a non-member gets 404.
   */
  @Transactional(readOnly = true)
  public Changes list(UUID eventId, String userId, Instant since) {
    var access = Members.access(copies, audit, clock, eventId, userId);
    var now = clock.instant().truncatedTo(ChronoUnit.MICROS);
    return new Changes(reports.visible(eventId, userId, access.reviewedTypes(), since, now),
        now.minus(HelpRequestService.POLL_OVERLAP));
  }
}
