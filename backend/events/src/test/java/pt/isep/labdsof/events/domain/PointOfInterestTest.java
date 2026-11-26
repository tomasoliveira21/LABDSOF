package pt.isep.labdsof.events.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** A point on a map version: US-19 only copies them, US-20 places and moves them. */
class PointOfInterestTest {

  private static final UUID EVENT = UUID.randomUUID();

  private static PointOfInterest point(String name, boolean deleted) {
    return new PointOfInterest(UUID.randomUUID(), EVENT, 2, PoiType.Wc, name, new MapPosition(0.25, 0.75),
        deleted, 3);
  }

  @Test
  @DisplayName("US-19 AC-1 a copied point keeps the type, the name and the position, with a new id and version 1")
  void aCopyKeepsWhatMatters() {
    var original = point("WC norte", false);
    var id = UUID.randomUUID();

    var copy = original.copiedTo(3, id);

    assertThat(copy.poiId()).isEqualTo(id).isNotEqualTo(original.poiId());
    assertThat(copy.mapVersion()).isEqualTo(3);
    assertThat(copy.version()).isEqualTo(1);
    assertThat(copy.deleted()).isFalse();
    assertThat(copy.eventId()).isEqualTo(original.eventId());
    assertThat(copy.type()).isEqualTo(original.type());
    assertThat(copy.name()).isEqualTo(original.name());
    assertThat(copy.position()).isEqualTo(original.position());
  }

  @Test
  @DisplayName("US-19 AC-1 the name of a point is trimmed, as the table's check sees it")
  void theNameIsTrimmed() {
    assertThat(point("  WC sul  ", false).name()).isEqualTo("WC sul");
  }

  @ParameterizedTest(name = "[{index}]")
  @ValueSource(strings = {"", "   "})
  @DisplayName("US-19 AC-1 a point always has a name of 1 to 100 characters")
  void theNameIsNeverBlank(String name) {
    assertThatThrownBy(() -> point(name, false))
        .isInstanceOf(IllegalArgumentException.class).hasMessage("a point name has 1 to 100 characters");
  }

  @Test
  @DisplayName("US-19 AC-1 a point name of 100 characters is accepted and one of 101 is not")
  void theNameLengthIsBounded() {
    assertThat(point("x".repeat(100), false).name()).hasSize(100);
    assertThatThrownBy(() -> point("x".repeat(101), false)).isInstanceOf(IllegalArgumentException.class);
  }

