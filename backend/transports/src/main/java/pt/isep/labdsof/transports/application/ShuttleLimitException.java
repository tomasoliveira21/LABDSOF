package pt.isep.labdsof.transports.application;

/** The event already holds as many shuttles as it may (spec US-37 D4): 409. */
public class ShuttleLimitException extends RuntimeException {

  public ShuttleLimitException() {
    super(null, null, false, false);
  }
}
