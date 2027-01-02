package pt.isep.labdsof.events.adapters.out.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pt.isep.labdsof.events.application.VenueMaps;
import pt.isep.labdsof.events.domain.EntranceState;
import pt.isep.labdsof.events.domain.EntranceStatus;
import pt.isep.labdsof.events.domain.MapPosition;
import pt.isep.labdsof.events.domain.MapSourceType;
import pt.isep.labdsof.events.domain.PoiType;
import pt.isep.labdsof.events.domain.PointOfInterest;
import pt.isep.labdsof.events.domain.ReferencePoint;
import pt.isep.labdsof.events.domain.VenueMapVersion;

/**
 * The venue map versions and their points (spec #192 D3). Versions are numbered per event, so the next number is
 * read with the <strong>event row locked</strong> for the rest of the transaction (US-19 D7): two uploads of one
 * event would otherwise read the same maximum, and the second would die on the primary key — which, as the review
 * of #249 showed, cannot be retried inside a transaction Postgres has already aborted.
 *
 * <p>A point write reads the current version under the <strong>shared</strong> form of that same lock (US-20 D9),
 * which is what keeps a write from landing on a version an upload has just frozen without making two members
 * editing one map queue behind each other.
 */
@Repository
class JdbcVenueMaps implements VenueMaps {

  private static final String EVENT_ID = "eventId";
  private static final String MAP_VERSION = "mapVersion";

  private final JdbcClient jdbc;

