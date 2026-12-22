package pt.isep.labdsof.events.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The three reference points of a map version (#251, spec US-23 AC-2 D3, D4; ADR-007 decision 6). */
public class ReferencePointTest {

  /** Three corners of a venue in Porto, about 200 m apart, and where they are on the image. */
  public static final List<ReferencePoint> GOOD = List.of(
      ReferencePoint.of(0.1, 0.1, 41.1780, -8.6080),
      ReferencePoint.of(0.9, 0.1, 41.1780, -8.6056),
      ReferencePoint.of(0.1, 0.9, 41.1762, -8.6080));

  @Test
  @DisplayName("US-23 AC-2 three points almost on one line are refused")
  void almostOnOneLine() {
    assertThat(ReferencePoint.checked(GOOD)).isEqualTo(GOOD);
    // On one line in the image, fine on the ground
    assertThatThrownBy(() -> ReferencePoint.checked(List.of(GOOD.get(0), GOOD.get(1),
        ReferencePoint.of(0.5, 0.1, 41.1762, -8.6080)))).isInstanceOf(InvalidReferencePointsException.class)
        .hasMessage("the three reference points must not lie almost on one line");
    // Fine in the image, almost on one line on the ground: the third is 2 m off the line of the other two
    assertThatThrownBy(() -> ReferencePoint.checked(List.of(GOOD.get(0), GOOD.get(1),
        ReferencePoint.of(0.1, 0.9, 41.17798, -8.6068)))).isInstanceOf(InvalidReferencePointsException.class);
    // Three equal points
    var same = ReferencePoint.of(0.5, 0.5, 41.1780, -8.6080);
    assertThatThrownBy(() -> ReferencePoint.checked(List.of(same, same, same)))
        .isInstanceOf(InvalidReferencePointsException.class);
    // Just above the limit is kept: a thin triangle of 0.06 in both spaces (D3)
    var thin = List.of(ReferencePoint.of(0, 0, 0, 0), ReferencePoint.of(1, 0, 0, 0.001),
        ReferencePoint.of(0.5, 0.06, -0.00006, 0.0005));
    assertThat(ReferencePoint.checked(thin)).isEqualTo(thin);
    var thinner = List.of(ReferencePoint.of(0, 0, 0, 0), ReferencePoint.of(1, 0, 0, 0.001),
        ReferencePoint.of(0.5, 0.04, -0.00006, 0.0005));
    assertThatThrownBy(() -> ReferencePoint.checked(thinner)).isInstanceOf(InvalidReferencePointsException.class);
    // The longitude is scaled by the cosine of the latitude: at 60° a degree of longitude is half a degree of
    // latitude on the ground, so this triangle is fine (0.09), and without the scale it would be refused (0.045)
    var north = List.of(ReferencePoint.of(0.1, 0.1, 60, 0), ReferencePoint.of(0.9, 0.1, 60, 0.002),
        ReferencePoint.of(0.1, 0.9, 59.99991, 0.001));
    assertThat(ReferencePoint.checked(north)).isEqualTo(north);
    // Exactly three
    assertThatThrownBy(() -> ReferencePoint.checked(GOOD.subList(0, 2))).isInstanceOf(InvalidReferencePointsException.class)
        .hasMessage("a map version takes exactly three reference points");
    assertThatThrownBy(() -> ReferencePoint.checked(List.of(GOOD.get(0), GOOD.get(1), GOOD.get(2), GOOD.get(0))))
        .isInstanceOf(InvalidReferencePointsException.class);
  }

  @Test
  @DisplayName("US-23 AC-2 mirrored points are refused")
  void mirrored() {
    // The coordinates of the second and third points swapped: the transform would mirror the map
    var swapped = List.of(GOOD.get(0), ReferencePoint.of(0.9, 0.1, 41.1762, -8.6080),
        ReferencePoint.of(0.1, 0.9, 41.1780, -8.6056));
    for (var points : List.of(swapped, List.of(swapped.get(0), swapped.get(2), swapped.get(1)))) {
      assertThatThrownBy(() -> ReferencePoint.checked(points)).isInstanceOf(InvalidReferencePointsException.class)
          .hasMessageContaining("mirrored");
    }
    // The order of the points does not matter, nor does a map turned upside down
    var reordered = List.of(GOOD.get(0), GOOD.get(2), GOOD.get(1));
    assertThat(ReferencePoint.checked(reordered)).isEqualTo(reordered);
    var southUp = List.of(ReferencePoint.of(0.9, 0.9, 41.1780, -8.6080), ReferencePoint.of(0.1, 0.9, 41.1780, -8.6056),
        ReferencePoint.of(0.9, 0.1, 41.1762, -8.6080));
    assertThat(ReferencePoint.checked(southUp)).isEqualTo(southUp);
  }

  @Test
  @DisplayName("US-23 AC-2 points too close together on the map are refused")
  void closeTogether() {
    var close = List.of(ReferencePoint.of(0, 0, 41.1780, -8.6080), ReferencePoint.of(0.19, 0, 41.1780, -8.6056),
        ReferencePoint.of(0, 0.05, 41.1762, -8.6080));
    assertThatThrownBy(() -> ReferencePoint.checked(close)).isInstanceOf(InvalidReferencePointsException.class)
        .hasMessageContaining("too close together");
    // Exactly the limit is kept: the first two points are the longest side
    var limit = List.of(close.get(0), ReferencePoint.of(ReferencePoint.MIN_SPREAD, 0, 41.1780, -8.6056),
        ReferencePoint.of(0.1, 0.05, 41.1762, -8.6080));
    assertThat(ReferencePoint.checked(limit)).isEqualTo(limit);
  }

  @Test
  @DisplayName("US-23 AC-2 three points almost on one line are refused")
  void theMeasure() {
    // An oblique triangle: twice its area is 0.33 and its longest side squared 0.45, whichever point comes first
    assertThat(ReferencePoint.shape(0.2, 0.3, 0.8, 0.6, 0.3, 0.9)).isCloseTo(0.33 / 0.45, within(1e-12));
    assertThat(ReferencePoint.shape(0.8, 0.6, 0.3, 0.9, 0.2, 0.3)).isCloseTo(0.33 / 0.45, within(1e-12));
    assertThat(ReferencePoint.shape(0.3, 0.9, 0.2, 0.3, 0.8, 0.6)).isCloseTo(0.33 / 0.45, within(1e-12));
    // The other way round, the sign changes
    assertThat(ReferencePoint.shape(0.2, 0.3, 0.3, 0.9, 0.8, 0.6)).isCloseTo(-0.33 / 0.45, within(1e-12));
    assertThat(ReferencePoint.shape(0.5, 0.5, 0.5, 0.5, 0.5, 0.5)).isZero();
    // Exactly the limit is kept: only a measure below it is refused (D3)
    var limit = List.of(ReferencePoint.of(0, 0, 41.1780, -8.6080), ReferencePoint.of(1, 0, 41.1780, -8.6056),
        ReferencePoint.of(0.5, 0.05, 41.1762, -8.6080));
    assertThat(ReferencePoint.shape(0, 0, 1, 0, 0.5, 0.05)).isEqualTo(ReferencePoint.MIN_SHAPE);
    assertThat(ReferencePoint.checked(limit)).isEqualTo(limit);
  }

  @ParameterizedTest(name = "{0}, {1}, {2}, {3}")
  @CsvSource({
      "-0.01, 0.5, 41, -8", "1.01, 0.5, 41, -8", "0.5, -0.01, 41, -8", "0.5, 1.01, 41, -8",
      "0.5, 0.5, -90.01, -8", "0.5, 0.5, 90.01, -8", "0.5, 0.5, 41, -180.01", "0.5, 0.5, 41, 180.01",
      "NaN, 0.5, 41, -8", "0.5, 0.5, NaN, -8", "0.5, 0.5, 41, NaN", "0.5, 0.5, 41, Infinity"})
  @DisplayName("US-23 AC-2 a point outside its bounds is refused")
  void outOfBounds(double x, double y, double latitude, double longitude) {
    assertThatThrownBy(() -> ReferencePoint.of(x, y, latitude, longitude)).isInstanceOf(InvalidReferencePointsException.class);
  }

  @Test
  @DisplayName("US-23 AC-2 a point outside its bounds is refused")
  void bounds() {
    var corner = ReferencePoint.of(0, 1, -90, 180);
    assertThat(corner.position()).isEqualTo(new MapPosition(0, 1));
    assertThat(corner.latitude()).isEqualTo(-90);
    assertThat(corner.longitude()).isEqualTo(180);
    assertThat(ReferencePoint.of(1, 0, 90, -180).longitude()).isEqualTo(-180);
    assertThatThrownBy(() -> new ReferencePoint(null, 0, 0)).isInstanceOf(NullPointerException.class);
  }
}
