package pt.isep.labdsof.transports.domain;

/**
 * A cancelled shuttle cannot be delayed (spec US-38 D4): 409. It is brought back with a delay of 0, which clears the
 * cancellation.
 */
public class ShuttleCancelledException extends RuntimeException {

  public ShuttleCancelledException() {
    super(null, null, false, false);
  }
}
