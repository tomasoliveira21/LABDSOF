package pt.isep.labdsof.transports.application;

import java.util.Collection;
import java.util.Comparator;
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
import pt.isep.labdsof.transports.domain.StopName;
import pt.isep.labdsof.transports.domain.Team;
import pt.isep.labdsof.transports.domain.TransportStop;

/** The copies of one user in one event, some teams and the event's live stops, for use cases that only read them. */
final class FakeLocalCopies implements LocalCopies {

  Optional<Membership> membership = Optional.empty();
  Optional<EventCopy> event = Optional.empty();
  final Map<UUID, Team> teams = new HashMap<>();
  final Map<UUID, TransportStop> stops = new HashMap<>();
  final Set<UUID> liveStops = new HashSet<>();

  @Override
  public Optional<Membership> membership(UUID eventId, UUID userId) {
    return membership.filter(m -> m.eventId().equals(eventId) && m.userId().equals(userId));
  }

  @Override
  public Optional<EventCopy> event(UUID eventId) {
    return event.filter(e -> e.eventId().equals(eventId));
  }

  @Override
  public Optional<Team> team(UUID teamId) {
    return Optional.ofNullable(teams.get(teamId));
  }

  @Override
  public Optional<TransportStop> stop(UUID poiId) {
    return Optional.ofNullable(stops.get(poiId));
  }

  @Override
  public boolean upsertIfNewer(Membership m) {
    throw new UnsupportedOperationException();
  }

  @Override
  public boolean upsertIfNewer(EventCopy e) {
    throw new UnsupportedOperationException();
  }

  @Override
  public boolean upsertIfNewer(Team t) {
    throw new UnsupportedOperationException();
  }

  @Override
  public boolean upsertIfNewer(TransportStop stop) {
    throw new UnsupportedOperationException();
  }

  @Override
  public Set<UUID> liveStopIds(UUID eventId, Collection<UUID> poiIds) {
    return poiIds.stream().filter(liveStops::contains).collect(Collectors.toUnmodifiableSet());
  }

  @Override
  public List<StopName> liveStops(UUID eventId, Collection<UUID> poiIds) {
    return stops.values().stream()
        .filter(stop -> stop.eventId().equals(eventId) && !stop.deleted() && poiIds.contains(stop.poiId()))
        .map(stop -> new StopName(stop.poiId(), stop.name()))
        .sorted(Comparator.comparing(StopName::name).thenComparing(StopName::poiId))
        .toList();
  }

  @Override
  public int deleteMemberships(UUID userId) {
    throw new UnsupportedOperationException();
  }
}
