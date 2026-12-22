package pt.isep.labdsof.authusers.application;

/** Port: where the code of a new friend link comes from. */
public interface FriendCodes {

  /** 16 random bytes in base64url without padding, 22 characters that say nothing about the account (US-61 D2). */
  String next();
}
