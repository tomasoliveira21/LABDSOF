package pt.isep.labdsof.reports.application;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.isep.labdsof.reports.application.AccessAudit.Refusal;
import pt.isep.labdsof.reports.domain.Actor;
import pt.isep.labdsof.reports.domain.CommunityReport;
import pt.isep.labdsof.reports.domain.EventState;
import pt.isep.labdsof.reports.domain.IneligibleTeamException;
import pt.isep.labdsof.reports.domain.Location;
import pt.isep.labdsof.reports.domain.Permission;
import pt.isep.labdsof.reports.domain.ReportStatus;
import pt.isep.labdsof.reports.domain.ReportTask;
import pt.isep.labdsof.reports.domain.ReportTask.Purpose;
import pt.isep.labdsof.reports.domain.ReportType;
import pt.isep.labdsof.reports.domain.RequestConflictException;
import pt.isep.labdsof.reports.domain.SubmitLimit;

/**
 * Use cases on community reports: a member reports a problem at a point of the map, and the live list shows each member
 * the pending reports of the types they review and their own (spec US-47); the account's reports are limited in time
 * (spec US-48); who reviews its type confirms or rejects a report (spec US-50) and unconfirms a confirmed one (spec
 * US-51); every member sees the confirmed ones on the map until they expire, when Reports stores them Expired (spec
 * US-49); who reviews its type sends a pending one to a team to be checked on site (spec US-52) and a
 * confirmed one to be fixed (spec US-53). The reporter is never shown or logged (US-47 D4).
 */
@Service
public class ReportService {

  private static final Logger log = LoggerFactory.getLogger(ReportService.class);

  private final CommunityReports reports;
  private final ReportTasks tasks;
  private final LocalCopies copies;
  private final Outbox outbox;
  private final AccessAudit audit;
  private final SubmitLimit limit;
  private final Clock clock;

