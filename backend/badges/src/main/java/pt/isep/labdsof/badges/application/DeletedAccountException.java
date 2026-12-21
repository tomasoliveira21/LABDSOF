package pt.isep.labdsof.badges.application;

/** The caller's account was deleted after the request was let in (spec US-05 D22). */
public class DeletedAccountException extends RuntimeException {

  public DeletedAccountException() {
    super("The token does not identify an available account.");
  }
}
