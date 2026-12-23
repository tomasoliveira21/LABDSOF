package pt.isep.labdsof.authusers.application;

/** A request sent to the caller's own link (US-61 D6): a {@code 422}. */
public class OwnFriendLinkException extends RuntimeException {

  public OwnFriendLinkException() {
    super("a friend request cannot be sent to one's own link");
  }
}
