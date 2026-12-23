package pt.isep.labdsof.reports.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** #251 (US-23 AC-2): where a help request's location came from, and how accurate a phone's is (spec D8, D9). */
class HelpRequestLocationTest {

  @Test
  @DisplayName("US-23 AC-2 a phone location carries its accuracy, a map point none")
  void sourceAndAccuracy() {
    assertThat(new Location(3, 0.42, 0.77)).isEqualTo(new Location(3, 0.42, 0.77, LocationSource.Map, null));
    assertThat(new Location(3, 0.42, 0.77, null, null).source()).isEqualTo(LocationSource.Map);
    var phone = new Location(3, 0.42, 0.77, LocationSource.Gps, 12);
    assertThat(phone.source()).isEqualTo(LocationSource.Gps);
    assertThat(phone.accuracyMetres()).isEqualTo(12);
    assertThat(new Location(3, 0, 1, LocationSource.Gps, 1).accuracyMetres()).isEqualTo(1);
    assertThat(new Location(3, 1, 0, LocationSource.Gps, 50).accuracyMetres()).isEqualTo(50);
    // A retry must carry the same location, source and accuracy included (D10)
    assertThat(phone).isNotEqualTo(new Location(3, 0.42, 0.77, LocationSource.Gps, 13))
        .isNotEqualTo(new Location(3, 0.42, 0.77));
  }

  @ParameterizedTest(name = "{0} {1}")
  @CsvSource({"Gps,", "Gps, 0", "Gps, 51", "Gps, -1", "Map, 12", ", 12"})
  @DisplayName("US-23 AC-2 a wrong accuracy or source is refused")
  void refused(LocationSource source, Integer accuracyMetres) {
    assertThatThrownBy(() -> new Location(3, 0.42, 0.77, source, accuracyMetres))
        .isInstanceOf(InvalidHelpRequestException.class)
        .hasMessage("accuracyMetres is required for Gps, from 1 to 50, and not allowed for Map");
  }
}
