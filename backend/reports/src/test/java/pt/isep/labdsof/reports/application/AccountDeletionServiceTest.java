package pt.isep.labdsof.reports.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.groups.Tuple.tuple;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.SimpleTransactionStatus;
import pt.isep.labdsof.reports.application.LocalCopyService.Outcome;
import pt.isep.labdsof.reports.domain.AccountDeletion;
import pt.isep.labdsof.reports.domain.AccountStatus;
import pt.isep.labdsof.reports.domain.Actor;
import pt.isep.labdsof.reports.domain.ActorKind;
import pt.isep.labdsof.reports.domain.Category;
import pt.isep.labdsof.reports.domain.CommunityReport;
import pt.isep.labdsof.reports.domain.FieldTask;
import pt.isep.labdsof.reports.domain.HelpRequest;
import pt.isep.labdsof.reports.domain.HelpRequestChange;
import pt.isep.labdsof.reports.domain.HelpRequestStatus;
import pt.isep.labdsof.reports.domain.HistoryEntry;
import pt.isep.labdsof.reports.domain.Location;
import pt.isep.labdsof.reports.domain.Membership;
import pt.isep.labdsof.reports.domain.Priority;
import pt.isep.labdsof.reports.domain.ReportStatus;
import pt.isep.labdsof.reports.domain.ReportTask;
import pt.isep.labdsof.reports.domain.ReportTask.Purpose;
import pt.isep.labdsof.reports.domain.ReportType;
import pt.isep.labdsof.reports.domain.TriageSuggestion;

/** UserDeleted in Reports (spec US-05 D6, D14 to D16) on the in-memory ports. */
class AccountDeletionServiceTest {

  static final UUID EVENT = UUID.randomUUID();
  static final UUID NURSING = UUID.randomUUID();
  static final UUID SECURITY = UUID.randomUUID();
  static final String ANA = UUID.randomUUID().toString();
  static final String RUI = UUID.randomUUID().toString();
  static final String NURSE = UUID.randomUUID().toString();
  static final Instant NOW = Instant.parse("2027-05-08T23:14:05Z");
  static final Instant DELETED_AT = NOW.minusSeconds(3);
  static final AccountDeletion DELETION = new AccountDeletion(ANA, DELETED_AT, 4);

  final InMemoryPorts ports = new InMemoryPorts();
  final AccountDeletionService service = service(ports);

  static AccountDeletionService service(InMemoryPorts ports) {
    return service(ports, new InMemoryReportTasks(ports));
  }

  static AccountDeletionService service(InMemoryPorts ports, ReportTasks checks) {
    return new AccountDeletionService(ports, ports, ports, ports, ports.asCommunityReports(), checks, ports, ports,
        Clock.fixed(NOW, ZoneOffset.UTC));
  }

  /** A request of {@code requester} in {@code status}, with a category, a priority and the AI's reason, version 3. */
  static HelpRequest request(InMemoryPorts in, String requester, HelpRequestStatus status, UUID routedTeam) {
    var r = HelpRequest.submit(UUID.randomUUID(), EVENT, requester, UUID.randomUUID(), "Friend fainted",
        new Location(1, 0.5, 0.5), NOW.minusSeconds(60));
    var request = new HelpRequest(r.id(), EVENT, requester, r.clientRequestId(), r.description(), r.location(),
        Category.Health, Priority.High, status, null, routedTeam,
        TriageSuggestion.suggested(Category.Health, Priority.High, "Fainting reported"), r.submittedAt(),
        r.updatedAt(), 3);
    in.requests.put(request.id(), request);
    return request;
  }

  HelpRequest request(String requester, HelpRequestStatus status, UUID routedTeam) {
    return request(ports, requester, status, routedTeam);
  }

  static InMemoryPorts.Task task(InMemoryPorts in, HelpRequest request, UUID team, String status, String acceptedBy) {
    var task = new InMemoryPorts.Task(UUID.randomUUID(), EVENT, request.id(), team, status, acceptedBy,
        NOW.minusSeconds(50), NOW.minusSeconds(40));
    in.tasks.add(task);
    return task;
  }

