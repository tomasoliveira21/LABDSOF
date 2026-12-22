package pt.isep.labdsof.transports.application;

/** No such option in this event: an unknown id, another event's option, or one already removed (spec US-37 D7): 404. */
public class TransportOptionNotFoundException extends RuntimeException {

  public TransportOptionNotFoundException() {
    super(null, null, false, false);
  }
}
