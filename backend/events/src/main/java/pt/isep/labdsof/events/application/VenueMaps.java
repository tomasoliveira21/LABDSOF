package pt.isep.labdsof.events.application;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import pt.isep.labdsof.events.domain.EntranceStatus;
import pt.isep.labdsof.events.domain.PointOfInterest;
import pt.isep.labdsof.events.domain.ReferencePoint;
import pt.isep.labdsof.events.domain.VenueMapVersion;

/** Port: the venue map versions and their points, in this service's own database (ADR-003). */
public interface VenueMaps {

  /**
   * The number the next version of that event gets, with the event row locked <strong>exclusively</strong> for
   * the rest of the transaction (US-19 D7), so two uploads of one event queue instead of both reading the same
   * maximum, and so does an upload against a point write (US-20 D9). Uploads of different events never wait for
   * each other.
   */
  int nextVersionOf(UUID eventId);

  Optional<VenueMapVersion> current(UUID eventId);

  Optional<String> imageName(UUID eventId, int version);

  /** Stores the version. Its number comes from {@link #nextVersionOf}, in the same transaction. */
  void add(VenueMapVersion version);

  /**
   * What a point write did. As every write of this service (decision 3 of 21 November 2026), the statement
   * carries the version it read: {@code CONFLICT} means the point is still live at another version, which is a
   * lost race, and {@code GONE} that there is no such live point — another event's, another version's, or one
   * already deleted. Neither writes anything (US-20 D2, D4).
   */
  enum Write { STORED, GONE, CONFLICT }

  /**
   * The number of the event's current map version, or {@code 0} when it has none. Only that version takes point
   * writes (US-20 D1), so this read holds the event row <strong>shared</strong> for the rest of the transaction
   * (US-20 D9): a point write and an upload of one event queue, while two point writes — which is two members
   * editing different points of one map — never wait for each other. That is the one thing
   * {@link #nextVersionOf}'s exclusive lock could not give.
   */
  int currentVersionOf(UUID eventId);

  /** The live points of one version, oldest first, or nothing for a version that has none (or does not exist). */
  List<PointOfInterest> livePointsOf(UUID eventId, int mapVersion);

  /**
   * One live point of one version of one event. All three keys, always: a point of another event, of another
   * version, or one already deleted is the same empty answer and therefore the same {@code 404} (US-20 D1, D4).
   */
  Optional<PointOfInterest> findLivePoint(UUID eventId, int mapVersion, UUID poiId);

  /** Stores a point a member placed (US-20 AC-1). It brings its own id, so no row is contended (D2). */
  void addPoint(PointOfInterest point, UUID actor, Instant at);

  /**
   * Stores a point the use case changed — moved, renamed or deleted — only if the row is still the live point it
   * read (D2). A soft delete is a write of a deleted point, not a statement of its own (D4).
   */
  Write replacePoint(PointOfInterest point, UUID actor, Instant at);

  /**
   * Stores the status of a live entrance, in place of any it had, and says whether there was one to write on: false is
   * a point removed since it was read, or one that is not an entrance. The version of the point stays (US-59 D2).
   */
  boolean setEntranceStatus(UUID eventId, int mapVersion, UUID poiId, EntranceStatus status);

  /** The version's reference points in their order, or none (#251). */
  List<ReferencePoint> referencePointsOf(UUID eventId, int mapVersion);

  /** Stores the version's three reference points in place of any it had, as written by {@code actor} (#251 D5). */
  void setReferencePoints(UUID eventId, int mapVersion, List<ReferencePoint> points, UUID actor, Instant at);

  /** Stores the points a new version starts with (D8), recorded as written by the member who uploaded it. */
  void addPoints(List<PointOfInterest> points, UUID actor, Instant at);
}
