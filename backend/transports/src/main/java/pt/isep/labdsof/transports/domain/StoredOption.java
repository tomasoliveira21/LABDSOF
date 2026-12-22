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
   * This option with the change applied, one version later; the status is not the {@code PATCH}'s to touch (D5).
   * The departures a change sends carry no expected time, so a delayed shuttle's delay is applied to them here:
   * without it the option would read as delayed with every departure on time (US-38 D1, which US-39 trusts).
   */
  public StoredOption changed(OptionChange change) {
    return new StoredOption(optionId, eventId, mode, change.name(), externalRoute, change.stopPoiIds(),
        delayApplied(change.departures(), status.delayMinutes()), version + 1, status);
  }

  /**
   * This shuttle delayed by {@code delay}, or scheduled again when it clears it (US-38 D4). Each departure's
   * expected time is its scheduled one plus the delay, and nothing but the status changes: the version stays (D5).
   *
   * @throws InvalidTransportOptionException when the option is not a shuttle (D2)
   * @throws ShuttleCancelledException when a cancelled shuttle is delayed instead of being cleared with 0 (D4)
   */
  public StoredOption delayed(ShuttleDelay delay, Instant at) {
    requireShuttle();
    if (delay.clearsIt()) {
      return withStatus(new OptionStatus(ShuttleStatus.Scheduled, null, delay.note(), at), null);
    }
    if (status.isCancelled()) {
      throw new ShuttleCancelledException();
    }
    return withStatus(new OptionStatus(ShuttleStatus.Delayed, delay.minutes(), delay.note(), at), delay.minutes());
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

  private StoredOption withStatus(OptionStatus newStatus, Integer delayMinutes) {
    return new StoredOption(optionId, eventId, mode, name, externalRoute, stopPoiIds,
        delayApplied(departures, delayMinutes), version, newStatus);
  }

  /** Each departure's expected time is its scheduled one plus the delay; no delay clears them (US-38 D1). */
  private static List<Departure> delayApplied(List<Departure> departures, Integer delayMinutes) {
    return departures.stream()
        .map(departure -> new Departure(departure.destination(), departure.scheduledAt(),
            delayMinutes == null ? null : departure.scheduledAt().plusSeconds(delayMinutes * 60L)))
        .toList();
  }

  private void requireShuttle() {
    if (mode != TransportMode.Shuttle) {
      throw new InvalidTransportOptionException("Only a shuttle can be delayed or cancelled (US-38).");
    }
  }
}
