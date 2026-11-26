package pt.isep.labdsof.events.application;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import pt.isep.labdsof.events.domain.PointOfInterest;

/**
 * PointOfInterestChanged, as {@code contracts/events/point-of-interest.changed.schema.json} describes it (API
 * outline §7.4): a point of an event's map was placed, moved, renamed or removed. US-20 is the first story to
 * publish it, and the first of the product to publish it at all (spec D5).
 *
 * <p>Full state with a version, as every event of this service: its one consumer, Transports, keeps a copy of the
 * transport stops so a shuttle can name them (US-37, US-39), and applies only a strictly newer version. The
 * payload therefore carries the whole point — including {@code deleted}, which is how a removal travels at all,
 * since a row that simply vanished publishes nothing anyone can apply (D4).
 */
public final class PointEvents {

  static final String ROUTING_KEY = "point-of-interest.changed";
  static final String TYPE = "PointOfInterestChanged";
  static final int SCHEMA_VERSION = 1;

  private PointEvents() {}

  public static OutgoingEvent changed(PointOfInterest point, UUID actor, Instant at) {
    return new OutgoingEvent(UUID.randomUUID(), OutgoingEvent.EXCHANGE, ROUTING_KEY, TYPE, SCHEMA_VERSION,
        at, point.eventId(), actor.toString(), payload(point));
  }

  public static Map<String, Object> payload(PointOfInterest point) {
    var position = new LinkedHashMap<String, Object>();
    position.put("x", point.position().x());
    position.put("y", point.position().y());
    var payload = new LinkedHashMap<String, Object>();
    payload.put("poiId", point.poiId().toString());
    payload.put("mapVersion", point.mapVersion());
    payload.put("type", point.type().name());
    payload.put("name", point.name());
    payload.put("position", position);
    payload.put("deleted", point.deleted());
    payload.put("version", point.version());
    return payload;
  }
}
