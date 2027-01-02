package pt.isep.labdsof.authusers.application;

import java.util.List;

/** The account is the only EventAdmin left of these events (US-05 AC-3, US-15 AC-3; the web layer answers 422 naming them). */
public class LastEventAdminException extends RuntimeException {

  private final transient List<AccountDeletions.LeftEvent> events;

  public LastEventAdminException(List<AccountDeletions.LeftEvent> events) {
    super("the account is the last EventAdmin of an event");
    this.events = List.copyOf(events);
  }

  public List<AccountDeletions.LeftEvent> events() {
    return events;
  }
}
