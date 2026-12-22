package pt.isep.labdsof.transports.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Spec US-37 AC-2, D2: the copy of a transport stop, and what makes a message of one invalid. */
class TransportStopTest {

  private static final UUID POI = UUID.fromString("d2b2c1a0-1111-4222-8333-444455556666");
  private static final UUID EVENT = UUID.fromString("0b6f3c1e-5a3b-4f0e-9d0e-6a1b2c3d4e5f");

  private static TransportStop stop(String name, double x, double y, int mapVersion, long version) {
    return new TransportStop(POI, EVENT, mapVersion, name, x, y, false, version);
  }

  @Test
  @DisplayName("US-37 AC-2 a stop keeps its map version, name, position and version")
  void kept() {
    var stop = stop("Paragem Trindade", 0.25, 0.75, 2, 3);

    assertThat(stop.poiId()).isEqualTo(POI);
    assertThat(stop.eventId()).isEqualTo(EVENT);
    assertThat(stop.mapVersion()).isEqualTo(2);
    assertThat(stop.name()).isEqualTo("Paragem Trindade");
    assertThat(stop.x()).isEqualTo(0.25);
    assertThat(stop.y()).isEqualTo(0.75);
    assertThat(stop.deleted()).isFalse();
    assertThat(stop.version()).isEqualTo(3);
  }

  @Test
  @DisplayName("US-37 D2 the bounds of the normalised position are accepted (ADR-007)")
  void bounds() {
    assertThat(stop("Portão", 0, 0, 1, 1).x()).isZero();
    assertThat(stop("Portão", 1, 1, 1, 1).y()).isEqualTo(1);
  }

  @Test
  @DisplayName("US-37 D2 a message without the ids, with a blank or too long name, or out of bounds, is invalid")
  void invalid() {
    assertThatThrownBy(() -> new TransportStop(null, EVENT, 1, "Paragem", 0.5, 0.5, false, 1))
        .isInstanceOf(IllegalArgumentException.class).hasMessage("poiId and eventId are required");
    assertThatThrownBy(() -> new TransportStop(POI, null, 1, "Paragem", 0.5, 0.5, false, 1))
        .hasMessage("poiId and eventId are required");
    assertThatThrownBy(() -> stop("  ", 0.5, 0.5, 1, 1)).hasMessage("name must hold 1 to 100 characters");
    assertThatThrownBy(() -> stop(null, 0.5, 0.5, 1, 1)).hasMessage("name must hold 1 to 100 characters");
    assertThatThrownBy(() -> stop("a".repeat(101), 0.5, 0.5, 1, 1))
        .hasMessage("name must hold 1 to 100 characters");
    assertThatThrownBy(() -> stop("Paragem", 0.5, 0.5, 0, 1)).hasMessage("mapVersion and version start at 1");
    assertThatThrownBy(() -> stop("Paragem", 0.5, 0.5, 1, 0)).hasMessage("mapVersion and version start at 1");
    assertThatThrownBy(() -> stop("Paragem", -0.1, 0.5, 1, 1))
        .hasMessage("the position is normalised between 0 and 1 (ADR-007)");
    assertThatThrownBy(() -> stop("Paragem", 1.1, 0.5, 1, 1))
        .hasMessage("the position is normalised between 0 and 1 (ADR-007)");
    assertThatThrownBy(() -> stop("Paragem", 0.5, -0.1, 1, 1))
        .hasMessage("the position is normalised between 0 and 1 (ADR-007)");
    assertThatThrownBy(() -> stop("Paragem", 0.5, 1.1, 1, 1))
        .hasMessage("the position is normalised between 0 and 1 (ADR-007)");
  }

  @Test
  @DisplayName("US-37 D2 a name of Unicode whitespace is kept, as Events' own trim() rule accepts it: a stricter "
      + "check here would dead-letter a stop Events stored and published")
  void producersBlankRule() {
    assertThat(stop("　", 0.5, 0.5, 1, 1).name()).isEqualTo("　"); // ideographic space
    assertThat(stop(" ", 0.5, 0.5, 1, 1).name()).isEqualTo(" "); // em space
    // What trim() does strip is still blank here, exactly as it is in Events
    assertThatThrownBy(() -> stop("\t\n ", 0.5, 0.5, 1, 1)).hasMessage("name must hold 1 to 100 characters");
  }

  @Test
  @DisplayName("US-37 D2 a name of 100 emoji is 100 code points, as PostgreSQL counts them")
  void codePoints() {
    var emoji = "🚏".repeat(100);

    assertThat(stop(emoji, 0.5, 0.5, 1, 1).name()).isEqualTo(emoji);
    assertThatThrownBy(() -> stop("🚏".repeat(101), 0.5, 0.5, 1, 1))
        .hasMessage("name must hold 1 to 100 characters");
  }
}
