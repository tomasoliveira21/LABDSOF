package pt.isep.labdsof.transports.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Spec US-38 AC-1, AC-2, D2 to D4: a shuttle delayed, cleared and cancelled. */
class ShuttleStatusTest {

  private static final Instant AT = Instant.parse("2027-05-08T23:14:05Z");
  private static final Instant LATER = AT.plusSeconds(3600);
  private static final UUID EVENT = UUID.fromString("0b6f3c1e-5a3b-4f0e-9d0e-6a1b2c3d4e5f");

  private static StoredOption shuttle() {
    return StoredOption.newShuttle(UUID.randomUUID(), EVENT, new NewShuttle("Shuttle Trindade", List.of(),
        List.of(new Departure("Trindade", AT), new Departure("Boavista", AT.plusSeconds(1800)))));
  }

  private static StoredOption busRoute() {
    return new StoredOption(UUID.randomUUID(), EVENT, TransportMode.ExternalBus, "Hospital", "500", List.of(),
        List.of(), 1, OptionStatus.scheduled());
  }

  @Test
  @DisplayName("US-38 AC-1 a shuttle starts scheduled, with nothing decided about it")
  void scheduledAtFirst() {
    var status = shuttle().status();

    assertThat(status.status()).isEqualTo(ShuttleStatus.Scheduled);
    assertThat(status.delayMinutes()).isNull();
    assertThat(status.note()).isNull();
    assertThat(status.changedAt()).isNull();
    assertThat(status.isCancelled()).isFalse();
  }

  @Test
  @DisplayName("US-38 AC-1 a delay is stored with its minutes, its note and the time it was made, and moves the "
      + "expected times")
  void delayed() {
    var delayed = shuttle().delayed(ShuttleDelay.of(15, " driver on the way "), AT);

    assertThat(delayed.status().status()).isEqualTo(ShuttleStatus.Delayed);
    assertThat(delayed.status().delayMinutes()).isEqualTo(15);
    assertThat(delayed.status().note()).isEqualTo("driver on the way");
    assertThat(delayed.status().changedAt()).isEqualTo(AT);
    assertThat(delayed.departures()).containsExactly(
        new Departure("Trindade", AT, AT.plusSeconds(900)),
        new Departure("Boavista", AT.plusSeconds(1800), AT.plusSeconds(1800 + 900)));
    assertThat(delayed.version()).isEqualTo(1); // D5: these writes leave the version alone
  }

  @Test
  @DisplayName("US-38 AC-2 a delay of 0 clears the delay and the expected times")
  void cleared() {
    var delayed = shuttle().delayed(ShuttleDelay.of(15, null), AT);

    var cleared = delayed.delayed(ShuttleDelay.of(0, null), LATER);

    assertThat(cleared.status().status()).isEqualTo(ShuttleStatus.Scheduled);
    assertThat(cleared.status().delayMinutes()).isNull();
    assertThat(cleared.status().changedAt()).isEqualTo(LATER);
    assertThat(cleared.departures()).extracting(Departure::expectedAt).containsOnlyNulls();
  }

  @Test
  @DisplayName("US-38 AC-1 a cancellation is stored with its time, and the departures are left as they were")
  void cancelled() {
    var delayed = shuttle().delayed(ShuttleDelay.of(15, null), AT);

    var cancelled = delayed.cancelled(LATER);

    assertThat(cancelled.status().status()).isEqualTo(ShuttleStatus.Cancelled);
    assertThat(cancelled.status().isCancelled()).isTrue();
    assertThat(cancelled.status().delayMinutes()).isNull();
    assertThat(cancelled.status().changedAt()).isEqualTo(LATER);
    assertThat(cancelled.departures()).isEqualTo(delayed.departures());
  }

  @Test
  @DisplayName("US-38 D4 a cancelled shuttle refuses a delay and comes back with a delay of 0")
  void cancelledRefusesADelay() {
    var cancelled = shuttle().cancelled(AT);

    assertThatThrownBy(() -> cancelled.delayed(ShuttleDelay.of(15, null), LATER))
        .isInstanceOf(ShuttleCancelledException.class);
    var back = cancelled.delayed(ShuttleDelay.of(0, "false alarm"), LATER);
    assertThat(back.status().status()).isEqualTo(ShuttleStatus.Scheduled);
    assertThat(back.status().note()).isEqualTo("false alarm");
  }

