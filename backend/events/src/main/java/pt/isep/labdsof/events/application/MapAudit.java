package pt.isep.labdsof.events.application;

import java.time.Instant;
import java.util.UUID;
import pt.isep.labdsof.events.domain.EntranceStatus;
import pt.isep.labdsof.events.domain.MapSourceType;
import pt.isep.labdsof.events.domain.PoiType;

/**
 * Port. US-19 D11: an upload is recorded with who made it and when. The row keeps {@code uploaded_by} and
 * {@code uploaded_at} and {@code VenueMapVersionPublished} tells the other services the version exists; this
 * writes the line that makes it visible in the logs — with the pseudonymous {@code userId} only, never a name or
 * an e-mail (M-10), and **never the file name or the file itself**.
 */
public interface MapAudit {

  void uploaded(UUID userId, UUID eventId, Instant at, int version, MapSourceType sourceType, long sourceSizeBytes);

  /**
   * US-20: a point was placed, moved, renamed or removed. The {@code action} says which, the type says what kind
   * of place it is — and **never the point's name**, which an EventAdmin writes freely and which may well name a
   * person or a business (M-10).
   */
  void pointChanged(UUID userId, UUID eventId, Instant at, int mapVersion, UUID poiId, PoiType type,
      String action);

  /** US-59: the status of an entrance was set, by whom and when; **never the entrance's name** (M-10). */
  void entranceSet(UUID eventId, int mapVersion, UUID poiId, EntranceStatus status);

  /** #251: the reference points of a version were set; **never a coordinate** (spec US-23 AC-2 D7, M-10). */
  void referencePointsSet(UUID userId, UUID eventId, Instant at, int mapVersion);
}