  InMemoryPorts.Task task(HelpRequest request, String status, String acceptedBy) {
    return task(ports, request, NURSING, status, acceptedBy);
  }

  static CommunityReport report(InMemoryPorts in, String reporter, ReportStatus status, long version) {
    var at = NOW.minusSeconds(120);
    var report = new CommunityReport(UUID.randomUUID(), EVENT, reporter, UUID.randomUUID(),
        ReportType.QueueAtEntrance, new Location(1, 0.3, 0.4), status, at, at.plusSeconds(10),
        ReportType.QueueAtEntrance.expiresAt(at), version);
    in.reports.add(report);
    return report;
  }

  CommunityReport report(String reporter, ReportStatus status, long version) {
    return report(ports, reporter, status, version);
  }

  String taskStatus(InMemoryPorts.Task task) {
    return ports.tasks.stream().filter(t -> t.id().equals(task.id())).findFirst().orElseThrow().status();
  }

  CommunityReport stored(CommunityReport report) {
    return ports.reports.stream().filter(r -> r.id().equals(report.id())).findFirst().orElseThrow();
  }

  /** The request as the deletion leaves it: no requester, text, point, retry key or AI reason; the rest kept. */
  void assertAnonymised(HelpRequest before, HelpRequest after) {
    assertThat(after.isAnonymised()).isTrue();
    assertThat(after.description()).isNull();
    assertThat(after.location()).isNull();
    assertThat(after.clientRequestId()).isNull();
    assertThat(after.triage().suggestedReason()).isNull();
    assertThat(after.triage().suggestedCategory()).isEqualTo(before.triage().suggestedCategory());
    assertThat(after.triage().state()).isEqualTo(before.triage().state());
    assertThat(after.category()).isEqualTo(before.category());
    assertThat(after.priority()).isEqualTo(before.priority());
    assertThat(after.routedTeamId()).isEqualTo(before.routedTeamId());
    assertThat(after.submittedAt()).isEqualTo(before.submittedAt());
    assertThat(after.eventId()).isEqualTo(EVENT);
    assertThat(ports.anonymisedAt).containsEntry(before.id(), DELETED_AT);
  }

  @Test
  @DisplayName("US-05 D14 a deleted requester's open requests are closed by the system and every one is anonymised")
  void requests() {
    var submitted = request(ANA, HelpRequestStatus.Submitted, null);
    var onTheWay = request(ANA, HelpRequestStatus.OnTheWay, NURSING);
    var accepted = task(onTheWay, "Accepted", NURSE);
    var resolved = request(ANA, HelpRequestStatus.Resolved, NURSING);
    var resolvedTask = task(resolved, "Resolved", NURSE);
    var closed = request(ANA, HelpRequestStatus.Closed, null);
    var others = request(RUI, HelpRequestStatus.Submitted, null);

    assertThat(service.apply(UUID.randomUUID(), DELETION)).isEqualTo(Outcome.APPLIED);

    for (var before : List.of(submitted, onTheWay, resolved)) {
      var after = ports.requests.get(before.id());
      assertAnonymised(before, after);
      assertThat(after.status()).isEqualTo(HelpRequestStatus.Closed);
      assertThat(after.updatedAt()).isEqualTo(NOW);
      assertThat(after.version()).isEqualTo(4);
      // Closed by no one: one history entry with an empty actor and no name (D14 step 2)
      assertThat(ports.history(EVENT, before.id())).containsExactly(
          new HistoryEntry("status", before.status().name(), "Closed", "", null, ActorKind.System, NOW));
    }
    assertAnonymised(closed, ports.requests.get(closed.id()));
    assertThat(ports.requests.get(closed.id()).updatedAt()).isEqualTo(closed.updatedAt());
    assertThat(ports.requests.get(closed.id()).version()).isEqualTo(3);
    assertThat(ports.history(EVENT, closed.id())).isEmpty();
    // Its live task ends with it, at the close; a task already ended stays as it was
    assertThat(taskStatus(accepted)).isEqualTo("Cancelled");
    assertThat(ports.tasks).filteredOn(t -> t.id().equals(accepted.id())).singleElement()
        .satisfies(t -> assertThat(t.at()).isEqualTo(NOW));
    assertThat(taskStatus(resolvedTask)).isEqualTo("Resolved");
    assertThat(ports.requests).containsEntry(others.id(), others);
    assertThat(ports.find(ANA)).contains(AccountStatus.Deleted);
    assertThat(ports.deletedAccounts).containsEntry(ANA, 4L);
  }

