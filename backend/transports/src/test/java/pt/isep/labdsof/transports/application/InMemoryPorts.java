package pt.isep.labdsof.transports.application;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import pt.isep.labdsof.transports.domain.EventCopy;
import pt.isep.labdsof.transports.domain.Membership;
import pt.isep.labdsof.transports.domain.Team;
import pt.isep.labdsof.transports.domain.TransportStop;

/** In-memory ports with the same rules as the SQL adapters, for the unit tests of the use cases. */
final class InMemoryPorts implements LocalCopies, ProcessedMessages {

  private final Set<UUID> processed = new HashSet<>();
  private final Map<List<UUID>, Membership> memberships = new HashMap<>();
  private final Map<UUID, EventCopy> events = new HashMap<>();
  private final Map<UUID, Team> teams = new HashMap<>();
  private final Map<UUID, TransportStop> stops = new HashMap<>();

  @Override
  public boolean markProcessed(UUID messageId) {
    return processed.add(messageId);
  }

  @Override
  public Optional<Membership> membership(UUID eventId, UUID userId) {
    return Optional.ofNullable(memberships.get(List.of(eventId, userId)));
  }

  @Override
  public Optional<EventCopy> event(UUID eventId) {
    return Optional.ofNullable(events.get(eventId));
  }

  @Override
  public Optional<Team> team(UUID teamId) {
    return Optional.ofNullable(teams.get(teamId));
  }

  @Override
  public boolean upsertIfNewer(Membership membership) {
    var key = List.of(membership.eventId(), membership.userId());
    var stored = memberships.get(key);
    if (stored != null && stored.version() >= membership.version()) {
      return false;
    }
    memberships.put(key, membership);
    return true;
  }

  @Override
  public boolean upsertIfNewer(EventCopy event) {
    var stored = events.get(event.eventId());
    if (stored != null && stored.version() >= event.version()) {
      return false;
    }
    events.put(event.eventId(), event);
    return true;
  }

  @Override
  public boolean upsertIfNewer(Team team) {
    var stored = teams.get(team.teamId());
    if (stored != null && (stored.version() >= team.version() || !stored.eventId().equals(team.eventId()))) {
      return false;
    }
    teams.put(team.teamId(), team);
    return true;
  }

  @Override
  public boolean upsertIfNewer(TransportStop stop) {
    var held = stops.get(stop.poiId());
    if (held != null && (held.version() >= stop.version() || !held.eventId().equals(stop.eventId()))) {
      return false;
    }
    stops.put(stop.poiId(), stop);
    return true;
  }

  @Override
  public Set<UUID> liveStopIds(UUID eventId, Collection<UUID> poiIds) {
    return poiIds.stream()
        .map(stops::get)
        .filter(stop -> stop != null && stop.eventId().equals(eventId) && !stop.deleted())
        .map(TransportStop::poiId)
        .collect(Collectors.toUnmodifiableSet());
  }

  /** What the copy holds, for the use case's own guard and for the assertions of the use-case tests. */
  @Override
  public Optional<TransportStop> stop(UUID poiId) {
    return Optional.ofNullable(stops.get(poiId));
  }
}
