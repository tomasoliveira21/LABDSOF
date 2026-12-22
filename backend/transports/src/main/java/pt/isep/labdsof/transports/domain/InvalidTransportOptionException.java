package pt.isep.labdsof.transports.domain;

/**
 * A transport option a request asks for that the rules refuse (400); the message is the Problem's detail, always one
 * of the fixed texts of this package and never the request's content (spec US-37 D4, US-41 D2).
 */
public class InvalidTransportOptionException extends RuntimeException {

  public InvalidTransportOptionException(String detail) {
    super(detail);
  }
}
