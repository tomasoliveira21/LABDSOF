package pt.isep.labdsof.reports.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import pt.isep.labdsof.reports.application.AccessAudit.Refusal;
import pt.isep.labdsof.reports.domain.Actor;
import pt.isep.labdsof.reports.domain.CommunityReport;
import pt.isep.labdsof.reports.domain.EventState;
import pt.isep.labdsof.reports.domain.IneligibleTeamException;
import pt.isep.labdsof.reports.domain.Location;
import pt.isep.labdsof.reports.domain.Membership;
import pt.isep.labdsof.reports.domain.Membership.Role;
import pt.isep.labdsof.reports.domain.Permission;
import pt.isep.labdsof.reports.domain.ReportStatus;
import pt.isep.labdsof.reports.domain.ReportTask;
import pt.isep.labdsof.reports.domain.ReportTask.Purpose;
import pt.isep.labdsof.reports.domain.ReportType;
import pt.isep.labdsof.reports.domain.RequestConflictException;
import pt.isep.labdsof.reports.domain.SubmitLimit;
import pt.isep.labdsof.reports.domain.Team;
import pt.isep.labdsof.reports.domain.Team.TeamPermission;

/**
 * US-47 (#105), US-48 (#106), US-49 (#107), US-50 (#108), US-51 (#109): the report use cases on the in-memory ports
 * (specs US-47 D3 to D7, US-48 D3 to D6, US-49 D1 to D5, US-50 D2 to D11, US-51 D2 to D9).
 */
class ReportServiceTest {

  static final Instant NOW = Instant.parse("2027-05-08T23:14:05.123456789Z");
  static final UUID EVENT = UUID.randomUUID();
  static final UUID SECURITY = UUID.randomUUID();
  static final Location POINT = new Location(3, 0.42, 0.77);

  final InMemoryPorts ports = new InMemoryPorts();
  final InMemoryReportTasks tasks = new InMemoryReportTasks(ports);
  final List<Refusal> refusals = new ArrayList<>();
  final AccessAudit audit = (user, event, at, refusal) -> refusals.add(refusal);
  Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

  ReportService service() {
    return new ReportService(ports, tasks, ports, ports, audit, new SubmitLimit(5, Duration.ofMinutes(10)), clock);
  }

  void member(String user, Role role, UUID... teams) {
    ports.upsertIfNewer(new Membership(EVENT, user, role, Membership.Status.Active, Set.of(teams), 1));
  }

  void event(EventState.Status status, long version) {
    ports.upsertIfNewer(new EventState(EVENT, status, version));
  }

  @BeforeEach
  void publishedEvent() {
    event(EventState.Status.Published, 1);
    ports.upsertIfNewer(new Team(SECURITY, EVENT, "Security",
        List.of(new TeamPermission(Permission.REPORTS_REVIEW, Set.of("QueueAtEntrance"))), Set.of(), false, 1));
    member("rita", Role.RegularUser);
    member("rui", Role.RegularUser);
    member("sara", Role.RegularUser, SECURITY);
    member("admin", Role.EventAdmin);
  }

  CommunityReport report(String user, ReportType type) {
    return service().submit(EVENT, user, UUID.randomUUID(), type, POINT).report();
  }

  /** The member as the token names them (spec US-51 D8). */
  static Actor actor(String user) {
    return new Actor(user, "Name of " + user);
  }

  @Test
  @DisplayName("US-47 AC-1 a member's report is saved as Pending and nothing is published")
  void submit() {
    var client = UUID.randomUUID();

    var submitted = service().submit(EVENT, "rita", client, ReportType.QueueAtEntrance, POINT);

    assertThat(submitted.created()).isTrue();
    var report = submitted.report();
    assertThat(report.status()).isEqualTo(ReportStatus.Pending);
    assertThat(report.reporterId()).isEqualTo("rita");
    assertThat(report.clientRequestId()).isEqualTo(client);
    // To the microsecond, as the database keeps it, so the answer and a later read are the same
    assertThat(report.submittedAt()).isEqualTo(Instant.parse("2027-05-08T23:14:05.123456Z"));
    assertThat(report.expiresAt()).isEqualTo(report.submittedAt().plus(Duration.ofMinutes(30)));
    assertThat(ports.reports).containsExactly(report);
    assertThat(ports.outbox).isEmpty();
  }

  @Test
  @DisplayName("US-47 AC-1 a retry returns the saved report, other content is a conflict")
  void retry() {
    var client = UUID.randomUUID();
    var first = service().submit(EVENT, "rita", client, ReportType.QueueAtEntrance, POINT).report();
    clock = Clock.offset(clock, Duration.ofSeconds(3));

    var again = service().submit(EVENT, "rita", client, ReportType.QueueAtEntrance, POINT);

    assertThat(again.created()).isFalse();
    assertThat(again.report()).isEqualTo(first);
    var service = service();
    var elsewhere = new Location(4, 0.42, 0.77);
    assertThatThrownBy(() -> service.submit(EVENT, "rita", client, ReportType.Hazard, POINT))
        .isInstanceOf(ClientRequestConflictException.class);
    assertThatThrownBy(() -> service.submit(EVENT, "rita", client, ReportType.QueueAtEntrance, elsewhere))
        .isInstanceOf(ClientRequestConflictException.class);
    // The same clientRequestId from another member is another report
    assertThat(service().submit(EVENT, "rui", client, ReportType.QueueAtEntrance, POINT).created()).isTrue();
    assertThat(ports.reports).hasSize(2);

    // Saved by a concurrent submit between the read and the insert: answered as a retry, not invented twice
    var raced = UUID.randomUUID();
    ports.beforeInsert = () -> ports.reports.add(CommunityReport.submit(UUID.randomUUID(), EVENT, "rita", raced,
        ReportType.Hazard, POINT, NOW));
    var answered = service().submit(EVENT, "rita", raced, ReportType.Hazard, POINT);
    assertThat(answered.created()).isFalse();
    assertThat(ports.reports).hasSize(3);
  }

  @Test
  @DisplayName("US-47 AC-1 only a published event takes reports")
  void onlyPublished() {
    var saved = UUID.randomUUID();
    service().submit(EVENT, "rita", saved, ReportType.Hazard, POINT);
    long version = 2;
    for (var status : List.of(EventState.Status.Draft, EventState.Status.Suspended, EventState.Status.Closed)) {
      event(status, version++);
      assertThatThrownBy(() -> report("rita", ReportType.Hazard)).as(status.name())
          .isInstanceOf(EventNotOpenException.class);
    }
    // A retry of a report saved before the close is still answered
    assertThat(service().submit(EVENT, "rita", saved, ReportType.Hazard, POINT).created()).isFalse();
    assertThat(ports.reports).hasSize(1);

    // No EventChanged received for the event: refused too
    var unknown = UUID.randomUUID();
    ports.upsertIfNewer(new Membership(unknown, "rita", Role.EventAdmin, Membership.Status.Active, Set.of(), 1));
    var service = service();
    var client = UUID.randomUUID();
    assertThatThrownBy(() -> service.submit(unknown, "rita", client, ReportType.Hazard, POINT))
        .isInstanceOf(EventNotOpenException.class);
  }

