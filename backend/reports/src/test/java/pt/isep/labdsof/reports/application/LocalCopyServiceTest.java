package pt.isep.labdsof.reports.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.LoggerFactory;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import pt.isep.labdsof.reports.application.LocalCopyService.Outcome;
import pt.isep.labdsof.reports.domain.AccountDeletion;
import pt.isep.labdsof.reports.domain.AccountStatus;
import pt.isep.labdsof.reports.domain.AccountStatusChange;
import pt.isep.labdsof.reports.domain.CommunityReport;
import pt.isep.labdsof.reports.domain.EventState;
import pt.isep.labdsof.reports.domain.FieldTask;
import pt.isep.labdsof.reports.domain.Membership;
import pt.isep.labdsof.reports.domain.Membership.Role;
import pt.isep.labdsof.reports.domain.Membership.Status;
import pt.isep.labdsof.reports.domain.HelpRequest;
import pt.isep.labdsof.reports.domain.HelpRequestStatus;
import pt.isep.labdsof.reports.domain.Location;
import pt.isep.labdsof.reports.domain.Permission;
import pt.isep.labdsof.reports.domain.ReportTask;
import pt.isep.labdsof.reports.domain.ReportTask.Purpose;
import pt.isep.labdsof.reports.domain.ReportType;
import pt.isep.labdsof.reports.domain.Team;
import pt.isep.labdsof.reports.domain.Team.TeamPermission;

class LocalCopyServiceTest {

  static final UUID EVENT = UUID.randomUUID();
  static final UUID TEAM = UUID.randomUUID();
  static final Instant NOW = Instant.parse("2027-05-08T23:14:05Z");

  final InMemoryPorts ports = new InMemoryPorts();
  final InMemoryReportTasks checks = new InMemoryReportTasks(ports);
  final LocalCopyService service = new LocalCopyService(ports, ports, ports, ports, checks, ports,
      Clock.fixed(NOW, ZoneOffset.UTC));

  static Membership membership(Role role, long version) {
    return new Membership(EVENT, "ana", role, Status.Active, Set.of(), version);
  }

  static Team team(String name, long version) {
    return new Team(TEAM, EVENT, name, List.of(), Set.of(), false, version);
  }

  @Test
  @DisplayName("194 AC-3 a MembershipChanged is applied, a duplicate messageId is ignored")
  void membershipDuplicate() {
    var message = UUID.randomUUID();
    assertThat(service.apply(message, membership(Role.RegularUser, 1))).isEqualTo(Outcome.APPLIED);
    assertThat(service.apply(message, membership(Role.EventAdmin, 2))).isEqualTo(Outcome.DUPLICATE);
    assertThat(ports.membership(EVENT, "ana").orElseThrow().role()).isEqualTo(Role.RegularUser);
  }

  @Test
  @DisplayName("194 AC-3 an older or equal MembershipChanged version is ignored")
  void membershipStale() {
    service.apply(UUID.randomUUID(), membership(Role.EventAdmin, 2));
    assertThat(service.apply(UUID.randomUUID(), membership(Role.RegularUser, 1)))
        .isEqualTo(Outcome.STALE);
    assertThat(service.apply(UUID.randomUUID(), membership(Role.RegularUser, 2)))
        .isEqualTo(Outcome.STALE);
    assertThat(ports.membership(EVENT, "ana").orElseThrow().role()).isEqualTo(Role.EventAdmin);
  }

  @Test
  @DisplayName("194 AC-3 a TeamChanged is applied, a duplicate or older one is ignored")
  void teams() {
    var message = UUID.randomUUID();
    assertThat(service.apply(message, team("Nursing", 1))).isEqualTo(Outcome.APPLIED);
    assertThat(service.apply(message, team("Renamed", 2))).isEqualTo(Outcome.DUPLICATE);
    assertThat(service.apply(UUID.randomUUID(), team("Security", 3))).isEqualTo(Outcome.APPLIED);
    assertThat(service.apply(UUID.randomUUID(), team("Old", 2))).isEqualTo(Outcome.STALE);
    assertThat(ports.teams(EVENT, Set.of(TEAM))).singleElement()
        .extracting(Team::name).isEqualTo("Security");
  }

