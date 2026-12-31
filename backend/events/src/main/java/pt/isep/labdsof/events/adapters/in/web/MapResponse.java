package pt.isep.labdsof.events.adapters.in.web;

import java.time.ZoneOffset;
import pt.isep.labdsof.events.adapters.in.web.generated.model.EntranceState;
import pt.isep.labdsof.events.adapters.in.web.generated.model.EntranceStatus;
import pt.isep.labdsof.events.adapters.in.web.generated.model.MapPosition;
import pt.isep.labdsof.events.adapters.in.web.generated.model.MapVersion;
import pt.isep.labdsof.events.adapters.in.web.generated.model.PoiType;
import pt.isep.labdsof.events.adapters.in.web.generated.model.PointOfInterest;
import pt.isep.labdsof.events.adapters.in.web.generated.model.ReferencePoint;
import pt.isep.labdsof.events.domain.VenueMapVersion;

/** Maps a {@link VenueMapVersion} to the contract's MapVersion. No business rule here. */
final class MapResponse {

  private MapResponse() {}

  static MapVersion of(VenueMapVersion version) {
    return new MapVersion(version.version(), version.uploadedAt().atOffset(ZoneOffset.UTC),
        version.pointsOfInterest().stream().map(MapResponse::point).toList(),
        version.referencePoints().stream().map(point -> new ReferencePoint(
            new MapPosition(point.position().x(), point.position().y()), point.latitude(), point.longitude()))
            .toList());
  }

  static PointOfInterest point(pt.isep.labdsof.events.domain.PointOfInterest point) {
    return new PointOfInterest(point.poiId(), PoiType.fromValue(point.type().name()), point.name(),
        new MapPosition(point.position().x(), point.position().y()), entrance(point.entrance()));
  }

  /** Without the member who set it (US-59 D5). */
  private static EntranceStatus entrance(pt.isep.labdsof.events.domain.EntranceStatus status) {
    return status == null ? null
        : new EntranceStatus(EntranceState.fromValue(status.state().name()), status.updatedAt().atOffset(ZoneOffset.UTC));
  }
}
