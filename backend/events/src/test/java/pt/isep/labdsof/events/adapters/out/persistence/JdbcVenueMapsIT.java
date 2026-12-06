package pt.isep.labdsof.events.adapters.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;
import pt.isep.labdsof.events.IntegrationTest;
import pt.isep.labdsof.events.application.VenueMaps;
import pt.isep.labdsof.events.domain.MapPosition;
import pt.isep.labdsof.events.domain.MapSourceType;
import pt.isep.labdsof.events.domain.PoiType;
import pt.isep.labdsof.events.domain.PointOfInterest;
import pt.isep.labdsof.events.domain.VenueMapVersion;

/**
 * The map versions and their points through their port. The locks of US-19 D7 and US-20 D9 can only be shown
 * here: two transactions numbering a version of one event at the same time, and a point write racing an upload.
 */
class JdbcVenueMapsIT extends IntegrationTest {

  private static final Instant AT = Instant.parse("2027-04-30T10:15:30Z");

  @Autowired VenueMaps maps;
  @Autowired TransactionTemplate transactions;

  private UUID event() {
    return insertEvent("Published", null, "code-" + UUID.randomUUID());
  }

  private VenueMapVersion uploaded(UUID eventId, int version) {
    return VenueMapVersion.uploaded(eventId, version, MapSourceType.PNG, 2048, AT, UUID.randomUUID());
  }

  private PointOfInterest point(UUID eventId, int mapVersion, String name) {
    return new PointOfInterest(UUID.randomUUID(), eventId, mapVersion, PoiType.FirstAid, name,
        new MapPosition(0.25, 0.5), false, 1);
  }

  /** The version numbers stored for that event, in order. */
  private List<Integer> storedVersions(UUID eventId) {
    return jdbc.sql("SELECT version FROM venue_map_version WHERE event_id = :id ORDER BY version")
        .param("id", eventId).query(Integer.class).list();
  }

  @Test
  @DisplayName("US-19 AC-1 a version is stored with its file, its source and who uploaded it")
  void aVersionIsStoredWhole() {
    var eventId = event();
    var version = transactions.execute(status -> {
      var stored = uploaded(eventId, maps.nextVersionOf(eventId));
      maps.add(stored);
      return stored;
    });

    assertThat(version.version()).isEqualTo(1);
    assertThat(jdbc.sql("""
        SELECT image_file || ' ' || source_content_type || ' ' || source_size_bytes || ' ' || uploaded_by
        FROM venue_map_version WHERE event_id = :id AND version = 1
        """).param("id", eventId).query(String.class).single())
        .isEqualTo(eventId + "/1.png image/png 2048 " + version.uploadedBy());
  }

  @Test
  @DisplayName("US-19 AC-1 each upload of an event gets the next version, and other events are untouched")
  void versionsAreNumberedPerEvent() {
    var first = event();
    var second = event();

    for (var event : List.of(first, first, first, second)) {
      transactions.executeWithoutResult(status -> maps.add(uploaded(event, maps.nextVersionOf(event))));
    }

    assertThat(storedVersions(first)).containsExactly(1, 2, 3);
    assertThat(storedVersions(second)).containsExactly(1);
  }

  @Test
  @DisplayName("US-19 AC-1 two uploads of one event get consecutive versions")
  void twoUploadsOfOneEventGetConsecutiveVersions() throws Exception {
    var eventId = event();

    // Both transactions number their version at the same time: without the FOR UPDATE of D7 they would both
    // read 0 and the second INSERT would die on venue_map_version's primary key.
    try (var executor = Executors.newFixedThreadPool(2)) {
      var uploads = executor.invokeAll(List.of(upload(eventId), upload(eventId)));
      for (var upload : uploads) {
        assertThat(upload.get(30, TimeUnit.SECONDS)).isNotNull();
      }
    }

    assertThat(storedVersions(eventId)).containsExactly(1, 2);
  }

  @Test
  @DisplayName("US-19 AC-1 uploads of different events do not block each other")
  void uploadsOfDifferentEventsDoNotBlockEachOther() throws Exception {
    var first = event();
    var second = event();

    try (var executor = Executors.newFixedThreadPool(2)) {
      for (var upload : executor.invokeAll(List.of(upload(first), upload(second)))) {
        assertThat(upload.get(30, TimeUnit.SECONDS)).isNotNull();
      }
    }

    assertThat(storedVersions(first)).containsExactly(1);
    assertThat(storedVersions(second)).containsExactly(1);
  }

