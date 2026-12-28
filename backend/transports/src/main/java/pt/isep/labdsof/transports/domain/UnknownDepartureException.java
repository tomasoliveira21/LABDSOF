package pt.isep.labdsof.transports.domain;

/**
 * A delay names a departure the shuttle does not have (spec #331 D3): 409. The timetable changed since the caller
 * read it, so they read it again, as after a stale {@code PATCH}.
 */
public class UnknownDepartureException extends RuntimeException {

  public UnknownDepartureException() {
    super(null, null, false, false);
  }
}
