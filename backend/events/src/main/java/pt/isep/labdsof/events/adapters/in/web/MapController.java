package pt.isep.labdsof.events.adapters.in.web;

import java.io.IOException;
import java.util.UUID;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import pt.isep.labdsof.events.adapters.in.web.generated.api.MapApi;
import pt.isep.labdsof.events.adapters.in.web.generated.model.EntranceStatusChange;
import pt.isep.labdsof.events.adapters.in.web.generated.model.MapVersion;
import pt.isep.labdsof.events.adapters.in.web.generated.model.NewPointOfInterest;
import pt.isep.labdsof.events.adapters.in.web.generated.model.PointOfInterest;
import pt.isep.labdsof.events.adapters.in.web.generated.model.PointOfInterestChange;
import pt.isep.labdsof.events.adapters.in.web.generated.model.ReferencePoints;
import pt.isep.labdsof.events.application.EntranceService;
import pt.isep.labdsof.events.application.MapReader;
import pt.isep.labdsof.events.application.MapService;
import pt.isep.labdsof.events.application.PointService;
import pt.isep.labdsof.events.domain.InvalidMapFileException;
import pt.isep.labdsof.events.domain.InvalidReferencePointsException;

@RestController
class MapController implements MapApi {

  private final MapService maps;
  private final PointService points;
  private final EntranceService entrances;

  private final MapReader reader;

  MapController(MapService maps, MapReader reader, PointService points, EntranceService entrances) {
    this.maps = maps;
    this.reader = reader;
    this.points = points;
    this.entrances = entrances;
  }

  @Override
  public ResponseEntity<MapVersion> uploadMapVersion(UUID eventId, MultipartFile file) {
    var uploaded = maps.upload(TokenIdentity.currentUserId(), eventId, content(file));
    return ResponseEntity.status(HttpStatus.CREATED).body(MapResponse.of(uploaded));
  }

  /**
   * The bytes of the one file part. A part that cannot be read is not a map either, so it is the same {@code 400}
   * (US-19 D1); the limit of 20 MB is the multipart configuration's, which answers before this is ever called.
   */
  static byte[] content(MultipartFile file) {
    try {
      return file.getBytes();
    } catch (IOException e) {
      throw new InvalidMapFileException("the uploaded part could not be read", e);
    }
  }

  @Override
  public ResponseEntity<MapVersion> getCurrentMapVersion(UUID eventId) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore())
        .body(MapResponse.of(reader.current(TokenIdentity.currentUserId(), eventId)));
  }

  @Override
  public ResponseEntity<MapVersion> getMapVersion(UUID eventId, Integer version) {
    throw new NotYetImplementedException("US-27");
  }

  @Override
  public ResponseEntity<Resource> getMapImage(UUID eventId, Integer version, Boolean preview) {
    var image = reader.image(TokenIdentity.currentUserId(), eventId, version, Boolean.TRUE.equals(preview));
    return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).cacheControl(CacheControl.noStore())
        .header("X-Content-Type-Options", "nosniff").body(new FileSystemResource(image));
  }

  /** #251 (US-23 AC-2): the map version with the three reference points it now has. */
  @Override
  public ResponseEntity<MapVersion> setReferencePoints(UUID eventId, Integer version,
      ReferencePoints referencePoints) {
    // Bean validation skips a null element of the list: it is the caller's 400, not a 500 (G8 review)
    var points = referencePoints.referencePoints().stream()
        .map(point -> {
          if (point == null) {
            throw new InvalidReferencePointsException("a reference point must not be null");
          }
          return pt.isep.labdsof.events.domain.ReferencePoint.of(point.position().x(), point.position().y(),
              point.latitude(), point.longitude());
        })
        .toList();
    return ResponseEntity.ok(MapResponse.of(
        this.points.setReferencePoints(TokenIdentity.currentUserId(), eventId, version, points)));
  }

  /** US-20 AC-1: the point as the back office now sees it. */
  @Override
  public ResponseEntity<PointOfInterest> createPointOfInterest(UUID eventId, Integer version,
      NewPointOfInterest newPointOfInterest) {
    var placed = points.place(TokenIdentity.currentUserId(), eventId, version,
        pt.isep.labdsof.events.domain.PoiType.valueOf(newPointOfInterest.type().getValue()),
        newPointOfInterest.name(), newPointOfInterest.position().x(), newPointOfInterest.position().y());
    return ResponseEntity.status(HttpStatus.CREATED).body(MapResponse.point(placed));
  }

  /**
   * US-20 AC-2: the move, the rename, or both. A body with neither is the domain's {@code 400}, so the position
   * is passed as a pair of boxed coordinates rather than defaulted here (D8).
   */
  @Override
  public ResponseEntity<PointOfInterest> updatePointOfInterest(UUID eventId, Integer version, UUID poiId,
      PointOfInterestChange pointOfInterestChange) {
    var position = pointOfInterestChange.position();
    var changed = points.change(TokenIdentity.currentUserId(), eventId, version, poiId,
        pointOfInterestChange.name(), position == null ? null : position.x(),
        position == null ? null : position.y());
    return ResponseEntity.ok(MapResponse.point(changed));
  }

  /** US-59 AC-1: the entrance with its new status and the time of the update. */
  @Override
  public ResponseEntity<PointOfInterest> setEntranceStatus(UUID eventId, Integer version, UUID poiId,
      EntranceStatusChange change) {
    var entrance = entrances.set(TokenIdentity.currentUserId(), eventId, version, poiId,
        pt.isep.labdsof.events.domain.EntranceState.valueOf(change.state().getValue()));
    return ResponseEntity.ok(MapResponse.point(entrance));
  }

  /** US-20 AC-2: the removal, a soft delete so Transports learns the stop is gone (D4). */
  @Override
  public ResponseEntity<Void> deletePointOfInterest(UUID eventId, Integer version, UUID poiId) {
    points.remove(TokenIdentity.currentUserId(), eventId, version, poiId);
    return ResponseEntity.noContent().build();
  }
}
