package pt.isep.labdsof.transports.domain;

import java.util.List;
import java.util.UUID;

/**
 * What a request asks to add as a shuttle, once checked (spec US-37 D4): the name trimmed, the stops in the order
 * they were sent and the departures with their destinations trimmed. Whether the stops exist is not decided here:
 * they are read from the local copy, which can lag behind Events (D5).
 */
public record NewShuttle(String name, List<UUID> stopPoiIds, List<Departure> departures) {

  /** D4: the shuttles an event may hold, the bound US-41 D4 set for its routes. */
  public static final int MAX_PER_EVENT = 20;

  /**
   * The contract bounds the lengths and the list sizes; this adds what it cannot say: blank text, control
   * characters, repeats, and the fields that belong to the other mode.
   *
   * @throws InvalidTransportOptionException with the Problem's detail
   */
  public static NewShuttle of(String name, String externalRoute, List<UUID> stopPoiIds, List<Departure> departures) {
    if (externalRoute != null) {
      throw new InvalidTransportOptionException("A shuttle has no route (US-41 is for bus routes).");
    }
    return new NewShuttle(OptionFields.name(name, true), OptionFields.stops(stopPoiIds),
        OptionFields.departures(departures));
  }
}