  @Test
  @DisplayName("US-38 D4 a cancellation keeps the team's note, since /cancel carries no body to replace it")
  void cancellationKeepsTheNote() {
    var delayed = shuttle().delayed(ShuttleDelay.of(15, "driver stuck"), AT);

    var cancelled = delayed.cancelled(LATER);

    assertThat(cancelled.status().note()).isEqualTo("driver stuck");
  }

  @Test
  @DisplayName("US-38 D5 a change to a delayed shuttle keeps it delayed and works its expected times out again, "
      + "so the departures a PATCH sends are not left on time")
  void changeKeepsTheDelay() {
    var delayed = shuttle().delayed(ShuttleDelay.of(15, "driver stuck"), AT);
    var moved = AT.plusSeconds(600);

    var changed = delayed.changed(OptionChange.of(delayed.version(), "Shuttle Boavista", List.of(),
        List.of(new Departure("Trindade", moved))).forMode(TransportMode.Shuttle));

    assertThat(changed.status().status()).isEqualTo(ShuttleStatus.Delayed);
    assertThat(changed.status().delayMinutes()).isEqualTo(15);
    assertThat(changed.departures()).singleElement().satisfies(departure -> {
      assertThat(departure.scheduledAt()).isEqualTo(moved);
      assertThat(departure.expectedAt()).isEqualTo(moved.plusSeconds(900));
    });
  }

  @Test
  @DisplayName("US-38 D5 a change to a shuttle that is not delayed leaves its departures with no expected time")
  void changeOfAScheduledShuttle() {
    var changed = shuttle().changed(OptionChange.of(1L, "Shuttle", List.of(), List.of(new Departure("Trindade", AT)))
        .forMode(TransportMode.Shuttle));

    assertThat(changed.departures()).singleElement()
        .satisfies(departure -> assertThat(departure.expectedAt()).isNull());
  }

  @Test
  @DisplayName("US-38 D4 cancelling an already cancelled shuttle only records that it was decided again")
  void cancelledTwice() {
    var again = shuttle().cancelled(AT).cancelled(LATER);

    assertThat(again.status().status()).isEqualTo(ShuttleStatus.Cancelled);
    assertThat(again.status().changedAt()).isEqualTo(LATER);
  }

  @Test
  @DisplayName("US-38 D2 a bus route is neither delayed nor cancelled")
  void busRouteRefused() {
    var route = busRoute();
    var delay = ShuttleDelay.of(15, null);

    assertThatThrownBy(() -> route.delayed(delay, AT)).isInstanceOf(InvalidTransportOptionException.class)
        .hasMessage("Only a shuttle can be delayed or cancelled (US-38).");
    assertThatThrownBy(() -> route.cancelled(AT)).hasMessage("Only a shuttle can be delayed or cancelled (US-38).");
  }

  @ParameterizedTest
  @ValueSource(ints = {-1, 1441, 2000})
  @DisplayName("US-38 D3 a delay outside 0 to 1440 minutes is refused")
  void delayBounds(int minutes) {
    assertThatThrownBy(() -> ShuttleDelay.of(minutes, null))
        .isInstanceOf(InvalidTransportOptionException.class)
        .hasMessage("The delay is given in 0 to 1440 minutes.");
  }

  @Test
  @DisplayName("US-38 D3 a missing delay is refused, and the bounds themselves are accepted")
  void delayEdges() {
    assertThatThrownBy(() -> ShuttleDelay.of(null, null))
        .hasMessage("The delay is given in 0 to 1440 minutes.");
    assertThat(ShuttleDelay.of(0, null).clearsIt()).isTrue();
    assertThat(ShuttleDelay.of(ShuttleDelay.MAX_MINUTES, null).minutes()).isEqualTo(1440);
  }

  @Test
  @DisplayName("US-38 D3 a blank note, or one with a control character, is refused")
  void note() {
    assertThatThrownBy(() -> ShuttleDelay.of(15, "   ")).hasMessage("The note is blank.");
    assertThatThrownBy(() -> ShuttleDelay.of(15, "a" + (char) 0)).hasMessage("The note has a control character.");
    assertThat(ShuttleDelay.of(15, null).note()).isNull();
  }

  @Test
  @DisplayName("US-38 D1 a delay on a shuttle with no departures changes only its status")
  void noDepartures() {
    var bare = StoredOption.newShuttle(UUID.randomUUID(), EVENT, new NewShuttle("Shuttle", List.of(), List.of()));

    var delayed = bare.delayed(ShuttleDelay.of(30, null), AT);

    assertThat(delayed.departures()).isEmpty();
    assertThat(delayed.status().delayMinutes()).isEqualTo(30);
  }
}
