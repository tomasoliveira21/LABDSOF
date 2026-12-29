package pt.isep.labdsof.reports.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import pt.isep.labdsof.reports.domain.ReportTask.Status;

/** US-52 (#110): a team checks a pending report on site (spec US-52 D5, D7). */
class ReportTaskTest {

  static final Instant AT = Instant.parse("2027-05-08T23:14:05Z");
  static final Instant LATER = AT.plusSeconds(30).plusNanos(1_234_567_891);
  static final CommunityReport REPORT = CommunityReport.submit(UUID.randomUUID(), UUID.randomUUID(), "rita",
      UUID.randomUUID(), ReportType.QueueAtEntrance, new Location(3, 0.42, 0.77), AT);

  static ReportTask task(Status status, String acceptedBy, Boolean found) {
    return new ReportTask(UUID.randomUUID(), UUID.randomUUID(), status, acceptedBy, found, AT, AT, REPORT);
  }

  static void conflict(Runnable action, String message) {
    assertThatThrownBy(action::run).isInstanceOf(RequestConflictException.class).hasMessage(message);
  }

  @Test
  @DisplayName("US-52 AC-1 an open check is accepted by one member, whose retry changes nothing")
  void accept() {
    var id = UUID.randomUUID();
    var team = UUID.randomUUID();
    var open = ReportTask.dispatch(id, team, REPORT, AT);
    assertThat(open).isEqualTo(new ReportTask(id, team, Status.Open, null, null, AT, AT, REPORT));

    var accepted = open.accept("ines", LATER);

    assertThat(accepted).isEqualTo(new ReportTask(id, team, Status.Accepted, "ines", null, AT,
        LATER.truncatedTo(ChronoUnit.MICROS), REPORT));
    assertThat(accepted.accept("ines", LATER.plusSeconds(1))).isSameAs(accepted);
    conflict(() -> accepted.accept("rui", LATER), "Another member already accepted this task");
    for (var ended : List.of(task(Status.Cancelled, null, null), task(Status.Cancelled, "ines", null),
        task(Status.Answered, "ines", true))) {
      conflict(() -> ended.accept("ines", LATER), "The task is no longer open");
      assertThat(ended.isLive()).isFalse();
    }
    assertThat(open.isLive()).isTrue();
    assertThat(accepted.isLive()).isTrue();
  }

  @Test
  @DisplayName("US-52 AC-2 a member cannot check the report they made")
  void ownReport() {
    conflict(() -> task(Status.Open, null, null).accept("rita", LATER),
        "You made this report: another member must check it");
  }

  @Test
  @DisplayName("US-52 AC-2 the member who accepted the check answers true or not true, once")
  void answer() {
    for (var found : List.of(true, false)) {
      var accepted = task(Status.Accepted, "ines", null);

      var answered = accepted.answer("ines", found, LATER);

      assertThat(answered).isEqualTo(new ReportTask(accepted.id(), accepted.teamId(), Status.Answered, "ines", found,
          AT, LATER.truncatedTo(ChronoUnit.MICROS), REPORT));
      assertThat(answered.answer("ines", found, LATER.plusSeconds(1))).isSameAs(answered);
      conflict(() -> answered.answer("ines", !found, LATER), "You already answered this task");
      conflict(() -> answered.answer("rui", found, LATER), "Another member accepted this task");
    }
  }

  @Test
  @DisplayName("US-52 AC-2 only an accepted check of that member is answered")
  void answerRefused() {
    conflict(() -> task(Status.Open, null, null).answer("ines", true, LATER), "Accept the task first");
    conflict(() -> task(Status.Cancelled, "ines", null).answer("ines", true, LATER), "The task is no longer open");
    conflict(() -> task(Status.Accepted, "ines", null).answer("rui", true, LATER),
        "Another member accepted this task");
  }

  @Test
  @DisplayName("US-52 AC-2 a check of a report already decided or expired takes no accept and no answer")
  void reportDecided() {
    var confirmed = REPORT.confirm(AT.plusSeconds(1));
    for (var status : List.of(Status.Open, Status.Accepted)) {
      var check = new ReportTask(UUID.randomUUID(), UUID.randomUUID(), status, "ines", null, AT, AT, confirmed);
      conflict(() -> check.accept("ines", LATER), "The report is already Confirmed");
    }
    var answered = new ReportTask(UUID.randomUUID(), UUID.randomUUID(), Status.Answered, "ines", true, AT, AT,
        confirmed);
    conflict(() -> answered.answer("ines", true, LATER), "The report is already Confirmed");

    var due = REPORT.expiresAt();
    conflict(() -> task(Status.Open, null, null).accept("ines", due), "The report has expired");
    conflict(() -> task(Status.Accepted, "ines", null).answer("ines", true, due), "The report has expired");
  }
}