  @Test
  @DisplayName("US-47 AC-1 a non-member gets 404, recorded as a refusal")
  void nonMember() {
    assertThatThrownBy(() -> report("stranger", ReportType.Hazard)).isInstanceOf(NotFoundException.class);
    var service = service();
    assertThatThrownBy(() -> service.list(EVENT, "stranger", null)).isInstanceOf(NotFoundException.class);
    // Not a member of a closed event either: 404 first, so the status is not revealed
    event(EventState.Status.Closed, 5);
    assertThatThrownBy(() -> report("stranger", ReportType.Hazard)).isInstanceOf(NotFoundException.class);
    assertThat(refusals).containsExactly(Refusal.NOT_A_MEMBER, Refusal.NOT_A_MEMBER, Refusal.NOT_A_MEMBER);
    assertThat(ports.reports).isEmpty();
  }

  @Test
  @DisplayName("US-47 AC-1 reviewers see the pending reports of the types they review, the EventAdmin all")
  void reviewers() {
    var queue = report("rita", ReportType.QueueAtEntrance);
    clock = Clock.offset(clock, Duration.ofSeconds(1));
    var hazard = report("rui", ReportType.Hazard);
    // Not Pending any more (US-50 to US-53 move it): out of the first load
    ports.reports.add(new CommunityReport(UUID.randomUUID(), EVENT, "rui", UUID.randomUUID(),
        ReportType.QueueAtEntrance, POINT, ReportStatus.Rejected, NOW, NOW, null, 2));
    // Another event's report of the same type
    ports.reports.add(CommunityReport.submit(UUID.randomUUID(), UUID.randomUUID(), "rui", UUID.randomUUID(),
        ReportType.QueueAtEntrance, POINT, NOW));

    var sara = service().list(EVENT, "sara", null);
    assertThat(sara.items()).containsExactly(queue);
    assertThat(sara.serverTime()).isEqualTo(Instant.parse("2027-05-08T23:14:01.123456Z"));
    assertThat(service().list(EVENT, "admin", null).items()).containsExactly(queue, hazard);
  }

  @Test
  @DisplayName("US-47 AC-2 other participants see only their own reports")
  void ownOnly() {
    var mine = report("rita", ReportType.QueueAtEntrance);
    report("rui", ReportType.QueueAtEntrance);
    var rejected = new CommunityReport(UUID.randomUUID(), EVENT, "rita", UUID.randomUUID(), ReportType.Hazard,
        POINT, ReportStatus.Rejected, NOW, NOW, null, 2);
    ports.reports.add(rejected);

    assertThat(service().list(EVENT, "rita", null).items()).containsExactlyInAnyOrder(mine, rejected);
    var outsider = "ana";
    member(outsider, Role.RegularUser);
    assertThat(service().list(EVENT, outsider, null).items()).isEmpty();
    assertThat(refusals).isEmpty();
  }

  @Test
  @DisplayName("US-47 AC-1 every poll has the whole list and the reviewed reports that changed after it")
  void poll() {
    var old = report("rita", ReportType.QueueAtEntrance);
    clock = Clock.offset(clock, Duration.ofSeconds(2));
    var fresh = report("rui", ReportType.QueueAtEntrance);
    var since = NOW.plusSeconds(1);

    // Every pending report of a reviewed type, not only those changed after since (review of PR: G8)
    assertThat(service().list(EVENT, "sara", since).items()).containsExactly(old, fresh);
    // A reviewed report that left Pending after since is sent once more, so the page drops it
    var confirmed = new CommunityReport(old.id(), EVENT, "rita", old.clientRequestId(), old.type(), POINT,
        ReportStatus.Confirmed, old.submittedAt(), NOW.plusSeconds(3), old.expiresAt(), 2);
    ports.reports.set(ports.reports.indexOf(old), confirmed);
    assertThat(service().list(EVENT, "sara", since).items()).containsExactly(confirmed, fresh);
    // Later, only while it is on everyone's map (US-49 D1); a rejected one would not come back at all
    assertThat(service().list(EVENT, "sara", NOW.plusSeconds(5)).items()).containsExactly(confirmed, fresh);
    // Not reviewed by the caller: never sent, even when it changed after since
    var rejected = new CommunityReport(UUID.randomUUID(), EVENT, "rui", UUID.randomUUID(), ReportType.Hazard, POINT,
        ReportStatus.Rejected, NOW, NOW.plusSeconds(4), null, 2);
    ports.reports.add(rejected);
    assertThat(service().list(EVENT, "sara", since).items()).containsExactly(confirmed, fresh);
    // The reporter always has their own reports, whatever their status or type
    assertThat(service().list(EVENT, "rita", NOW.plusSeconds(5)).items()).containsExactly(confirmed);
    // and every member the confirmed ones (US-49 D1)
    assertThat(service().list(EVENT, "rui", NOW.plusSeconds(5)).items())
        .containsExactlyInAnyOrder(confirmed, rejected, fresh);

    // A member put in a reviewing team by MembershipChanged sees the older pending reports at the next poll
    member("tom", Role.RegularUser);
    assertThat(service().list(EVENT, "tom", NOW.plusSeconds(5)).items()).containsExactly(confirmed);
    ports.upsertIfNewer(new Membership(EVENT, "tom", Role.RegularUser, Membership.Status.Active, Set.of(SECURITY), 2));
    assertThat(service().list(EVENT, "tom", NOW.plusSeconds(5)).items()).containsExactly(confirmed, fresh);
  }

  @Test
  @DisplayName("US-47 AC-1 a pending report past its expiry leaves the reviewers' list, the reporter keeps it")
  void expired() {
    var queue = report("rita", ReportType.QueueAtEntrance);
    var hazard = report("rita", ReportType.Hazard);

    clock = Clock.fixed(queue.expiresAt().minusMillis(1), ZoneOffset.UTC);
    assertThat(service().list(EVENT, "sara", null).items()).containsExactly(queue);

    clock = Clock.fixed(queue.expiresAt(), ZoneOffset.UTC);
    assertThat(service().list(EVENT, "sara", null).items()).isEmpty();
    // A page that last polled before the report was made does not get it either
    assertThat(service().list(EVENT, "sara", NOW.minusSeconds(60)).items()).isEmpty();
    // A type without expiry stays until the team closes it
    assertThat(service().list(EVENT, "admin", null).items()).containsExactly(hazard);
    assertThat(service().list(EVENT, "rita", null).items()).containsExactlyInAnyOrder(queue, hazard);
  }