  @Test
  @DisplayName("US-05 D15 the tasks a deleted responder accepted go back to the queue")
  void acceptedTasks() {
    var onTheWay = request(RUI, HelpRequestStatus.OnTheWay, NURSING);
    var anas = task(onTheWay, "Accepted", ANA);
    var nurses = request(RUI, HelpRequestStatus.OnTheWay, NURSING);
    var nursesTask = task(nurses, "Accepted", NURSE);
    // Out of step: a finished request whose task is still live (G8 review of US-29); the task ends, the request stays
    var closed = request(RUI, HelpRequestStatus.Closed, NURSING);
    var stale = task(closed, "Accepted", ANA);

    assertThat(service.apply(UUID.randomUUID(), DELETION)).isEqualTo(Outcome.APPLIED);

    assertThat(taskStatus(anas)).isEqualTo("Cancelled");
    assertThat(taskStatus(stale)).isEqualTo("Cancelled");
    assertThat(taskStatus(nursesTask)).isEqualTo("Accepted");
    var returned = ports.requests.get(onTheWay.id());
    assertThat(returned.status()).isEqualTo(HelpRequestStatus.Seen);
    assertThat(returned.routedTeamId()).isNull();
    assertThat(returned.updatedAt()).isEqualTo(NOW);
    assertThat(returned.version()).isEqualTo(4);
    // Its requester's data stays: only the queue changed
    assertThat(returned.requesterId()).isEqualTo(RUI);
    assertThat(returned.description()).isEqualTo(onTheWay.description());
    assertThat(returned.location()).isEqualTo(onTheWay.location());
    assertThat(ports.requests).containsEntry(nurses.id(), nurses).containsEntry(closed.id(), closed);
    // A system change: no history entry (US-29 D6)
    assertThat(ports.decisions).allSatisfy(d -> assertThat(d.changes()).isEmpty());
  }

  @Test
  @DisplayName("US-05 D15 a task that ended since it was listed is left alone")
  void endedMeanwhile() {
    // Listed Accepted by Ana; before the request's lock, Nursing was deleted and the request routed to Security
    var request = request(RUI, HelpRequestStatus.OnTheWay, NURSING);
    var listed = new FieldTask(UUID.randomUUID(), NURSING, FieldTask.Status.Accepted, ANA, NOW.minusSeconds(50),
        NOW.minusSeconds(40), request);
    var racing = new InMemoryPorts() {
      @Override
      public List<FieldTask> acceptedBy(String userId) {
        return List.of(listed);
      }
    };
    var routedElsewhere = new HelpRequest(request.id(), EVENT, RUI, request.clientRequestId(), request.description(),
        request.location(), request.category(), request.priority(), HelpRequestStatus.Seen, null, SECURITY,
        request.triage(), request.submittedAt(), NOW.minusSeconds(5), 5);
    racing.requests.put(request.id(), routedElsewhere);
    racing.tasks.add(new InMemoryPorts.Task(listed.id(), EVENT, request.id(), NURSING, "Cancelled", ANA,
        listed.dispatchedAt(), NOW.minusSeconds(6)));
    var open = task(racing, request, SECURITY, "Open", null);

    assertThat(service(racing).apply(UUID.randomUUID(), DELETION)).isEqualTo(Outcome.APPLIED);

    assertThat(racing.requests).containsEntry(request.id(), routedElsewhere);
    assertThat(racing.tasks).extracting(InMemoryPorts.Task::id, InMemoryPorts.Task::status)
        .containsExactly(tuple(listed.id(), "Cancelled"), tuple(open.id(), "Open"));
    assertThat(racing.decisions).isEmpty();
  }