  public ReportService(CommunityReports reports, ReportTasks tasks, LocalCopies copies, Outbox outbox,
      AccessAudit audit, @Qualifier("reportLimit") SubmitLimit limit, Clock clock) {
    this.reports = reports;
    this.tasks = tasks;
    this.copies = copies;
    this.outbox = outbox;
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
    Members.accessToWrite(copies, audit, clock, eventId, userId);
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
   * member; a non-member gets 404. A confirmed report past its time that the job has not stored yet is answered as
   * Expired, so no page draws it (US-49 D3).
   */
  @Transactional(readOnly = true)
  public Changes list(UUID eventId, String userId, Instant since) {
    var access = Members.access(copies, audit, clock, eventId, userId);
    var now = clock.instant().truncatedTo(ChronoUnit.MICROS);
    var items = reports.visible(eventId, userId, access.reviewedTypes(), since, now).stream()
        .map(r -> r.status() == ReportStatus.Confirmed ? r.expire(now) : r).toList();
    return new Changes(items, now.minus(HelpRequestService.POLL_OVERLAP));
  }

  /**
   * A reviewer of its type, or the EventAdmin, confirms a pending report: it counts for its reporter, whom Badges learns
   * from ReportConfirmed, published in the same transaction (spec US-50 D2 to D6). A reviewer's own report is confirmed
   * but not published, so it earns them nothing (D11). Repeated once the job has expired the report, it still answers
   * (D4, US-49 D3).
   */
  @Transactional
  public CommunityReport confirm(UUID eventId, Actor reviewer, UUID reportId) {
    var before = lockedReport(eventId, reviewer.userId(), reportId);
    if (before.status() == ReportStatus.Expired && reports.wasConfirmed(eventId, reportId)) {
      return before;
    }
    var confirmed = before.confirm(clock.instant().truncatedTo(ChronoUnit.MICROS));
    if (saved(before, confirmed, reviewer) && !reviewer.userId().equals(confirmed.reporterId())) {
      outbox.add(OutgoingEvent.reportConfirmed(UUID.randomUUID(), confirmed, reviewer.userId()));
    }
    return confirmed;
  }

  /** As {@link #confirm}, but the report is rejected: no one else ever sees it, and nothing is published (D7). */
  @Transactional
  public CommunityReport reject(UUID eventId, Actor reviewer, UUID reportId) {
    var before = lockedReport(eventId, reviewer.userId(), reportId);
    var rejected = before.reject(clock.instant().truncatedTo(ChronoUnit.MICROS));
    saved(before, rejected, reviewer);
    return rejected;
  }

  /**
   * The same access as {@link #confirm}: a confirmed report is unconfirmed, so it leaves the map and stops counting,
   * which Badges learns from ReportUnconfirmed, published in the same transaction (spec US-51 D2 to D7).
   */
  @Transactional
  public CommunityReport unconfirm(UUID eventId, Actor reviewer, UUID reportId) {
    var before = lockedReport(eventId, reviewer.userId(), reportId);
    var confirmedBefore = before.status() == ReportStatus.Expired && reports.wasConfirmed(eventId, reportId);
    var unconfirmed = before.unconfirm(clock.instant().truncatedTo(ChronoUnit.MICROS), confirmedBefore);
    if (saved(before, unconfirmed, reviewer)) {
      outbox.add(OutgoingEvent.reportUnconfirmed(UUID.randomUUID(), unconfirmed, reviewer.userId()));
    }
    return unconfirmed;
  }

  /**
   * The same access as {@link #confirm}: a report is sent to a team with Reports.Respond, a pending one to be checked on
   * site (spec US-52 D2 to D4) or a confirmed one to be fixed (spec US-53 D1), and keeps its status. Sent again to the
   * team that has it, nothing changes; an Open task of
   * another team is cancelled; an Accepted one is a conflict, as someone is on the way. The team's copy is locked
   * before the report, the order a team deletion takes too (D10).
   */
  @Transactional
  public CommunityReport dispatch(UUID eventId, Actor reviewer, UUID reportId, UUID teamId, Purpose purpose) {
    var types = reviewedTypes(eventId, reviewer.userId());
    var team = copies.teamForShare(eventId, teamId).filter(t -> t.grants(Permission.REPORTS_RESPOND));
    var report = lockedReport(eventId, reviewer.userId(), reportId, types);
    var now = clock.instant().truncatedTo(ChronoUnit.MICROS);
    purpose.requireReady(report, now);
    if (team.isEmpty()) {
      throw new IneligibleTeamException("The team cannot " + purpose.verb() + " reports");
    }
    var live = tasks.latestTasks(eventId, List.of(reportId)).stream()
        .filter(t -> t.purpose() == purpose && t.isLive()).findFirst();
    if (live.isPresent()) {
      if (live.get().teamId().equals(teamId)) {
        return report;
      }
      if (live.get().status() == ReportTask.Status.Accepted) {
        throw new RequestConflictException("A member of another team already accepted the " + purpose.verb());
      }
      tasks.cancelOfReport(eventId, reportId, now);
    }
    var task = ReportTask.dispatch(UUID.randomUUID(), purpose, teamId, report, now);
    tasks.dispatch(task, reviewer.userId());
    log.info("Report {} sent to team {}: {} task {}", reportId, teamId, purpose, task.id());
    return report;
  }

  /** One run of the expiry job (spec US-49 D3): the reports whose time has passed become Expired. */
  @Transactional
  public int expireDue() {
    var now = clock.instant().truncatedTo(ChronoUnit.MICROS);
    var expired = reports.expireDue(now);
    if (expired > 0) {
      tasks.cancelOfEndedReports(now);
      log.info("{} reports expired", expired);
    }
    return expired;
  }

  /**
   * The report, locked, for a member who reviews its type (D2, D5): 403 when they review no type, whatever the ID; 404
   * for a report of another type, as for one that does not exist, and for a non-member.
   */
  private CommunityReport lockedReport(UUID eventId, String userId, UUID reportId) {
    return lockedReport(eventId, userId, reportId, reviewedTypes(eventId, userId));
  }

  private Set<ReportType> reviewedTypes(UUID eventId, String userId) {
    var types = Members.accessToWrite(copies, audit, clock, eventId, userId).reviewedTypes();
    if (types.isEmpty()) {
      audit.refused(userId, eventId, clock.instant(), Refusal.MISSING_PERMISSION);
      throw new ForbiddenException();
    }
    return types;
  }

  private CommunityReport lockedReport(UUID eventId, String userId, UUID reportId, Set<ReportType> types) {
    return reports.findReportForUpdate(eventId, reportId).filter(r -> types.contains(r.type()))
        .orElseThrow(() -> {
          audit.refused(userId, eventId, clock.instant(), Refusal.NOT_VISIBLE);
          return new NotFoundException();
        });
  }

  /** Records a decision, which ends the report's live task (US-52 D9, US-53 D4), and logs it without naming anyone;
   * false when it was already taken, and nothing is written. */
  private boolean saved(CommunityReport before, CommunityReport decided, Actor reviewer) {
    if (decided == before) {
      return false;
    }
    reports.saveReview(decided, before.status(), reviewer);
    tasks.cancelOfReport(decided.eventId(), decided.id(), decided.updatedAt());
    log.info("Report {} reviewed: {} -> {}", decided.id(), before.status(), decided.status());
    return true;
  }
}
