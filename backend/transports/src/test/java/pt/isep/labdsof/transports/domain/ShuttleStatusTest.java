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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Specs US-38 AC-1, AC-2, D2 to D4 and #331 D1 to D7: departures delayed and cleared, a shuttle cancelled. */
class ShuttleStatusTest {

  private static final Instant AT = Instant.parse("2027-05-08T23:14:05Z");
  private static final Instant LATER = AT.plusSeconds(3600);
  private static final UUID EVENT = UUID.fromString("0b6f3c1e-5a3b-4f0e-9d0e-6a1b2c3d4e5f");
  private static final Departure TRINDADE = new Departure("Trindade", AT);
  private static final Departure BOAVISTA = new Departure("Boavista", AT.plusSeconds(1800));

  private static StoredOption shuttle() {
    return StoredOption.newShuttle(UUID.randomUUID(), EVENT, new NewShuttle("Shuttle Trindade", List.of(),
        List.of(TRINDADE, BOAVISTA)));
  }

  private static StoredOption busRoute() {
    return new StoredOption(UUID.randomUUID(), EVENT, TransportMode.ExternalBus, "Hospital", "500", List.of(),
        List.of(), 1, OptionStatus.scheduled());
  }

  private static ShuttleDelay delay(int minutes, Departure... departures) {
    return ShuttleDelay.of(minutes, List.of(departures), null);
  }

  /** {@code departure} as a shuttle holds it once it is {@code minutes} late. */
  private static Departure late(Departure departure, int minutes) {
    return new Departure(departure.destination(), departure.scheduledAt(),
        departure.scheduledAt().plusSeconds(minutes * 60L));
  }

  /** The {@code PATCH} that leaves {@code shuttle} with these departures. */
  private static StoredOption changed(StoredOption shuttle, Departure... departures) {
    return shuttle.changed(OptionChange.of(shuttle.version(), "Shuttle Boavista", List.of(), List.of(departures))
        .forMode(TransportMode.Shuttle), LATER);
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
      + "expected times of the departures it names")
  void delayed() {
    var delayed = shuttle().delayed(ShuttleDelay.of(15, List.of(TRINDADE, BOAVISTA), " driver on the way "), AT);

    assertThat(delayed.status())
        .isEqualTo(new OptionStatus(ShuttleStatus.Delayed, 15, "driver on the way", AT));
    assertThat(delayed.departures()).containsExactly(
        new Departure("Trindade", AT, AT.plusSeconds(900)),
        new Departure("Boavista", AT.plusSeconds(1800), AT.plusSeconds(1800 + 900)));
    assertThat(delayed.version()).isEqualTo(1); // US-38 D5: these writes leave the version alone
  }

  @Test
  @DisplayName("#331 AC-1 a departure that left on time keeps its time when a later one is delayed")
  void theOneThatLeftKeepsItsTime() {
    var delayed = shuttle().delayed(delay(60, BOAVISTA), LATER);

    assertThat(delayed.departures()).containsExactly(TRINDADE, late(BOAVISTA, 60));
    assertThat(delayed.status().status()).isEqualTo(ShuttleStatus.Delayed);
    assertThat(delayed.status().delayMinutes()).isEqualTo(60);
  }

  @Test
  @DisplayName("#331 AC-3 each departure keeps its own delay, and the shuttle's is the longest, whichever came last")
  void eachItsOwnDelay() {
    var first = shuttle().delayed(delay(30, TRINDADE), AT);

    var second = first.delayed(delay(10, BOAVISTA), LATER);

    assertThat(second.departures()).containsExactly(late(TRINDADE, 30), late(BOAVISTA, 10));
    assertThat(second.status()).isEqualTo(new OptionStatus(ShuttleStatus.Delayed, 30, null, LATER));
    assertThat(second.delayed(delay(45, BOAVISTA), LATER).status().delayMinutes()).isEqualTo(45);
  }

