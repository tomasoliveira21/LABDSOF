package pt.isep.labdsof.reports.application;

/**
 * A write to an event that is not published, or whose status Reports has not received: 422 (spec US-47 D6,
 * US-13 D7, D8). It names what was refused, because the two documents of this service earn the same answer for
 * the same reason but a participant is only ever sending one of them.
 */
public class EventNotOpenException extends RuntimeException {

  /** Reports, the first document to be gated on the event's status (US-47 D6). */
  public EventNotOpenException() {
    this("reports");
  }

  public EventNotOpenException(String documents) {
    super("The event does not take " + documents);
  }
}
