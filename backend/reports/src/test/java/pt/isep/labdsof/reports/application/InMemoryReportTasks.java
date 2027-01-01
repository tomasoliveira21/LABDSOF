package pt.isep.labdsof.reports.application;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import pt.isep.labdsof.reports.domain.ReportStatus;
import pt.isep.labdsof.reports.domain.ReportTask;
import pt.isep.labdsof.reports.domain.ReportTask.Purpose;

/** Test double of {@link ReportTasks}, with the rules of the JDBC adapter; the reports are those of the ports. */
class InMemoryReportTasks implements ReportTasks {

  final InMemoryPorts ports;

  /** In the order dispatched. */
  final List<ReportTask> tasks = new ArrayList<>();
  final Map<UUID, String> dispatchedBy = new HashMap<>();

  InMemoryReportTasks(InMemoryPorts ports) {
    this.ports = ports;
  }

  /** The task with its report as it is now, as the adapter's join reads it. */
  private ReportTask current(ReportTask t) {
    var report = ports.reports.stream().filter(r -> r.id().equals(t.report().id())).findFirst().orElseThrow();
    return new ReportTask(t.id(), t.purpose(), t.teamId(), t.status(), t.acceptedBy(), t.found(), t.dispatchedAt(), t.updatedAt(),
        report);
  }

  private List<ReportTask> of(UUID eventId, Predicate<ReportTask> filter) {
    return tasks.stream().map(this::current).filter(t -> t.report().eventId().equals(eventId)).filter(filter).toList();
  }

  @Override
  public void dispatch(ReportTask task, String by) {
    if (tasks.stream().anyMatch(t -> t.isLive() && t.report().id().equals(task.report().id()))) {
      throw new IllegalStateException("one live task per report");
    }
    tasks.add(task);
    dispatchedBy.put(task.id(), by);
  }

  @Override
  public Optional<ReportTask> findTask(UUID eventId, UUID taskId) {
    return of(eventId, t -> t.id().equals(taskId)).stream().findFirst();
  }

  @Override
  public List<ReportTask> liveTasks(UUID eventId, Collection<UUID> teamIds, Instant now) {
    return of(eventId, t -> t.isLive() && teamIds.contains(t.teamId()) && neededAt(t, now));
  }

  private static boolean needed(ReportTask t) {
    return t.report().status() == (t.purpose() == Purpose.Verify ? ReportStatus.Pending : ReportStatus.Confirmed)
        || fixGoesOn(t);
  }

  private static boolean fixGoesOn(ReportTask t) {
    var status = t.report().status();
    return t.purpose() == Purpose.Fix && t.status() == ReportTask.Status.Accepted && !t.report().isAnonymised()
        && (status == ReportStatus.Confirmed || status == ReportStatus.Expired);
  }

  private static boolean neededAt(ReportTask t, Instant now) {
    var r = t.report();
    return needed(t) && (r.expiresAt() == null || r.expiresAt().isAfter(now) || fixGoesOn(t));
  }

  @Override
  public List<ReportTask> latestTasks(UUID eventId, Collection<UUID> reportIds) {
    var latest = new HashMap<List<Object>, ReportTask>();
    of(eventId, t -> reportIds.contains(t.report().id()))
        .forEach(t -> latest.put(List.of(t.report().id(), t.purpose()), t));
    return List.copyOf(latest.values());
  }

  @Override
  public boolean save(ReportTask changed, ReportTask.Status from) {
    for (var i = 0; i < tasks.size(); i++) {
      if (tasks.get(i).id().equals(changed.id()) && tasks.get(i).status() == from) {
        tasks.set(i, changed);
        return true;
      }
    }
    return false;
  }

  @Override
  public int cancelOfReport(UUID eventId, UUID reportId, Instant at) {
    return cancel(t -> t.report().eventId().equals(eventId) && t.report().id().equals(reportId), at);
  }

  @Override
  public int cancelOfTeam(UUID eventId, UUID teamId, Instant at) {
    return cancel(t -> t.report().eventId().equals(eventId) && t.teamId().equals(teamId), at);
  }

  @Override
  public int cancelAcceptedOutside(UUID eventId, String userId, Collection<UUID> teamIds, Instant at) {
    return cancel(t -> t.report().eventId().equals(eventId) && userId.equals(t.acceptedBy())
        && !teamIds.contains(t.teamId()), at);
  }

  @Override
  public int cancelAcceptedBy(String userId, Instant at) {
    return cancel(t -> userId.equals(t.acceptedBy()), at);
  }

  @Override
  public int cancelOfEndedReports(Instant at) {
    return cancel(t -> !needed(current(t)), at);
  }

  private int cancel(Predicate<ReportTask> which, Instant at) {
    var cancelled = 0;
    for (var i = 0; i < tasks.size(); i++) {
      var t = tasks.get(i);
      if (t.isLive() && which.test(t)) {
        tasks.set(i, new ReportTask(t.id(), t.purpose(), t.teamId(), ReportTask.Status.Cancelled, t.acceptedBy(), null,
            t.dispatchedAt(), at, t.report()));
        cancelled++;
      }
    }
    return cancelled;
  }
}