  @Test
  @DisplayName("US-19 AC-1 the new version starts with a copy of the live points of the one before it")
  void theNewVersionCopiesTheLivePoints() {
    var eventId = event();
    transactions.executeWithoutResult(status -> maps.add(uploaded(eventId, 1)));
    var live = point(eventId, 1, "Posto 1");
    var deleted = point(eventId, 1, "Posto fechado");
    var actor = UUID.randomUUID();
    transactions.executeWithoutResult(status -> maps.addPoints(List.of(live, deleted), actor, AT));
    jdbc.sql("UPDATE point_of_interest SET deleted_at = now() WHERE poi_id = :id")
        .param("id", deleted.poiId()).update();

    var copies = transactions.execute(status -> {
      maps.add(uploaded(eventId, 2));
      var copied = maps.livePointsOf(eventId, 1).stream()
          .map(point -> point.copiedTo(2, UUID.randomUUID())).toList();
      maps.addPoints(copied, actor, AT);
      return copied;
    });

    assertThat(copies).singleElement().satisfies(copy -> assertThat(copy.name()).isEqualTo("Posto 1"));
    assertThat(maps.livePointsOf(eventId, 2)).singleElement().satisfies(copy -> {
      assertThat(copy.name()).isEqualTo("Posto 1");
      assertThat(copy.type()).isEqualTo(PoiType.FirstAid);
      assertThat(copy.position()).isEqualTo(new MapPosition(0.25, 0.5));
      assertThat(copy.version()).isEqualTo(1);
      assertThat(copy.poiId()).isNotEqualTo(live.poiId());
    });
    // The version before it keeps its own two rows, the deleted one included
    assertThat(maps.livePointsOf(eventId, 1)).hasSize(1);
    assertThat(jdbc.sql("SELECT count(*) FROM point_of_interest WHERE event_id = :id AND map_version = 1")
        .param("id", eventId).query(Integer.class).single()).isEqualTo(2);
  }

  @Test
  @DisplayName("US-19 AC-1 a version with no points, and a version that is not there, read as no points")
  void noPointsIsNoPoints() {
    var eventId = event();
    transactions.executeWithoutResult(status -> maps.add(uploaded(eventId, 1)));

    assertThat(maps.livePointsOf(eventId, 1)).isEmpty();
    assertThat(maps.livePointsOf(eventId, 0)).isEmpty();
    assertThat(maps.livePointsOf(UUID.randomUUID(), 1)).isEmpty();
  }

  @Test
  @DisplayName("US-19 AC-1 the points of another event's version are never read")
  void anotherEventsPointsAreNeverRead() {
    var mine = event();
    var other = event();
    transactions.executeWithoutResult(status -> {
      maps.add(uploaded(mine, 1));
      maps.add(uploaded(other, 1));
      maps.addPoints(List.of(point(other, 1, "Outro posto")), UUID.randomUUID(), AT);
    });

    assertThat(maps.livePointsOf(mine, 1)).isEmpty();
    assertThat(maps.livePointsOf(other, 1)).hasSize(1);
  }

  private java.util.concurrent.Callable<Integer> upload(UUID eventId) {
    return () -> transactions.execute(status -> {
      var version = maps.nextVersionOf(eventId);
      maps.add(uploaded(eventId, version));
      return version;
    });
  }

  @Test
  @DisplayName("US-20 AC-1 the current version is the highest of that event, and 0 for an event with no map")
  void theCurrentVersionIsTheHighestOfThatEvent() {
    var eventId = event();
    var other = event();

    assertThat(maps.currentVersionOf(eventId)).isZero();
    assertThat(maps.currentVersionOf(UUID.randomUUID())).isZero();

    transactions.executeWithoutResult(status -> maps.add(uploaded(eventId, 1)));
    assertThat(maps.currentVersionOf(eventId)).isEqualTo(1);
    transactions.executeWithoutResult(status -> maps.add(uploaded(eventId, 2)));
    assertThat(maps.currentVersionOf(eventId)).isEqualTo(2);
    // The read is per event: another event's uploads never move this one's current version
    assertThat(maps.currentVersionOf(other)).isZero();
  }

