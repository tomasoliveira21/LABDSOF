package pt.isep.labdsof.events.domain;

/**
 * A point of interest the caller described wrongly: a blank or over-long name, a coordinate outside {@code 0..1}
 * sent in a request body, or a change that asks for nothing (US-20 D8). A {@code 400}.
 *
 * <p>It <em>extends</em> {@link IllegalArgumentException} on purpose. The name bound is one rule, and the record's
 * canonical constructor enforces it for every point — the ones a request carries and the ones the JDBC mapper
 * reads back — so narrowing that guard to a request-only type would have meant two checks of one rule. Being an
 * {@code IllegalArgumentException} keeps every existing assertion true; being a type of its own is what lets
 * {@code ProblemDetailsAdvice} answer {@code 400} for it while a plain {@code IllegalArgumentException} stays the
 * {@code 500} it should be.
 *
 * <p>{@link MapPosition}'s own guard therefore stays untouched: a coordinate out of bounds read back from the
 * database is broken data, not a request, and must not be reported as the caller's fault. US-20 checks the
 * coordinates of a request <em>before</em> building one (see {@link PointOfInterest#placed}).
 */
public class InvalidPointException extends IllegalArgumentException {

  public InvalidPointException(String reason) {
    super(reason);
  }
}
