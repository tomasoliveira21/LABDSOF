package pt.isep.labdsof.authusers.application;

/** The caller logged in too long ago for this operation (US-05 AC-6; the web layer answers 401 as RFC 9470). */
public class ReauthenticationRequiredException extends RuntimeException {

  public ReauthenticationRequiredException() {
    super("the login is too old for this operation");
  }
}
