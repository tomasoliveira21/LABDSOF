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

/** US-32 and US-33: a member of the task's team accepts it, and then resolves it (specs US-32 D2, US-33 D1, D2). */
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

  // US-33: the member who accepted the task resolves it (spec US-33 D1, D2)

  @Test
  @DisplayName("US-33 AC-1 an accepted task is resolved by the member who accepted it")
  void resolve() {
    var accepted = task(FieldTask.Status.Accepted, "ines");

    var resolved = accepted.resolve("ines", LATER);

    assertThat(resolved.status()).isEqualTo(FieldTask.Status.Resolved);
    assertThat(resolved.acceptedBy()).isEqualTo("ines");
    assertThat(resolved.updatedAt()).isEqualTo(LATER.truncatedTo(ChronoUnit.MICROS));
    assertThat(resolved).usingRecursiveComparison().ignoringFields("status", "updatedAt").isEqualTo(accepted);
  }

  @Test
  @DisplayName("US-33 AC-1 resolving again is a retry")
  void resolveRetry() {
    var resolved = task(FieldTask.Status.Resolved, "ines").withRequest(HelpRequestTest.withStatus(
        HelpRequestStatus.Resolved));
    assertThat(resolved.resolve("ines", LATER)).isSameAs(resolved);
  }

  @Test
  @DisplayName("US-33 AC-1 once the request is closed, resolving again is a conflict (review of PR #265)")
  void resolveRetryClosed() {
    var resolved = task(FieldTask.Status.Resolved, "ines").withRequest(HelpRequestTest.withStatus(
        HelpRequestStatus.Closed));
    assertThatThrownBy(() -> resolved.resolve("ines", LATER)).isInstanceOf(RequestConflictException.class)
        .hasMessage("The task is no longer open");
  }

  @ParameterizedTest
  @EnumSource(value = FieldTask.Status.class, names = {"Accepted", "Resolved"})
  @DisplayName("US-33 AC-1 a task another member accepted cannot be resolved by me")
  void resolveAnother(FieldTask.Status status) {
    var taken = task(status, "rui");
    assertThatThrownBy(() -> taken.resolve("ines", LATER)).isInstanceOf(RequestConflictException.class)
        .hasMessage("Another member accepted this task");
  }

  @Test
  @DisplayName("US-33 AC-1 an open task must be accepted first")
  void resolveOpen() {
    var open = task(FieldTask.Status.Open, null);
    assertThatThrownBy(() -> open.resolve("ines", LATER)).isInstanceOf(RequestConflictException.class)
        .hasMessage("Accept the task first");
  }

  @Test
  @DisplayName("US-33 AC-1 a cancelled task cannot be resolved")
  void resolveCancelled() {
    // Even by the member who had accepted it
    for (var acceptedBy : new String[] {null, "ines"}) {
      var cancelled = task(FieldTask.Status.Cancelled, acceptedBy);
      assertThatThrownBy(() -> cancelled.resolve("ines", LATER)).isInstanceOf(RequestConflictException.class)
          .hasMessage("The task is no longer open");
    }
  }
}
