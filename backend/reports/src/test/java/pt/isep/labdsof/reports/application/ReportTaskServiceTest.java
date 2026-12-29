package pt.isep.labdsof.reports.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import pt.isep.labdsof.reports.application.AccessAudit.Refusal;
import pt.isep.labdsof.reports.domain.AccountStatus;
import pt.isep.labdsof.reports.domain.AccountStatusChange;
import pt.isep.labdsof.reports.domain.Actor;
import pt.isep.labdsof.reports.domain.CommunityReport;
import pt.isep.labdsof.reports.domain.Location;
import pt.isep.labdsof.reports.domain.Membership;
import pt.isep.labdsof.reports.domain.Membership.Role;
import pt.isep.labdsof.reports.domain.Permission;
import pt.isep.labdsof.reports.domain.ReportStatus;
import pt.isep.labdsof.reports.domain.ReportTask;
import pt.isep.labdsof.reports.domain.ReportTask.Purpose;
import pt.isep.labdsof.reports.domain.ReportTask.Status;
import pt.isep.labdsof.reports.domain.ReportType;
import pt.isep.labdsof.reports.domain.RequestConflictException;
import pt.isep.labdsof.reports.domain.Team;
import pt.isep.labdsof.reports.domain.Team.TeamPermission;

/** US-52 (#110): the field team lists, accepts and answers the reports sent to it (spec US-52 D6, D7, D10). */
class ReportTaskServiceTest {

  static final Instant NOW = Instant.parse("2027-05-08T23:14:05Z");
  static final Instant LATER = NOW.plusSeconds(60);
  static final UUID EVENT = UUID.randomUUID();
  static final UUID SECURITY = UUID.randomUUID();
  static final UUID LOGISTICS = UUID.randomUUID();
  static final UUID NURSING = UUID.randomUUID();

  final InMemoryPorts ports = new InMemoryPorts();
  final InMemoryReportTasks tasks = new InMemoryReportTasks(ports);
  final List<Refusal> refusals = new ArrayList<>();
  final ReportTaskService service = service(tasks);

  ReportTaskService service(ReportTasks over) {
    return new ReportTaskService(over, ports, ports, ports, (user, event, at, refusal) -> refusals.add(refusal),
        Clock.fixed(LATER, ZoneOffset.UTC));
  }

  void team(UUID id, Permission... permissions) {
    ports.upsertIfNewer(new Team(id, EVENT, "Team",
        Arrays.stream(permissions).map(p -> new TeamPermission(p, Set.of())).toList(), Set.of(), false, 1));
  }

  void member(String user, UUID... teams) {
    ports.upsertIfNewer(new Membership(EVENT, user, Role.RegularUser, Membership.Status.Active, Set.of(teams), 1));
  }

  @BeforeEach
  void teams() {
    team(SECURITY, Permission.REPORTS_RESPOND);
    team(LOGISTICS, Permission.REPORTS_RESPOND);
    team(NURSING, Permission.HELP_REQUESTS_RESPOND);
    member("ines", SECURITY);
    member("rui", SECURITY);
    member("cleaner", LOGISTICS);
    member("nurse", NURSING);
    member("rita");
  }

  ReportTask check(UUID team) {
    var report = CommunityReport.submit(UUID.randomUUID(), EVENT, "rita", UUID.randomUUID(),
        ReportType.QueueAtEntrance, new Location(3, 0.42, 0.77), NOW);
    ports.reports.add(report);
    var task = ReportTask.dispatch(UUID.randomUUID(), Purpose.Verify, team, report, NOW);
    tasks.dispatch(task, "sara");
    return task;
  }