  @Test
  @DisplayName("#331 D1 a second delay of the same departure counts from its scheduled time, not from the first one")
  void delayedAgain() {
    var delayed = shuttle().delayed(delay(30, TRINDADE), AT).delayed(delay(45, TRINDADE), LATER);

    assertThat(delayed.departures()).containsExactly(late(TRINDADE, 45), BOAVISTA);
    assertThat(delayed.status().delayMinutes()).isEqualTo(45);
  }

  @Test
  @DisplayName("#331 D2 destination and time together name a departure: another one at the same time is on time")
  void sameTimeAnotherDestination() {
    var campanha = new Departure("Campanhã", AT);
    var shuttle = StoredOption.newShuttle(UUID.randomUUID(), EVENT,
        new NewShuttle("Shuttle", List.of(), List.of(TRINDADE, campanha)));

    assertThat(shuttle.delayed(delay(15, campanha), AT).departures()).containsExactly(TRINDADE, late(campanha, 15));
  }

  @Test
  @DisplayName("#331 D3 a departure the shuttle does not have refuses the whole delay, the known one included")
  void unknownDeparture() {
    var shuttle = shuttle();
    var otherTime = new Departure("Trindade", AT.plusSeconds(60));
    var otherPlace = new Departure("Campanhã", AT);

    assertThatThrownBy(() -> shuttle.delayed(delay(15, TRINDADE, otherTime), AT))
        .isInstanceOf(UnknownDepartureException.class);
    assertThatThrownBy(() -> shuttle.delayed(delay(15, otherPlace), AT))
        .isInstanceOf(UnknownDepartureException.class);
    assertThatThrownBy(() -> shuttle.delayed(delay(0, otherPlace), AT))
        .isInstanceOf(UnknownDepartureException.class);
  }

  @Test
  @DisplayName("US-38 AC-2 a delay of 0 that names no departure clears every delay")
  void cleared() {
    var delayed = shuttle().delayed(delay(15, TRINDADE), AT).delayed(delay(30, BOAVISTA), AT);

    var cleared = delayed.delayed(delay(0), LATER);

    assertThat(cleared.status()).isEqualTo(new OptionStatus(ShuttleStatus.Scheduled, null, null, LATER));
    assertThat(cleared.departures()).containsExactly(TRINDADE, BOAVISTA);
  }

  @Test
  @DisplayName("#331 D4, D5 a 0 clears only the departure it names; the shuttle is delayed until the last one is clear")
  void clearedOneByOne() {
    var delayed = shuttle().delayed(delay(30, TRINDADE), AT).delayed(delay(10, BOAVISTA), AT);

    var one = delayed.delayed(delay(0, TRINDADE), LATER);
    assertThat(one.departures()).containsExactly(TRINDADE, late(BOAVISTA, 10));
    assertThat(one.status()).isEqualTo(new OptionStatus(ShuttleStatus.Delayed, 10, null, LATER));

    var both = one.delayed(delay(0, BOAVISTA), LATER);
    assertThat(both.departures()).containsExactly(TRINDADE, BOAVISTA);
    assertThat(both.status()).isEqualTo(new OptionStatus(ShuttleStatus.Scheduled, null, null, LATER));
  }

  @Test
  @DisplayName("US-38 AC-1 a cancellation is stored with its time, and the departures are left as they were")
  void cancelled() {
    var delayed = shuttle().delayed(delay(15, TRINDADE), AT);

    var cancelled = delayed.cancelled(LATER);

    assertThat(cancelled.status().status()).isEqualTo(ShuttleStatus.Cancelled);
    assertThat(cancelled.status().isCancelled()).isTrue();
    assertThat(cancelled.status().delayMinutes()).isNull();
    assertThat(cancelled.status().changedAt()).isEqualTo(LATER);
    assertThat(cancelled.departures()).isEqualTo(delayed.departures());
  }