  /** A request of the event routed to {@code teamId}, in {@code status}, with its live task when it has one. */
  HelpRequest routed(UUID teamId, HelpRequestStatus status) {
    var r = HelpRequest.submit(UUID.randomUUID(), EVENT, "ana", UUID.randomUUID(), "help", new Location(1, 0.5, 0.5),
        NOW.minusSeconds(60));
    var request = new HelpRequest(r.id(), EVENT, r.requesterId(), r.clientRequestId(), r.description(),
        r.location(), null, null, status, null, teamId, r.triage(), r.submittedAt(), r.updatedAt(), 3);
    ports.requests.put(request.id(), request);
    var live = status == HelpRequestStatus.Submitted || status == HelpRequestStatus.Seen ? "Open"
        : status == HelpRequestStatus.OnTheWay ? "Accepted" : "Resolved";
    ports.tasks.add(new InMemoryPorts.Task(UUID.randomUUID(), EVENT, request.id(), teamId, live, r.submittedAt()));
    return request;
  }

  @Test
  @DisplayName("US-29 AC-2 a request routed elsewhere after it was listed keeps its team and its task")
  void routedElsewhereMeanwhile() {
    // The listing is read before each request is locked: a route in between moves the request to another team
    var listsEveryRequest = new InMemoryPorts() {
      @Override
      public List<UUID> routedTo(UUID eventId, UUID teamId) {
        return requests.keySet().stream().toList();
      }
    };
    var racing = new LocalCopyService(listsEveryRequest, listsEveryRequest, listsEveryRequest, listsEveryRequest,
        new InMemoryReportTasks(listsEveryRequest), listsEveryRequest, Clock.fixed(NOW, ZoneOffset.UTC));
    var other = UUID.randomUUID();
    var r = HelpRequest.submit(UUID.randomUUID(), EVENT, "ana", UUID.randomUUID(), "help", new Location(1, 0.5, 0.5),
        NOW.minusSeconds(60));
    var moved = new HelpRequest(r.id(), EVENT, r.requesterId(), r.clientRequestId(), r.description(), r.location(),
        null, null, HelpRequestStatus.Seen, null, other, r.triage(), r.submittedAt(), r.updatedAt(), 2);
    listsEveryRequest.requests.put(moved.id(), moved);
    listsEveryRequest.tasks.add(new InMemoryPorts.Task(UUID.randomUUID(), EVENT, moved.id(), other, "Open", NOW));
    racing.apply(UUID.randomUUID(), team("Nursing", 1));

    racing.apply(UUID.randomUUID(), new Team(TEAM, EVENT, "Nursing", List.of(), Set.of(), true, 2));

    assertThat(listsEveryRequest.requests).containsEntry(moved.id(), moved);
    assertThat(listsEveryRequest.tasks).singleElement().extracting(InMemoryPorts.Task::status).isEqualTo("Open");
  }

