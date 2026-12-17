package pt.isep.labdsof.reports.application;

/** A report to an event that is not published, or whose status Reports has not received: 422 (spec US-47 D6). */
public class EventNotOpenException extends RuntimeException {
  public EventNotOpenException() {
    super("The event does not take reports");
  }
}