  @Test
  @DisplayName("US-38 D4, #331 D4 a cancelled shuttle refuses whatever names a departure and comes back with a delay "
      + "of 0 that names none, with every delay cleared")
  void cancelledRefusesADelay() {
    var cancelled = shuttle().delayed(delay(30, BOAVISTA), AT).cancelled(AT);

    assertThatThrownBy(() -> cancelled.delayed(delay(15, TRINDADE), LATER))
        .isInstanceOf(ShuttleCancelledException.class);
    assertThatThrownBy(() -> cancelled.delayed(delay(0, BOAVISTA), LATER))
        .isInstanceOf(ShuttleCancelledException.class);
    var back = cancelled.delayed(ShuttleDelay.of(0, List.of(), "false alarm"), LATER);
    assertThat(back.status()).isEqualTo(new OptionStatus(ShuttleStatus.Scheduled, null, "false alarm", LATER));
    assertThat(back.departures()).containsExactly(TRINDADE, BOAVISTA);
  }

  @Test
  @DisplayName("US-38 D4 a cancellation keeps the team's note, since /cancel carries no body to replace it")
  void cancellationKeepsTheNote() {
    var delayed = shuttle().delayed(ShuttleDelay.of(15, List.of(TRINDADE), "driver stuck"), AT);

    var cancelled = delayed.cancelled(LATER);

    assertThat(cancelled.status().note()).isEqualTo("driver stuck");
  }

  @Test
  @DisplayName("#331 D7 a change keeps the delay of each departure it leaves as it was, and the shuttle's status with "
      + "its time and its note")
  void changeKeepsTheDelay() {
    var delayed = shuttle().delayed(ShuttleDelay.of(15, List.of(TRINDADE), "driver stuck"), AT);
    var added = new Departure("Trindade", AT.plusSeconds(3600));

    var changed = changed(delayed, TRINDADE, BOAVISTA, added);

    assertThat(changed.name()).isEqualTo("Shuttle Boavista");
    assertThat(changed.departures()).containsExactly(late(TRINDADE, 15), BOAVISTA, added);
    assertThat(changed.status()).isEqualTo(delayed.status());
    assertThat(changed.version()).isEqualTo(2);
  }

  @Test
  @DisplayName("#331 D7 a departure moved to another time or destination starts on time; the others keep their delay")
  void changeOfALateDeparture() {
    var delayed = shuttle().delayed(delay(30, TRINDADE), AT).delayed(delay(10, BOAVISTA), AT);
    var movedInTime = new Departure("Trindade", AT.plusSeconds(600));
    var movedInPlace = new Departure("Campanhã", AT);

    for (var moved : List.of(movedInTime, movedInPlace)) {
      var changed = changed(delayed, moved, BOAVISTA);

      assertThat(changed.departures()).containsExactly(moved, late(BOAVISTA, 10));
      // The longest delay left, still decided when it was
      assertThat(changed.status()).isEqualTo(new OptionStatus(ShuttleStatus.Delayed, 10, null, AT));
    }
  }

  @Test
  @DisplayName("#331 D5, D7 a change that leaves no late departure puts the shuttle back on schedule, at the time of "
      + "the change and without the note of the delay that is gone")
  void changeThatEndsTheDelay() {
    var delayed = shuttle().delayed(ShuttleDelay.of(30, List.of(TRINDADE), "flat tyre"), AT);

    var changed = changed(delayed, BOAVISTA);

    assertThat(changed.departures()).containsExactly(BOAVISTA);
    assertThat(changed.status()).isEqualTo(new OptionStatus(ShuttleStatus.Scheduled, null, null, LATER));
  }

  @Test
  @DisplayName("#331 D5 a change to a shuttle that is on schedule, or cancelled, leaves its status as it was")
  void changeWithNoDelay() {
    assertThat(changed(shuttle(), TRINDADE).status()).isEqualTo(OptionStatus.scheduled());
    assertThat(changed(shuttle(), TRINDADE).departures()).containsExactly(TRINDADE);

    var cleared = shuttle().delayed(ShuttleDelay.of(0, List.of(), "false alarm"), AT);
    assertThat(changed(cleared, TRINDADE).status()).isEqualTo(cleared.status());

    var cancelled = shuttle().delayed(ShuttleDelay.of(30, List.of(TRINDADE), "flat tyre"), AT).cancelled(AT);
    assertThat(changed(cancelled, TRINDADE).status()).isEqualTo(cancelled.status());
    assertThat(changed(cancelled, BOAVISTA).status()).isEqualTo(cancelled.status());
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
    var delay = delay(15, TRINDADE);

    assertThatThrownBy(() -> route.delayed(delay, AT)).isInstanceOf(InvalidTransportOptionException.class)
        .hasMessage("Only a shuttle can be delayed or cancelled (US-38).");
    assertThatThrownBy(() -> route.cancelled(AT)).hasMessage("Only a shuttle can be delayed or cancelled (US-38).");
  }

