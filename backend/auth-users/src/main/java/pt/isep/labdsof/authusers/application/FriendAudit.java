package pt.isep.labdsof.authusers.application;

import java.time.Instant;
import java.util.UUID;

/**
 * Port: the audit of the calls about friends (US-61 D17, US-62 D6). Only who acted and when: no code, no name, no other
 * person and no {@code friendshipId}, which would join into the record of who refused whom (D5).
 */
public interface FriendAudit {

  enum Refusal {
    LINK_UNAVAILABLE,
    OWN_LINK,
    REQUEST_UNAVAILABLE,
    FRIENDSHIP_UNAVAILABLE
  }

  void linkCreated(UUID actorUserId, Instant at);

  void requestSent(UUID actorUserId, Instant at);

  void accepted(UUID actorUserId, Instant at);

  void declined(UUID actorUserId, Instant at);

  void removed(UUID actorUserId, Instant at);

  void refused(UUID actorUserId, Refusal refusal, Instant at);
}