  @Test
  @DisplayName("US-29 AC-2 a deleted team's requests go back to the queue and its tasks are cancelled")
  void deletedTeam() {
    service.apply(UUID.randomUUID(), team("Nursing", 1));
    var other = UUID.randomUUID();
    var submitted = routed(TEAM, HelpRequestStatus.Submitted);
    var seen = routed(TEAM, HelpRequestStatus.Seen);
    var onTheWay = routed(TEAM, HelpRequestStatus.OnTheWay);
    var resolved = routed(TEAM, HelpRequestStatus.Resolved);
    var elsewhere = routed(other, HelpRequestStatus.Seen);
    // A finished request whose task is still live (out of step, G8 review): the request stays, the task is cancelled
    var closed = routed(TEAM, HelpRequestStatus.Closed);
    ports.tasks.replaceAll(t -> t.requestId().equals(closed.id())
        ? new InMemoryPorts.Task(t.id(), EVENT, t.requestId(), TEAM, "Accepted", t.at()) : t);
    var deleted = new Team(TEAM, EVENT, "Nursing", List.of(), Set.of(), true, 2);

    var message = UUID.randomUUID();
    assertThat(service.apply(message, deleted)).isEqualTo(Outcome.APPLIED);

    for (var request : List.of(submitted, seen, onTheWay)) {
      var returned = ports.requests.get(request.id());
      assertThat(returned.routedTeamId()).isNull();
      assertThat(returned.status())
          .isEqualTo(request.status() == HelpRequestStatus.OnTheWay ? HelpRequestStatus.Seen : request.status());
      assertThat(returned.version()).isEqualTo(4);
      assertThat(returned.updatedAt()).isEqualTo(NOW);
    }
    assertThat(ports.requests).containsEntry(resolved.id(), resolved).containsEntry(elsewhere.id(), elsewhere);
    assertThat(ports.tasks).extracting(InMemoryPorts.Task::requestId, InMemoryPorts.Task::status)
        .containsExactlyInAnyOrder(org.assertj.core.groups.Tuple.tuple(submitted.id(), "Cancelled"),
            org.assertj.core.groups.Tuple.tuple(seen.id(), "Cancelled"),
            org.assertj.core.groups.Tuple.tuple(onTheWay.id(), "Cancelled"),
            org.assertj.core.groups.Tuple.tuple(resolved.id(), "Resolved"),
            org.assertj.core.groups.Tuple.tuple(elsewhere.id(), "Open"),
            org.assertj.core.groups.Tuple.tuple(closed.id(), "Cancelled"));
    assertThat(ports.requests).containsEntry(closed.id(), closed);
    // A system change: no history entry (US-28 D6)
    assertThat(ports.decisions).allSatisfy(d -> assertThat(d.changes()).isEmpty());

    // A repeated or stale deletion changes nothing more
    var after = Map.copyOf(ports.requests);
    var tasks = List.copyOf(ports.tasks);
    assertThat(service.apply(message, deleted)).isEqualTo(Outcome.DUPLICATE);
    assertThat(service.apply(UUID.randomUUID(), new Team(TEAM, EVENT, "Nursing", List.of(), Set.of(), true, 1)))
        .isEqualTo(Outcome.STALE);
    var routedAgain = routed(TEAM, HelpRequestStatus.Seen);
    assertThat(service.apply(UUID.randomUUID(), new Team(TEAM, EVENT, "Nursing", List.of(), Set.of(), true, 2)))
        .isEqualTo(Outcome.STALE);
    assertThat(ports.requests).containsEntry(routedAgain.id(), routedAgain).containsAllEntriesOf(after);
    assertThat(ports.tasks).containsAll(tasks);
    // A team that is not deleted and still responds keeps its requests (one that stops responding: US-31 G8 review)
    assertThat(service.apply(UUID.randomUUID(), responding("Nursing", 3, Permission.HELP_REQUESTS_RESPOND)))
        .isEqualTo(Outcome.APPLIED);
    assertThat(ports.requests).containsEntry(routedAgain.id(), routedAgain);
  }

  static Team responding(String name, long version, Permission... permissions) {
    return new Team(TEAM, EVENT, name,
        java.util.Arrays.stream(permissions).map(p -> new Team.TeamPermission(p, Set.of())).toList(), Set.of(), false,
        version);
  }