  @Test
  @DisplayName("US-52 AC-1 a check is listed and accepted only by a member of its team")
  @ExtendWith(OutputCaptureExtension.class)
  void listAndAccept(CapturedOutput output) {
    var first = check(SECURITY);
    var second = check(SECURITY);
    var theirs = check(LOGISTICS);
    assertThat(service.list(EVENT, "ines")).containsExactly(first, second);
    assertThat(service.list(EVENT, "cleaner")).containsExactly(theirs);
    assertThat(service.list(EVENT, "nurse")).isEmpty();
    assertThatThrownBy(() -> service.list(EVENT, "rita")).isInstanceOf(ForbiddenException.class);
    assertThat(service.isOfReport(EVENT, first.id())).isTrue();
    assertThat(service.isOfReport(UUID.randomUUID(), first.id())).isFalse();
    assertThat(refusals).isEmpty();

    var id = first.id();
    var accepted = service.accept(EVENT, "ines", id);

    assertThat(accepted).isEqualTo(new ReportTask(id, Purpose.Verify, SECURITY, Status.Accepted, "ines", null, NOW, LATER,
        first.report()));
    assertThat(service.list(EVENT, "rui")).containsExactly(accepted, second);
    assertThat(service.accept(EVENT, "ines", id)).isEqualTo(accepted);
    assertThat(output.getAll().split(" -> Accepted", -1)).hasSize(2);
    assertThat(output.getAll()).contains("Verify task " + id).doesNotContain("ines").doesNotContain("rita");
    assertThatThrownBy(() -> service.accept(EVENT, "rui", id)).isInstanceOf(RequestConflictException.class);
    assertThat(refusals).isEmpty();
    for (var user : List.of("cleaner", "nurse", "stranger")) {
      assertThatThrownBy(() -> service.accept(EVENT, user, id)).isInstanceOf(NotFoundException.class);
    }
    assertThatThrownBy(() -> service.accept(EVENT, "rita", id)).isInstanceOf(ForbiddenException.class);
    assertThat(refusals).containsExactly(Refusal.NOT_VISIBLE, Refusal.NOT_VISIBLE, Refusal.NOT_A_MEMBER,
        Refusal.MISSING_PERMISSION);
    // The member's copy is locked, so a change of their teams waits (D10)
    assertThat(ports.calls).contains("share " + EVENT + " ines");
  }

  @Test
  @DisplayName("US-52 AC-2 the answer is saved once for the member who accepted")
  void answer() {
    var id = check(SECURITY).id();
    assertThatThrownBy(() -> service.answer(EVENT, "ines", id, true)).isInstanceOf(RequestConflictException.class);
    service.accept(EVENT, "ines", id);

    var answered = service.answer(EVENT, "ines", id, false);

    assertThat(answered.status()).isEqualTo(Status.Answered);
    assertThat(answered.found()).isFalse();
    assertThat(tasks.tasks).containsExactly(answered);
    assertThat(service.answer(EVENT, "ines", id, false)).isEqualTo(answered);
    assertThat(service.list(EVENT, "ines")).isEmpty();
    assertThatThrownBy(() -> service.answer(EVENT, "ines", id, true)).isInstanceOf(RequestConflictException.class);
    assertThatThrownBy(() -> service.answer(EVENT, "nurse", id, true)).isInstanceOf(ForbiddenException.class);
    assertThatThrownBy(() -> service.answer(EVENT, "cleaner", id, true)).isInstanceOf(NotFoundException.class);
    assertThat(tasks.tasks).containsExactly(answered);
  }

  @Test
  @DisplayName("US-52 AC-1 an account disabled after the filter let it in accepts and answers nothing")
  void disabledMeanwhile() {
    var open = check(SECURITY);
    ports.upsertIfNewer(new AccountStatusChange("ines", AccountStatus.Active, 1), NOW);
    var accepted = service.accept(EVENT, "ines", check(SECURITY).id());
    ports.upsertIfNewer(new AccountStatusChange("ines", AccountStatus.Disabled, 2), NOW);

    assertThatThrownBy(() -> service.accept(EVENT, "ines", open.id())).isInstanceOf(ForbiddenException.class);
    assertThatThrownBy(() -> service.answer(EVENT, "ines", accepted.id(), true))
        .isInstanceOf(ForbiddenException.class);
    assertThat(tasks.tasks).containsExactly(open, accepted);
  }

