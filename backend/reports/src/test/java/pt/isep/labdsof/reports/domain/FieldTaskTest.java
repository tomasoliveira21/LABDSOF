package pt.isep.labdsof.reports.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** US-32: a member of the task's team accepts it (spec US-32 D2). */
class FieldTaskTest {

  static final Instant DISPATCHED = Instant.parse("2027-05-08T23:14:05Z");
  static final Instant LATER = DISPATCHED.plusSeconds(30).plusNanos(1_234_567_891);

  static FieldTask task(FieldTask.Status status, String acceptedBy) {
    return new FieldTask(UUID.randomUUID(), UUID.randomUUID(), status, acceptedBy, DISPATCHED, DISPATCHED,
        HelpRequestTest.submit("Friend fainted"));
  }

  @Test
  @DisplayName("US-32 AC-1 an open task is accepted by the member")
  void accept() {
    var open = task(FieldTask.Status.Open, null);

    var accepted = open.accept("ines", LATER);

    assertThat(accepted.status()).isEqualTo(FieldTask.Status.Accepted);
    assertThat(accepted.acceptedBy()).isEqualTo("ines");
    assertThat(accepted.updatedAt()).isEqualTo(LATER.truncatedTo(ChronoUnit.MICROS));
    assertThat(accepted).usingRecursiveComparison().ignoringFields("status", "acceptedBy", "updatedAt")
        .isEqualTo(open);
  }

  @Test
  @DisplayName("US-32 AC-1 accepting again is a retry")
  void retry() {
    var accepted = task(FieldTask.Status.Accepted, "ines");
    assertThat(accepted.accept("ines", LATER)).isSameAs(accepted);
  }

  @Test
  @DisplayName("US-32 AC-2 a task accepted by another member cannot be accepted")
  void acceptedByAnother() {
    var accepted = task(FieldTask.Status.Accepted, "ines");
    assertThatThrownBy(() -> accepted.accept("rui", LATER)).isInstanceOf(RequestConflictException.class)
        .hasMessage("Another member already accepted this task");
  }

  @ParameterizedTest
  @EnumSource(value = FieldTask.Status.class, names = {"Cancelled", "Resolved"})
  @DisplayName("US-32 AC-2 a cancelled or resolved task cannot be accepted")
  void notOpen(FieldTask.Status status) {
    // Even by the member who had accepted it
    for (var acceptedBy : new String[] {null, "ines"}) {
      var ended = task(status, acceptedBy);
      assertThatThrownBy(() -> ended.accept("ines", LATER)).isInstanceOf(RequestConflictException.class)
          .hasMessage("The task is no longer open");
    }
  }
}