  @Test
  @DisplayName("US-31 AC-2 a team that stops responding sends its requests back to the queue and its tasks are cancelled")
  void stoppedResponding() {
    service.apply(UUID.randomUUID(), responding("Nursing", 1, Permission.HELP_REQUESTS_RESPOND));
    var seen = routed(TEAM, HelpRequestStatus.Seen);
    var onTheWay = routed(TEAM, HelpRequestStatus.OnTheWay);

    // A change that keeps the permission leaves the team's requests and tasks as they are
    assertThat(service.apply(UUID.randomUUID(), responding("Nurses", 2, Permission.HELP_REQUESTS_RESPOND)))
        .isEqualTo(Outcome.APPLIED);
    assertThat(ports.requests).containsEntry(seen.id(), seen);
    assertThat(ports.tasks).extracting(InMemoryPorts.Task::status).containsExactly("Open", "Accepted");

    assertThat(service.apply(UUID.randomUUID(), responding("Nurses", 3, Permission.HELP_REQUESTS_TRIAGE)))
        .isEqualTo(Outcome.APPLIED);

    for (var request : List.of(seen, onTheWay)) {
      var returned = ports.requests.get(request.id());
      assertThat(returned.routedTeamId()).isNull();
      assertThat(returned.status()).isEqualTo(HelpRequestStatus.Seen);
      assertThat(returned.updatedAt()).isEqualTo(NOW);
    }
    assertThat(ports.tasks).extracting(InMemoryPorts.Task::status).containsExactly("Cancelled", "Cancelled");
    assertThat(ports.decisions).allSatisfy(d -> assertThat(d.changes()).isEmpty());
  }

  @Test
  @DisplayName("US-47 AC-1 EventChanged keeps the newest status, once per message")
  void eventStatus() {
    var message = UUID.randomUUID();
    assertThat(service.apply(message, new EventState(EVENT, EventState.Status.Draft, 1))).isEqualTo(Outcome.APPLIED);
    assertThat(service.apply(message, new EventState(EVENT, EventState.Status.Published, 2)))
        .isEqualTo(Outcome.DUPLICATE);
    assertThat(ports.event(EVENT).orElseThrow().status()).isEqualTo(EventState.Status.Draft);
    assertThat(service.apply(UUID.randomUUID(), new EventState(EVENT, EventState.Status.Published, 2)))
        .isEqualTo(Outcome.APPLIED);
    assertThat(service.apply(UUID.randomUUID(), new EventState(EVENT, EventState.Status.Closed, 2)))
        .isEqualTo(Outcome.STALE);
    assertThat(service.apply(UUID.randomUUID(), new EventState(EVENT, EventState.Status.Draft, 1)))
        .isEqualTo(Outcome.STALE);
    assertThat(ports.event(EVENT).orElseThrow()).isEqualTo(new EventState(EVENT, EventState.Status.Published, 2));
    assertThat(ports.event(UUID.randomUUID())).isEmpty();
    assertThatThrownBy(() -> new EventState(EVENT, EventState.Status.Draft, 0))
        .isInstanceOf(IllegalArgumentException.class);
  }

  static final UUID OTHER = UUID.randomUUID();

  /** A request on the way: routed to {@code teamId}, its task accepted by {@code member}. */
  HelpRequest accepted(UUID teamId, String member) {
    var request = routed(teamId, HelpRequestStatus.OnTheWay);
    ports.tasks.replaceAll(t -> t.requestId().equals(request.id())
        ? new InMemoryPorts.Task(t.id(), EVENT, t.requestId(), teamId, "Accepted", member, t.dispatchedAt(), t.at())
        : t);
    return request;
  }

  Membership ana(Status status, long version, UUID... teams) {
    return new Membership(EVENT, "ana", Role.RegularUser, status, Set.of(teams), version);
  }

  String taskStatus(HelpRequest request) {
    return ports.tasks.stream().filter(t -> t.requestId().equals(request.id())).reduce((a, b) -> b).orElseThrow()
        .status();
  }

  /** Back in the control room's queue: Seen, no team, one version later, at NOW (spec 278 D1). */
  void assertHandedBack(HelpRequest before) {
    var after = ports.requests.get(before.id());
    assertThat(after.status()).isEqualTo(HelpRequestStatus.Seen);
    assertThat(after.routedTeamId()).isNull();
    assertThat(after.version()).isEqualTo(before.version() + 1);
    assertThat(after.updatedAt()).isEqualTo(NOW);
    assertThat(taskStatus(before)).isEqualTo("Cancelled");
  }