  @Test
  @DisplayName("US-05 D16 a deleted reporter's Pending and Confirmed reports become Expired, the others keep their status")
  void reports() {
    var pending = report(ANA, ReportStatus.Pending, 1);
    var confirmed = report(ANA, ReportStatus.Confirmed, 2);
    var rejected = report(ANA, ReportStatus.Rejected, 2);
    var unconfirmed = report(ANA, ReportStatus.Unconfirmed, 3);
    var others = report(RUI, ReportStatus.Pending, 1);

    service.apply(UUID.randomUUID(), DELETION);

    assertThat(List.of(pending, confirmed, rejected, unconfirmed)).map(this::stored)
        .extracting(CommunityReport::status, CommunityReport::version, CommunityReport::updatedAt)
        .containsExactly(tuple(ReportStatus.Expired, 2L, NOW), tuple(ReportStatus.Expired, 3L, NOW),
            tuple(ReportStatus.Rejected, 2L, rejected.updatedAt()),
            tuple(ReportStatus.Unconfirmed, 3L, unconfirmed.updatedAt()));
    for (var before : List.of(pending, confirmed, rejected, unconfirmed)) {
      var after = stored(before);
      assertThat(after.isAnonymised()).isTrue();
      assertThat(after.location()).isNull();
      assertThat(after.clientRequestId()).isNull();
      assertThat(after.type()).isEqualTo(before.type());
      assertThat(after.submittedAt()).isEqualTo(before.submittedAt());
      assertThat(after.expiresAt()).isEqualTo(before.expiresAt());
      assertThat(ports.anonymisedAt).containsEntry(before.id(), DELETED_AT);
    }
    assertThat(stored(others)).isEqualTo(others);
  }

  @Test
  @DisplayName("US-05 D14 the deleted user's name, membership copies and reporterUserId in queued events go")
  void nameCopiesAndEvents() {
    var request = request(RUI, HelpRequestStatus.Seen, null);
    var change = new HelpRequestChange("status", "Submitted", "Seen");
    ports.decisions.add(new InMemoryPorts.Decision(request.id(), new Actor(ANA, "Ana Silva"), NOW, List.of(change)));
    ports.decisions.add(new InMemoryPorts.Decision(request.id(), new Actor(RUI, "Rui Sousa"), NOW, List.of(change)));
    var report = report(RUI, ReportStatus.Confirmed, 2);
    ports.reviews.add(new InMemoryPorts.Review(report.id(), new Actor(ANA, "Ana Silva"), NOW, ReportStatus.Pending,
        ReportStatus.Confirmed));
    ports.reviews.add(new InMemoryPorts.Review(report.id(), new Actor(RUI, "Rui Sousa"), NOW, ReportStatus.Pending,
        ReportStatus.Rejected));
    var otherEvent = UUID.randomUUID();
    ports.upsertIfNewer(new Membership(EVENT, ANA, Membership.Role.RegularUser, Membership.Status.Active,
        Set.of(NURSING), 2));
    ports.upsertIfNewer(new Membership(otherEvent, ANA, Membership.Role.EventAdmin, Membership.Status.Active,
        Set.of(), 1));
    var ruis = new Membership(EVENT, RUI, Membership.Role.RegularUser, Membership.Status.Active, Set.of(), 1);
    ports.upsertIfNewer(ruis);
    var anasReport = OutgoingEvent.reportConfirmed(UUID.randomUUID(), report(ANA, ReportStatus.Confirmed, 2), RUI);
    var ruisReport = OutgoingEvent.reportConfirmed(UUID.randomUUID(), report, ANA);
    ports.add(anasReport);
    ports.add(ruisReport);

    service.apply(UUID.randomUUID(), DELETION);

    assertThat(ports.decisions).extracting(d -> d.actor().userId(), d -> d.actor().name())
        .containsExactly(tuple(ANA, null), tuple(RUI, "Rui Sousa"));
    assertThat(ports.reviews).extracting(r -> r.reviewer().userId(), r -> r.reviewer().name())
        .containsExactly(tuple(ANA, null), tuple(RUI, "Rui Sousa"));
    assertThat(ports.memberships.values()).containsExactly(ruis);
    assertThat(ports.calls).containsExactly("lock memberships " + ANA);
    var forgotten = new HashMap<>(anasReport.payload());
    forgotten.put("reporterUserId", "");
    assertThat(ports.outbox).containsExactly(new OutgoingEvent(anasReport.messageId(), anasReport.exchange(),
        anasReport.routingKey(), anasReport.type(), anasReport.schemaVersion(), anasReport.occurredAt(),
        anasReport.eventId(), anasReport.actorUserId(), forgotten), ruisReport);
  }

