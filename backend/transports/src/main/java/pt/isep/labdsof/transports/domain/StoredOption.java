package pt.isep.labdsof.transports.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A transport option as it is stored (spec US-37 D4, D6, D11; US-38 D1): what the writes answer, with the
 * {@code version} the next {@code PATCH} must send back and the status of a shuttle. {@code name} is missing only on
 * a bus route, and {@code externalRoute} only on a shuttle. Who made a change is not part of the option: the write
 * stores the caller next to the time (US-38 AC-1).
 */
public record StoredOption(UUID optionId, UUID eventId, TransportMode mode, String name, String externalRoute,
    List<UUID> stopPoiIds, List<Departure> departures, long version, OptionStatus status) {

  /** The shuttle a request asked for, as it will be stored: version 1, scheduled, with what it sent. */
  public static StoredOption newShuttle(UUID optionId, UUID eventId, NewShuttle shuttle) {
    return new StoredOption(optionId, eventId, TransportMode.Shuttle, shuttle.name(), null, shuttle.stopPoiIds(),
        shuttle.departures(), 1, OptionStatus.scheduled());
  }

  /**
   * This option with the change applied, one version later. A departure the change leaves as it was keeps its delay;
   * one with a new time or destination, or a new one, starts on time (#331 D7): a departure has no id a request could
   * send, so a moved one and a new one look the same.
   *
   * <p>The status follows the departures (#331 D5). While one is still late, or on a cancelled shuttle, when it was
   * decided and the note stay. A change that leaves none late puts the shuttle back on schedule {@code at} its time,
   * without the note, which was about the delay that is gone.
   */
  public StoredOption changed(OptionChange change, Instant at) {
    var changed = change.departures().stream().map(this::withStoredDelay).toList();
    return new StoredOption(optionId, eventId, mode, change.name(), externalRoute, change.stopPoiIds(), changed,
        version + 1, statusAfterChange(changed, at));
  }

  /**
   * The departures {@code delay} names delayed by its minutes, or on time again when it clears them; the others keep
   * their time and any delay they had (#331 D1). Nothing but the status changes: the version stays (US-38 D5).
   *
   * @throws InvalidTransportOptionException when the option is not a shuttle (US-38 D2)
   * @throws ShuttleCancelledException when a cancelled shuttle is not being cleared as a whole (#331 D4)
   * @throws UnknownDepartureException when it names a departure this shuttle does not have (#331 D3)
   */
  public StoredOption delayed(ShuttleDelay delay, Instant at) {
    requireShuttle();
    if (delay.clearsEverything()) {
      return withStatus(departures.stream().map(departure -> departure.delayedBy(0)).toList(), delay.note(), at);
    }
    if (status.isCancelled()) {
      throw new ShuttleCancelledException();
    }
    if (!delay.departures().stream().allMatch(named -> departures.stream().anyMatch(named::isSameAs))) {
      throw new UnknownDepartureException();
    }
    return withStatus(departures.stream()
        .map(departure -> delay.departures().stream().anyMatch(departure::isSameAs)
            ? departure.delayedBy(delay.minutes()) : departure)
        .toList(), delay.note(), at);
  }

  /**
   * This shuttle cancelled, with the time it was decided; cancelling it again changes nothing but that time (D4).
   * Its departures keep the expected times they had: nobody waits for a cancelled shuttle.
   *
   * <p>The team's note is kept, since {@code /cancel} carries no body of its own to replace it: a note such as
   * "driver stuck", set with the delay that came first, still holds once the shuttle is cancelled, and a clear
   * with {@code 0} could not bring it back.
   *
   * @throws InvalidTransportOptionException when the option is not a shuttle (D2)
   */
  public StoredOption cancelled(Instant at) {
    requireShuttle();
    return new StoredOption(optionId, eventId, mode, name, externalRoute, stopPoiIds, departures, version,
        new OptionStatus(ShuttleStatus.Cancelled, null, status.note(), at));
  }

  /** This shuttle with these departures, and the status that follows from them, decided {@code at} (#331 D5). */
  private StoredOption withStatus(List<Departure> updated, String note, Instant at) {
    var longest = longestDelay(updated);
    var updatedStatus = longest == 0 ? new OptionStatus(ShuttleStatus.Scheduled, null, note, at)
        : new OptionStatus(ShuttleStatus.Delayed, longest, note, at);
    return new StoredOption(optionId, eventId, mode, name, externalRoute, stopPoiIds, updated, version,
        updatedStatus);
  }

  private OptionStatus statusAfterChange(List<Departure> changed, Instant at) {
    if (status.status() != ShuttleStatus.Delayed) {
      return status;
    }
    var longest = longestDelay(changed);
    return longest == 0 ? new OptionStatus(ShuttleStatus.Scheduled, null, null, at)
        : new OptionStatus(ShuttleStatus.Delayed, longest, status.note(), status.changedAt());
  }

  private Departure withStoredDelay(Departure sent) {
    return departures.stream().filter(sent::isSameAs).findFirst().orElse(sent);
  }

  /** The longest delay of these departures, 0 when none is late. */
  private static int longestDelay(List<Departure> departures) {
    return departures.stream().mapToInt(Departure::delayMinutes).max().orElse(0);
  }

  private void requireShuttle() {
    if (mode != TransportMode.Shuttle) {
      throw new InvalidTransportOptionException("Only a shuttle can be delayed or cancelled (US-38).");
    }
  }
}