  @ParameterizedTest(name = "mapVersion {0}, version {1}")
  @CsvSource({"0, 1", "-1, 1", "2, 0", "2, -1"})
  @DisplayName("US-19 AC-1 both the map version and the point's own version start at 1")
  void versionsStartAtOne(int mapVersion, long version) {
    assertThatThrownBy(() -> new PointOfInterest(UUID.randomUUID(), EVENT, mapVersion, PoiType.Other, "P",
        new MapPosition(0, 0), false, version)).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @DisplayName("US-19 AC-1 a point always names its id, its event, its type, its name and its position")
  void theRequiredValuesAreRequired() {
    assertThatThrownBy(() -> new PointOfInterest(null, EVENT, 1, PoiType.Other, "P", new MapPosition(0, 0),
        false, 1)).isInstanceOf(NullPointerException.class).hasMessage("poiId");
    assertThatThrownBy(() -> new PointOfInterest(UUID.randomUUID(), null, 1, PoiType.Other, "P",
        new MapPosition(0, 0), false, 1)).isInstanceOf(NullPointerException.class).hasMessage("eventId");
    assertThatThrownBy(() -> new PointOfInterest(UUID.randomUUID(), EVENT, 1, null, "P", new MapPosition(0, 0),
        false, 1)).isInstanceOf(NullPointerException.class).hasMessage("type");
    assertThatThrownBy(() -> new PointOfInterest(UUID.randomUUID(), EVENT, 1, PoiType.Other, "P", null,
        false, 1)).isInstanceOf(NullPointerException.class).hasMessage("position");
    assertThatThrownBy(() -> new PointOfInterest(UUID.randomUUID(), EVENT, 1, PoiType.Other, null,
        new MapPosition(0, 0), false, 1)).isInstanceOf(NullPointerException.class).hasMessage("name");
  }

  @ParameterizedTest(name = "({0}, {1})")
  @CsvSource({"0, 0", "1, 1", "0.5, 0.25"})
  @DisplayName("US-19 AC-1 a position inside the map is accepted, bounds included")
  void positionsInsideTheMapAreAccepted(double x, double y) {
    assertThat(new MapPosition(x, y)).isEqualTo(new MapPosition(x, y));
  }

  @ParameterizedTest(name = "({0}, {1})")
  @CsvSource({"-0.01, 0.5", "1.01, 0.5", "0.5, -0.01", "0.5, 1.01", "NaN, 0.5", "0.5, NaN"})
  @DisplayName("US-19 AC-1 a position outside the map is a broken row, never a point")
  void positionsOutsideTheMapAreRefused(double x, double y) {
    assertThatThrownBy(() -> new MapPosition(x, y))
        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("between 0 and 1");
  }

  @Test
  @DisplayName("US-20 AC-1 a placed point is live at version 1, with the type, name and position given")
  void aPlacedPointIsLiveAtVersionOne() {
    var id = UUID.randomUUID();

    var placed = PointOfInterest.placed(id, EVENT, 2, PoiType.FirstAid, "  Posto medico  ", 0.25, 0.75);

    assertThat(placed).isEqualTo(new PointOfInterest(id, EVENT, 2, PoiType.FirstAid, "Posto medico",
        new MapPosition(0.25, 0.75), false, 1));
  }

  @ParameterizedTest(name = "({0}, {1})")
  @CsvSource({"0, 0", "1, 1", "0, 1", "1, 0", "0.5, 0.25"})
  @DisplayName("US-20 AC-1 a placed point accepts the bounds of the map, 0 and 1 included")
  void placedBoundsAreInclusive(double x, double y) {
    assertThat(PointOfInterest.placed(UUID.randomUUID(), EVENT, 1, PoiType.Wc, "WC", x, y).position())
        .isEqualTo(new MapPosition(x, y));
  }

  @ParameterizedTest(name = "({0}, {1})")
  @CsvSource({"-0.01, 0.5", "1.01, 0.5", "0.5, -0.01", "0.5, 1.01", "NaN, 0.5", "0.5, NaN"})
  @DisplayName("US-20 AC-1 a position a caller sends outside the map is the caller's mistake, not a broken row")
  void placingOutsideTheMapIsTheCallersMistake(double x, double y) {
    assertThatThrownBy(() -> PointOfInterest.placed(UUID.randomUUID(), EVENT, 1, PoiType.Wc, "WC", x, y))
        .isInstanceOf(InvalidPointException.class).hasMessageContaining("between 0 and 1");
  }

  @Test
  @DisplayName("US-20 AC-1 a placed point with a blank or over-long name is refused as the caller's mistake")
  void placingWithABadNameIsRefused() {
    assertThatThrownBy(() -> PointOfInterest.placed(UUID.randomUUID(), EVENT, 1, PoiType.Wc, "  ", 0, 0))
        .isInstanceOf(InvalidPointException.class).hasMessage("a point name has 1 to 100 characters");
    assertThatThrownBy(() ->
        PointOfInterest.placed(UUID.randomUUID(), EVENT, 1, PoiType.Wc, "x".repeat(101), 0, 0))
        .isInstanceOf(InvalidPointException.class);
    assertThat(PointOfInterest.placed(UUID.randomUUID(), EVENT, 1, PoiType.Wc, "x".repeat(100), 0, 0).name())
        .hasSize(100);
  }

  @Test
  @DisplayName("US-20 AC-2 a renamed point keeps its position, a moved one keeps its name, both one version later")
  void aChangeKeepsWhatItDoesNotTouch() {
    var original = point("WC norte", false);

    var renamed = original.changed("WC sul", null, null);
    assertThat(renamed.name()).isEqualTo("WC sul");
    assertThat(renamed.position()).isEqualTo(original.position());
    assertThat(renamed.version()).isEqualTo(4);

    var moved = original.changed(null, 0.1, 0.2);
    assertThat(moved.name()).isEqualTo("WC norte");
    assertThat(moved.position()).isEqualTo(new MapPosition(0.1, 0.2));
    assertThat(moved.version()).isEqualTo(4);

    var both = original.changed("WC leste", 0.3, 0.4);
    assertThat(both.name()).isEqualTo("WC leste");
    assertThat(both.position()).isEqualTo(new MapPosition(0.3, 0.4));

    // The id, the event, the map version and the type never move, and the original is untouched
    assertThat(both.poiId()).isEqualTo(original.poiId());
    assertThat(both.mapVersion()).isEqualTo(original.mapVersion());
    assertThat(both.type()).isEqualTo(original.type());
    assertThat(original.version()).isEqualTo(3);
  }

  @Test
  @DisplayName("US-20 AC-2 a change that asks for nothing is refused, so it costs no version and no event")
  void aChangeThatAsksForNothingIsRefused() {
    var original = point("WC norte", false);

    assertThatThrownBy(() -> original.changed(null, null, null))
        .isInstanceOf(InvalidPointException.class).hasMessage("a change must carry a name or a position");
  }

  @ParameterizedTest(name = "x={0} y={1}")
  @CsvSource(nullValues = "null", value = {"0.5, null", "null, 0.5"})
  @DisplayName("US-20 AC-2 half a position is refused: a point is moved to both coordinates or to neither")
  void halfAPositionIsRefused(Double x, Double y) {
    var original = point("WC norte", false);

    assertThatThrownBy(() -> original.changed(null, x, y))
        .isInstanceOf(InvalidPointException.class).hasMessage("a position needs both x and y");
  }

  @ParameterizedTest(name = "({0}, {1})")
  @CsvSource({"-0.01, 0.5", "1.01, 0.5", "0.5, 1.01", "NaN, 0.5"})
  @DisplayName("US-20 AC-2 a point is never moved outside the map")
  void aPointIsNeverMovedOutsideTheMap(double x, double y) {
    var original = point("WC norte", false);

    assertThatThrownBy(() -> original.changed(null, x, y))
        .isInstanceOf(InvalidPointException.class).hasMessageContaining("between 0 and 1");
  }

  @Test
  @DisplayName("US-20 AC-2 a change with a bad name is refused and the point is untouched")
  void aChangeWithABadNameIsRefused() {
    var original = point("WC norte", false);

    assertThatThrownBy(() -> original.changed("   ", null, null)).isInstanceOf(InvalidPointException.class);
    assertThatThrownBy(() -> original.changed("x".repeat(101), null, null))
        .isInstanceOf(InvalidPointException.class);
    assertThat(original.name()).isEqualTo("WC norte");
  }

  @Test
  @DisplayName("US-20 AC-2 a removed point is deleted one version later, keeping everything else")
  void aRemovedPointIsSoftDeleted() {
    var original = point("WC norte", false);

    var deleted = original.asDeleted();

    assertThat(deleted.deleted()).isTrue();
    assertThat(deleted.version()).isEqualTo(4);
    assertThat(deleted.poiId()).isEqualTo(original.poiId());
    assertThat(deleted.name()).isEqualTo(original.name());
    assertThat(deleted.position()).isEqualTo(original.position());
    assertThat(deleted.type()).isEqualTo(original.type());
    assertThat(original.deleted()).isFalse();
  }

  @Test
  @DisplayName("US-20 AC-2 a change of a point that was deleted leaves it deleted only through asDeleted")
  void aChangeMakesAPointLiveAgainOnlyThroughTheUseCase() {
    // The record's `changed` always answers a live point: the use case never reaches it for a deleted one,
    // because a deleted point is not a live one and is the 404 of D1 and D4.
    assertThat(point("WC norte", true).changed("WC sul", null, null).deleted()).isFalse();
  }
}
