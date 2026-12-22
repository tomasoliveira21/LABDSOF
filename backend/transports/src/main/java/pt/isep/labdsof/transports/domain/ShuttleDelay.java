package pt.isep.labdsof.transports.domain;

/**
 * What a request asks to set as a shuttle's delay, once checked (spec US-38 D3): {@code minutes} 0 to 1440, where 0
 * clears the delay and a cancellation (D4), and an optional note for the team, trimmed.
 */
public record ShuttleDelay(int minutes, String note) {

  /** D3: the longest delay that still means anything for a festival shuttle; beyond it the team cancels. */
  public static final int MAX_MINUTES = 1440;

  /**
   * @throws InvalidTransportOptionException with the Problem's detail
   */
  public static ShuttleDelay of(Integer minutes, String note) {
    if (minutes == null || minutes < 0 || minutes > MAX_MINUTES) {
      throw new InvalidTransportOptionException("The delay is given in 0 to " + MAX_MINUTES + " minutes.");
    }
    return new ShuttleDelay(minutes, OptionFields.note(note));
  }

  public boolean clearsIt() {
    return minutes == 0;
  }
}
