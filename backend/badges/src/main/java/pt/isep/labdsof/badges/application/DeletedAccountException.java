package pt.isep.labdsof.badges.application;

/** The caller's account was deleted after the request was let in (spec US-05 D22). */
public class DeletedAccountException extends RuntimeException {

  /** What a deleted account is told, here and by the filter that refuses its later requests (US-05 D5). */
  public static final String DETAIL = "The token does not identify an available account.";

  public DeletedAccountException() {
    super(DETAIL);
  }
}
