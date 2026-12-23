package pt.isep.labdsof.transports.application;

import java.time.Instant;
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
import pt.isep.labdsof.transports.domain.AccountStatus;
import pt.isep.labdsof.transports.domain.AccountStatusChange;
import pt.isep.labdsof.transports.domain.EventCopy;
import pt.isep.labdsof.transports.domain.Membership;
import pt.isep.labdsof.transports.domain.StopName;
import pt.isep.labdsof.transports.domain.Team;
import pt.isep.labdsof.transports.domain.TransportStop;

/** In-memory ports with the same rules as the SQL adapters, for the unit tests of the use cases. */
final class InMemoryPorts implements LocalCopies, ProcessedMessages, AccountStatuses {

  record StoredStatus(AccountStatus status, long version, Instant changedAt) {}

  final Map<UUID, StoredStatus> statuses = new HashMap<>();

  final Set<UUID> processed = new HashSet<>();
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
  public int deleteMemberships(UUID userId) {
    var before = memberships.size();
    memberships.keySet().removeIf(key -> key.get(1).equals(userId));
    return before - memberships.size();
  }

  @Override
  public Optional<AccountStatus> find(UUID userId) {
    return Optional.ofNullable(statuses.get(userId)).map(StoredStatus::status);
  }

  @Override
  public boolean upsertIfNewer(AccountStatusChange change, Instant at) {
    var stored = statuses.get(change.userId());
    if (stored != null && (stored.version() >= change.version() || stored.status() == AccountStatus.Deleted)) {
      return false;
    }
    statuses.put(change.userId(), new StoredStatus(change.status(), change.version(), at));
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

  @Override
  public List<StopName> liveStops(UUID eventId, Collection<UUID> poiIds) {
    return stops.values().stream()
        .filter(stop -> stop.eventId().equals(eventId) && !stop.deleted() && poiIds.contains(stop.poiId()))
        .map(stop -> new StopName(stop.poiId(), stop.name()))
        .sorted(Comparator.comparing(StopName::name).thenComparing(StopName::poiId))
        .toList();
  }

  /** What the copy holds, for the use case's own guard and for the assertions of the use-case tests. */
  @Override
  public Optional<TransportStop> stop(UUID poiId) {
    return Optional.ofNullable(stops.get(poiId));
  }

  @Override
  public void markDeleted(UUID userId, long version, Instant deletedAt) {
    var stored = statuses.get(userId);
    var kept = stored == null ? version : Math.max(stored.version(), version);
    statuses.put(userId, new StoredStatus(AccountStatus.Deleted, kept, deletedAt));
  }
}
