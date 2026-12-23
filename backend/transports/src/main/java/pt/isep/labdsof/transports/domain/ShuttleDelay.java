package pt.isep.labdsof.transports.domain;

import java.util.List;

/**
 * What a request asks to set as the delay of some of a shuttle's departures, once checked (specs US-38 D3 and #331
 * D2): {@code minutes} 0 to 1440, the departures it names, by destination and time, and an optional note for the team,
 * trimmed. 0 clears the delay of the departures it names, or everything when it names none (#331 D4).
 */
public record ShuttleDelay(int minutes, List<Departure> departures, String note) {

  /** D3: the longest delay that still means anything for a festival shuttle; beyond it the team cancels. */
  public static final int MAX_MINUTES = 1440;

  /**
   * @throws InvalidTransportOptionException with the Problem's detail
   */
  public static ShuttleDelay of(Integer minutes, List<Departure> departures, String note) {
    if (minutes == null || minutes < 0 || minutes > MAX_MINUTES) {
      throw new InvalidTransportOptionException("The delay is given in 0 to " + MAX_MINUTES + " minutes.");
    }
    var named = OptionFields.departures(departures);
    // Never read as "all of them": that would also delay the departures that already left (#331 D2)
    if (minutes > 0 && named.isEmpty()) {
      throw new InvalidTransportOptionException("A delay names the departures that are late.");
    }
    return new ShuttleDelay(minutes, named, OptionFields.note(note));
  }

  /** Whether it clears every delay and a cancellation, which only a 0 that names no departure does (#331 D4). */
  public boolean clearsEverything() {
    return minutes == 0 && departures.isEmpty();
  }
}
