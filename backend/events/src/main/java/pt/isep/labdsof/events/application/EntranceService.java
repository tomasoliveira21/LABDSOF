package pt.isep.labdsof.events.application;

import java.time.Clock;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.isep.labdsof.events.application.AccessAudit.Refusal;
import pt.isep.labdsof.events.domain.EntranceState;
import pt.isep.labdsof.events.domain.EntranceStatus;
import pt.isep.labdsof.events.domain.Permission;
import pt.isep.labdsof.events.domain.PoiType;
import pt.isep.labdsof.events.domain.PointOfInterest;

/** The status of the entrances of an event's map, set by a member with {@code Entrances.Update} (US-59). */
@Service
public class EntranceService {

  private final EventReader reader;
  private final VenueMaps maps;
  private final MapAudit audit;
  private final Clock clock;

  EntranceService(EventReader reader, VenueMaps maps, MapAudit audit, Clock clock) {
    this.reader = reader;
    this.maps = maps;
    this.audit = audit;
    this.clock = clock;
  }

  /**
   * Sets the status with the time of the update (AC-1); the last one set stands (D2). The access rules are those of a
   * point (US-20 D1, D6) with another permission, and a point that is not an entrance is the {@code 404} of one that
   * does not exist. {@code currentVersionOf} holds the event's row, so an upload copies this status or waits (US-20 D9).
   */
  @Transactional
  public PointOfInterest set(UUID userId, UUID eventId, int mapVersion, UUID poiId, EntranceState state) {
    if (!reader.with(userId, eventId, Permission.ENTRANCES_UPDATE).event().status().acceptsChanges()) {
      throw new EventNotOpenException();
    }
    if (maps.currentVersionOf(eventId) != mapVersion) {
      throw reader.refused(userId, eventId, Refusal.NO_SUCH_MAP_VERSION);
    }
    var entrance = maps.findLivePoint(eventId, mapVersion, poiId)
        .filter(point -> point.type() == PoiType.Entrance)
        .orElseThrow(() -> reader.refused(userId, eventId, Refusal.NO_SUCH_POINT));
    var status = new EntranceStatus(state, clock.instant(), userId);
    if (!maps.setEntranceStatus(eventId, mapVersion, poiId, status)) {
      // Removed between the read and the write, as in PointService: a 404, and no refusal to record
      throw new EventNotFoundException();
    }
    audit.entranceSet(eventId, mapVersion, poiId, status);
    return entrance.withEntrance(status);
  }
}
