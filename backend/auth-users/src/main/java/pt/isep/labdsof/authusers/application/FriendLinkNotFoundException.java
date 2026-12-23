package pt.isep.labdsof.authusers.application;

/** No friend link that works has the code, and nobody is told why (US-61 AC-3, D8): a {@code 404}. */
public class FriendLinkNotFoundException extends RuntimeException {

  public FriendLinkNotFoundException() {
    super("no friend link that works has this code");
  }
}
