package pt.isep.labdsof.transports.application;

/**
 * A stop the request named is not a live transport stop in Transports' copy (spec US-37 D5): 409, because the copy
 * can lag behind Events, so the member is asked to try again rather than told their request is wrong.
 */
public class UnknownStopException extends RuntimeException {

  public UnknownStopException() {
    super(null, null, false, false);
  }
}