  /** The account's data in every port: what "changes nothing" and "unchanged" compare. */
  static Supplier<List<Object>> state(InMemoryPorts in) {
    return () -> List.of(Map.copyOf(in.requests), List.copyOf(in.tasks), List.copyOf(in.decisions),
        List.copyOf(in.reports), List.copyOf(in.reviews), Map.copyOf(in.memberships), List.copyOf(in.outbox),
        Map.copyOf(in.deletedAccounts), Map.copyOf(in.accountStatuses), Map.copyOf(in.anonymisedAt));
  }

  /** Ana's data in every step's reach: an open request, a task of Rui's, a review, a report, a copy, an event. */
  static void anasData(InMemoryPorts in) {
    request(in, ANA, HelpRequestStatus.Submitted, null);
    task(in, request(in, RUI, HelpRequestStatus.OnTheWay, NURSING), NURSING, "Accepted", ANA);
    var ruis = report(in, RUI, ReportStatus.Confirmed, 2);
    in.reviews.add(new InMemoryPorts.Review(ruis.id(), new Actor(ANA, "Ana Silva"), NOW, ReportStatus.Pending,
        ReportStatus.Confirmed));
    in.upsertIfNewer(new Membership(EVENT, ANA, Membership.Role.RegularUser, Membership.Status.Active, Set.of(), 1));
    in.add(OutgoingEvent.reportConfirmed(UUID.randomUUID(), report(in, ANA, ReportStatus.Confirmed, 2), RUI));
  }

  @Test
  @DisplayName("US-05 D6 a second UserDeleted changes nothing")
  void secondDeletion() {
    anasData(ports);
    var message = UUID.randomUUID();
    assertThat(service.apply(message, DELETION)).isEqualTo(Outcome.APPLIED);
    var state = state(ports);
    var after = state.get();

    assertThat(service.apply(message, DELETION)).isEqualTo(Outcome.DUPLICATE);
    var second = logged(() -> assertThat(service.apply(UUID.randomUUID(), DELETION)).isEqualTo(Outcome.APPLIED));

    assertThat(state.get()).isEqualTo(after);
    assertThat(second).containsExactly("Deleted account " + ANA + ": 0 requests closed, 0 tasks returned, 0 requests"
        + " and 0 reports anonymised, 0 history names removed, 0 membership copies deleted, 0 queued events scrubbed");
  }