  @Test
  @DisplayName("US-20 AC-1 a point placed on a version is read back whole")
  void aPlacedPointIsReadBackWhole() {
    var eventId = event();
    transactions.executeWithoutResult(status -> maps.add(uploaded(eventId, 1)));
    var actor = UUID.randomUUID();
    var placed = PointOfInterest.placed(UUID.randomUUID(), eventId, 1, PoiType.FirstAid, "Posto medico", 0, 1);

    transactions.executeWithoutResult(status -> maps.addPoint(placed, actor, AT));

    assertThat(maps.findLivePoint(eventId, 1, placed.poiId())).hasValueSatisfying(stored -> {
      assertThat(stored.name()).isEqualTo("Posto medico");
      assertThat(stored.type()).isEqualTo(PoiType.FirstAid);
      assertThat(stored.position()).isEqualTo(new MapPosition(0, 1));
      assertThat(stored.version()).isEqualTo(1);
      assertThat(stored.deleted()).isFalse();
    });
    assertThat(jdbc.sql("SELECT updated_by FROM point_of_interest WHERE poi_id = :id")
        .param("id", placed.poiId()).query(UUID.class).single()).isEqualTo(actor);
  }

  @Test
  @DisplayName("US-20 AC-1 a point of another event, of another version, unknown or deleted is the same empty "
      + "answer")
  void everyPointThatIsNotLiveHereIsTheSameEmptyAnswer() {
    var mine = event();
    var other = event();
    var live = point(mine, 1, "Posto 1");
    var deleted = point(mine, 1, "Posto fechado");
    var elsewhere = point(other, 1, "Outro posto");
    transactions.executeWithoutResult(status -> {
      maps.add(uploaded(mine, 1));
      maps.add(uploaded(mine, 2));
      maps.add(uploaded(other, 1));
      maps.addPoints(List.of(live, deleted), UUID.randomUUID(), AT);
      maps.addPoints(List.of(elsewhere), UUID.randomUUID(), AT);
    });
    jdbc.sql("UPDATE point_of_interest SET deleted_at = now() WHERE poi_id = :id")
        .param("id", deleted.poiId()).update();

    assertThat(maps.findLivePoint(mine, 1, live.poiId())).isPresent();
    assertThat(maps.findLivePoint(mine, 1, deleted.poiId())).isEmpty();
    assertThat(maps.findLivePoint(mine, 2, live.poiId())).isEmpty();
    assertThat(maps.findLivePoint(other, 1, live.poiId())).isEmpty();
    assertThat(maps.findLivePoint(mine, 1, elsewhere.poiId())).isEmpty();
    assertThat(maps.findLivePoint(mine, 1, UUID.randomUUID())).isEmpty();
  }

  @Test
  @DisplayName("US-20 AC-2 a move that carries the version it read is stored, and a removal is a soft delete")
  void aGuardedChangeIsStoredAndARemovalSoftDeletes() {
    var eventId = event();
    var live = point(eventId, 1, "Posto 1");
    transactions.executeWithoutResult(status -> {
      maps.add(uploaded(eventId, 1));
      maps.addPoints(List.of(live), UUID.randomUUID(), AT);
    });

    var moved = live.changed("Posto norte", 0.75, 0.25);
    assertThat(replace(moved)).isEqualTo(VenueMaps.Write.STORED);
    assertThat(maps.findLivePoint(eventId, 1, live.poiId())).hasValueSatisfying(stored -> {
      assertThat(stored.name()).isEqualTo("Posto norte");
      assertThat(stored.position()).isEqualTo(new MapPosition(0.75, 0.25));
      assertThat(stored.version()).isEqualTo(2);
    });

    assertThat(replace(moved.asDeleted())).isEqualTo(VenueMaps.Write.STORED);
    // The row stays, with deleted_at set, so PointOfInterestChanged can carry deleted = true (D4)
    assertThat(maps.findLivePoint(eventId, 1, live.poiId())).isEmpty();
    assertThat(maps.livePointsOf(eventId, 1)).isEmpty();
    assertThat(jdbc.sql("SELECT deleted_at IS NOT NULL FROM point_of_interest WHERE poi_id = :id")
        .param("id", live.poiId()).query(Boolean.class).single()).isTrue();
  }

