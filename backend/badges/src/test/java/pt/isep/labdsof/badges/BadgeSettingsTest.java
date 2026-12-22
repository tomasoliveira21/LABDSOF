package pt.isep.labdsof.badges;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import pt.isep.labdsof.badges.domain.BadgeSettings;
import pt.isep.labdsof.badges.domain.BadgeSettings.Visibility;

class BadgeSettingsTest {

  private static final Instant START = Instant.parse("2026-12-21T18:00:00Z");

  @Test
  void anAbsentChoiceIsPrivateAndDoesNotEarn() {
    assertThat(BadgeSettings.DEFAULT.visibility()).isEqualTo(Visibility.Private);
    assertThat(BadgeSettings.DEFAULT.accepts(START)).isFalse();
  }

  @Test
  void theOptInBoundaryIsInclusiveAndIndependentOfVisibility() {
    for (var visibility : Visibility.values()) {
      var active = new BadgeSettings(START, visibility);
      assertThat(active.accepts(START.minusNanos(1))).isFalse();
      assertThat(active.accepts(START)).isTrue();
      assertThat(active.accepts(START.plusNanos(1))).isTrue();
      assertThat(new BadgeSettings(null, visibility).accepts(START)).isFalse();
    }
  }
}