  /** The INFO lines of the deletion while {@code action} runs. */
  static List<String> logged(Runnable action) {
    var logger = (Logger) LoggerFactory.getLogger(AccountDeletionService.class);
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
  @DisplayName("US-05 D6 one INFO line with the userId and the counts, in the message's log context")
  void loggedCounts() {
    // Ana accepted the task of her own request: step 2 closes it and ends the task, so step 3 does not count it
    var own = request(ANA, HelpRequestStatus.OnTheWay, NURSING);
    task(own, "Accepted", ANA);
    request(ANA, HelpRequestStatus.Submitted, null);
    request(ANA, HelpRequestStatus.Closed, null);
    var ruis = request(RUI, HelpRequestStatus.OnTheWay, NURSING);
    task(ruis, "Accepted", ANA);
    // A task out of step with its Closed request (G8 review of US-29): cancelled, but no request went back
    task(request(RUI, HelpRequestStatus.Closed, NURSING), "Accepted", ANA);
    report(ANA, ReportStatus.Pending, 1);
    // Ana's names in three history rows of Rui's request and one review, two copies and one queued event
    var change = new HelpRequestChange("status", "Submitted", "Seen");
    for (var i = 0; i < 3; i++) {
      ports.decisions.add(new InMemoryPorts.Decision(ruis.id(), new Actor(ANA, "Ana Silva"), NOW, List.of(change)));
    }
    ports.reviews.add(new InMemoryPorts.Review(report(RUI, ReportStatus.Confirmed, 2).id(), new Actor(ANA, "Ana Silva"),
        NOW, ReportStatus.Pending, ReportStatus.Confirmed));
    ports.upsertIfNewer(new Membership(EVENT, ANA, Membership.Role.RegularUser, Membership.Status.Active,
        Set.of(NURSING), 1));
    ports.upsertIfNewer(new Membership(UUID.randomUUID(), ANA, Membership.Role.EventAdmin, Membership.Status.Active,
        Set.of(), 1));
    ports.add(OutgoingEvent.reportConfirmed(UUID.randomUUID(), report(ANA, ReportStatus.Confirmed, 2), RUI));
    var logger = (Logger) LoggerFactory.getLogger(AccountDeletionService.class);
    var appender = new ListAppender<ILoggingEvent>();
    appender.start();
    logger.addAppender(appender);

    try (var ignored = MDC.putCloseable("correlationId", "deletion-correlation")) {
      service.apply(UUID.randomUUID(), DELETION);

      // The userId and the counts, nothing personal (M-10); the correlation id comes from the listener's context (D6)
      assertThat(appender.list).singleElement().satisfies(entry -> {
        assertThat(entry.getLevel()).isEqualTo(Level.INFO);
        assertThat(entry.getFormattedMessage()).isEqualTo("Deleted account " + ANA
            + ": 2 requests closed, 1 tasks returned, 3 requests and 2 reports anonymised, 4 history names removed,"
            + " 2 membership copies deleted, 1 queued events scrubbed");
        assertThat(entry.getMDCPropertyMap()).containsEntry("correlationId", "deletion-correlation");
      });
    } finally {
      logger.detachAppender(appender);
      appender.stop();
    }
  }

  @Test
  @DisplayName("US-05 D14 a user Reports never saw is tombstoned")
  void neverSeen() {
    var stranger = UUID.randomUUID().toString();

    var lines = logged(() -> assertThat(service.apply(UUID.randomUUID(), new AccountDeletion(stranger, DELETED_AT, 2)))
        .isEqualTo(Outcome.APPLIED));

    assertThat(ports.find(stranger)).contains(AccountStatus.Deleted);
    assertThat(ports.deletedAccounts).containsEntry(stranger, 2L);
    assertThat(lines).containsExactly("Deleted account " + stranger + ": 0 requests closed, 0 tasks returned, 0"
        + " requests and 0 reports anonymised, 0 history names removed, 0 membership copies deleted, 0 queued events"
        + " scrubbed");
  }

  /** A transaction manager over the in-memory ports: a rollback puts back what they held when it began. */
  static TransactionManager inMemoryTransactions(InMemoryPorts in) {
    return new PlatformTransactionManager() {
      private Runnable rollback;

      @Override
      public TransactionStatus getTransaction(TransactionDefinition definition) {
        rollback = in.snapshot();
        return new SimpleTransactionStatus();
      }

      @Override
      public void commit(TransactionStatus status) {
        rollback = null;
      }

      @Override
      public void rollback(TransactionStatus status) {
        rollback.run();
      }
    };
  }

  @Test
  @DisplayName("US-05 D6 UserDeleted applies in one transaction")
  void oneTransaction() {
    // Step 5 fails once, after steps 1 to 4 have changed the ports
    var failing = new InMemoryPorts() {
      boolean failed;

      @Override
      public int anonymiseReporter(String reporterId, Instant deletedAt, Instant now) {
        if (!failed) {
          failed = true;
          throw new IllegalStateException("step 5 fails");
        }
        return super.anonymiseReporter(reporterId, deletedAt, now);
      }
    };
    anasData(failing);
    // As Spring runs it: @Transactional read by the interceptor, rolled back on the exception
    var proxy = new ProxyFactory(service(failing));
    proxy.setProxyTargetClass(true);
    proxy.addAdvice(new TransactionInterceptor(inMemoryTransactions(failing),
        new AnnotationTransactionAttributeSource()));
    var transactional = (AccountDeletionService) proxy.getProxy();
    var state = state(failing);
    var before = state.get();
    var message = UUID.randomUUID();

    assertThatThrownBy(() -> transactional.apply(message, DELETION)).hasMessage("step 5 fails");

    assertThat(state.get()).isEqualTo(before);
    assertThat(failing.processed).isEmpty();

    // The redelivery finds no processed message, so it applies every step, not the rest of them
    assertThat(transactional.apply(message, DELETION)).isEqualTo(Outcome.APPLIED);
    assertThat(failing.processed).containsExactly(message);
    assertThat(failing.find(ANA)).contains(AccountStatus.Deleted);
    assertThat(failing.requests.values()).allSatisfy(r -> assertThat(r.status()).isNotIn(HelpRequestStatus.Submitted,
        HelpRequestStatus.OnTheWay));
    assertThat(failing.requests.values()).filteredOn(HelpRequest::isAnonymised).singleElement()
        .satisfies(r -> assertThat(failing.history(EVENT, r.id())).singleElement()
            .extracting(HistoryEntry::newValue).isEqualTo("Closed"));
    assertThat(failing.tasks).extracting(InMemoryPorts.Task::status).containsExactly("Cancelled");
    assertThat(failing.reports).extracting(CommunityReport::reporterId).containsExactly(RUI, null);
    assertThat(failing.reviews).allSatisfy(r -> assertThat(r.reviewer().name()).isNull());
    assertThat(failing.memberships).isEmpty();
    assertThat(failing.outbox).singleElement().satisfies(e -> assertThat(e.payload()).containsEntry("reporterUserId",
        ""));
  }

  @Test
  @DisplayName("US-52 AC-1 a deleted account ends the checks it accepted and those of its reports")
  void checksOfADeletedAccount() {
    var checks = new InMemoryReportTasks(ports);
    // Ana's report is checked by Rui, Rui's by Ana, and another of his by the nurse
    for (var pair : List.of(List.of(ANA, RUI), List.of(RUI, ANA), List.of(RUI, NURSE))) {
      var report = CommunityReport.submit(UUID.randomUUID(), EVENT, pair.getFirst(), UUID.randomUUID(),
          ReportType.Hazard, new Location(1, 0.3, 0.4), NOW.minusSeconds(60));
      ports.reports.add(report);
      var task = ReportTask.dispatch(UUID.randomUUID(), Purpose.Verify, SECURITY, report, NOW.minusSeconds(50));
      checks.dispatch(task, "sara");
      checks.save(task.accept(pair.getLast(), NOW.minusSeconds(40)), ReportTask.Status.Open);
    }

    service(ports, checks).apply(UUID.randomUUID(), DELETION);

    assertThat(checks.tasks).extracting(ReportTask::status).containsExactly(ReportTask.Status.Cancelled,
        ReportTask.Status.Cancelled, ReportTask.Status.Accepted);
    assertThat(checks.tasks.getFirst().updatedAt()).isEqualTo(NOW);
  }

  @Test
  @DisplayName("US-53 AC-1 a deleted reporter's report ends its fix")
  void fixOfADeletedReporter() {
    var fixes = new InMemoryReportTasks(ports);
    for (var reporter : List.of(ANA, RUI)) {
      var report = CommunityReport.submit(UUID.randomUUID(), EVENT, reporter, UUID.randomUUID(), ReportType.Hazard,
          new Location(1, 0.3, 0.4), NOW.minusSeconds(60)).confirm(NOW.minusSeconds(55));
      ports.reports.add(report);
      fixes.dispatch(ReportTask.dispatch(UUID.randomUUID(), Purpose.Fix, SECURITY, report, NOW.minusSeconds(50)),
          "sara");
    }

    service(ports, fixes).apply(UUID.randomUUID(), DELETION);

    assertThat(fixes.tasks).extracting(ReportTask::status).containsExactly(ReportTask.Status.Cancelled,
        ReportTask.Status.Open);
  }
}
