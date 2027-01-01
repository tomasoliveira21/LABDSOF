package pt.isep.labdsof.events.application;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import pt.isep.labdsof.events.domain.VenueMapVersion;
import pt.isep.labdsof.events.domain.ReferencePoint;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.isep.labdsof.events.domain.Permission;
import pt.isep.labdsof.events.domain.PoiType;
import pt.isep.labdsof.events.domain.PointOfInterest;

/**
 * The points of interest of an event's map (US-20): a member with {@code Map.Edit} places them, moves them,
 * renames them and removes them, so participants find entrances, stages, WC, first aid and transport stops. A member
 * with {@code Transport.Edit} does the same to the transport stops only (D3).
 *
 * <p>Three rules shape every one of these operations:
 *
 * <ul>
 *   <li><strong>Only the event's current map version takes writes</strong> (D1). US-19 D8 freezes each version's
 *       points on purpose, so an older version is read-only — and, since the contract declares no code for
 *       <em>wrong version</em>, it is the same {@code 404} as a version that never existed.</li>
 *   <li><strong>Every change carries the version it read</strong> (D2), so two members changing one point from
 *       the same read cannot both publish a {@code PointOfInterestChanged} carrying one version.</li>
 *   <li><strong>A removal is a soft delete</strong> (D4), because that is the only way Transports learns a stop
 *       is gone.</li>
 * </ul>
 */
@Service
public class PointService {

  private final EventReader reader;
  private final VenueMaps maps;
  private final Outbox outbox;
  private final MapAudit audit;
  private final Clock clock;

  PointService(EventReader reader, VenueMaps maps, Outbox outbox, MapAudit audit, Clock clock) {
    this.reader = reader;
    this.maps = maps;
    this.outbox = outbox;
    this.audit = audit;
    this.clock = clock;
  }

  /**
   * Places a point on the event's current map version (AC-1). A {@code TransportStop} may also be placed by a
   * member with {@code Transport.Edit} (D3).
   */
  @Transactional
  public PointOfInterest place(UUID userId, UUID eventId, int mapVersion, PoiType type, String name,
      double x, double y) {
    var at = clock.instant();
    editor(userId, eventId, type == PoiType.TransportStop);
    currentVersion(userId, eventId, mapVersion);
    var point = PointOfInterest.placed(UUID.randomUUID(), eventId, mapVersion, type, name, x, y);
    maps.addPoint(point, userId, at);
    return published(point, userId, at, "placed");
  }

  /** Moves a point, renames it, or both, one version later (AC-2). The type never changes (D8). */
  @Transactional
  public PointOfInterest change(UUID userId, UUID eventId, int mapVersion, UUID poiId, String name,
      Double x, Double y) {
    var at = clock.instant();
    var live = editable(userId, eventId, mapVersion, poiId);
    return stored(live.changed(name, x, y), userId, at, "changed");
  }

  /** Removes a point: a soft delete one version later, so {@code deleted} travels to Transports (AC-2, D4). */
  @Transactional
  public void remove(UUID userId, UUID eventId, int mapVersion, UUID poiId) {
    var at = clock.instant();
    var live = editable(userId, eventId, mapVersion, poiId);
    stored(live.asDeleted(), userId, at, "removed");
  }

  /**
   * #251 (ADR-007 decision 6): the three reference points of the current version, in place of any it had, with
   * the access rules of a point (spec US-23 AC-2 D1): {@code Map.Edit} on an open event, the current version only.
   * Nothing is published (D6); one line is written, with no coordinate (D7). Answers the version as the pages see it.
   */
  @Transactional
  public VenueMapVersion setReferencePoints(UUID userId, UUID eventId, int mapVersion, List<ReferencePoint> points) {
    var at = clock.instant();
    editor(userId, eventId, false);
    currentVersion(userId, eventId, mapVersion);
    var checked = ReferencePoint.checked(points);
    maps.setReferencePoints(eventId, mapVersion, checked, userId, at);
    audit.referencePointsSet(userId, eventId, at, mapVersion);
    var version = maps.current(eventId).orElseThrow(EventNotFoundException::new);
    return version.with(maps.livePointsOf(eventId, mapVersion)).withReferencePoints(checked);
  }

