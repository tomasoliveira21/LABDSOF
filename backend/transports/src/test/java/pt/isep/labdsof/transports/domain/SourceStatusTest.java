package pt.isep.labdsof.transports.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class SourceStatusTest {

  private static final Instant NOW = Instant.parse("2027-05-08T23:14:05Z");
  private static final Duration FIVE = Duration.ofMinutes(5);

  private static SourceStatus status(long ageSeconds, boolean failedSince) {
    return SourceStatus.of(Optional.of(NOW.minusSeconds(ageSeconds)), failedSince, 1, NOW, FIVE);
  }

  @Test
  @DisplayName("US-43 D3 no valid import yet: not available, no time")
  void noValidImportYet() {
    for (var failedSince : new boolean[] {false, true}) {
      var status = SourceStatus.of(Optional.empty(), failedSince, 1, NOW, FIVE);

      assertThat(status.available()).isFalse();
      assertThat(status.lastValidImportAt()).isEmpty();
    }
  }

  @Test
  @DisplayName("US-43 AC-1 a failed run after the last success: not available, with that success's time")
  void failedAfterTheLastSuccess() {
    var status = status(30, true);

    assertThat(status.available()).isFalse();
    assertThat(status.lastValidImportAt()).contains(NOW.minusSeconds(30));
  }

  @Test
  @DisplayName("US-43 AC-2 the last run succeeded within the limit: available")
  void succeededWithinTheLimit() {
    assertThat(status(30, false).available()).isTrue();
  }

  @Test
  @DisplayName("US-43 D3 a success 4 min 59 s, 5 min and 5 min 1 s old is available, available, not available")
  void theFreshnessBoundary() {
    assertThat(status(299, false).available()).isTrue();
    assertThat(status(300, false).available()).isTrue();
    assertThat(status(301, false).available()).isFalse();
  }

  @Test
  @DisplayName("US-43 D4 the route count is carried, and a negative one is refused")
  void routeCount() {
    assertThat(SourceStatus.of(Optional.empty(), false, 20, NOW, FIVE).busRouteCount()).isEqualTo(20);
    assertThatThrownBy(() -> new SourceStatus(false, Optional.empty(), -1)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new SourceStatus(false, null, 0)).isInstanceOf(IllegalArgumentException.class);
  }
}
