package pt.isep.labdsof.transports.domain;

import java.util.List;
import java.util.UUID;

/**
 * The new editable state of an option, once checked (spec US-37 D6): what the request left out is cleared, because a
 * missing list and an empty one cannot be told apart. {@code version} is the one the caller read, which the write
 * compares with the stored one.
 *
 * <p>The two rules that depend on the option's mode — a shuttle keeps a name, and only a shuttle has departures —
 * are checked by {@link #forMode}, once the option has been read: the mode is not in the body, and reading the
 * option means passing the access check first (D8).
 */
public record OptionChange(long version, String name, List<UUID> stopPoiIds, List<Departure> departures) {

  /**
   * Everything the body alone decides: the version, and the shape of the name, the stops and the departures.
   *
   * @throws InvalidTransportOptionException with the Problem's detail
   */
  public static OptionChange of(Long version, String name, List<UUID> stopPoiIds, List<Departure> departures) {
    if (version == null || version < 1) {
      throw new InvalidTransportOptionException("The version the option was read at is missing.");
    }
    return new OptionChange(version, OptionFields.name(name, false), OptionFields.stops(stopPoiIds),
        OptionFields.departures(departures));
  }

  /**
   * This change read against the mode of the option it is for.
   *
   * @throws InvalidTransportOptionException with the Problem's detail
   */
  public OptionChange forMode(TransportMode mode) {
    if (mode == TransportMode.Shuttle && name == null) {
      throw new InvalidTransportOptionException("The name is blank.");
    }
    if (mode == TransportMode.ExternalBus && !departures.isEmpty()) {
      throw new InvalidTransportOptionException("Departures are for shuttles (US-37).");
    }
    return this;
  }
}