  /**
   * The live point this caller may change: {@code Map.Edit}, or {@code Transport.Edit} when it is a
   * {@code TransportStop} (D3), on an open event, the current version, and a point that is still live on it. Each of those failures is the same {@code 404} as an unknown event except the
   * permission, which is a {@code 403} — and the visibility of #192 D5 is checked first, so a participant never
   * learns that a draft event exists (D6). The two that are this story's own are recorded under their own names,
   * {@code NO_SUCH_MAP_VERSION} and {@code NO_SUCH_POINT}: the answer hides which it was, the log must not.
   */
  private PointOfInterest editable(UUID userId, UUID eventId, int mapVersion, UUID poiId) {
    editor(userId, eventId, true);
    currentVersion(userId, eventId, mapVersion);
    var live = maps.findLivePoint(eventId, mapVersion, poiId)
        .orElseThrow(() -> reader.refused(userId, eventId, AccessAudit.Refusal.NO_SUCH_POINT));
    if (live.type() != PoiType.TransportStop) {
      reader.with(userId, eventId, Permission.MAP_EDIT);
    }
    return live;
  }

  /**
   * A member who may edit this map, of an event that still accepts changes (D6). {@code stop} says that the point is,
   * or may still turn out to be, a {@code TransportStop}, the one type {@code Transport.Edit} is enough for (D3).
   */
  private void editor(UUID userId, UUID eventId, boolean stop) {
    var allowed = stop
        ? reader.withAny(userId, eventId, Permission.MAP_EDIT, Permission.TRANSPORT_EDIT)
        : reader.with(userId, eventId, Permission.MAP_EDIT);
    if (!allowed.event().status().acceptsChanges()) {
      throw new EventNotOpenException();
    }
  }

  /**
   * The {@code {version}} of the path must be the event's current one (D1). An event with no map at all answers
   * {@code 0} from the port, so it refuses every version, including {@code 0} itself. The read holds the event's
   * row shared, so a write can never land on a version an upload is freezing meanwhile (D9).
   *
   * <p>Recorded as a refusal, like the unknown point of {@link #editable}: both are a {@code 404} a member who
   * may edit this map still got, and US-14's log is where a member's *404 I did not expect* is answered.
   */
  private void currentVersion(UUID userId, UUID eventId, int mapVersion) {
    var current = maps.currentVersionOf(eventId);
    if (current == 0 || current != mapVersion) {
      throw reader.refused(userId, eventId, AccessAudit.Refusal.NO_SUCH_MAP_VERSION);
    }
  }

  /** A change that matched the live row it read, or the answer to the race it lost (D2). */
  private PointOfInterest stored(PointOfInterest point, UUID userId, Instant at, String action) {
    var outcome = maps.replacePoint(point, userId, at);
    if (outcome == VenueMaps.Write.GONE) {
      // Deleted between the read and the write: the 404 of D4, and not a refusal — the point was there when
      // this member read it, so there is nothing about their access for US-14's log to answer
      throw new EventNotFoundException();
    }
    if (outcome == VenueMaps.Write.CONFLICT) {
      throw new PointChangedConcurrentlyException();
    }
    return published(point, userId, at, action);
  }

  /** One PointOfInterestChanged and one line for a write that happened, in the same transaction (D5). */
  private PointOfInterest published(PointOfInterest point, UUID userId, Instant at, String action) {
    outbox.add(PointEvents.changed(point, userId, at));
    audit.pointChanged(userId, point.eventId(), at, point.mapVersion(), point.poiId(), point.type(), action);
    return point;
  }
}