  @Test
  @DisplayName("US-52 AC-2 a check cancelled meanwhile is a conflict")
  void cancelledMeanwhile() {
    var id = check(SECURITY).id();
    // The team is deleted after the check was read under the report's lock
    var racing = service(new InMemoryReportTasks(ports) {
      {
        tasks.addAll(ReportTaskServiceTest.this.tasks.tasks);
      }

      @Override
      public boolean save(ReportTask changed, Status from) {
        cancelOfTeam(EVENT, SECURITY, LATER);
        return super.save(changed, from);
      }
    });
    assertThatThrownBy(() -> racing.accept(EVENT, "ines", id)).isInstanceOf(RequestConflictException.class)
        .hasMessage("The task is no longer open");
  }

  /** A confirmed report sent to the team to be fixed. */
  ReportTask fix(UUID team) {
    var report = CommunityReport.submit(UUID.randomUUID(), EVENT, "rita", UUID.randomUUID(), ReportType.WcProblem,
        new Location(3, 0.42, 0.77), NOW).confirm(NOW);
    ports.reports.add(report);
    var task = ReportTask.dispatch(UUID.randomUUID(), Purpose.Fix, team, report, NOW);
    tasks.dispatch(task, "sara");
    return task;
  }

  @Test
  @DisplayName("US-53 AC-1 the member who accepted the fix resolves the report")
  void resolve() {
    var fix = fix(SECURITY);
    var id = fix.id();
    var ines = new Actor("ines", "Name of ines");
    assertThat(service.list(EVENT, "ines")).containsExactly(fix);
    assertThatThrownBy(() -> service.resolve(EVENT, ines, id)).isInstanceOf(RequestConflictException.class);
    service.accept(EVENT, "ines", id);
    assertThat(ports.reviews).isEmpty();

    var resolved = service.resolve(EVENT, ines, id);

    assertThat(resolved.status()).isEqualTo(Status.Resolved);
    assertThat(tasks.tasks).containsExactly(resolved);
    var report = ports.reports.getFirst();
    assertThat(report).isEqualTo(fix.report().resolve(LATER));
    assertThat(ports.reviews).containsExactly(new InMemoryPorts.Review(report.id(), ines, LATER,
        ReportStatus.Confirmed, ReportStatus.Resolved));
    assertThat(ports.outbox).isEmpty();
    assertThat(service.list(EVENT, "ines")).isEmpty();

    assertThat(service.resolve(EVENT, ines, id).status()).isEqualTo(Status.Resolved);
    assertThat(ports.reviews).hasSize(1);
    var rui = new Actor("rui", null);
    assertThatThrownBy(() -> service.resolve(EVENT, rui, id)).isInstanceOf(RequestConflictException.class);
    for (var user : List.of("cleaner", "nurse", "stranger")) {
      var other = new Actor(user, null);
      assertThatThrownBy(() -> service.resolve(EVENT, other, id)).isInstanceOf(NotFoundException.class);
    }
    var rita = new Actor("rita", null);
    assertThatThrownBy(() -> service.resolve(EVENT, rita, id)).isInstanceOf(ForbiddenException.class);
  }

  @Test
  @DisplayName("US-53 AC-1 a check is not resolved and a fix is not answered")
  void eachEndsItsWay() {
    var check = service.accept(EVENT, "ines", check(SECURITY).id());
    var fix = service.accept(EVENT, "ines", fix(SECURITY).id());
    var ines = new Actor("ines", null);
    assertThatThrownBy(() -> service.resolve(EVENT, ines, check.id())).isInstanceOf(NotFoundException.class);
    assertThatThrownBy(() -> service.answer(EVENT, "ines", fix.id(), true)).isInstanceOf(NotFoundException.class);
    assertThat(tasks.tasks).containsExactly(check, fix);
  }
}