  @Test
  @DisplayName("278 AC-1 a member taken out of the team hands back their accepted tasks")
  void leftTeam() {
    service.apply(UUID.randomUUID(), ana(Status.Active, 1, TEAM, OTHER));
    var mine = accepted(TEAM, "ana");
    var teammates = accepted(TEAM, "bea");
    var otherTeam = accepted(OTHER, "ana");
    var open = routed(TEAM, HelpRequestStatus.Seen);

    assertThat(service.apply(UUID.randomUUID(), ana(Status.Active, 2, OTHER))).isEqualTo(Outcome.APPLIED);

    assertHandedBack(mine);
    // A teammate's task, a task of a team the member keeps, and an Open task stay (D3, D4)
    assertThat(ports.requests).containsEntry(teammates.id(), teammates).containsEntry(otherTeam.id(), otherTeam)
        .containsEntry(open.id(), open);
    assertThat(List.of(taskStatus(teammates), taskStatus(otherTeam), taskStatus(open)))
        .containsExactly("Accepted", "Accepted", "Open");
    // A system change: no history entry (US-29 D6)
    assertThat(ports.decisions).singleElement().satisfies(d -> {
      assertThat(d.requestId()).isEqualTo(mine.id());
      assertThat(d.actor()).isNull();
      assertThat(d.changes()).isEmpty();
    });
  }

  @Test
  @DisplayName("278 AC-1 a member removed from the event hands back every accepted task")
  void removed() {
    service.apply(UUID.randomUUID(), ana(Status.Active, 1, TEAM, OTHER));
    var first = accepted(TEAM, "ana");
    var second = accepted(OTHER, "ana");

    // Removed: whatever teams the message still lists, the member has none in the event
    assertThat(service.apply(UUID.randomUUID(), ana(Status.Removed, 2, TEAM))).isEqualTo(Outcome.APPLIED);

    assertHandedBack(first);
    assertHandedBack(second);
  }

  @Test
  @DisplayName("278 AC-1 a duplicate, stale or unchanged membership hands back nothing")
  void nothingToHandBack() {
    var message = UUID.randomUUID();
    service.apply(message, ana(Status.Active, 2, TEAM));
    var mine = accepted(TEAM, "ana");

    assertThat(service.apply(UUID.randomUUID(), ana(Status.Active, 3, TEAM, OTHER))).isEqualTo(Outcome.APPLIED);
    assertThat(service.apply(message, ana(Status.Removed, 4))).isEqualTo(Outcome.DUPLICATE);
    assertThat(service.apply(UUID.randomUUID(), ana(Status.Removed, 1))).isEqualTo(Outcome.STALE);

    assertThat(ports.requests).containsEntry(mine.id(), mine);
    assertThat(taskStatus(mine)).isEqualTo("Accepted");
    assertThat(ports.decisions).isEmpty();
  }

  @Test
  @DisplayName("278 AC-1 a hand-back is stamped after it has waited for the request's lock")
  void stampedAfterTheLock() {
    var time = new AtomicReference<>(NOW);
    var waits = new InMemoryPorts() {
      @Override
      public Optional<HelpRequest> findForUpdate(UUID eventId, UUID requestId) {
        // Another transaction holds the request for 10 s, longer than the polls' overlap
        time.updateAndGet(t -> t.plusSeconds(10));
        return super.findForUpdate(eventId, requestId);
      }
    };
    var clock = new Clock() {
      @Override
      public ZoneId getZone() {
        return ZoneOffset.UTC;
      }

      @Override
      public Clock withZone(ZoneId zone) {
        return this;
      }

      @Override
      public Instant instant() {
        return time.get();
      }
    };
    var slow = new LocalCopyService(waits, waits, waits, waits, new InMemoryReportTasks(waits), waits, clock);
    var left = accepted(TEAM, "ana");
    waits.requests.putAll(ports.requests);
    waits.tasks.addAll(ports.tasks);

    slow.apply(UUID.randomUUID(), ana(Status.Active, 1));
    assertThat(waits.requests.get(left.id()).updatedAt()).isEqualTo(NOW.plusSeconds(10));

    // A deleted team's requests too (US-29 D6)
    var routed = routed(TEAM, HelpRequestStatus.Seen);
    waits.requests.put(routed.id(), routed);
    slow.apply(UUID.randomUUID(), new Team(TEAM, EVENT, "Nursing", List.of(), Set.of(), true, 1));
    assertThat(waits.requests.get(routed.id()).updatedAt()).isEqualTo(NOW.plusSeconds(20));
  }