  CommunityReport stored(UUID id) {
    return ports.reports.stream().filter(r -> r.id().equals(id)).findFirst().orElseThrow();
  }

  @Test
  @DisplayName("US-50 AC-1 a confirmed report is recorded and published for its reporter")
  void confirm() {
    var report = report("rita", ReportType.QueueAtEntrance);
    clock = Clock.fixed(NOW.plusSeconds(60), ZoneOffset.UTC);
    // To the microsecond, as the database keeps it
    var at = Instant.parse("2027-05-08T23:15:05.123456Z");

    var confirmed = service().confirm(EVENT, actor("sara"), report.id());

    assertThat(confirmed).isEqualTo(report.confirm(at)).isEqualTo(stored(report.id()));
    assertThat(ports.reviews).containsExactly(
        new InMemoryPorts.Review(report.id(), actor("sara"), at, ReportStatus.Pending, ReportStatus.Confirmed));
    assertThat(ports.outbox).singleElement().satisfies(event -> {
      assertThat(event.exchange()).isEqualTo("farol.reports");
      assertThat(event.routingKey()).isEqualTo("report.confirmed");
      assertThat(event.type()).isEqualTo("ReportConfirmed");
      assertThat(event.schemaVersion()).isEqualTo(1);
      assertThat(event.occurredAt()).isEqualTo(at);
      assertThat(event.eventId()).isEqualTo(EVENT);
      assertThat(event.actorUserId()).isEqualTo("sara");
      // The reporter's account is for Badges' count (§7.4); the map point stays in Reports (M-8)
      assertThat(event.payload()).isEqualTo(Map.of("reportId", report.id().toString(), "reporterUserId", "rita",
          "type", "QueueAtEntrance", "confirmed", true, "confirmedAt", "2027-05-08T23:15:05.123456Z",
          "version", 2L));
    });
  }

  @Test
  @DisplayName("US-50 AC-2 a rejected report is recorded and nothing is published")
  void reject() {
    var report = report("rita", ReportType.QueueAtEntrance);
    clock = Clock.offset(clock, Duration.ofSeconds(60));

    var rejected = service().reject(EVENT, actor("sara"), report.id());

    assertThat(rejected.status()).isEqualTo(ReportStatus.Rejected);
    assertThat(stored(report.id())).isEqualTo(rejected);
    assertThat(ports.reviews).containsExactly(new InMemoryPorts.Review(report.id(), actor("sara"), rejected.updatedAt(),
        ReportStatus.Pending, ReportStatus.Rejected));
    assertThat(ports.outbox).isEmpty();
    // Other participants never get it; its reporter sees what became of it (US-47 D3)
    assertThat(service().list(EVENT, "rui", NOW.minusSeconds(60)).items()).isEmpty();
    assertThat(service().list(EVENT, "rita", null).items()).containsExactly(rejected);
  }

  @Test
  @DisplayName("US-50 AC-1 a repeated decision is not recorded or published again, the other one is a conflict")
  void repeated() {
    var confirmed = report("rita", ReportType.QueueAtEntrance).id();
    var rejected = report("rita", ReportType.QueueAtEntrance).id();
    var first = service().confirm(EVENT, actor("sara"), confirmed);
    var second = service().reject(EVENT, actor("sara"), rejected);
    clock = Clock.offset(clock, Duration.ofHours(2));

    // A retry, and another reviewer who agrees, also once the report would have expired (D4)
    for (var reviewer : List.of("sara", "admin")) {
      assertThat(service().confirm(EVENT, actor(reviewer), confirmed)).isEqualTo(first);
      assertThat(service().reject(EVENT, actor(reviewer), rejected)).isEqualTo(second);
    }
    var service = service();
    var admin = actor("admin");
    assertThatThrownBy(() -> service.reject(EVENT, admin, confirmed)).isInstanceOf(RequestConflictException.class);
    assertThatThrownBy(() -> service.confirm(EVENT, admin, rejected)).isInstanceOf(RequestConflictException.class);

    assertThat(stored(confirmed)).isEqualTo(first);
    assertThat(stored(rejected)).isEqualTo(second);
    assertThat(ports.reviews).hasSize(2);
    assertThat(ports.outbox).hasSize(1);
  }

  @Test
  @DisplayName("US-50 AC-3 only who reviews the type decides, the EventAdmin every type")
  void whoDecides() {
    var hazard = report("sara", ReportType.Hazard).id();
    var unknown = UUID.randomUUID();
    var service = service();

    // No type at all: 403, the same for a report that does not exist (D2)
    assertThatThrownBy(() -> service.confirm(EVENT, actor("rita"), hazard)).isInstanceOf(ForbiddenException.class);
    assertThatThrownBy(() -> service.reject(EVENT, actor("rita"), unknown)).isInstanceOf(ForbiddenException.class);
    assertThat(refusals).containsExactly(Refusal.MISSING_PERMISSION, Refusal.MISSING_PERMISSION);
    refusals.clear();
    // Reviews other types: 404, even for the reporter's own report; as an unknown one
    assertThatThrownBy(() -> service.confirm(EVENT, actor("sara"), hazard)).isInstanceOf(NotFoundException.class);
    assertThatThrownBy(() -> service.reject(EVENT, actor("sara"), hazard)).isInstanceOf(NotFoundException.class);
    assertThatThrownBy(() -> service.reject(EVENT, actor("sara"), unknown)).isInstanceOf(NotFoundException.class);
    assertThat(refusals).containsExactly(Refusal.NOT_VISIBLE, Refusal.NOT_VISIBLE, Refusal.NOT_VISIBLE);
    refusals.clear();
    assertThatThrownBy(() -> service.confirm(EVENT, actor("stranger"), hazard)).isInstanceOf(NotFoundException.class);
    assertThat(refusals).containsExactly(Refusal.NOT_A_MEMBER);
    assertThat(stored(hazard).status()).isEqualTo(ReportStatus.Pending);
    assertThat(ports.reviews).isEmpty();
    assertThat(ports.outbox).isEmpty();

    assertThat(service.confirm(EVENT, actor("admin"), hazard).status()).isEqualTo(ReportStatus.Confirmed);
  }

