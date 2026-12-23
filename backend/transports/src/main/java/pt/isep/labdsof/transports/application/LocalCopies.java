package pt.isep.labdsof.transports.application;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import pt.isep.labdsof.transports.domain.EventCopy;
import pt.isep.labdsof.transports.domain.Membership;
import pt.isep.labdsof.transports.domain.StopName;
import pt.isep.labdsof.transports.domain.Team;
import pt.isep.labdsof.transports.domain.TransportStop;

/**
 * Port: the local copies of memberships (Auth &amp; Users), events, teams and transport stops (Events), ADR-004,
 * spec #193 D3 and US-37 D2.
 */
public interface LocalCopies {

  /** Always both keys: event and user (ADR-003 decision 3). */
  Optional<Membership> membership(UUID eventId, UUID userId);

  Optional<EventCopy> event(UUID eventId);

  Optional<Team> team(UUID teamId);

  /** The stop copy whatever its event and whether or not it is deleted, to tell a producer bug from a late message. */
  Optional<TransportStop> stop(UUID poiId);

  /**
   * Which of {@code poiIds} are stops of this event that are not deleted (US-37 D2, D5). The ids the copy does not
   * hold are simply missing from the answer: the caller turns that into the {@code 409} of D5.
   */
  Set<UUID> liveStopIds(UUID eventId, Collection<UUID> poiIds);

  /**
   * The names of those of {@code poiIds} that are stops of this event and not deleted, by name and then id (US-39 D6).
   */
  List<StopName> liveStops(UUID eventId, Collection<UUID> poiIds);

  /** False when the copy already has this or a newer version. */
  boolean upsertIfNewer(Membership membership);

  /** False when the copy already has this or a newer version. */
  boolean upsertIfNewer(EventCopy event);

  /** False when the copy already has this or a newer version, or belongs to another event. */
  boolean upsertIfNewer(Team team);

  /** False when the copy already has this or a newer version of the stop (US-37 D2). */
  boolean upsertIfNewer(TransportStop stop);

  /**
   * Deletes the account's membership copies, in every event (spec US-05 D19); the number deleted. Account-wide: the
   * one deliberate exception to ADR-003's per-event filter (decision 3), run only by the {@code UserDeleted} handler,
   * never from a member's request.
   */
  int deleteMemberships(UUID userId);
}
