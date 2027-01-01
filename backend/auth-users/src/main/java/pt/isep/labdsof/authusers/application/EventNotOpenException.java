package pt.isep.labdsof.authusers.application;

/** The event is suspended or closed, so its teams take no change (US-18 D11; the web layer answers 409). */
public class EventNotOpenException extends RuntimeException {

  public EventNotOpenException() {
    super("the event is suspended or closed");
  }
}