  @Test
  @DisplayName("US-50 AC-1 a reviewer may confirm their own report without badge credit, also after the event closed")
  void ownAndClosed() {
    var own = report("sara", ReportType.QueueAtEntrance).id();
    var ritas = report("rita", ReportType.QueueAtEntrance).id();
    var ruis = report("rui", ReportType.QueueAtEntrance).id();
    event(EventState.Status.Closed, 2);
    assertThat(service().confirm(EVENT, actor("sara"), own).status()).isEqualTo(ReportStatus.Confirmed);
    // Recorded, but no ReportConfirmed: one's own confirmation earns nothing (D11, features.md §6.4)
    assertThat(ports.reviews).singleElement().satisfies(review -> assertThat(review.reviewer()).isEqualTo(actor("sara")));
    assertThat(ports.outbox).isEmpty();
    // The same for the EventAdmin; another reviewer's confirmation still counts
    ports.upsertIfNewer(new Membership(EVENT, "rita", Role.EventAdmin, Membership.Status.Active, Set.of(), 2));
    assertThat(service().confirm(EVENT, actor("rita"), ritas).status()).isEqualTo(ReportStatus.Confirmed);
    assertThat(ports.outbox).isEmpty();
    service().confirm(EVENT, actor("sara"), ruis);
    assertThat(ports.outbox).singleElement()
        .satisfies(event -> assertThat(event.payload()).containsEntry("reporterUserId", "rui"));
  }

  /** Five reports of rita's in the event, one a minute from NOW, the clock then at the last one. */
  List<CommunityReport> five() {
    var sent = new ArrayList<CommunityReport>();
    for (int i = 0; i < 5; i++) {
      clock = Clock.fixed(NOW.plus(Duration.ofMinutes(i)), ZoneOffset.UTC);
      sent.add(report("rita", ReportType.QueueAtEntrance));
    }
    return sent;
  }

  @Test
  @DisplayName("US-48 AC-1 the sixth report in ten minutes is refused with when to report again")
  void sixth() {
    var sent = five();
    // 9 min 30 s after the first: it leaves the window in 30 s
    clock = Clock.fixed(NOW.plusSeconds(570), ZoneOffset.UTC);
    var service = service();
    var client = UUID.randomUUID();

    assertThatThrownBy(() -> service.submit(EVENT, "rita", client, ReportType.Hazard, POINT))
        .isInstanceOfSatisfying(TooManyReportsException.class, e -> {
          assertThat(e.retryAfter()).isEqualTo(Duration.ofSeconds(30));
          assertThat(e.getMessage()).isEqualTo("Too many reports: you can report again in 30 seconds");
        });
    assertThat(ports.reports).containsExactlyElementsOf(sent);
    // Under the lock of the account and event, counting from 10 minutes before now (D4, D6)
    assertThat(ports.calls).endsWith("lock report rita " + EVENT,
        "count reports rita " + EVENT + " after " + NOW.plusSeconds(570).minus(Duration.ofMinutes(10))
            .truncatedTo(java.time.temporal.ChronoUnit.MICROS));

    // When the first leaves the window, one more fits
    clock = Clock.fixed(sent.getFirst().submittedAt().plus(Duration.ofMinutes(10)), ZoneOffset.UTC);
    assertThat(service().submit(EVENT, "rita", client, ReportType.Hazard, POINT).created()).isTrue();
  }

  @Test
  @DisplayName("US-48 AC-1 only saved reports in the event count, and a retry is answered at the limit")
  void whatCounts() {
    var sent = five();
    // A rejected report still counts: it was sent (D3)
    var rejected = sent.getFirst();
    ports.reports.set(0, new CommunityReport(rejected.id(), EVENT, "rita", rejected.clientRequestId(), rejected.type(),
        POINT, ReportStatus.Rejected, rejected.submittedAt(), rejected.submittedAt(), rejected.expiresAt(),
        rejected.version() + 1));
    var service = service();
    assertThatThrownBy(() -> report("rita", ReportType.Hazard)).isInstanceOf(TooManyReportsException.class);

    // A retry is answered and counts nothing
    var last = sent.getLast();
    var retry = service.submit(EVENT, "rita", last.clientRequestId(), last.type(), last.location());
    assertThat(retry.created()).isFalse();
    assertThat(retry.report()).isEqualTo(last);
    // Another account in the event; the same account in another event
    assertThat(report("rui", ReportType.Hazard).reporterId()).isEqualTo("rui");
    var other = UUID.randomUUID();
    ports.upsertIfNewer(new EventState(other, EventState.Status.Published, 1));
    ports.upsertIfNewer(new Membership(other, "rita", Role.RegularUser, Membership.Status.Active, Set.of(), 1));
    assertThat(service.submit(other, "rita", UUID.randomUUID(), ReportType.Hazard, POINT).created()).isTrue();
    assertThat(ports.reports).hasSize(7);
  }

  @Test
  @DisplayName("US-48 AC-1 the limit is checked after membership and the event's status")
  void order() {
    five();
    var service = service();
    var client = UUID.randomUUID();
    // At the limit, but removed from the event since: 404, not 429
    ports.upsertIfNewer(new Membership(EVENT, "rita", Role.RegularUser, Membership.Status.Removed, Set.of(), 2));
    assertThatThrownBy(() -> service.submit(EVENT, "rita", client, ReportType.Hazard, POINT))
        .isInstanceOf(NotFoundException.class);
    ports.upsertIfNewer(new Membership(EVENT, "rita", Role.RegularUser, Membership.Status.Active, Set.of(), 3));
    event(EventState.Status.Closed, 2);
    assertThatThrownBy(() -> service.submit(EVENT, "rita", client, ReportType.Hazard, POINT))
        .isInstanceOf(EventNotOpenException.class);
    assertThat(ports.reports).hasSize(5);
  }

  /** A report of rita's, confirmed by the EventAdmin at NOW. */
  CommunityReport confirmed(ReportType type) {
    var report = report("rita", type);
    return service().confirm(EVENT, actor("admin"), report.id());
  }

