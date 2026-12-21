package pt.isep.labdsof.reports.application;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import pt.isep.labdsof.reports.domain.AccountStatus;
import pt.isep.labdsof.reports.domain.AccountStatusChange;
import pt.isep.labdsof.reports.domain.Actor;
import pt.isep.labdsof.reports.domain.FieldTask;
import pt.isep.labdsof.reports.domain.HelpRequest;
import pt.isep.labdsof.reports.domain.HelpRequestChange;
import pt.isep.labdsof.reports.domain.HelpRequestStatus;
import pt.isep.labdsof.reports.domain.HistoryEntry;
import pt.isep.labdsof.reports.domain.CommunityReport;
import pt.isep.labdsof.reports.domain.EventState;
import pt.isep.labdsof.reports.domain.Membership;
import pt.isep.labdsof.reports.domain.ReportStatus;
import pt.isep.labdsof.reports.domain.ReportType;
import pt.isep.labdsof.reports.domain.Team;
import pt.isep.labdsof.reports.domain.TriageSuggestion;

/** Test doubles of the ports, with the same rules as the JDBC adapters (checked by the *IT tests). */
class InMemoryPorts implements HelpRequests, FieldTasks, LocalCopies, Outbox, ProcessedMessages, CommunityReports,
    AccountStatuses {

  final Map<UUID, HelpRequest> requests = new HashMap<>();
  final Map<String, Membership> memberships = new HashMap<>();
  final Map<UUID, Team> teams = new HashMap<>();
  final Map<String, AccountStatusChange> accountStatuses = new HashMap<>();
  final Map<String, Long> deletedAccounts = new HashMap<>();
  final List<OutgoingEvent> outbox = new ArrayList<>();
  final Set<UUID> processed = new HashSet<>();
  final List<Decision> decisions = new ArrayList<>();
  final List<Task> tasks = new ArrayList<>();

  /** One field task, in the order dispatched (US-29 D4); {@code at} is its last change. */
  record Task(UUID id, UUID eventId, UUID requestId, UUID teamId, String status, String acceptedBy,
      Instant dispatchedAt, Instant at) {

    /** A task nobody accepted, last changed when dispatched or ended at {@code at}. */
    Task(UUID id, UUID eventId, UUID requestId, UUID teamId, String status, Instant at) {
      this(id, eventId, requestId, teamId, status, null, at, at);
    }
  }

  /** One member decision saved through {@link #saveDecision}. */
  record Decision(UUID requestId, Actor actor, Instant changedAt, List<HelpRequestChange> changes) {}

  @Override
  public boolean insertIfNew(HelpRequest request) {
    if (findByClientRequestId(request.eventId(), request.requesterId(), request.clientRequestId())
        .isPresent()) {
      return false;
    }
    requests.put(request.id(), request);
    return true;
  }

  @Override
  public Optional<HelpRequest> find(UUID eventId, UUID requestId) {
    return Optional.ofNullable(requests.get(requestId)).filter(r -> r.eventId().equals(eventId));
  }

  /** The account locks and counts, in order (spec US-23 D5). */
  final List<String> calls = new ArrayList<>();

  /** Runs when an account is locked, as another transaction ending while this one waits. */
  Runnable onLock = () -> { };

  @Override
  public void lockRequester(String requesterId) {
    calls.add("lock " + requesterId);
    onLock.run();
  }

  @Override
  public List<Instant> submittedSince(String requesterId, Instant from) {
    calls.add("count " + requesterId + " after " + from);
    return requests.values().stream().filter(r -> r.requesterId().equals(requesterId))
        .map(HelpRequest::submittedAt).filter(t -> t.isAfter(from)).toList();
  }

  @Override
  public Optional<HelpRequest> findByClientRequestId(UUID eventId, String requesterId, UUID clientId) {
    return requests.values().stream().filter(r -> r.eventId().equals(eventId)
        && r.requesterId().equals(requesterId) && r.clientRequestId().equals(clientId)).findFirst();
  }

  @Override
  public List<HelpRequest> open(UUID eventId) {
    return inArrivalOrder(eventId, r -> r.status() != HelpRequestStatus.Closed);
  }

  @Override
  public List<HelpRequest> ofRequester(UUID eventId, String requesterId) {
    return inArrivalOrder(eventId, r -> r.requesterId().equals(requesterId));
  }

  @Override
  public List<HelpRequest> candidatesSince(UUID eventId, Instant since) {
    var submittedAfter = since.minus(TriageSuggestion.TRIAGE_DEADLINE);
    return inArrivalOrder(eventId,
        r -> r.updatedAt().isAfter(since) || r.submittedAt().isAfter(submittedAfter));
  }

  @Override
  public boolean saveTriage(HelpRequest triaged) {
    var current = requests.get(triaged.id());
    if (current == null || !current.eventId().equals(triaged.eventId()) || !current.awaitsModel()) {
      return false;
    }
    requests.put(triaged.id(), current.withTriage(triaged.triage(), triaged.updatedAt()));
    return true;
  }

  @Override
  public Optional<HelpRequest> findForUpdate(UUID eventId, UUID requestId) {
    return find(eventId, requestId);
  }

  @Override
  public void saveDecision(HelpRequest decided, Actor actor, List<HelpRequestChange> changes) {
    var current = find(decided.eventId(), decided.id()).orElseThrow();
    if (current.version() + 1 != decided.version()) {
      throw new IllegalStateException("lost update");
    }
    requests.put(decided.id(), decided);
    decisions.add(new Decision(decided.id(), actor, decided.updatedAt(), changes));
  }

  @Override
  public List<HistoryEntry> history(UUID eventId, UUID requestId) {
    return find(eventId, requestId).stream().flatMap(r -> decisions.stream().filter(d -> d.requestId().equals(r.id())))
        .flatMap(d -> d.changes().stream().map(c -> new HistoryEntry(c.field(), c.oldValue(), c.newValue(),
            d.actor().userId(), d.actor().name(), d.changedAt())))
        .toList();
  }

  @Override
  public List<UUID> routedTo(UUID eventId, UUID teamId) {
    return inArrivalOrder(eventId, r -> teamId.equals(r.routedTeamId())).stream().map(HelpRequest::id).toList();
  }

  @Override
  public void dispatch(UUID taskId, UUID eventId, UUID requestId, UUID teamId, Instant at) {
    if (tasks.stream().anyMatch(t -> t.requestId().equals(requestId) && live(t))) {
      throw new IllegalStateException("one live task per request");
    }
    tasks.add(new Task(taskId, eventId, requestId, teamId, "Open", at));
  }

  @Override
  public void cancelLive(UUID eventId, UUID requestId, Instant at) {
    tasks.replaceAll(t -> t.eventId().equals(eventId) && t.requestId().equals(requestId) && live(t)
        ? new Task(t.id(), t.eventId(), t.requestId(), t.teamId(), "Cancelled", t.acceptedBy(), t.dispatchedAt(), at)
        : t);
  }

  /** In the order dispatched; an Open task's last change is its dispatch (US-31 D2). */
  @Override
  public List<FieldTask> live(UUID eventId, Collection<UUID> teamIds) {
    return tasks.stream().filter(t -> t.eventId().equals(eventId) && teamIds.contains(t.teamId()) && live(t))
        .map(this::fieldTask).toList();
  }

  @Override
  public Optional<FieldTask> findTask(UUID eventId, UUID taskId) {
    return tasks.stream().filter(t -> t.eventId().equals(eventId) && t.id().equals(taskId)).findFirst()
        .map(this::fieldTask);
  }

  /** As the adapter: only an Open task, so an acceptance is never overwritten (US-32 D4). */
  @Override
  public void accept(UUID eventId, UUID taskId, String userId, Instant at) {
    var task = tasks.stream().filter(t -> t.eventId().equals(eventId) && t.id().equals(taskId)).findFirst()
        .filter(t -> t.status().equals("Open")).orElseThrow(() -> new IllegalStateException("task not open"));
    tasks.set(tasks.indexOf(task), new Task(task.id(), eventId, task.requestId(), task.teamId(), "Accepted", userId,
        task.dispatchedAt(), at));
  }

  /** As the adapter: only a task Accepted by that member (US-33 D4). */
  @Override
  public void resolve(UUID eventId, UUID taskId, String userId, Instant at) {
    var task = tasks.stream().filter(t -> t.eventId().equals(eventId) && t.id().equals(taskId)).findFirst()
        .filter(t -> t.status().equals("Accepted") && userId.equals(t.acceptedBy()))
        .orElseThrow(() -> new IllegalStateException("task not accepted by " + userId));
    tasks.set(tasks.indexOf(task), new Task(task.id(), eventId, task.requestId(), task.teamId(), "Resolved", userId,
        task.dispatchedAt(), at));
  }

  private FieldTask fieldTask(Task t) {
    return new FieldTask(t.id(), t.teamId(), FieldTask.Status.valueOf(t.status()), t.acceptedBy(), t.dispatchedAt(),
        t.at(), requests.get(t.requestId()));
  }

  private static boolean live(Task task) {
    return task.status().equals("Open") || task.status().equals("Accepted");
  }

  private List<HelpRequest> inArrivalOrder(UUID eventId, Predicate<HelpRequest> filter) {
    return requests.values().stream().filter(r -> r.eventId().equals(eventId)).filter(filter)
        .sorted(Comparator.comparing(HelpRequest::submittedAt).thenComparing(HelpRequest::id)).toList();
  }

  @Override
  public Optional<Membership> membership(UUID eventId, String userId) {
    return Optional.ofNullable(memberships.get(eventId + "/" + userId));
  }

  @Override
  public List<Team> teams(UUID eventId, Collection<UUID> teamIds) {
    return teams.values().stream()
        .filter(t -> t.eventId().equals(eventId) && teamIds.contains(t.teamId())).toList();
  }

  @Override
  public Optional<Team> teamForShare(UUID eventId, UUID teamId) {
    return Optional.ofNullable(teams.get(teamId)).filter(t -> t.eventId().equals(eventId));
  }

  /** When the copy of each event's teams last changed; the tests set it. */
  final Map<UUID, Instant> teamsChangedAt = new HashMap<>();

  @Override
  public boolean teamsChangedSince(UUID eventId, Instant since) {
    var at = teamsChangedAt.get(eventId);
    return at != null && at.isAfter(since);
  }

  @Override
  public List<Team> teams(UUID eventId) {
    return teams.values().stream().filter(t -> t.eventId().equals(eventId)).toList();
  }

  @Override
  public boolean upsertIfNewer(Membership membership) {
    var key = membership.eventId() + "/" + membership.userId();
    var current = memberships.get(key);
    if (current != null && current.version() >= membership.version()) {
      return false;
    }
    memberships.put(key, membership);
    return true;
  }

  @Override
  public boolean upsertIfNewer(Team team) {
    var current = teams.get(team.teamId());
    if (current != null && current.version() >= team.version()) {
      return false;
    }
    teams.put(team.teamId(), team);
    return true;
  }

  @Override
  public void add(OutgoingEvent event) {
    outbox.add(event);
  }

  @Override
  public Optional<AccountStatus> find(String userId) {
    if (deletedAccounts.containsKey(userId)) {
      return Optional.of(AccountStatus.Deleted);
    }
    return Optional.ofNullable(accountStatuses.get(userId)).map(AccountStatusChange::status);
  }

  @Override
  public boolean upsertIfNewer(AccountStatusChange change, Instant at) {
    var current = accountStatuses.get(change.userId());
    if (deletedAccounts.containsKey(change.userId()) || current != null && current.version() >= change.version()) {
      return false;
    }
    accountStatuses.put(change.userId(), change);
    return true;
  }

  @Override
  public void markDeleted(String userId, long version, Instant deletedAt) {
    var stored = accountStatuses.get(userId);
    var kept = stored == null ? version : Math.max(stored.version(), version);
    deletedAccounts.merge(userId, kept, Math::max);
  }

  @Override
  public boolean markProcessed(UUID messageId) {
    return processed.add(messageId);
  }

  final Map<UUID, EventState> events = new HashMap<>();

  @Override
  public Optional<EventState> event(UUID eventId) {
    return Optional.ofNullable(events.get(eventId));
  }

  @Override
  public boolean upsertIfNewer(EventState event) {
    var current = events.get(event.eventId());
    if (current != null && current.version() >= event.version()) {
      return false;
    }
    events.put(event.eventId(), event);
    return true;
  }

  /** The community reports, in the order saved. */
  final List<CommunityReport> reports = new ArrayList<>();

  /** Runs once, before the next insert: a concurrent submit committing first (spec US-47 D7). */
  Runnable beforeInsert = () -> { };

  @Override
  public boolean insertIfNew(CommunityReport report) {
    var race = beforeInsert;
    beforeInsert = () -> { };
    race.run();
    if (findReport(report.eventId(), report.reporterId(), report.clientRequestId()).isPresent()) {
      return false;
    }
    reports.add(report);
    return true;
  }

  @Override
  public void lockReporter(UUID eventId, String reporterId) {
    calls.add("lock report " + reporterId + " " + eventId);
  }

  @Override
  public List<Instant> reportedSince(UUID eventId, String reporterId, Instant from) {
    calls.add("count reports " + reporterId + " " + eventId + " after " + from);
    return reports.stream().filter(r -> r.eventId().equals(eventId) && r.reporterId().equals(reporterId))
        .map(CommunityReport::submittedAt).filter(t -> t.isAfter(from)).toList();
  }

  @Override
  public Optional<CommunityReport> findReport(UUID eventId, String reporterId, UUID clientRequestId) {
    return reports.stream().filter(r -> r.eventId().equals(eventId) && r.reporterId().equals(reporterId)
        && r.clientRequestId().equals(clientRequestId)).findFirst();
  }

  /** One decision saved through {@link #saveReview}. */
  record Review(UUID reportId, Actor reviewer, Instant at, ReportStatus from, ReportStatus to) {}

  final List<Review> reviews = new ArrayList<>();

  @Override
  public Optional<CommunityReport> findReportForUpdate(UUID eventId, UUID reportId) {
    return reports.stream().filter(r -> r.eventId().equals(eventId) && r.id().equals(reportId)).findFirst();
  }

  @Override
  public void saveReview(CommunityReport decided, ReportStatus from, Actor reviewer) {
    var current = findReportForUpdate(decided.eventId(), decided.id()).orElseThrow();
    if (current.version() + 1 != decided.version()) {
      throw new IllegalStateException("lost update");
    }
    reports.set(reports.indexOf(current), decided);
    reviews.add(new Review(decided.id(), reviewer, decided.updatedAt(), from, decided.status()));
  }

  @Override
  public List<CommunityReport> visible(UUID eventId, String userId, Set<ReportType> types, Instant since,
      Instant now) {
    return reports.stream().filter(r -> r.eventId().equals(eventId))
        .filter(r -> r.reporterId().equals(userId) || types.contains(r.type())
            && (r.status() == ReportStatus.Pending ? r.expiresAt() == null || r.expiresAt().isAfter(now)
                : since != null && r.updatedAt().isAfter(since)))
        .sorted(Comparator.comparing(CommunityReport::submittedAt).thenComparing(r -> r.id().toString())).toList();
  }
}
