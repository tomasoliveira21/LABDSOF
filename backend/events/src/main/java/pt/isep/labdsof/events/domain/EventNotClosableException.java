package pt.isep.labdsof.events.domain;

/**
 * Only a published event is closed (US-13 D2): 409. A second close of the same event lands here too — {@code
 * Closed} is terminal (domain model, EventStatus) — and so do a draft, which was never open and so has nothing to
 * stop receiving, and a suspended event, which has to be reactivated before it can be ended (US-13 §6).
 */
public class EventNotClosableException extends RuntimeException {

  public EventNotClosableException() {
    super("event is not published");
  }
}