  @Test
  @DisplayName("US-51 AC-1 an unconfirmed report is recorded with the reviewer's name and published for its reporter")
  void unconfirm() {
    var confirmed = confirmed(ReportType.QueueAtEntrance);
    clock = Clock.fixed(NOW.plusSeconds(60), ZoneOffset.UTC);
    var at = Instant.parse("2027-05-08T23:15:05.123456Z");

    var unconfirmed = service().unconfirm(EVENT, actor("sara"), confirmed.id());

    assertThat(unconfirmed).isEqualTo(confirmed.unconfirm(at, false)).isEqualTo(stored(confirmed.id()));
    assertThat(unconfirmed.status()).isEqualTo(ReportStatus.Unconfirmed);
    assertThat(ports.reviews).containsExactly(
        new InMemoryPorts.Review(confirmed.id(), actor("admin"), Instant.parse("2027-05-08T23:14:05.123456Z"),
            ReportStatus.Pending, ReportStatus.Confirmed),
        new InMemoryPorts.Review(confirmed.id(), actor("sara"), at, ReportStatus.Confirmed,
            ReportStatus.Unconfirmed));
    assertThat(ports.outbox).hasSize(2).last().satisfies(event -> {
      assertThat(event.exchange()).isEqualTo("farol.reports");
      assertThat(event.routingKey()).isEqualTo("report.unconfirmed");
      assertThat(event.type()).isEqualTo("ReportUnconfirmed");
      assertThat(event.schemaVersion()).isEqualTo(1);
      assertThat(event.occurredAt()).isEqualTo(at);
      assertThat(event.eventId()).isEqualTo(EVENT);
      assertThat(event.actorUserId()).isEqualTo("sara");
      // The same full state as ReportConfirmed, one version later, so Badges keeps the newer one (§7.3)
      assertThat(event.payload()).isEqualTo(Map.of("reportId", confirmed.id().toString(), "reporterUserId", "rita",
          "type", "QueueAtEntrance", "confirmed", false, "revokedAt", "2027-05-08T23:15:05.123456Z",
          "version", 3L));
    });
  }

  @Test
  @DisplayName("US-51 AC-1 a repeated unconfirm is not recorded or published again")
  void unconfirmRepeated() {
    var id = confirmed(ReportType.QueueAtEntrance).id();
    var first = service().unconfirm(EVENT, actor("sara"), id);
    clock = Clock.offset(clock, Duration.ofHours(2));

    // A retry, and another reviewer who agrees, also once the report would have expired (D4)
    assertThat(service().unconfirm(EVENT, actor("sara"), id)).isEqualTo(first);
    assertThat(service().unconfirm(EVENT, actor("admin"), id)).isEqualTo(first);
    // No way back (D5)
    var service = service();
    var admin = actor("admin");
    assertThatThrownBy(() -> service.confirm(EVENT, admin, id)).isInstanceOf(RequestConflictException.class);

    assertThat(stored(id)).isEqualTo(first);
    assertThat(ports.reviews).hasSize(2);
    assertThat(ports.outbox).extracting(OutgoingEvent::type).containsExactly("ReportConfirmed", "ReportUnconfirmed");
  }

  @Test
  @DisplayName("US-51 AC-1 only who reviews the type unconfirms, the EventAdmin every type")
  void whoUnconfirms() {
    var queue = confirmed(ReportType.QueueAtEntrance).id();
    var hazard = confirmed(ReportType.Hazard).id();
    var service = service();

    assertThatThrownBy(() -> service.unconfirm(EVENT, actor("rita"), queue)).isInstanceOf(ForbiddenException.class);
    assertThatThrownBy(() -> service.unconfirm(EVENT, actor("rui"), UUID.randomUUID()))
        .isInstanceOf(ForbiddenException.class);
    assertThat(refusals).containsExactly(Refusal.MISSING_PERMISSION, Refusal.MISSING_PERMISSION);
    refusals.clear();
    assertThatThrownBy(() -> service.unconfirm(EVENT, actor("sara"), hazard)).isInstanceOf(NotFoundException.class);
    assertThatThrownBy(() -> service.unconfirm(EVENT, actor("stranger"), queue))
        .isInstanceOf(NotFoundException.class);
    assertThat(refusals).containsExactly(Refusal.NOT_VISIBLE, Refusal.NOT_A_MEMBER);
    assertThat(ports.reviews).hasSize(2);
    assertThat(ports.outbox).hasSize(2);

    // A reviewer of the type, also their own report in a closed event; the EventAdmin, any type (D2, D9)
    var own = service.confirm(EVENT, actor("admin"), report("sara", ReportType.QueueAtEntrance).id()).id();
    event(EventState.Status.Closed, 2);
    assertThat(service.unconfirm(EVENT, actor("sara"), own).status()).isEqualTo(ReportStatus.Unconfirmed);
    assertThat(service.unconfirm(EVENT, actor("sara"), queue).status()).isEqualTo(ReportStatus.Unconfirmed);
    assertThat(service.unconfirm(EVENT, actor("admin"), hazard).status()).isEqualTo(ReportStatus.Unconfirmed);
    // An unconfirm only takes credit away, so one's own is published too
    assertThat(ports.outbox).filteredOn(event -> event.type().equals("ReportUnconfirmed"))
        .extracting(event -> event.payload().get("reporterUserId")).containsExactly("sara", "rita", "rita");
  }

  @Test
  @DisplayName("US-49 AC-1 every member gets the confirmed reports that have not expired")
  void confirmedForEveryone() {
    var queue = confirmed(ReportType.QueueAtEntrance);
    var hazard = confirmed(ReportType.Hazard);
    var pending = report("rita", ReportType.QueueAtEntrance);
    var rejected = service().reject(EVENT, actor("admin"), report("rita", ReportType.CrowdedArea).id());
    member("ana", Role.RegularUser);

    // Any type, whoever reviews it, without the reporter: the item has no field for them (US-47 D4)
    assertThat(service().list(EVENT, "ana", null).items()).containsExactlyInAnyOrder(queue, hazard);
    assertThat(service().list(EVENT, "rui", NOW.minusSeconds(60)).items()).containsExactlyInAnyOrder(queue, hazard);
    assertThat(service().list(EVENT, "sara", null).items()).containsExactlyInAnyOrder(queue, hazard, pending);
    assertThat(service().list(EVENT, "rita", null).items())
        .containsExactlyInAnyOrder(queue, hazard, pending, rejected);
    assertThat(refusals).isEmpty();
  }

  @Test
  @DisplayName("US-49 AC-2 a confirmed report leaves the list at its expiry, a Hazard never")
  void confirmedUntilExpiry() {
    var queue = confirmed(ReportType.QueueAtEntrance);
    var hazard = confirmed(ReportType.Hazard);

    clock = Clock.fixed(queue.expiresAt().minusMillis(1), ZoneOffset.UTC);
    assertThat(service().list(EVENT, "rui", null).items()).containsExactlyInAnyOrder(queue, hazard);
    clock = Clock.fixed(queue.expiresAt(), ZoneOffset.UTC);
    assertThat(service().list(EVENT, "rui", null).items()).containsExactly(hazard);
    // Before the job stores it as Expired: the list reads the time itself (D1, D3)
    assertThat(stored(queue.id()).status()).isEqualTo(ReportStatus.Confirmed);
    clock = Clock.fixed(NOW.plus(Duration.ofDays(9)), ZoneOffset.UTC);
    assertThat(service().list(EVENT, "rui", null).items()).containsExactly(hazard);
  }

