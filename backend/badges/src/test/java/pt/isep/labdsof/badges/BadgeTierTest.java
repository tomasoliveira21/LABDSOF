package pt.isep.labdsof.badges;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import pt.isep.labdsof.badges.domain.BadgeProgress.Tier;

class BadgeTierTest {

  @ParameterizedTest
  @DisplayName("US-54 AC-1 each tier starts at its threshold and lasts until the next")
  @CsvSource({"1,Wood", "2,Wood", "3,Bronze", "9,Bronze", "10,Silver", "49,Silver",
      "50,Gold", "99,Gold", "100,Platinum", "499,Platinum", "500,Diamond", "501,Diamond"})
  void tier(int count, Tier expected) {
    assertThat(Tier.forCount(count)).isEqualTo(expected);
  }

  @Test
  @DisplayName("US-54 AC-2 no tier at zero")
  void noTier() {
    assertThatThrownBy(() -> Tier.forCount(0)).isInstanceOf(IllegalArgumentException.class);
  }
}