  @Test
  @DisplayName("US-20 AC-2 a change of a point that is gone is GONE, and one that lost a race is CONFLICT")
  void aChangeThatMissesItsRowSaysWhichMissItWas() {
    var eventId = event();
    var live = point(eventId, 1, "Posto 1");
    transactions.executeWithoutResult(status -> {
      maps.add(uploaded(eventId, 1));
      maps.addPoints(List.of(live), UUID.randomUUID(), AT);
    });

    // Never there at all, and there but already at a later version
    assertThat(replace(point(eventId, 1, "Fantasma").changed("Ainda fantasma", null, null)))
        .isEqualTo(VenueMaps.Write.GONE);
    assertThat(replace(live.changed("Primeiro", null, null))).isEqualTo(VenueMaps.Write.STORED);
    assertThat(replace(live.changed("Segundo", null, null))).isEqualTo(VenueMaps.Write.CONFLICT);
    assertThat(maps.findLivePoint(eventId, 1, live.poiId()))
        .hasValueSatisfying(stored -> assertThat(stored.name()).isEqualTo("Primeiro"));

    // And one deleted between the read and the write is GONE, not CONFLICT
    replace(live.changed("Primeiro", null, null).asDeleted());
    assertThat(replace(new PointOfInterest(live.poiId(), eventId, 1, live.type(), "Depois de apagado",
        new MapPosition(0.5, 0.5), false, 4))).isEqualTo(VenueMaps.Write.GONE);
  }

  /** One guarded write in its own transaction, typed so {@code assertThat} has no overload to guess between. */
  private VenueMaps.Write replace(PointOfInterest point) {
    return transactions.execute(status -> maps.replacePoint(point, UUID.randomUUID(), AT));
  }

  @Test
  @DisplayName("US-20 D2 two moves of one point from the same read store one version and the other is CONFLICT")
  void twoMovesOfOnePointFromTheSameReadGiveOneConflict() throws Exception {
    var eventId = event();
    var live = point(eventId, 1, "Posto 1");
    transactions.executeWithoutResult(status -> {
      maps.add(uploaded(eventId, 1));
      maps.addPoints(List.of(live), UUID.randomUUID(), AT);
    });

    // Both carry version 2, read from the same live row at version 1: the second UPDATE waits on the row lock and
    // then matches nothing, so exactly one of them wins (D2)
    try (var executor = Executors.newFixedThreadPool(2)) {
      var outcomes = executor.invokeAll(List.of(move(live, "Sofia move"), move(live, "Pedro move"))).stream()
          .map(future -> {
            try {
              return future.get(30, TimeUnit.SECONDS);
            } catch (Exception e) {
              throw new IllegalStateException(e);
            }
          }).toList();

      assertThat(outcomes).containsExactlyInAnyOrder(VenueMaps.Write.STORED, VenueMaps.Write.CONFLICT);
    }

    assertThat(maps.findLivePoint(eventId, 1, live.poiId()))
        .hasValueSatisfying(stored -> assertThat(stored.version()).isEqualTo(2));
  }

  @Test
  @DisplayName("US-20 D2 two points placed at once are both stored: each brings its own id")
  void twoPointsPlacedAtOnceAreBothStored() throws Exception {
    var eventId = event();
    transactions.executeWithoutResult(status -> maps.add(uploaded(eventId, 1)));
    var first = point(eventId, 1, "Posto 1");
    var second = point(eventId, 1, "Posto 2");

    try (var executor = Executors.newFixedThreadPool(2)) {
      for (var placed : executor.invokeAll(List.of(place(first), place(second)))) {
        assertThat(placed.get(30, TimeUnit.SECONDS)).isNotNull();
      }
    }

    assertThat(maps.livePointsOf(eventId, 1)).hasSize(2)
        .extracting(PointOfInterest::name).containsExactlyInAnyOrder("Posto 1", "Posto 2");
  }

