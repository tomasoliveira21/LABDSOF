package pt.isep.labdsof.transports.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Spec US-37 AC-3, D6: the new editable state of an option, and the two rules its mode decides. */
class OptionChangeTest {

  private static final Instant AT = Instant.parse("2027-05-08T23:14:05Z");
  private static final UUID STOP = UUID.fromString("d2b2c1a0-1111-4222-8333-444455556666");

  @Test
  @DisplayName("US-37 D6 a change keeps the version it read, the trimmed name, the stops and the departures")
  void read() {
    var change = OptionChange.of(3L, " Shuttle ", List.of(STOP), List.of(new Departure("Trindade", AT)));

    assertThat(change.version()).isEqualTo(3);
    assertThat(change.name()).isEqualTo("Shuttle");
    assertThat(change.stopPoiIds()).containsExactly(STOP);
    assertThat(change.departures()).containsExactly(new Departure("Trindade", AT));
  }

  @Test
  @DisplayName("US-37 D6 what the request leaves out is cleared")
  void cleared() {
    var change = OptionChange.of(1L, null, null, null);

    assertThat(change.name()).isNull();
    assertThat(change.stopPoiIds()).isEmpty();
    assertThat(change.departures()).isEmpty();
  }

  @Test
  @DisplayName("US-37 D6 a missing or impossible version is refused")
  void version() {
    assertThatThrownBy(() -> OptionChange.of(null, "Shuttle", null, null))
        .isInstanceOf(InvalidTransportOptionException.class)
        .hasMessage("The version the option was read at is missing.");
    assertThatThrownBy(() -> OptionChange.of(0L, "Shuttle", null, null))
        .hasMessage("The version the option was read at is missing.");
  }

  @Test
  @DisplayName("US-37 D6 a shuttle keeps a name; a bus route may lose its own")
  void nameByMode() {
    var cleared = OptionChange.of(1L, null, null, null);

    assertThatThrownBy(() -> cleared.forMode(TransportMode.Shuttle)).hasMessage("The name is blank.");
    assertThat(cleared.forMode(TransportMode.ExternalBus)).isSameAs(cleared);
  }

  @Test
  @DisplayName("US-37 D6 departures belong to a shuttle only")
  void departuresByMode() {
    var withDepartures = OptionChange.of(1L, "Hospital", null, List.of(new Departure("Trindade", AT)));

    assertThatThrownBy(() -> withDepartures.forMode(TransportMode.ExternalBus))
        .hasMessage("Departures are for shuttles (US-37).");
    assertThat(withDepartures.forMode(TransportMode.Shuttle)).isSameAs(withDepartures);
  }

  @Test
  @DisplayName("US-37 D6 the change applied to an option moves it one version on and keeps its mode and route")
  void applied() {
    var route = new StoredOption(UUID.randomUUID(), UUID.randomUUID(), TransportMode.ExternalBus, "Hospital", "500",
        List.of(STOP), List.of(), 4, OptionStatus.scheduled());

    var changed = route.changed(OptionChange.of(4L, "Boavista", List.of(), List.of()), Instant.EPOCH);

    assertThat(changed.optionId()).isEqualTo(route.optionId());
    assertThat(changed.mode()).isEqualTo(TransportMode.ExternalBus);
    assertThat(changed.externalRoute()).isEqualTo("500");
    assertThat(changed.name()).isEqualTo("Boavista");
    assertThat(changed.stopPoiIds()).isEmpty();
    assertThat(changed.version()).isEqualTo(5);
  }

  @Test
  @DisplayName("US-37 D4 a new shuttle starts at version 1 with no route")
  void newShuttle() {
    var eventId = UUID.randomUUID();
    var shuttle = StoredOption.newShuttle(UUID.randomUUID(), eventId,
        NewShuttle.of("Shuttle", null, List.of(STOP), List.of(new Departure("Trindade", AT))));

    assertThat(shuttle.eventId()).isEqualTo(eventId);
    assertThat(shuttle.mode()).isEqualTo(TransportMode.Shuttle);
    assertThat(shuttle.externalRoute()).isNull();
    assertThat(shuttle.version()).isEqualTo(1);
    assertThat(shuttle.stopPoiIds()).containsExactly(STOP);
  }
}
