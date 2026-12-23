package pt.isep.labdsof.authusers.application;

/** No friendship of the caller has the id, and nobody is told why (US-62 AC-2, D3): a {@code 404}. */
public class FriendshipNotFoundException extends RuntimeException {

  public FriendshipNotFoundException() {
    super("no friendship of this user has this id");
  }
}