  @ParameterizedTest
  @ValueSource(ints = {-1, 1441, 2000})
  @DisplayName("US-38 D3 a delay outside 0 to 1440 minutes is refused")
  void delayBounds(int minutes) {
    var departures = List.of(TRINDADE);

    assertThatThrownBy(() -> ShuttleDelay.of(minutes, departures, null))
        .isInstanceOf(InvalidTransportOptionException.class)
        .hasMessage("The delay is given in 0 to 1440 minutes.");
  }

  @Test
  @DisplayName("US-38 D3 a missing delay is refused, and the bounds themselves are accepted")
  void delayEdges() {
    var departures = List.of(TRINDADE);

    assertThatThrownBy(() -> ShuttleDelay.of(null, departures, null))
        .hasMessage("The delay is given in 0 to 1440 minutes.");
    assertThat(ShuttleDelay.of(0, List.of(), null).minutes()).isZero();
    assertThat(ShuttleDelay.of(1, departures, null).minutes()).isEqualTo(1);
    assertThat(ShuttleDelay.of(ShuttleDelay.MAX_MINUTES, departures, null).minutes()).isEqualTo(1440);
  }

  @Test
  @DisplayName("#331 D2 a delay that names no departure is refused, never read as all of them; a 0 may name none")
  void delayNamesDepartures() {
    for (var none : Arrays.<List<Departure>>asList(null, List.of())) {
      assertThatThrownBy(() -> ShuttleDelay.of(15, none, null))
          .isInstanceOf(InvalidTransportOptionException.class)
          .hasMessage("A delay names the departures that are late.");
      assertThat(ShuttleDelay.of(0, none, null).departures()).isEmpty();
    }
  }

  @Test
  @DisplayName("#331 D2 a repeated departure, an empty one, one without a time and 51 of them are refused; 50 are not")
  void namedDepartures() {
    var repeated = List.of(TRINDADE, new Departure(" Trindade ", AT)); // the same one once it is trimmed
    var empty = new ArrayList<Departure>();
    empty.add(null);
    var noTime = List.of(new Departure("Trindade", null));

    assertThatThrownBy(() -> ShuttleDelay.of(15, repeated, null)).hasMessage("A departure is repeated.");
    assertThatThrownBy(() -> ShuttleDelay.of(15, empty, null)).hasMessage("A departure is empty.");
    assertThatThrownBy(() -> ShuttleDelay.of(0, noTime, null)).hasMessage("A departure has no time.");
    assertThatThrownBy(() -> ShuttleDelay.of(15, every(51), null)).hasMessage("The option has too many departures.");
    assertThat(ShuttleDelay.of(15, every(50), null).departures()).hasSize(50);
    assertThat(ShuttleDelay.of(15, List.of(new Departure(" Trindade ", AT)), null).departures())
        .containsExactly(TRINDADE);
  }

  private static List<Departure> every(int count) {
    return IntStream.range(0, count).mapToObj(i -> new Departure("Trindade", AT.plusSeconds(i * 60L))).toList();
  }

  @Test
  @DisplayName("US-38 D3 a blank note, or one with a control character, is refused")
  void note() {
    var departures = List.of(TRINDADE);

    assertThatThrownBy(() -> ShuttleDelay.of(15, departures, "   ")).hasMessage("The note is blank.");
    assertThatThrownBy(() -> ShuttleDelay.of(15, departures, "a" + (char) 0))
        .hasMessage("The note has a control character.");
    assertThat(ShuttleDelay.of(15, departures, null).note()).isNull();
  }
}