  @Test
  @DisplayName("278 AC-1 a task that ended after it was listed is left alone")
  void endedMeanwhile() {
    // The listing is read before each request is locked: in between, the task was cancelled, the request routed back
    // to the same team and a teammate accepted its new task
    var request = accepted(TEAM, "bea");
    var stale = ports.tasks.getFirst();
    var listsStale = new InMemoryPorts() {
      @Override
      public List<FieldTask> acceptedBy(UUID eventId, String userId) {
        return List.of(new FieldTask(stale.id(), TEAM, FieldTask.Status.Accepted, "ana", stale.dispatchedAt(),
            stale.at(), request));
      }
    };
    listsStale.requests.putAll(ports.requests);
    listsStale.tasks.add(new InMemoryPorts.Task(stale.id(), EVENT, request.id(), TEAM, "Cancelled", "ana",
        stale.dispatchedAt(), stale.at()));
    listsStale.tasks.add(new InMemoryPorts.Task(UUID.randomUUID(), EVENT, request.id(), TEAM, "Accepted", "bea",
        NOW, NOW));
    var racing = new LocalCopyService(listsStale, listsStale, listsStale, listsStale, new InMemoryReportTasks(listsStale), listsStale,
        Clock.fixed(NOW, ZoneOffset.UTC));

    assertThat(racing.apply(UUID.randomUUID(), ana(Status.Removed, 1))).isEqualTo(Outcome.APPLIED);

    assertThat(listsStale.requests).containsEntry(request.id(), request);
    assertThat(listsStale.tasks).extracting(InMemoryPorts.Task::status).containsExactly("Cancelled", "Accepted");
    assertThat(listsStale.decisions).isEmpty();
  }

  @Test
  @DisplayName("US-05 D3 a UserStatusChanged is applied by version")
  void accountStatusByVersion() {
    var message = UUID.randomUUID();
    assertThat(service.apply(message, new AccountStatusChange("ana", AccountStatus.Disabled, 2)))
        .isEqualTo(Outcome.APPLIED);
    assertThat(service.apply(UUID.randomUUID(), new AccountStatusChange("ana", AccountStatus.Active, 1)))
        .isEqualTo(Outcome.STALE);
    assertThat(service.apply(UUID.randomUUID(), new AccountStatusChange("ana", AccountStatus.Active, 2)))
        .isEqualTo(Outcome.STALE);
    assertThat(service.apply(message, new AccountStatusChange("ana", AccountStatus.Active, 3)))
        .isEqualTo(Outcome.DUPLICATE);
    assertThat(ports.find("ana")).contains(AccountStatus.Disabled);
    assertThat(ports.find("rui")).isEmpty();
  }

  @Test
  @DisplayName("US-05 D3 Deleted never goes back")
  void deletedNeverGoesBack() {
    ports.markDeleted("ana", 4, NOW);

    assertThat(service.apply(UUID.randomUUID(), new AccountStatusChange("ana", AccountStatus.Active, 9)))
        .isEqualTo(Outcome.DELETED_ACCOUNT);
    assertThat(ports.find("ana")).contains(AccountStatus.Deleted);
  }