  JdbcVenueMaps(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public int nextVersionOf(UUID eventId) {
    // The lock is on the event every version belongs to. The only other taker is currentVersionOf, whose
    // FOR KEY SHARE this conflicts with on purpose (US-20 D9): an upload and a point write of one event queue.
    jdbc.sql("SELECT 1 FROM event WHERE event_id = :eventId FOR UPDATE")
        .param(EVENT_ID, eventId)
        .query(Integer.class)
        .optional();
    return jdbc.sql("SELECT coalesce(max(version), 0) + 1 FROM venue_map_version WHERE event_id = :eventId")
        .param(EVENT_ID, eventId)
        .query(Integer.class)
        .single();
  }

  @Override
  public Optional<VenueMapVersion> current(UUID eventId) {
    return jdbc.sql("""
        SELECT version, image_file, source_content_type, source_size_bytes, uploaded_at, uploaded_by
        FROM venue_map_version WHERE event_id = :eventId ORDER BY version DESC LIMIT 1
        """)
        .param(EVENT_ID, eventId)
        .query((row, number) -> new VenueMapVersion(eventId, row.getInt("version"), row.getString("image_file"),
            MapSourceType.ofContentType(row.getString("source_content_type")), row.getLong("source_size_bytes"),
            row.getTimestamp("uploaded_at").toInstant(), row.getObject("uploaded_by", UUID.class), List.of(),
            List.of()))
        .optional();
  }

  @Override
  public Optional<String> imageName(UUID eventId, int version) {
    return jdbc.sql("SELECT image_file FROM venue_map_version WHERE event_id = :eventId AND version = :mapVersion")
        .param(EVENT_ID, eventId)
        .param(MAP_VERSION, version)
        .query(String.class)
        .optional();
  }

  @Override
  public void add(VenueMapVersion version) {
    jdbc.sql("""
        INSERT INTO venue_map_version (event_id, version, image_file, source_content_type, source_size_bytes,
                                       uploaded_at, uploaded_by)
        VALUES (:eventId, :version, :imageFile, :sourceContentType, :sourceSizeBytes, :at, :actor)
        """)
        .param(EVENT_ID, version.eventId())
        .param("version", version.version())
        .param("imageFile", version.imageFile())
        .param("sourceContentType", version.sourceType().contentType())
        .param("sourceSizeBytes", version.sourceSizeBytes())
        .param("at", Timestamp.from(version.uploadedAt()))
        .param("actor", version.uploadedBy())
        .update();
  }

  @Override
  public List<ReferencePoint> referencePointsOf(UUID eventId, int mapVersion) {
    return jdbc.sql("""
        SELECT x, y, latitude, longitude FROM map_reference_point
        WHERE event_id = :eventId AND map_version = :mapVersion ORDER BY position
        """)
        .param(EVENT_ID, eventId)
        .param(MAP_VERSION, mapVersion)
        .query((row, number) -> new ReferencePoint(new MapPosition(row.getDouble("x"), row.getDouble("y")),
            row.getDouble("latitude"), row.getDouble("longitude")))
        .list();
  }

  /** An upsert by position (spec US-23 AC-2 D5): two writes of one version queue on the rows, and the last wins. */
  @Override
  public void setReferencePoints(UUID eventId, int mapVersion, List<ReferencePoint> points, UUID actor,
      Instant at) {
    for (int i = 0; i < points.size(); i++) {
      var point = points.get(i);
      jdbc.sql("""
          INSERT INTO map_reference_point
            (event_id, map_version, position, x, y, latitude, longitude, updated_at, updated_by)
          VALUES (:eventId, :mapVersion, :position, :x, :y, :latitude, :longitude, :at, :actor)
          ON CONFLICT (event_id, map_version, position) DO UPDATE
            SET x = excluded.x, y = excluded.y, latitude = excluded.latitude, longitude = excluded.longitude,
                updated_at = excluded.updated_at, updated_by = excluded.updated_by
          """)
          .param(EVENT_ID, eventId)
          .param(MAP_VERSION, mapVersion)
          .param("position", i + 1)
          .param("x", point.position().x())
          .param("y", point.position().y())
          .param("latitude", point.latitude())
          .param("longitude", point.longitude())
          .param("at", Timestamp.from(at))
          .param("actor", actor)
          .update();
    }
  }

  @Override
  public List<PointOfInterest> livePointsOf(UUID eventId, int mapVersion) {
    return jdbc.sql("""
        SELECT poi_id, event_id, map_version, type, name, x, y, version, entrance_state, entrance_state_at,
               entrance_state_by
        FROM point_of_interest
        WHERE event_id = :eventId AND map_version = :mapVersion AND deleted_at IS NULL
        ORDER BY poi_id
        """)
        .param(EVENT_ID, eventId)
        .param(MAP_VERSION, mapVersion)
        .query(JdbcVenueMaps::point)
        .list();
  }

  @Override
  public void addPoints(List<PointOfInterest> points, UUID actor, Instant at) {
    for (var point : points) {
      var entrance = point.entrance();
      jdbc.sql("""
          INSERT INTO point_of_interest (poi_id, event_id, map_version, type, name, x, y, version, updated_at,
                                         updated_by, entrance_state, entrance_state_at, entrance_state_by)
          VALUES (:poiId, :eventId, :mapVersion, :type, :name, :x, :y, :version, :at, :actor, :state, :stateAt,
                  :stateBy)
          """)
          .param("poiId", point.poiId())
          .param(EVENT_ID, point.eventId())
          .param(MAP_VERSION, point.mapVersion())
          .param("type", point.type().name())
          .param("name", point.name())
          .param("x", point.position().x())
          .param("y", point.position().y())
          .param("version", point.version())
          .param("at", Timestamp.from(at))
          .param("actor", actor)
          .param("state", entrance == null ? null : entrance.state().name(), Types.VARCHAR)
          .param("stateAt", entrance == null ? null : Timestamp.from(entrance.updatedAt()), Types.TIMESTAMP)
          .param("stateBy", entrance == null ? null : entrance.updatedBy(), Types.OTHER)
          .update();
    }
  }

  @Override
  public boolean setEntranceStatus(UUID eventId, int mapVersion, UUID poiId, EntranceStatus status) {
    return jdbc.sql("""
        UPDATE point_of_interest
        SET entrance_state = :state, entrance_state_at = :at, entrance_state_by = :actor
        WHERE poi_id = :poiId AND event_id = :eventId AND map_version = :mapVersion AND type = 'Entrance'
          AND deleted_at IS NULL
        """)
        .param("state", status.state().name())
        .param("at", Timestamp.from(status.updatedAt()))
        .param("actor", status.updatedBy())
        .param("poiId", poiId)
        .param(EVENT_ID, eventId)
        .param(MAP_VERSION, mapVersion)
        .update() == 1;
  }

  /**
   * The event's current version, {@code 0} for an event with no map, with the event row held <strong>for
   * key share</strong> for the rest of the transaction (US-20 D9).
   *
   * <p>A <em>shared</em> lock, not {@code FOR UPDATE}: {@code FOR KEY SHARE} is compatible with itself, so two
   * members editing different points of one map still never queue (D1), but it does conflict with the
   * {@code FOR UPDATE} an upload takes in {@link #nextVersionOf}. Without it the read is unlocked, and under
   * {@code READ COMMITTED} a point write that starts while an upload is still open sees the old version as
   * current and writes on it: the upload has already read the live points it copies, so the placed point stays
   * on the frozen version, the move is lost and the removed point comes back — with a success answered to the
   * member either way (found in the review of #286).
   */
  @Override
  public int currentVersionOf(UUID eventId) {
    // Either the upload waits and copies this write, or this write waits, reads the new version and is the 404
    // of D1. Point writers never wait for each other, and a plain UPDATE of the event is not blocked.
    jdbc.sql("SELECT 1 FROM event WHERE event_id = :eventId FOR KEY SHARE")
        .param(EVENT_ID, eventId)
        .query(Integer.class)
        .optional();
    return jdbc.sql("SELECT coalesce(max(version), 0) FROM venue_map_version WHERE event_id = :eventId")
        .param(EVENT_ID, eventId)
        .query(Integer.class)
        .single();
  }

  @Override
  public Optional<PointOfInterest> findLivePoint(UUID eventId, int mapVersion, UUID poiId) {
    // All three keys: another event's point, another version's and a deleted one are the same empty answer (D1)
    return jdbc.sql("""
        SELECT poi_id, event_id, map_version, type, name, x, y, version, entrance_state, entrance_state_at,
               entrance_state_by
        FROM point_of_interest
        WHERE event_id = :eventId AND map_version = :mapVersion AND poi_id = :poiId AND deleted_at IS NULL
        """)
        .param(EVENT_ID, eventId)
        .param(MAP_VERSION, mapVersion)
        .param("poiId", poiId)
        .query(JdbcVenueMaps::point)
        .optional();
  }

  @Override
  public void addPoint(PointOfInterest point, UUID actor, Instant at) {
    addPoints(List.of(point), actor, at);
  }

  /**
   * The guard of US-20 D2: the row must still be the live point the use case read. A miss is read back in the
   * same transaction, so it sees the row that blocked it — a point still live at another version lost a race and
   * is a {@code 409}; anything else (deleted meanwhile, or never there) is the {@code 404} of D1 and D4.
   *
   * <p>One statement serves the move, the rename and the removal: a soft delete is a write of a deleted point, so
   * {@code deleted_at} is assigned the instant or {@code NULL} and the decision is made here rather than in SQL.
   * It was a {@code CASE WHEN :deleted THEN :at ELSE NULL END} until the integration tests of this story ran:
   * inside a {@code CASE} Postgres cannot infer the parameter's type from the column being assigned, so the
   * driver sent the instant as {@code text} and <em>every</em> move, rename and removal failed.
   */
  @Override
  public Write replacePoint(PointOfInterest point, UUID actor, Instant at) {
    var updated = jdbc.sql("""
        UPDATE point_of_interest
        SET name = :name, x = :x, y = :y, version = :version, updated_at = :at, updated_by = :actor,
            deleted_at = :deletedAt
        WHERE poi_id = :poiId AND event_id = :eventId AND map_version = :mapVersion
          AND version = :version - 1 AND deleted_at IS NULL
        """)
        .param("name", point.name())
        .param("x", point.position().x())
        .param("y", point.position().y())
        .param("version", point.version())
        .param("at", Timestamp.from(at))
        .param("actor", actor)
        .param("deletedAt", point.deleted() ? Timestamp.from(at) : null)
        .param("poiId", point.poiId())
        .param(EVENT_ID, point.eventId())
        .param(MAP_VERSION, point.mapVersion())
        .update();
    return updated == 1 ? Write.STORED : missedPoint(point);
  }

  private Write missedPoint(PointOfInterest point) {
    return jdbc.sql("""
        SELECT 1 FROM point_of_interest
        WHERE poi_id = :poiId AND event_id = :eventId AND map_version = :mapVersion AND deleted_at IS NULL
        """)
        .param("poiId", point.poiId())
        .param(EVENT_ID, point.eventId())
        .param(MAP_VERSION, point.mapVersion())
        .query(Integer.class)
        .optional()
        .map(live -> Write.CONFLICT)
        .orElse(Write.GONE);
  }

  private static PointOfInterest point(ResultSet rs, int row) throws SQLException {
    var state = rs.getString("entrance_state");
    return new PointOfInterest(
        rs.getObject("poi_id", UUID.class),
        rs.getObject("event_id", UUID.class),
        rs.getInt("map_version"),
        PoiType.valueOf(rs.getString("type")),
        rs.getString("name"),
        new MapPosition(rs.getDouble("x"), rs.getDouble("y")),
        false,
        rs.getLong("version"),
        state == null ? null : new EntranceStatus(EntranceState.valueOf(state),
            rs.getTimestamp("entrance_state_at").toInstant(), rs.getObject("entrance_state_by", UUID.class)));
  }
}
