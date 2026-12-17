package pt.isep.labdsof.reports.application;

/** A submit reuses a clientRequestId with other content: answered 409, never dropped. */
public class ClientRequestConflictException extends RuntimeException {
  public ClientRequestConflictException() {
    this("help request");
  }

  /** {@code what}: the kind of thing sent, as the message names it (a help request, a report). */
  public ClientRequestConflictException(String what) {
    super("clientRequestId was already used for a different " + what);
  }
}