  @Test
  @DisplayName("US-05 AC-5 a MembershipChanged for a deleted user is dropped")
  void membershipOfDeletedUser() {
    ports.markDeleted("ana", 4, NOW);
    var message = UUID.randomUUID();

    assertThat(service.apply(message, membership(Role.RegularUser, 1))).isEqualTo(Outcome.DELETED_ACCOUNT);

    assertThat(ports.membership(EVENT, "ana")).isEmpty();
    assertThat(ports.processed).contains(message);
    // Another user's membership is not affected
    assertThat(service.apply(UUID.randomUUID(),
        new Membership(EVENT, "rui", Role.RegularUser, Status.Active, Set.of(), 1))).isEqualTo(Outcome.APPLIED);
  }

  /** The INFO lines of the service while {@code action} runs. */
  static List<String> logged(Runnable action) {
    var logger = (Logger) LoggerFactory.getLogger(LocalCopyService.class);
    var appender = new ListAppender<ILoggingEvent>();
    appender.start();
    logger.addAppender(appender);
    try {
      action.run();
      return appender.list.stream().filter(e -> e.getLevel() == Level.INFO).map(ILoggingEvent::getFormattedMessage)
          .toList();
    } finally {
      logger.detachAppender(appender);
      appender.stop();
    }
  }

  @Test
  @DisplayName("US-05 AC-8 a dropped late message and an applied status change write one INFO line, a stale one none")
  void infoLines() {
    var active = UUID.randomUUID();
    var disabled = UUID.randomUUID();
    var droppedStatus = UUID.randomUUID();
    var droppedMembership = UUID.randomUUID();

    var lines = logged(() -> {
      service.apply(active, new AccountStatusChange("rui", AccountStatus.Active, 2));
      service.apply(disabled, new AccountStatusChange("rui", AccountStatus.Disabled, 3));
      service.apply(UUID.randomUUID(), new AccountStatusChange("rui", AccountStatus.Active, 1)); // stale
      service.apply(active, new AccountStatusChange("rui", AccountStatus.Active, 4)); // duplicate
      service.apply(UUID.randomUUID(), new Membership(EVENT, "rui", Role.RegularUser, Status.Active, Set.of(), 1));
      ports.markDeleted("ana", 4, NOW);
      service.apply(droppedStatus, new AccountStatusChange("ana", AccountStatus.Active, 9));
      service.apply(droppedMembership, membership(Role.EventAdmin, 5));
    });

    // The message, the userId and the status or version, nothing personal (M-10); the listener adds the correlation id
    assertThat(lines).containsExactly(
        "Applied UserStatusChanged " + active + ": account rui is Active, version 2",
        "Applied UserStatusChanged " + disabled + ": account rui is Disabled, version 3",
        "Dropped UserStatusChanged " + droppedStatus + " of deleted account ana, version 9",
        "Dropped MembershipChanged " + droppedMembership + " of deleted account ana, version 5");
  }

