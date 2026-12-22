package pt.isep.labdsof.transports.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Spec US-37 AC-1, D4: what a request may ask to add as a shuttle. */
class NewShuttleTest {

  private static final Instant AT = Instant.parse("2027-05-08T23:14:05Z");
  private static final UUID STOP = UUID.fromString("d2b2c1a0-1111-4222-8333-444455556666");
  /** PostgreSQL cannot store NUL, so a name or destination carrying one is a 400 and not a 500 (US-41 D2). */
  private static final String WITH_NUL = "A" + (char) 0;

  private static NewShuttle shuttle(String name) {
    return NewShuttle.of(name, null, List.of(STOP), List.of(new Departure("Trindade", AT)));
  }

  @Test
  @DisplayName("US-37 AC-1 a shuttle keeps its name, stops and departures, trimmed")
  void stored() {
    var shuttle = NewShuttle.of("  Shuttle Trindade ", null, List.of(STOP),
        List.of(new Departure(" Trindade ", AT)));

    assertThat(shuttle.name()).isEqualTo("Shuttle Trindade");
    assertThat(shuttle.stopPoiIds()).containsExactly(STOP);
    assertThat(shuttle.departures()).containsExactly(new Departure("Trindade", AT));
  }

  @Test
  @DisplayName("US-37 D4 a shuttle with no stops and no departures is accepted")
  void empty() {
    var shuttle = NewShuttle.of("Shuttle", null, null, null);

    assertThat(shuttle.stopPoiIds()).isEmpty();
    assertThat(shuttle.departures()).isEmpty();
  }

  @Test
  @DisplayName("US-37 D4 a missing, blank or control-character name is refused")
  void name() {
    assertThatThrownBy(() -> shuttle(null)).isInstanceOf(InvalidTransportOptionException.class)
        .hasMessage("The name is blank.");
    assertThatThrownBy(() -> shuttle("   ")).hasMessage("The name is blank.");
    assertThatThrownBy(() -> shuttle(WITH_NUL)).hasMessage("The name has a control character.");
  }

  @Test
  @DisplayName("US-37 D4 a shuttle carries no external route")
  void noRoute() {
    assertThatThrownBy(() -> NewShuttle.of("Shuttle", "500", null, null))
        .hasMessage("A shuttle has no route (US-41 is for bus routes).");
  }

  @Test
  @DisplayName("US-37 D4 a repeated stop, a null id and more than 20 stops are refused")
  void stops() {
    var twenty = IntStream.range(0, 21).mapToObj(i -> UUID.randomUUID()).toList();
    var withNull = new ArrayList<UUID>(Arrays.asList(STOP, null));

    assertThatThrownBy(() -> NewShuttle.of("Shuttle", null, List.of(STOP, STOP), null))
        .hasMessage("A stop is repeated.");
    assertThatThrownBy(() -> NewShuttle.of("Shuttle", null, withNull, null))
        .hasMessage("A stop is missing its id.");
    assertThatThrownBy(() -> NewShuttle.of("Shuttle", null, twenty, null))
        .hasMessage("The option has too many stops.");
  }

  @Test
  @DisplayName("US-37 D4 a departure needs a destination and a time, and no two may be the same")
  void departures() {
    var fiftyOne = IntStream.range(0, 51).mapToObj(i -> new Departure("Trindade " + i, AT)).toList();
    var withNull = new ArrayList<Departure>(Arrays.asList(new Departure("Trindade", AT), null));

    assertThatThrownBy(() -> NewShuttle.of("Shuttle", null, null, List.of(new Departure("  ", AT))))
        .hasMessage("A departure's destination is blank.");
    assertThatThrownBy(() -> NewShuttle.of("Shuttle", null, null, List.of(new Departure(WITH_NUL, AT))))
        .hasMessage("A departure's destination has a control character.");
    assertThatThrownBy(() -> NewShuttle.of("Shuttle", null, null,
        List.of(new Departure("Trindade", AT), new Departure(" Trindade ", AT))))
        .hasMessage("A departure is repeated.");
    assertThatThrownBy(() -> NewShuttle.of("Shuttle", null, null, fiftyOne))
        .hasMessage("The option has too many departures.");
    assertThatThrownBy(() -> NewShuttle.of("Shuttle", null, null, withNull)).hasMessage("A departure is empty.");
  }

  @Test
  @DisplayName("US-37 D4 a departure with no time is refused")
  void departureWithoutTime() {
    var noTime = List.of(new Departure("Trindade", null));

    assertThatThrownBy(() -> NewShuttle.of("Shuttle", null, null, noTime)).hasMessage("A departure has no time.");
  }

  @Test
  @DisplayName("US-37 D4 the same destination at two times is two departures")
  void twoTimes() {
    var shuttle = NewShuttle.of("Shuttle", null, null,
        List.of(new Departure("Trindade", AT), new Departure("Trindade", AT.plusSeconds(600))));

    assertThat(shuttle.departures()).hasSize(2);
  }

  @Test
  @DisplayName("US-37 D4 an event holds at most 20 shuttles")
  void limit() {
    assertThat(NewShuttle.MAX_PER_EVENT).isEqualTo(20);
  }
}
