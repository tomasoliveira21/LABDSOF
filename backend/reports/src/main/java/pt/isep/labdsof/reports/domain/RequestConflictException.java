package pt.isep.labdsof.reports.domain;

/**
 * A change the current state of a help request or a report does not allow, such as accepting without a suggestion
 * (US-35), acknowledging a request that is no longer Submitted (US-28) or confirming a rejected report (US-50): 409.
 */
public class RequestConflictException extends RuntimeException {
  public RequestConflictException(String message) {
    super(message);
  }
}