  @Test
  @DisplayName("US-05 D7 an account status change needs a user, a status of Active or Disabled and a version")
  void accountStatusChangeIsChecked() {
    assertThatThrownBy(() -> new AccountStatusChange(null, AccountStatus.Active, 1))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new AccountStatusChange(" ", AccountStatus.Active, 1))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new AccountStatusChange("ana", AccountStatus.Deleted, 1))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new AccountStatusChange("ana", null, 1)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new AccountStatusChange("ana", AccountStatus.Active, 0))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new AccountDeletion(null, NOW, 1)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new AccountDeletion(" ", NOW, 1)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new AccountDeletion("ana", null, 1)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new AccountDeletion("ana", NOW, 0)).isInstanceOf(IllegalArgumentException.class);
    assertThat(new AccountDeletion("ana", NOW, 1).userId()).isEqualTo("ana");
  }

  /** A pending report of the event sent to {@code teamId}, accepted by {@code member} when there is one. */
  ReportTask check(UUID teamId, String member) {
    var report = CommunityReport.submit(UUID.randomUUID(), EVENT, "rita", UUID.randomUUID(), ReportType.Hazard,
        new Location(1, 0.5, 0.5), NOW.minusSeconds(60));
    ports.reports.add(report);
    var task = ReportTask.dispatch(UUID.randomUUID(), Purpose.Verify, teamId, report, NOW.minusSeconds(50));
    checks.dispatch(task, "sara");
    if (member != null) {
      checks.save(task.accept(member, NOW.minusSeconds(40)), ReportTask.Status.Open);
    }
    return task;
  }

  ReportTask.Status status(ReportTask task) {
    return checks.findTask(EVENT, task.id()).orElseThrow().status();
  }

  @Test
  @DisplayName("US-52 AC-1 a team that can no longer check loses its live checks")
  @ExtendWith(OutputCaptureExtension.class)
  void teamCannotCheck(CapturedOutput output) {
    var respond = List.of(new TeamPermission(Permission.REPORTS_RESPOND, Set.of()));
    var other = check(UUID.randomUUID(), null);
    var open = check(TEAM, null);
    var accepted = check(TEAM, "ana");
    service.apply(UUID.randomUUID(), new Team(TEAM, EVENT, "Security", respond, Set.of(), false, 1));
    assertThat(List.of(status(open), status(accepted))).containsExactly(ReportTask.Status.Open,
        ReportTask.Status.Accepted);
    assertThat(output.getAll()).doesNotContain("report checks");

    // It loses the permission
    service.apply(UUID.randomUUID(), team("Security", 2));
    assertThat(List.of(status(open), status(accepted))).containsOnly(ReportTask.Status.Cancelled);
    assertThat(output.getAll()).contains("2 report tasks in event " + EVENT + " cancelled");
    assertThat(checks.findTask(EVENT, open.id()).orElseThrow().updatedAt()).isEqualTo(NOW);

    // It is deleted
    service.apply(UUID.randomUUID(), new Team(TEAM, EVENT, "Security", respond, Set.of(), false, 3));
    var last = check(TEAM, null);
    service.apply(UUID.randomUUID(), new Team(TEAM, EVENT, "Security", respond, Set.of(), true, 4));
    assertThat(status(last)).isEqualTo(ReportTask.Status.Cancelled);
    assertThat(status(other)).isEqualTo(ReportTask.Status.Open);
  }

  @Test
  @DisplayName("US-52 AC-1 a member who leaves the team hands back the check they accepted")
  @ExtendWith(OutputCaptureExtension.class)
  void memberLeavesTheirCheck(CapturedOutput output) {
    var open = check(TEAM, null);
    var hers = check(TEAM, "ana");
    var his = check(TEAM, "rui");
    service.apply(UUID.randomUUID(), new Membership(EVENT, "ana", Role.RegularUser, Status.Active, Set.of(TEAM), 1));
    assertThat(status(hers)).isEqualTo(ReportTask.Status.Accepted);

    service.apply(UUID.randomUUID(), membership(Role.RegularUser, 2));
    assertThat(status(hers)).isEqualTo(ReportTask.Status.Cancelled);
    assertThat(output.getAll()).contains("1 report tasks in event " + EVENT + " cancelled");

    // Out of the event, whatever teams the message still lists
    service.apply(UUID.randomUUID(), new Membership(EVENT, "rui", Role.RegularUser, Status.Removed, Set.of(TEAM), 1));
    assertThat(status(his)).isEqualTo(ReportTask.Status.Cancelled);
    assertThat(status(open)).isEqualTo(ReportTask.Status.Open);
  }

  @Test
  @DisplayName("US-52 AC-1 a disabled account hands back the checks it accepted")
  void disabledAccountsCheck() {
    var hers = check(TEAM, "ana");
    var his = check(TEAM, "rui");
    service.apply(UUID.randomUUID(), new AccountStatusChange("ana", AccountStatus.Active, 2));
    assertThat(status(hers)).isEqualTo(ReportTask.Status.Accepted);

    service.apply(UUID.randomUUID(), new AccountStatusChange("ana", AccountStatus.Disabled, 3));

    assertThat(status(hers)).isEqualTo(ReportTask.Status.Cancelled);
    assertThat(status(his)).isEqualTo(ReportTask.Status.Accepted);
    assertThat(ports.calls).contains("lock memberships ana");
  }
}