  @Test
  @DisplayName("US-49 AC-2 before the job runs, its reporter and reviewers get a confirmed report past its time as Expired")
  void expiredBeforeTheJob() {
    var queue = confirmed(ReportType.QueueAtEntrance);
    clock = Clock.fixed(queue.expiresAt(), ZoneOffset.UTC);

    var expired = queue.expire(queue.expiresAt());
    assertThat(service().list(EVENT, "rita", null).items()).containsExactly(expired);
    assertThat(service().list(EVENT, "sara", NOW.minusSeconds(60)).items()).containsExactly(expired);
    assertThat(expired.status()).isEqualTo(ReportStatus.Expired);
    // Only the answer: the job is what stores it (D3)
    assertThat(stored(queue.id())).isEqualTo(queue);
  }

  @Test
  @DisplayName("US-49 AC-2 a repeated confirm still answers once the job has expired the report")
  void repeatedConfirmAfterTheJob() {
    var confirmed = confirmed(ReportType.QueueAtEntrance);
    var never = report("rita", ReportType.QueueAtEntrance).id();
    clock = Clock.fixed(confirmed.expiresAt().plusSeconds(60), ZoneOffset.UTC);
    service().expireDue();
    var expired = stored(confirmed.id());
    var reviews = ports.reviews.size();

    for (var reviewer : List.of("sara", "admin")) {
      assertThat(service().confirm(EVENT, actor(reviewer), confirmed.id())).isEqualTo(expired);
    }
    assertThat(expired.status()).isEqualTo(ReportStatus.Expired);
    assertThat(ports.reviews).hasSize(reviews);
    assertThat(ports.outbox).hasSize(1);

    // Never confirmed, or the other decision: still a conflict
    var service = service();
    var sara = actor("sara");
    var id = confirmed.id();
    assertThatThrownBy(() -> service.confirm(EVENT, sara, never)).isInstanceOf(RequestConflictException.class)
        .hasMessage("The report is already Expired");
    assertThatThrownBy(() -> service.reject(EVENT, sara, id)).isInstanceOf(RequestConflictException.class)
        .hasMessage("The report is already Expired");
  }

  @Test
  @DisplayName("US-49 AC-2 the job expires the reports whose time has passed")
  @ExtendWith(OutputCaptureExtension.class)
  void expireDue(CapturedOutput output) {
    var pending = report("rita", ReportType.QueueAtEntrance);
    var confirmed = confirmed(ReportType.CrowdedArea);
    var hazard = confirmed(ReportType.Hazard);
    var rejected = service().reject(EVENT, actor("admin"), report("rita", ReportType.CrowdedArea).id());
    var first = NOW.plus(Duration.ofMinutes(25));
    clock = Clock.fixed(first, ZoneOffset.UTC);
    var notDue = report("rui", ReportType.QueueAtEntrance);
    var reviews = ports.reviews.size();
    var events = ports.outbox.size();

    // CrowdedArea (20 min) is due, QueueAtEntrance (30 min) not yet; at its expiry, it is
    assertThat(service().expireDue()).isEqualTo(1);
    var second = pending.expiresAt();
    clock = Clock.fixed(second, ZoneOffset.UTC);
    assertThat(service().expireDue()).isEqualTo(1);
    assertThat(service().expireDue()).isZero();

    var firstMicros = first.truncatedTo(ChronoUnit.MICROS);
    assertThat(stored(confirmed.id())).isEqualTo(confirmed.expire(firstMicros));
    assertThat(stored(pending.id())).isEqualTo(pending.expire(second));
    assertThat(List.of(stored(hazard.id()), stored(rejected.id()), stored(notDue.id())))
        .containsExactly(hazard, rejected, notDue);
    // One change each, by the system, and nothing for Badges: an expired confirmed report keeps its credit (D3)
    assertThat(ports.reviews.subList(reviews, ports.reviews.size())).containsExactly(
        new InMemoryPorts.Review(confirmed.id(), null, firstMicros, ReportStatus.Confirmed, ReportStatus.Expired),
        new InMemoryPorts.Review(pending.id(), null, second, ReportStatus.Pending, ReportStatus.Expired));
    assertThat(ports.outbox).hasSize(events);
    // One line for each run that expired something, none for the run that found nothing
    assertThat(output.getAll().split(" reports expired", -1)).hasSize(3);
  }

  @Test
  @DisplayName("US-49 AC-2 an expired report that was confirmed can be unconfirmed")
  void unconfirmExpired() {
    var confirmed = confirmed(ReportType.QueueAtEntrance);
    var never = report("rui", ReportType.QueueAtEntrance);
    clock = Clock.fixed(confirmed.expiresAt().plusSeconds(60), ZoneOffset.UTC);
    service().expireDue();

    var unconfirmed = service().unconfirm(EVENT, actor("sara"), confirmed.id());
    assertThat(unconfirmed.status()).isEqualTo(ReportStatus.Unconfirmed);
    assertThat(unconfirmed.version()).isEqualTo(4);
    assertThat(ports.outbox).extracting(OutgoingEvent::type).containsExactly("ReportConfirmed", "ReportUnconfirmed");
    assertThat(ports.outbox.getLast().payload()).containsEntry("version", 4L).containsEntry("confirmed", false);

    var service = service();
    var sara = actor("sara");
    var id = never.id();
    assertThatThrownBy(() -> service.unconfirm(EVENT, sara, id)).isInstanceOf(RequestConflictException.class)
        .hasMessage("The report is already Expired");
  }

  @Test
  @DisplayName("US-05 D13 an event for an anonymised report has an empty reporter")
  void anonymisedReporter() {
    var whole = report("rita", ReportType.QueueAtEntrance);
    var anonymised = new CommunityReport(whole.id(), whole.eventId(), null, null, whole.type(), null,
        ReportStatus.Confirmed, whole.submittedAt(), NOW, whole.expiresAt(), 2);

    assertThat(OutgoingEvent.reportConfirmed(UUID.randomUUID(), anonymised, "sara").payload())
        .containsEntry("reporterUserId", "");
    assertThat(OutgoingEvent.reportUnconfirmed(UUID.randomUUID(), anonymised, "sara").payload())
        .containsEntry("reporterUserId", "");
  }

  static final UUID STEWARDS = UUID.randomUUID();
  static final UUID LOGISTICS = UUID.randomUUID();

  /** Two teams that can check a report on site (US-52). */
  void checkingTeams() {
    for (var id : List.of(STEWARDS, LOGISTICS)) {
      ports.upsertIfNewer(new Team(id, EVENT, "Field", List.of(new TeamPermission(Permission.REPORTS_RESPOND,
          Set.of())), Set.of(), false, 1));
    }
  }

