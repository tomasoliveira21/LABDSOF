package pt.isep.labdsof.events.application;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import pt.isep.labdsof.events.domain.ReferencePoint;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import pt.isep.labdsof.events.domain.AccountStatus;
import pt.isep.labdsof.events.domain.AccountStatusChange;
import pt.isep.labdsof.events.domain.Event;
import pt.isep.labdsof.events.domain.EventStatus;
import pt.isep.labdsof.events.domain.GlobalRole;
import pt.isep.labdsof.events.domain.GlobalRoleGrant;
import pt.isep.labdsof.events.domain.MapSourceType;
import pt.isep.labdsof.events.domain.Membership;
import pt.isep.labdsof.events.domain.EntranceStatus;
import pt.isep.labdsof.events.domain.PoiType;
import pt.isep.labdsof.events.domain.PointOfInterest;
import pt.isep.labdsof.events.domain.Team;
import pt.isep.labdsof.events.domain.TeamPermission;
import pt.isep.labdsof.events.domain.VenueMapVersion;

/** Fakes of the ports, so the use cases are tested without a database. */
class InMemoryPorts implements Events, LocalCopies, ProcessedMessages, AccessAudit, Teams, Outbox,
    TeamAudit, JoinCodes, EventAudit, VenueMaps, MapImages, MapFiles, MapAudit, GlobalRoles, AccountStatuses {

  record Refused(UUID userId, UUID eventId, Instant at, Refusal refusal) {}

  /** A publish as US-11 D7 records it. */
  record Published(UUID userId, UUID eventId, Instant at, EventStatus status, long version) {}

  /** An edit as US-10 D7 records it: the fields asked for, never what they were set to. */
  record Edited(UUID userId, UUID eventId, Instant at, List<String> fields, long version) {}

  /** Who published an event and when, as the event table's updated_by and updated_at record it. */
  record EventWrite(UUID eventId, UUID actor, Instant at, long version) {}

  /** Who wrote a team and when, as the team table's updated_by and updated_at record it. */
  record Write(UUID teamId, UUID actor, Instant at, long version) {}

  /** A permission change as US-17 AC-4 records it. */
  record Audited(UUID userId, UUID eventId, UUID teamId, Instant at, List<TeamPermission> permissions) {}

  /** An upload as US-19 D11 records it. */
  record Uploaded(UUID userId, UUID eventId, Instant at, int version, MapSourceType sourceType,
      long sourceSizeBytes) {}

  /** The points a map version started with, as point_of_interest's updated_by and updated_at record them. */
  record PointWrite(int points, UUID actor, Instant at) {}

  /** A point change as US-20 records it: never the point's name (M-10). */
  /** #251: who set a version's reference points, and when; the line has no coordinate. */
  record ReferenceAudited(UUID userId, UUID eventId, Instant at, int mapVersion) {}

  /** US-59: the status set on an entrance, with who and when. */
  record EntranceAudited(UUID eventId, int mapVersion, UUID poiId, EntranceStatus status) {}

  record PointAudited(UUID userId, UUID eventId, Instant at, int mapVersion, UUID poiId, PoiType type,
      String action) {}

  final Map<UUID, Event> events = new HashMap<>();
  final Map<List<UUID>, Membership> memberships = new HashMap<>();
  final Set<UUID> processed = new HashSet<>();
  final List<Refused> refusals = new ArrayList<>();
  final Map<UUID, Team> teams = new LinkedHashMap<>();
  final List<Write> writes = new ArrayList<>();
  final List<EventWrite> eventWrites = new ArrayList<>();
  final List<OutgoingEvent> published = new ArrayList<>();
  final List<Audited> audited = new ArrayList<>();

  /** Set to simulate another request deleting the team between the read and the write (US-16 D3). */
  boolean teamVanishesOnWrite;

  /** Set to simulate another request changing the team, which is still live, between the read and the write. */
  boolean teamChangesOnWrite;

  /** The one join code {@link #next()} hands out, so the published event is predictable. */
  static final String JOIN_CODE = "JOIN-CODE-1";

  /** The publishes recorded by the {@link EventAudit} port. */
  final List<Published> publishes = new ArrayList<>();

  /** The suspends and reactivates recorded by the same port, which keeps its own line for them (US-09 D7). */
  final List<Published> statusChanges = new ArrayList<>();

  /** The edits recorded by the same port, which names the fields and never a value (US-10 D7). */
  final List<Edited> edits = new ArrayList<>();

  /** US-19: the map versions stored, their points, the files written and the uploads recorded. */
  final List<VenueMapVersion> mapVersions = new ArrayList<>();
  final List<PointOfInterest> points = new ArrayList<>();
  final List<PointWrite> pointWrites = new ArrayList<>();
  /** The point changes recorded by the {@link MapAudit} port (US-20). */
  final List<PointAudited> pointAudits = new ArrayList<>();
  final List<EntranceAudited> entranceAudits = new ArrayList<>();
  final List<ReferenceAudited> referenceAudits = new ArrayList<>();
  final Map<String, List<ReferencePoint>> referencePoints = new HashMap<>();
  final Map<String, byte[]> files = new LinkedHashMap<>();
  final List<String> deletedFiles = new ArrayList<>();
  final List<MapSourceType> rendered = new ArrayList<>();
  final List<Uploaded> uploads = new ArrayList<>();

  /** Set to simulate a volume that cannot be written (US-19 D9). */
  boolean fileWriteFails;

  /**
   * Set to the outcome the adapter reports for a point write that matched no live row, so the answer the use case
   * gives each one can be tested: the point was deleted between the read and the write ({@code GONE}) or changed
   * by another request from the same read ({@code CONFLICT}). Neither is reachable sequentially (US-20 D2).
   */
  VenueMaps.Write pointWriteOutcome;

  /** Set to simulate the row failing after the file was written, which must leave no file behind (D9). */
  boolean mapStoreFails;

  /**
   * Set to the outcome the adapter reports for a status change that matched no row, so the answer the use case
   * gives to each one can be tested: another request moved the event out of the status this write expected
   * ({@code WRONG_STATUS}), wrote it from the same read ({@code CONFLICT}), or there is no such event
   * ({@code GONE}). None of them is reachable with a sequential request, which is why the real outcomes live in
   * {@code JdbcEventsIT} (US-11 D4, US-09 D4). It covers the publish, the close, the suspend and the reactivate.
   */
  Events.Write publishOutcome;

  /** US-06: the FarolAdmins the local copy of GlobalRoleChanged holds, and what it was asked to store. */
  final Map<UUID, GlobalRoleGrant> grants = new HashMap<>();

  /** US-05 D3: the status copy, with the SQL's rules (by version, Deleted never goes back, the larger version kept). */
  record StoredStatus(AccountStatus status, long version, Instant changedAt) {}

  final Map<UUID, StoredStatus> statuses = new HashMap<>();
  final List<Event> inserted = new ArrayList<>();
  final List<Created> creations = new ArrayList<>();
  final List<PlatformRefused> platformRefusals = new ArrayList<>();

  /** What {@link #summaries()} answers (US-07), whoever asks. */
  final List<EventSummaryView> summaries = new ArrayList<>();

  /** A create as US-06 D7 records it, and a platform refusal as AC-2 does. */
  record Created(UUID userId, UUID eventId, Instant at) {}

  record PlatformRefused(UUID userId, Instant at, String operation) {}

  void farolAdmin(UUID userId) {
    grants.put(userId, new GlobalRoleGrant(userId, GlobalRole.FarolAdmin, true, 1));
  }

  @Override
  public boolean isFarolAdmin(UUID userId) {
    var grant = grants.get(userId);
    return grant != null && grant.granted();
  }

  @Override
  public boolean upsertIfNewer(GlobalRoleGrant grant) {
    var held = grants.get(grant.userId());
    if (held != null && held.version() >= grant.version()) {
      return false;
    }
    grants.put(grant.userId(), grant);
    return true;
  }

  @Override
  public void insert(Event event, UUID actor, Instant at) {
    inserted.add(event);
    events.put(event.eventId(), event);
    eventWrites.add(new EventWrite(event.eventId(), actor, at, event.version()));
  }

  @Override
  public List<EventSummaryView> summaries() {
    return List.copyOf(summaries);
  }

  @Override
  public void created(UUID userId, UUID eventId, Instant at) {
    creations.add(new Created(userId, eventId, at));
  }

  @Override
  public void notPlatformAdmin(UUID userId, Instant at, String operation) {
    platformRefusals.add(new PlatformRefused(userId, at, operation));
  }

  @Override
  public Optional<Event> findById(UUID eventId) {
    return Optional.ofNullable(events.get(eventId));
  }

  @Override
  public String next() {
    return JOIN_CODE;
  }

  @Override
  public void published(UUID userId, UUID eventId, Instant at, EventStatus status, long version) {
    publishes.add(new Published(userId, eventId, at, status, version));
  }

  @Override
  public void statusChanged(UUID userId, UUID eventId, Instant at, EventStatus status, long version) {
    statusChanges.add(new Published(userId, eventId, at, status, version));
  }

  /** US-10 D7: which details were changed, never their values. */
  @Override
  public void edited(UUID userId, UUID eventId, Instant at, List<String> fields, long version) {
    edits.add(new Edited(userId, eventId, at, fields, version));
  }

  /**
   * US-10 D3, D4: the one write that accepts two statuses, because it changes none. The row must still be at the
   * version the use case read and still be a draft or a published event, so a suspend or a close that landed in
   * between is {@code WRONG_STATUS} and not a lost race.
   */
  @Override
  public Events.Write edit(Event event, UUID actor, Instant at) {
    if (publishOutcome != null) {
      return publishOutcome;
    }
    var stored = events.get(event.eventId());
    if (stored == null) {
      return Events.Write.GONE;
    }
    if (!stored.status().acceptsChanges()) {
      return Events.Write.WRONG_STATUS;
    }
    if (stored.version() != event.version() - 1) {
      return Events.Write.CONFLICT;
    }
    events.put(event.eventId(), event);
    eventWrites.add(new EventWrite(event.eventId(), actor, at, event.version()));
    return Events.Write.STORED;
  }

  /** The guard of the real adapter: the row must still be the draft the use case read (US-11 D4). */
  @Override
  public Events.Write publish(Event event, UUID actor, Instant at) {
    return changeStatus(event, EventStatus.Draft, actor, at);
  }

  /** #335: any status, at the version the use case read. */
  @Override
  public Events.Write correctOrganiser(Event event, UUID actor, Instant at) {
    var stored = events.get(event.eventId());
    return changeStatus(event, stored == null ? null : stored.status(), actor, at);
  }

  /** US-13 D4: the row must still be the published event the use case read. */
  @Override
  public Events.Write close(Event event, UUID actor, Instant at) {
    return changeStatus(event, EventStatus.Published, actor, at);
  }

  /** US-09 D4: the row must still be in the status the suspended event remembers coming from. */
  @Override
  public Events.Write suspend(Event event, UUID actor, Instant at) {
    return changeStatus(event, event.previousStatus(), actor, at);
  }

  /** US-09 D4: the row must still be suspended, and from the status this event returns to. */
  @Override
  public Events.Write reactivate(Event event, UUID actor, Instant at) {
    var stored = events.get(event.eventId());
    if (publishOutcome == null && stored != null && stored.previousStatus() != event.status()) {
      return Events.Write.CONFLICT;
    }
    return changeStatus(event, EventStatus.Suspended, actor, at);
  }

  /** The guard the three status changes share: the expected status and the version the use case read (US-09 D4). */
  private Events.Write changeStatus(Event event, EventStatus expected, UUID actor, Instant at) {
    if (publishOutcome != null) {
      return publishOutcome;
    }
    var stored = events.get(event.eventId());
    if (stored == null) {
      return Events.Write.GONE;
    }
    if (stored.status() != expected) {
      return Events.Write.WRONG_STATUS;
    }
    if (stored.version() != event.version() - 1) {
      return Events.Write.CONFLICT;
    }
    events.put(event.eventId(), event);
    eventWrites.add(new EventWrite(event.eventId(), actor, at, event.version()));
    return Events.Write.STORED;
  }

  @Override
  public Optional<Membership> membership(UUID eventId, UUID userId) {
    return Optional.ofNullable(memberships.get(List.of(eventId, userId)));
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
  public int deleteMemberships(UUID userId) {
    var before = memberships.size();
    memberships.keySet().removeIf(key -> key.get(1).equals(userId));
    return before - memberships.size();
  }

  @Override
  public int deleteGrants(UUID userId) {
    return grants.remove(userId) == null ? 0 : 1;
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
  public void markDeleted(UUID userId, long version, Instant deletedAt) {
    var stored = statuses.get(userId);
    var kept = stored == null ? version : Math.max(stored.version(), version);
    statuses.put(userId, new StoredStatus(AccountStatus.Deleted, kept, deletedAt));
  }

  @Override
  public boolean markProcessed(UUID messageId) {
    return processed.add(messageId);
  }

  @Override
  public void refused(UUID userId, UUID eventId, Instant at, Refusal refusal) {
    refusals.add(new Refused(userId, eventId, at, refusal));
  }

  @Override
  public List<Team> liveOfEvent(UUID eventId) {
    return teams.values().stream()
        .filter(team -> team.eventId().equals(eventId) && !team.deleted())
        .sorted(Comparator.comparing(team -> team.name().toLowerCase(Locale.ROOT)))
        .toList();
  }

  @Override
  public Optional<Team> liveOfEvent(UUID eventId, UUID teamId) {
    return liveOfEvent(eventId).stream().filter(team -> team.teamId().equals(teamId)).findFirst();
  }

  @Override
  public Teams.Write add(Team team, UUID actor, Instant at) {
    return store(team, actor, at);
  }

  @Override
  public Teams.Write replace(Team team, UUID actor, Instant at) {
    return store(team, actor, at);
  }

  @Override
  public Teams.Write delete(Team team, UUID actor, Instant at) {
    if (teamVanishesOnWrite) {
      return Teams.Write.GONE;
    }
    if (teamChangesOnWrite || stale(team)) {
      return Teams.Write.CONFLICT;
    }
    teams.put(team.teamId(), team);
    writes.add(new Write(team.teamId(), actor, at, team.version()));
    return Teams.Write.STORED;
  }

  @Override
  public Teams.Write replacePermissions(Team team, UUID actor, Instant at) {
    return store(team, actor, at);
  }

  @Override
  public void add(OutgoingEvent event) {
    published.add(event);
  }

  @Override
  public void deleteCheckIns(UUID userId) {
    published.removeIf(message -> message.type().equals("CheckInRecorded")
        && userId.toString().equals(message.payload().get("userId")));
  }

  @Override
  public void permissionsReplaced(UUID userId, UUID eventId, UUID teamId, Instant at,
      List<TeamPermission> permissions) {
    audited.add(new Audited(userId, eventId, teamId, at, permissions));
  }

  // US-19: the venue map ports

  /**
   * The event's highest version, or nothing for an event with no map. Both this and {@link #imageName} threw
   * {@code UnsupportedOperationException} until US-21 (#70): they are the two reads {@code MapReader} is built
   * on, and it had no unit test, having arrived under #274 rather than under its own story.
   */
  @Override
  public Optional<VenueMapVersion> current(UUID eventId) {
    return mapVersions.stream().filter(version -> version.eventId().equals(eventId))
        .max(Comparator.comparingInt(VenueMapVersion::version));
  }

  /** The file of one version of one event: both keys, so another event's version number finds nothing. */
  @Override
  public Optional<String> imageName(UUID eventId, int version) {
    return mapVersions.stream()
        .filter(stored -> stored.eventId().equals(eventId) && stored.version() == version)
        .findFirst()
        .map(VenueMapVersion::imageFile);
  }

  /**
   * The file only if it was written. It threw {@code UnsupportedOperationException} until US-21 (#70): no use
   * case read a map file back before {@code MapReader.image}, so nothing ever called it. The path is made up —
   * what a caller of this fake asserts is whether the name is there, which is the one thing that decides between
   * the {@code 200} and the {@code 404} of a volume that was reset (US-19 D9).
   */
  @Override
  public Optional<Path> find(String file) {
    return files.containsKey(file) ? Optional.of(Path.of("in-memory", file)) : Optional.empty();
  }

  @Override
  public int nextVersionOf(UUID eventId) {
    return mapVersions.stream().filter(version -> version.eventId().equals(eventId))
        .mapToInt(VenueMapVersion::version).max().orElse(0) + 1;
  }

  @Override
  public void add(VenueMapVersion version) {
    if (mapStoreFails) {
      throw new IllegalStateException("the version could not be stored");
    }
    mapVersions.add(version);
  }

  @Override
  public List<PointOfInterest> livePointsOf(UUID eventId, int mapVersion) {
    return points.stream()
        .filter(point -> point.eventId().equals(eventId) && point.mapVersion() == mapVersion && !point.deleted())
        .toList();
  }

  @Override
  public void addPoints(List<PointOfInterest> added, UUID actor, Instant at) {
    points.addAll(added);
    pointWrites.add(new PointWrite(added.size(), actor, at));
  }

  /** The number only: the lock of US-20 D9 has no meaning here, so only {@code JdbcVenueMapsIT} can show it. */
  @Override
  public int currentVersionOf(UUID eventId) {
    return mapVersions.stream().filter(version -> version.eventId().equals(eventId))
        .mapToInt(VenueMapVersion::version).max().orElse(0);
  }

  @Override
  public Optional<PointOfInterest> findLivePoint(UUID eventId, int mapVersion, UUID poiId) {
    return points.stream()
        .filter(point -> point.eventId().equals(eventId) && point.mapVersion() == mapVersion
            && point.poiId().equals(poiId) && !point.deleted())
        .findFirst();
  }

  @Override
  public void addPoint(PointOfInterest point, UUID actor, Instant at) {
    addPoints(List.of(point), actor, at);
  }

  /**
   * The guard of the real adapter: the row must still be the live point the use case read (US-20 D2). Neither
   * outcome is reachable with a sequential request, so {@link #pointWriteOutcome} forces them; the real ones live
   * in {@code JdbcVenueMapsIT}.
   */
  @Override
  public VenueMaps.Write replacePoint(PointOfInterest point, UUID actor, Instant at) {
    if (pointWriteOutcome != null) {
      return pointWriteOutcome;
    }
    var live = findLivePoint(point.eventId(), point.mapVersion(), point.poiId());
    if (live.isEmpty()) {
      return VenueMaps.Write.GONE;
    }
    if (live.get().version() != point.version() - 1) {
      return VenueMaps.Write.CONFLICT;
    }
    points.remove(live.get());
    points.add(point);
    pointWrites.add(new PointWrite(1, actor, at));
    return VenueMaps.Write.STORED;
  }

  /** The rendering adapter is tested on real files; here the PNG is a marker, so the use case is what is seen. */
  @Override
  public MapImages.Rendered toPng(byte[] source, MapSourceType type) {
    rendered.add(type);
    var png = ("png of " + type.contentType() + " (" + source.length + " bytes)").getBytes(StandardCharsets.UTF_8);
    return new MapImages.Rendered(png, Optional.empty());
  }

  @Override
  public void write(String file, byte[] png) {
    if (fileWriteFails) {
      throw new UncheckedIOException(new IOException("the volume is not writable"));
    }
    files.put(file, png);
  }

  @Override
  public void removePreview(String file) {
    files.remove(MapFiles.previewOf(file));
  }

  @Override
  public void delete(String file) {
    deletedFiles.add(file);
    files.remove(file);
  }

  @Override
  public void pointChanged(UUID userId, UUID eventId, Instant at, int mapVersion, UUID poiId, PoiType type,
      String action) {
    pointAudits.add(new PointAudited(userId, eventId, at, mapVersion, poiId, type, action));
  }

  @Override
  public void entranceSet(UUID eventId, int mapVersion, UUID poiId, EntranceStatus status) {
    entranceAudits.add(new EntranceAudited(eventId, mapVersion, poiId, status));
  }

  /** Set to simulate the entrance removed between the read and the write (US-59). */
  boolean entranceVanishesOnWrite;

  @Override
  public boolean setEntranceStatus(UUID eventId, int mapVersion, UUID poiId, EntranceStatus status) {
    if (entranceVanishesOnWrite) return false;
    points.replaceAll(point -> point.poiId().equals(poiId) ? point.withEntrance(status) : point);
    return true;
  }

  @Override
  public void referencePointsSet(UUID userId, UUID eventId, Instant at, int mapVersion) {
    referenceAudits.add(new ReferenceAudited(userId, eventId, at, mapVersion));
  }

  @Override
  public List<ReferencePoint> referencePointsOf(UUID eventId, int mapVersion) {
    return referencePoints.getOrDefault(eventId + "/" + mapVersion, List.of());
  }

  @Override
  public void setReferencePoints(UUID eventId, int mapVersion, List<ReferencePoint> points, UUID actor,
      Instant at) {
    referencePoints.put(eventId + "/" + mapVersion, List.copyOf(points));
  }

  @Override
  public void uploaded(UUID userId, UUID eventId, Instant at, int version, MapSourceType sourceType,
      long sourceSizeBytes) {
    uploads.add(new Uploaded(userId, eventId, at, version, sourceType, sourceSizeBytes));
  }

  /** As team_name_per_event: the name is free among the live teams of the event, this one apart. */
  private Teams.Write store(Team team, UUID actor, Instant at) {
    var taken = liveOfEvent(team.eventId()).stream()
        .anyMatch(other -> !other.teamId().equals(team.teamId()) && other.isNamed(team.name()));
    if (taken) {
      return Teams.Write.NAME_TAKEN;
    }
    if (teamVanishesOnWrite) {
      return Teams.Write.GONE;
    }
    if (teamChangesOnWrite || stale(team)) {
      return Teams.Write.CONFLICT;
    }
    teams.put(team.teamId(), team);
    writes.add(new Write(team.teamId(), actor, at, team.version()));
    return Teams.Write.STORED;
  }

  /**
   * The version guard of the real adapter: a write only lands on the row it read, so a second write from the same
   * read is refused instead of publishing a version twice (US-16 D3).
   */
  private boolean stale(Team team) {
    var current = teams.get(team.teamId());
    return current != null && current.version() != team.version() - 1;
  }
}
