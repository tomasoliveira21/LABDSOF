package pt.isep.labdsof.reports.application;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.isep.labdsof.reports.application.AccessAudit.Refusal;
import pt.isep.labdsof.reports.domain.AccountStatus;
import pt.isep.labdsof.reports.domain.CommunityReport;
import pt.isep.labdsof.reports.domain.EventAccess;
import pt.isep.labdsof.reports.domain.Permission;
import pt.isep.labdsof.reports.domain.ReportTask;
import pt.isep.labdsof.reports.domain.RequestConflictException;
import pt.isep.labdsof.reports.domain.Team;

/**
 * The reports sent to be checked on site (spec US-52): the field team lists, accepts and answers them, and the
 * reviewers read the answer with the report. {@link ReportService} sends them. No person is shown or logged (D5, D11).
 */
@Service
public class ReportTaskService {

  private static final Logger log = LoggerFactory.getLogger(ReportTaskService.class);

  private final ReportTasks tasks;
  private final CommunityReports reports;
  private final LocalCopies copies;
  private final AccountStatuses accounts;
  private final AccessAudit audit;
  private final Clock clock;

  public ReportTaskService(ReportTasks tasks, CommunityReports reports, LocalCopies copies, AccountStatuses accounts,
      AccessAudit audit, Clock clock) {
    this.tasks = tasks;
    this.reports = reports;
    this.copies = copies;
    this.accounts = accounts;
    this.audit = audit;
    this.clock = clock;
  }

  /** The live checks of the caller's own teams, the whole list on every poll (D6); 403 for who is on no field team. */
  @Transactional(readOnly = true)
  public List<ReportTask> list(UUID eventId, String userId) {
    var access = Members.access(copies, audit, clock, eventId, userId);
    if (!access.isResponder()) {
      throw new ForbiddenException();
    }
    return tasks.liveChecks(eventId, access.checkingTeamIds(), clock.instant());
  }

  /** Whether the task is a check of a report, not a help request's; who may touch it is decided by its use case. */
  @Transactional(readOnly = true)
  public boolean isCheck(UUID eventId, UUID taskId) {
    return tasks.findCheck(eventId, taskId).isPresent();
  }

  /** A member of the task's team accepts it (D6); the report does not change. */
  @Transactional
  public ReportTask accept(UUID eventId, String userId, UUID taskId) {
    return change(eventId, userId, taskId, EventAccess::isResponder, (task, now) -> task.accept(userId, now));
  }

  /** The member who accepted the check answers it, for the report's reviewers (D7, D8). */
  @Transactional
  public ReportTask answer(UUID eventId, String userId, UUID taskId, boolean found) {
    return change(eventId, userId, taskId, access -> access.has(Permission.REPORTS_RESPOND),
        (task, now) -> task.answer(userId, found, now));
  }

  /**
   * One change of a check, with its report locked, as a reviewer's decision locks it, and the task read again under
   * the lock (D10). 403 when the caller's teams do not allow it; 404 for a task of none of their checking teams.
   */
  private ReportTask change(UUID eventId, String userId, UUID taskId, Predicate<EventAccess> allowed,
      BiFunction<ReportTask, Instant, ReportTask> action) {
    var access = Members.accessToWrite(copies, audit, clock, eventId, userId);
    // Read again under the membership's lock: a disable that held it has ended this member's checks already (D9)
    if (accounts.find(userId).filter(AccountStatus.Disabled::equals).isPresent()) {
      throw new ForbiddenException();
    }
    if (!allowed.test(access)) {
      audit.refused(userId, eventId, clock.instant(), Refusal.MISSING_PERMISSION);
      throw new ForbiddenException();
    }
    var listed = tasks.findCheck(eventId, taskId).filter(t -> access.checkingTeamIds().contains(t.teamId()))
        .orElseThrow(() -> {
          audit.refused(userId, eventId, clock.instant(), Refusal.NOT_VISIBLE);
          return new NotFoundException();
        });
    reports.findReportForUpdate(eventId, listed.report().id()).orElseThrow(NotFoundException::new);
    var task = tasks.findCheck(eventId, taskId).orElseThrow(NotFoundException::new);
    var changed = action.apply(task, clock.instant());
    if (changed == task) {
      return task;
    }
    if (!tasks.save(changed, task.status())) {
      // A team, member or account change cancels without the report's lock (D10)
      throw new RequestConflictException("The task is no longer open");
    }
    log.info("Check {} of report {}: {} -> {}, found {}", taskId, task.report().id(), task.status(), changed.status(),
        changed.found());
    return changed;
  }

  /**
   * The last check of each of these reports whose type the caller reviews now, by report (D8): no other caller, the
   * reporter included, learns that a report was sent. Empty for who is no longer a member.
   */
  @Transactional(readOnly = true)
  public Map<UUID, ReportTask> checks(UUID eventId, String userId, List<CommunityReport> shown) {
    var membership = copies.membership(eventId, userId).orElse(null);
    var teams = membership == null ? List.<Team>of()
        : copies.teams(eventId, membership.teamIds());
    var types = EventAccess.of(membership, teams).map(EventAccess::reviewedTypes).orElse(Set.of());
    return tasks.latestChecks(eventId,
        shown.stream().filter(r -> types.contains(r.type())).map(CommunityReport::id).toList());
  }
}
