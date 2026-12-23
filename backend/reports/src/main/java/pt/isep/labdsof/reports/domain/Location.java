package pt.isep.labdsof.reports.domain;

/**
 * A normalised point on one version of the event's venue map (API outline §4.1). A help request's also says where it
 * came from and, for the phone's position, its accuracy in metres (#251, spec US-23 AC-2 D8, D9); the phone's latitude
 * and longitude never reach Reports (M-1). A community report's is always a map point.
 */
public record Location(int mapVersion, double x, double y, LocationSource source, Integer accuracyMetres) {

  /** Above it the app falls back to the map, so a request with more is a client bug (record of 18 December 2026). */
  public static final int MAX_ACCURACY_METRES = 50;

  public Location {
    if (mapVersion < 1) {
      throw new InvalidHelpRequestException("mapVersion must be at least 1");
    }
    if (!(x >= 0 && x <= 1) || !(y >= 0 && y <= 1)) {
      throw new InvalidHelpRequestException("x and y must be between 0 and 1");
    }
    if (source == null && accuracyMetres == null) {
      source = LocationSource.Map;
    }
    if (source == LocationSource.Gps ? accuracyMetres == null || accuracyMetres < 1
        || accuracyMetres > MAX_ACCURACY_METRES : source == null || accuracyMetres != null) {
      throw new InvalidHelpRequestException(
          "accuracyMetres is required for Gps, from 1 to 50, and not allowed for Map");
    }
  }

  /** A point marked on the map. */
  public Location(int mapVersion, double x, double y) {
    this(mapVersion, x, y, LocationSource.Map, null);
  }
}
