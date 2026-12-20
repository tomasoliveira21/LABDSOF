package pt.isep.labdsof.transports.application;

/** The option changed between the caller's read and their write (spec US-37 D6): 409. */
public class OptionChangedException extends RuntimeException {

  public OptionChangedException() {
    super(null, null, false, false);
  }
}
