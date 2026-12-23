package pt.isep.labdsof.authusers.application;

/** No request that the caller may answer has the id, and nobody is told why (US-61 AC-4, D7): a {@code 404}. */
public class FriendRequestNotFoundException extends RuntimeException {

  public FriendRequestNotFoundException() {
    super("no friend request awaits this user under this id");
  }
}
