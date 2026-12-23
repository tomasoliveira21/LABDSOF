package pt.isep.labdsof.events.domain;

/** Reference points a request carries that cannot place a phone on the map (spec US-23 AC-2 D3, D4). A {@code 400}. */
public class InvalidReferencePointsException extends IllegalArgumentException {

  public InvalidReferencePointsException(String reason) {
    super(reason);
  }
}