  @Test
  @DisplayName("US-52 AC-1 a reviewer sends a pending report to a team that can check it")
  void dispatch() {
    checkingTeams();
    var report = report("rita", ReportType.QueueAtEntrance);

    assertThat(service().dispatch(EVENT, actor("sara"), report.id(), STEWARDS, Purpose.Verify)).isEqualTo(report);

    var at = NOW.truncatedTo(ChronoUnit.MICROS);
    assertThat(tasks.tasks).singleElement().satisfies(task -> {
      assertThat(task).isEqualTo(ReportTask.dispatch(task.id(), Purpose.Verify, STEWARDS, report, at));
      assertThat(tasks.dispatchedBy).containsEntry(task.id(), "sara");
    });
    assertThat(stored(report.id())).isEqualTo(report);
    assertThat(ports.reviews).isEmpty();
    assertThat(ports.outbox).isEmpty();
    // The access of confirm (D2): the EventAdmin too; not who reviews no type or another type
    service().dispatch(EVENT, actor("admin"), report("rita", ReportType.Hazard).id(), STEWARDS, Purpose.Verify);
    var service = service();
    var id = report.id();
    var hazard = report("rui", ReportType.Hazard).id();
    var sara = actor("sara");
    var rui = actor("rui");
    assertThatThrownBy(() -> service.dispatch(EVENT, rui, id, STEWARDS, Purpose.Verify)).isInstanceOf(ForbiddenException.class);
    assertThatThrownBy(() -> service.dispatch(EVENT, sara, hazard, STEWARDS, Purpose.Verify)).isInstanceOf(NotFoundException.class);
    // Decided or expired: nothing to check
    service.reject(EVENT, sara, id);
    assertThatThrownBy(() -> service.dispatch(EVENT, sara, id, STEWARDS, Purpose.Verify)).isInstanceOf(RequestConflictException.class)
        .hasMessage("The report is already Rejected");
    var due = report("rita", ReportType.QueueAtEntrance);
    clock = Clock.fixed(due.expiresAt(), ZoneOffset.UTC);
    var late = service();
    var dueId = due.id();
    assertThatThrownBy(() -> late.dispatch(EVENT, sara, dueId, STEWARDS, Purpose.Verify))
        .isInstanceOf(RequestConflictException.class).hasMessage("The report has expired");
    assertThat(tasks.tasks).hasSize(2);
  }

  @Test
  @DisplayName("US-52 AC-1 a team that cannot check a report is refused")
  void dispatchToAnotherTeam() {
    var gone = UUID.randomUUID();
    var elsewhere = UUID.randomUUID();
    var respond = List.of(new TeamPermission(Permission.REPORTS_RESPOND, Set.of()));
    ports.upsertIfNewer(new Team(gone, EVENT, "Gone", respond, Set.of(), true, 1));
    ports.upsertIfNewer(new Team(elsewhere, UUID.randomUUID(), "Elsewhere", respond, Set.of(), false, 1));
    var id = report("rita", ReportType.QueueAtEntrance).id();
    var service = service();
    var sara = actor("sara");
    for (var team : List.of(UUID.randomUUID(), SECURITY, gone, elsewhere)) {
      assertThatThrownBy(() -> service.dispatch(EVENT, sara, id, team, Purpose.Verify)).isInstanceOf(IneligibleTeamException.class)
          .hasMessage("The team cannot check reports");
    }
    assertThat(tasks.tasks).isEmpty();
  }

  @Test
  @DisplayName("US-52 AC-1 a report sent again keeps, moves or renews its check")
  void dispatchAgain() {
    checkingTeams();
    var id = report("rita", ReportType.QueueAtEntrance).id();
    var service = service();
    var sara = actor("sara");
    service.dispatch(EVENT, sara, id, STEWARDS, Purpose.Verify);
    var first = tasks.tasks.getFirst();

    assertThat(service.dispatch(EVENT, sara, id, STEWARDS, Purpose.Verify)).isEqualTo(stored(id));
    assertThat(tasks.tasks).containsExactly(first);

    service.dispatch(EVENT, sara, id, LOGISTICS, Purpose.Verify);
    assertThat(tasks.tasks).extracting(ReportTask::teamId, ReportTask::status).containsExactly(
        tuple(STEWARDS, ReportTask.Status.Cancelled), tuple(LOGISTICS, ReportTask.Status.Open));

    var second = tasks.tasks.getLast();
    var accepted = second.accept("ines", NOW);
    tasks.save(accepted, ReportTask.Status.Open);
    assertThatThrownBy(() -> service.dispatch(EVENT, sara, id, STEWARDS, Purpose.Verify))
        .isInstanceOf(RequestConflictException.class).hasMessage("A member of another team already accepted the check");
    service.dispatch(EVENT, sara, id, LOGISTICS, Purpose.Verify);
    assertThat(tasks.tasks).hasSize(2).last().isEqualTo(accepted);

    // Answered: sent again, even to the same team, it is a new check
    tasks.save(accepted.answer("ines", true, NOW), ReportTask.Status.Accepted);
    service.dispatch(EVENT, sara, id, LOGISTICS, Purpose.Verify);
    assertThat(tasks.tasks).extracting(ReportTask::status).containsExactly(ReportTask.Status.Cancelled,
        ReportTask.Status.Answered, ReportTask.Status.Open);
  }

  @Test
  @DisplayName("US-52 AC-2 only the reviewers of the type read the check")
  void checks() {
    checkingTeams();
    ports.upsertIfNewer(new Team(LOGISTICS, EVENT, "Logistics", List.of(new TeamPermission(Permission.REPORTS_REVIEW,
        Set.of("WcProblem"))), Set.of(), false, 2));
    member("cleaner", Role.RegularUser, LOGISTICS);
    var sent = report("rita", ReportType.QueueAtEntrance);
    var never = report("rita", ReportType.QueueAtEntrance);
    service().dispatch(EVENT, actor("sara"), sent.id(), STEWARDS, Purpose.Verify);
    var reader = new ReportTaskService(tasks, ports, ports, ports, audit, clock);

    for (var reviewer : List.of("sara", "admin")) {
      assertThat(reader.sent(EVENT, reviewer, List.of(sent, never))).containsOnlyKeys(sent.id())
          .containsEntry(sent.id(), tasks.tasks);
    }
    for (var other : List.of("rita", "rui", "cleaner", "stranger")) {
      assertThat(reader.sent(EVENT, other, List.of(sent, never))).as(other).isEmpty();
    }
  }

