package pt.isep.labdsof.authusers.application;

/** The account is the only FarolAdmin of the platform (US-05 AC-4; the web layer answers 422). */
public class LastFarolAdminException extends RuntimeException {

  public LastFarolAdminException() {
    super("the account is the last FarolAdmin");
  }
}
