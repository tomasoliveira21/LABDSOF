package pt.isep.labdsof.authusers.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * One change of a membership's role that happened, as US-08 AC-2 asks it to be recorded: who decided it, with their
 * name as it was at the time, and when (spec US-08 D2, D3).
 *
 * <p>{@code actorName} is null for an actor whose account has no display name yet, and is cleared when their
 * account is deleted (US-05, assessment §7.4); the opaque {@code actorUserId} stays either way. A name is never
 * logged (D6): it lives in this row.
 */
public record MembershipChange(UUID eventId, UUID userId, EventRole role, UUID actorUserId, String actorName,
    Instant occurredAt) {

  /** The record of a naming: the actor's name is trimmed, and a blank one is kept as none (the column refuses it). */
  public static MembershipChange of(EventMembership membership, UUID actorUserId, String actorName, Instant at) {
    var name = actorName == null || actorName.isBlank() ? null : actorName.strip();
    return new MembershipChange(membership.eventId(), membership.userId(), membership.role(), actorUserId, name, at);
  }
}
