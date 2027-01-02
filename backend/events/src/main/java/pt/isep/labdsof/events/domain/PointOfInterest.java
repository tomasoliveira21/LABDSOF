package pt.isep.labdsof.events.domain;

import java.util.Objects;
import java.util.UUID;

/**
 * A point placed on one map version (US-20 places and moves them; US-19 only copies the live ones onto the version
 * it creates). Soft deleted with a version, because {@code PointOfInterestChanged} carries {@code deleted} (API
 * outline §7.4, spec #192 D4).
 *
 * @param entrance the status of an entrance, or null: nobody has set one, or the point is not an entrance (US-59)
 */
public record PointOfInterest(UUID poiId, UUID eventId, int mapVersion, PoiType type, String name,
    MapPosition position, boolean deleted, long version, EntranceStatus entrance) {

  /** The database's point_of_interest_name check: 1 to 100 characters once trimmed. */
  public static final int MAX_NAME_LENGTH = 100;

  public PointOfInterest {
    Objects.requireNonNull(poiId, "poiId");
    Objects.requireNonNull(eventId, "eventId");
    Objects.requireNonNull(type, "type");
    Objects.requireNonNull(position, "position");
    name = trimmedName(name);
    if (mapVersion < 1) {
      throw new IllegalArgumentException("mapVersion must be at least 1");
    }
    if (version < 1) {
      throw new IllegalArgumentException("version must be at least 1");
    }
    if (entrance != null && type != PoiType.Entrance) {
      throw new IllegalArgumentException("only an entrance has a status");
    }
  }

  /** A point with no entrance status, which is how every point starts. */
  public PointOfInterest(UUID poiId, UUID eventId, int mapVersion, PoiType type, String name, MapPosition position,
      boolean deleted, long version) {
    this(poiId, eventId, mapVersion, type, name, position, deleted, version, null);
  }

  /** The same entrance with the status a member set (US-59). The version stays: the point itself did not change. */
  public PointOfInterest withEntrance(EntranceStatus status) {
    return new PointOfInterest(poiId, eventId, mapVersion, type, name, position, deleted, version, status);
  }

  /**
   * The same point on a new map version (US-19 D8): a new id, version 1 and the member who uploaded the map as the
   * one who wrote the row, keeping the type, the name, the position and the status of an entrance, whose queue did
   * not change with the drawing (US-59 D4). A deleted point is never copied, so this always makes a live one.
   */
  public PointOfInterest copiedTo(int newMapVersion, UUID newPoiId) {
    return new PointOfInterest(newPoiId, eventId, newMapVersion, type, name, position, false, 1, entrance);
  }

  /**
   * A point a member places on a map version (US-20 AC-1): version 1, live, with the type, name and position the
   * caller gave. The coordinates are checked as the caller's mistake here — a {@code 400} — because unlike
   * every other way a point is built, this one carries a request body ({@link MapPosition}'s own guard stays a
   * broken-row guard, as its javadoc says). The name needs no check of its own: the canonical constructor
   * enforces that bound for every point, and as {@code InvalidPointException}.
   */
  public static PointOfInterest placed(UUID poiId, UUID eventId, int mapVersion, PoiType type, String name,
      double x, double y) {
    checkCoordinate(x, "x");
    checkCoordinate(y, "y");
    return new PointOfInterest(poiId, eventId, mapVersion, type, name, new MapPosition(x, y), false, 1);
  }

  /**
   * The same point moved, renamed, or both, one version later (US-20 AC-2). A change that asks for nothing is
   * refused: it must not cost a version or publish an event (US-20 D8). The type never changes — it is what
   * decided which permission could place the point (D3).
   */
  public PointOfInterest changed(String newName, Double newX, Double newY) {
    if (newName == null && newX == null && newY == null) {
      throw new InvalidPointException("a change must carry a name or a position");
    }
    if ((newX == null) != (newY == null)) {
      throw new InvalidPointException("a position needs both x and y");
    }
    var moved = position;
    if (newX != null) {
      checkCoordinate(newX, "x");
      checkCoordinate(newY, "y");
      moved = new MapPosition(newX, newY);
    }
    return new PointOfInterest(poiId, eventId, mapVersion, type,
        newName == null ? name : newName, moved, false, version + 1, entrance);
  }

  /** The same point removed, one version later: a soft delete, so PointOfInterestChanged can carry it (D4). */
  public PointOfInterest asDeleted() {
    return new PointOfInterest(poiId, eventId, mapVersion, type, name, position, true, version + 1, entrance);
  }

  private static void checkCoordinate(double value, String name) {
    if (!(value >= 0 && value <= 1)) { // also refuses NaN
      throw new InvalidPointException(name + " must be between 0 and 1");
    }
  }

  /**
   * The one place the name bound is enforced, for every point: the ones a request carries and the ones the JDBC
   * mapper reads back. It throws {@link InvalidPointException}, so a name a caller sent is the {@code 400} of
   * US-20; a stored name that failed it would get that same {@code 400} instead of the {@code 500} broken data
   * deserves, which the database's own {@code point_of_interest_name} check makes unreachable.
   */
  private static String trimmedName(String name) {
    var trimmed = Objects.requireNonNull(name, "name").trim();
    if (trimmed.isEmpty() || trimmed.length() > MAX_NAME_LENGTH) {
      throw new InvalidPointException("a point name has 1 to " + MAX_NAME_LENGTH + " characters");
    }
    return trimmed;
  }
}
