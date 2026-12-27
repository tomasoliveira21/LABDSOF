package pt.isep.labdsof.events.domain;

/**
 * Only a suspended event is reactivated (US-09 D2): 409. Nothing else has a status to return to, so a draft, a
 * published and a closed event are all refused here, and a second reactivate of the same event with them.
 */
public class EventNotSuspendedException extends RuntimeException {

  public EventNotSuspendedException() {
    super("event is not suspended");
  }
}
