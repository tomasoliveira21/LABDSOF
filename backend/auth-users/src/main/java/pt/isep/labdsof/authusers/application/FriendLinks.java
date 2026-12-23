package pt.isep.labdsof.authusers.application;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Port: the friend link of each account, at most one (US-61 D2, D3). */
public interface FriendLinks {

  /** The code of the user's link; empty until they create one (D3). */
  Optional<String> codeOf(UUID userId);

  /** Whose link has this code; empty when none has it. */
  Optional<UUID> ownerOf(String code);

  /** Creates the user's link, or replaces its code, so the old one stops working at once (D3). */
  void replace(UUID userId, String code, Instant at);
}
