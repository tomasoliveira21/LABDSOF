package pt.isep.labdsof.events.domain;

/**
 * Only a draft or a published event is suspended (US-09 D2): 409. A second suspend of the same event lands here
 * too — it is already suspended, so there is nothing to remember and nothing to change — and so does a closed
 * event, which is terminal (domain model, EventStatus).
 */
public class EventNotSuspendableException extends RuntimeException {

  public EventNotSuspendableException() {
    super("event is not a draft or a published event");
  }
}
