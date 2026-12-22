package pt.isep.labdsof.transports.domain;

import java.util.UUID;

/**
 * The copy of a transport stop of an event (spec US-37 D2): a point of interest of type {@code TransportStop},
 * placed in Events and published as {@code PointOfInterestChanged} (API outline §7.4). The position is the
 * normalised one of the venue map (ADR-007), between 0 and 1 on each axis.
 *
 * <p>A removed stop keeps its row with {@code deleted = true}, so a late older message cannot bring it back; only a
 * strictly newer version is applied, as every other copy of this service does (#193 D3).
 */
public record TransportStop(UUID poiId, UUID eventId, int mapVersion, String name, double x, double y,
    boolean deleted, long version) {

  /**
   * An invalid message is not stored: the listener turns this into a dead letter, instead of letting the database's
   * own constraint fail on every redelivery.
   *
   * @throws IllegalArgumentException when a field is missing or out of bounds
   */
  public TransportStop {
    if (poiId == null || eventId == null) {
      throw new IllegalArgumentException("poiId and eventId are required");
    }
    // The producer's own rule, never a stricter one: Events checks trim() and btrim(name) <> '' (PointOfInterest),
    // so isBlank() here would dead-letter a name of Unicode whitespace that Events stored and published.
    // Counted in code points, as PostgreSQL's char_length does, so a name of emoji is not refused twice over
    if (name == null || name.trim().isEmpty() || name.codePointCount(0, name.length()) > 100) {
      throw new IllegalArgumentException("name must hold 1 to 100 characters");
    }
    if (mapVersion < 1 || version < 1) {
      throw new IllegalArgumentException("mapVersion and version start at 1");
    }
    if (x < 0 || x > 1 || y < 0 || y > 1) {
      throw new IllegalArgumentException("the position is normalised between 0 and 1 (ADR-007)");
    }
  }
}