  @Test
  @DisplayName("US-20 D9 a point write that starts while an upload is open reads the version the upload stored")
  void aPointWriteWaitsForAnOpenUploadAndThenSeesItsVersion() throws Exception {
    var eventId = event();
    transactions.executeWithoutResult(status -> maps.add(uploaded(eventId, 1)));
    transactions.executeWithoutResult(status ->
        maps.addPoints(List.of(point(eventId, 1, "Posto 1")), UUID.randomUUID(), AT));
    var uploadLockedTheEvent = new CountDownLatch(1);

    try (var executor = Executors.newFixedThreadPool(2)) {
      // The upload of US-19: locks the event, numbers v2, reads the live points it copies, and stays open
      var upload = executor.submit(() -> transactions.execute(status -> {
        var version = maps.nextVersionOf(eventId);
        maps.add(uploaded(eventId, version));
        var live = maps.livePointsOf(eventId, version - 1);
        uploadLockedTheEvent.countDown();
        awaitASessionBlockedOnALock();
        maps.addPoints(live.stream().map(copy -> copy.copiedTo(version, UUID.randomUUID())).toList(),
            UUID.randomUUID(), AT);
        return version;
      }));
      var pointWrite = executor.submit(() -> {
        assertThat(uploadLockedTheEvent.await(30, TimeUnit.SECONDS)).isTrue();
        return transactions.execute(status -> maps.currentVersionOf(eventId));
      });

      assertThat(upload.get(60, TimeUnit.SECONDS)).isEqualTo(2);
      // Not 1: the read waited on the event row and then saw v2, so a write naming v1 is the 404 of D1 — and
      // without the shared lock it would have answered 1 at once, placed its point on the frozen version (or
      // lost its move, or brought a removed point back on v2) and still answered the member a success
      assertThat(pointWrite.get(60, TimeUnit.SECONDS)).isEqualTo(2);
    }
  }

  @Test
  @DisplayName("US-20 D9 two point writes of one map never wait for each other: the lock is shared")
  void twoPointWritesOfOneMapDoNotQueue() throws Exception {
    var eventId = event();
    transactions.executeWithoutResult(status -> maps.add(uploaded(eventId, 1)));
    var bothHoldTheLock = new CountDownLatch(2);

    try (var executor = Executors.newFixedThreadPool(2)) {
      for (var write : executor.invokeAll(List.of(pointWrite(eventId, bothHoldTheLock),
          pointWrite(eventId, bothHoldTheLock)))) {
        assertThat(write.get(60, TimeUnit.SECONDS)).isEqualTo(1);
      }
    }

    assertThat(maps.livePointsOf(eventId, 1)).hasSize(2);
  }

  /**
   * One point write that only places its point once the other one also holds the lock of D9. With an exclusive
   * lock the second would wait for the first's transaction and the latch would never reach zero.
   */
  private java.util.concurrent.Callable<Integer> pointWrite(UUID eventId, CountDownLatch bothHoldTheLock) {
    return () -> transactions.execute(status -> {
      var current = maps.currentVersionOf(eventId);
      bothHoldTheLock.countDown();
      try {
        assertThat(bothHoldTheLock.await(20, TimeUnit.SECONDS)).isTrue();
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new IllegalStateException(e);
      }
      maps.addPoint(point(eventId, current, "Posto " + UUID.randomUUID()), UUID.randomUUID(), AT);
      return current;
    });
  }

  /**
   * Waits until another session of this database is blocked on a lock, which is how the test knows the point
   * write is queued behind the open upload rather than simply slow. The query runs on the caller's own
   * connection, which is the one holding the lock, so it is never the blocked session it is looking for.
   */
  private void awaitASessionBlockedOnALock() {
    var deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
    while (System.nanoTime() < deadline) {
      var blocked = jdbc.sql("""
          SELECT count(*) FROM pg_stat_activity
          WHERE datname = current_database() AND wait_event_type = 'Lock' AND pid <> pg_backend_pid()
          """).query(Integer.class).single();
      if (blocked > 0) {
        return;
      }
      try {
        Thread.sleep(50);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new IllegalStateException(e);
      }
    }
    throw new IllegalStateException("no session is waiting on a lock: the point write was not blocked");
  }

  private java.util.concurrent.Callable<VenueMaps.Write> move(PointOfInterest read, String name) {
    return () -> transactions.execute(status ->
        maps.replacePoint(read.changed(name, null, null), UUID.randomUUID(), AT));
  }

  private java.util.concurrent.Callable<UUID> place(PointOfInterest point) {
    return () -> transactions.execute(status -> {
      maps.addPoint(point, UUID.randomUUID(), AT);
      return point.poiId();
    });
  }
}
