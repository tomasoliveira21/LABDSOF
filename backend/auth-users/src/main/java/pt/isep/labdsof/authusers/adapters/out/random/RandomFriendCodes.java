package pt.isep.labdsof.authusers.adapters.out.random;

import java.security.SecureRandom;
import java.util.Base64;
import org.springframework.stereotype.Component;
import pt.isep.labdsof.authusers.application.FriendCodes;

/** 128 bits from {@link SecureRandom}, which cannot be guessed through the gateway (US-61 D2). */
@Component
class RandomFriendCodes implements FriendCodes {

  private static final int BYTES = 16;

  private final SecureRandom random = new SecureRandom();

  @Override
  public String next() {
    var bytes = new byte[BYTES];
    random.nextBytes(bytes);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  }
}
