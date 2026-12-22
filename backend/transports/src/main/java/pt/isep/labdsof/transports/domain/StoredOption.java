package pt.isep.labdsof.transports.domain;

import java.util.List;
import java.util.UUID;

/**
 * A transport option as it is stored (spec US-37 D4, D6, D11): what the {@code POST} and the {@code PATCH} answer,
 * with the {@code version} the next change must send back. {@code name} is missing only on a bus route, and
 * {@code externalRoute} only on a shuttle.
 */
public record StoredOption(UUID optionId, UUID eventId, TransportMode mode, String name, String externalRoute,
    List<UUID> stopPoiIds, List<Departure> departures, long version) {

  /** The shuttle a request asked for, as it will be stored: version 1, with the stops and departures it sent. */
  public static StoredOption newShuttle(UUID optionId, UUID eventId, NewShuttle shuttle) {
    return new StoredOption(optionId, eventId, TransportMode.Shuttle, shuttle.name(), null, shuttle.stopPoiIds(),
        shuttle.departures(), 1);
  }

  /** This option with the change applied, one version later (D6). */
  public StoredOption changed(OptionChange change) {
    return new StoredOption(optionId, eventId, mode, change.name(), externalRoute, change.stopPoiIds(),
        change.departures(), version + 1);
  }
}
