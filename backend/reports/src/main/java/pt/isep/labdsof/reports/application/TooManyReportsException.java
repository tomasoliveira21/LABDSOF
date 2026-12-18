package pt.isep.labdsof.reports.application;

import java.time.Duration;

/** L-3: the account already sent the most reports to the event the window allows; answered 429 (US-48 D4, D5). */
public class TooManyReportsException extends RuntimeException {

  private final transient Duration retryAfter;

  public TooManyReportsException(Duration retryAfter) {
    super("Too many reports: you can report again in " + retryAfter.toSeconds() + " seconds");
    this.retryAfter = retryAfter;
  }

  public Duration retryAfter() {
    return retryAfter;
  }
}
