package pt.isep.labdsof.authusers.application;

/** The event is suspended or closed, so its members keep their teams and roles (US-18 D11, US-15 D9; the web layer answers 409). */
public class EventNotOpenException extends RuntimeException {

  public EventNotOpenException() {
    super("the event is suspended or closed");
  }
}