  @Test
  @DisplayName("US-52 AC-2 a decision or an expiry ends a live check and keeps an answer")
  void decisionEndsTheCheck() {
    checkingTeams();
    var sara = actor("sara");
    var confirmed = report("rita", ReportType.QueueAtEntrance).id();
    var rejected = report("rita", ReportType.QueueAtEntrance).id();
    var expired = report("rita", ReportType.QueueAtEntrance);
    var hazard = report("rui", ReportType.Hazard).id();
    var answered = report("rui", ReportType.QueueAtEntrance).id();
    for (var id : List.of(confirmed, rejected, expired.id(), hazard, answered)) {
      service().dispatch(EVENT, actor("admin"), id, STEWARDS, Purpose.Verify);
    }
    var last = tasks.tasks.getLast();
    tasks.save(last.accept("ines", NOW).answer("ines", true, NOW), ReportTask.Status.Open);

    service().confirm(EVENT, sara, confirmed);
    service().reject(EVENT, sara, rejected);
    service().confirm(EVENT, sara, answered);
    clock = Clock.fixed(expired.expiresAt(), ZoneOffset.UTC);
    service().expireDue();

    assertThat(tasks.tasks).extracting(ReportTask::status).containsExactly(ReportTask.Status.Cancelled,
        ReportTask.Status.Cancelled, ReportTask.Status.Cancelled, ReportTask.Status.Open, ReportTask.Status.Answered);
    assertThat(tasks.tasks.get(2).updatedAt()).isEqualTo(expired.expiresAt());
  }

  @Test
  @DisplayName("US-53 AC-1 a reviewer sends a confirmed report to a team to be fixed")
  void dispatchFix() {
    checkingTeams();
    var report = confirmed(ReportType.QueueAtEntrance);
    var published = List.copyOf(ports.outbox);
    var decided = List.copyOf(ports.reviews);

    assertThat(service().dispatch(EVENT, actor("sara"), report.id(), STEWARDS, Purpose.Fix)).isEqualTo(report);

    assertThat(tasks.tasks).singleElement().satisfies(task -> {
      assertThat(task).isEqualTo(ReportTask.dispatch(task.id(), Purpose.Fix, STEWARDS, report,
          NOW.truncatedTo(ChronoUnit.MICROS)));
      assertThat(tasks.dispatchedBy).containsEntry(task.id(), "sara");
    });
    assertThat(stored(report.id())).isEqualTo(report);
    assertThat(ports.outbox).isEqualTo(published);
    assertThat(ports.reviews).isEqualTo(decided);

    var service = service();
    var sara = actor("sara");
    var pending = report("rita", ReportType.QueueAtEntrance).id();
    assertThatThrownBy(() -> service.dispatch(EVENT, sara, pending, STEWARDS, Purpose.Fix))
        .isInstanceOf(RequestConflictException.class).hasMessage("The report is not confirmed");
    // A confirmed report has nothing left to check
    var id = report.id();
    assertThatThrownBy(() -> service.dispatch(EVENT, sara, id, STEWARDS, Purpose.Verify))
        .isInstanceOf(RequestConflictException.class).hasMessage("The report is already Confirmed");
    assertThatThrownBy(() -> service.dispatch(EVENT, sara, id, SECURITY, Purpose.Fix))
        .isInstanceOf(IneligibleTeamException.class).hasMessage("The team cannot fix reports");
    assertThat(tasks.tasks).hasSize(1);
  }

  @Test
  @DisplayName("US-53 AC-1 a report sent again to be fixed keeps or moves its fix")
  void dispatchFixAgain() {
    checkingTeams();
    var id = confirmed(ReportType.QueueAtEntrance).id();
    var service = service();
    var sara = actor("sara");
    service.dispatch(EVENT, sara, id, STEWARDS, Purpose.Fix);
    service.dispatch(EVENT, sara, id, STEWARDS, Purpose.Fix);
    assertThat(tasks.tasks).hasSize(1);

    service.dispatch(EVENT, sara, id, LOGISTICS, Purpose.Fix);
    assertThat(tasks.tasks).extracting(ReportTask::teamId, ReportTask::status).containsExactly(
        tuple(STEWARDS, ReportTask.Status.Cancelled), tuple(LOGISTICS, ReportTask.Status.Open));

    tasks.save(tasks.tasks.getLast().accept("ines", NOW), ReportTask.Status.Open);
    assertThatThrownBy(() -> service.dispatch(EVENT, sara, id, STEWARDS, Purpose.Fix))
        .isInstanceOf(RequestConflictException.class).hasMessage("A member of another team already accepted the fix");
  }

  @Test
  @DisplayName("US-53 AC-1 an unconfirm ends a live fix, an expiry only one not accepted")
  void endOfTheFix() {
    checkingTeams();
    var admin = actor("admin");
    var unconfirmed = confirmed(ReportType.QueueAtEntrance).id();
    var expired = confirmed(ReportType.QueueAtEntrance);
    var hazard = confirmed(ReportType.Hazard).id();
    var accepted = confirmed(ReportType.QueueAtEntrance).id();
    for (var id : List.of(unconfirmed, expired.id(), hazard, accepted)) {
      service().dispatch(EVENT, admin, id, STEWARDS, Purpose.Fix);
    }
    tasks.save(tasks.tasks.getLast().accept("ines", NOW), ReportTask.Status.Open);

    service().unconfirm(EVENT, admin, unconfirmed);
    clock = Clock.fixed(expired.expiresAt(), ZoneOffset.UTC);
    service().expireDue();

    assertThat(tasks.tasks).extracting(ReportTask::status).containsExactly(ReportTask.Status.Cancelled,
        ReportTask.Status.Cancelled, ReportTask.Status.Open, ReportTask.Status.Accepted);
  }

  @Test
  @DisplayName("US-53 AC-1 the reviewers read the fix beside the answer of the check")
  void checkAndFix() {
    checkingTeams();
    var sara = actor("sara");
    var id = report("rita", ReportType.QueueAtEntrance).id();
    service().dispatch(EVENT, sara, id, STEWARDS, Purpose.Verify);
    var answered = tasks.tasks.getFirst().accept("ines", NOW).answer("ines", true, NOW);
    tasks.save(answered, ReportTask.Status.Open);
    var report = service().confirm(EVENT, sara, id);
    service().dispatch(EVENT, sara, id, LOGISTICS, Purpose.Fix);
    var reader = new ReportTaskService(tasks, ports, ports, ports, audit, clock);

    assertThat(reader.sent(EVENT, "sara", List.of(report)).get(id)).extracting(ReportTask::purpose, ReportTask::status)
        .containsExactlyInAnyOrder(tuple(Purpose.Verify, ReportTask.Status.Answered),
            tuple(Purpose.Fix, ReportTask.Status.Open));
    assertThat(reader.sent(EVENT, "rita", List.of(report))).isEmpty();
  }
}
