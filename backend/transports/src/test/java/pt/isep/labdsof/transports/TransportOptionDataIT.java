package pt.isep.labdsof.transports;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pt.isep.labdsof.transports.application.TransportOptions;
import pt.isep.labdsof.transports.application.TransportOptions.Added;
import pt.isep.labdsof.transports.application.TransportOptions.Write;
import pt.isep.labdsof.transports.domain.BusRoute;
import pt.isep.labdsof.transports.domain.Departure;
import pt.isep.labdsof.transports.domain.EventCopy;
import pt.isep.labdsof.transports.domain.EventStatus;
import pt.isep.labdsof.transports.domain.ListedOption;
import pt.isep.labdsof.transports.domain.NewShuttle;
import pt.isep.labdsof.transports.domain.OptionChange;
import pt.isep.labdsof.transports.domain.ShuttleDelay;
import pt.isep.labdsof.transports.domain.ShuttleStatus;
import pt.isep.labdsof.transports.domain.StoredOption;
import pt.isep.labdsof.transports.domain.TransportMode;

/**
 * Spec US-41 D4, D6 and US-37 D4, D6 to D8: one route once per event, at most 20 of each kind, the change under the
 * version it read and the removal, all of them also for requests at the same time.
 */
class TransportOptionDataIT extends IntegrationTest {

  private static final int LIMIT = 20;

  @Autowired private TransportOptions options;
  @Autowired private PlatformTransactionManager transactions;

  private UUID event() {
    var eventId = UUID.randomUUID();
    copies.upsertIfNewer(new EventCopy(eventId, EventStatus.Published, 1));
    return eventId;
  }

  private static BusRoute route(UUID eventId, String number, Instant at) {
    return new BusRoute(UUID.randomUUID(), eventId, number, null, at, UUID.randomUUID());
  }

  private Added add(BusRoute route) {
    return new TransactionTemplate(transactions).execute(status -> options.addBusRoute(route, List.of(), LIMIT));
  }

  private static StoredOption shuttle(UUID eventId, String name) {
    return StoredOption.newShuttle(UUID.randomUUID(), eventId, new NewShuttle(name, List.of(), List.of()));
  }

  private Added addShuttle(StoredOption shuttle, Instant at) {
    return new TransactionTemplate(transactions)
        .execute(status -> options.addShuttle(shuttle, UUID.randomUUID(), at, LIMIT));
  }

  private Write change(StoredOption updated, Instant at) {
    return new TransactionTemplate(transactions)
        .execute(status -> options.change(updated, UUID.randomUUID(), at));
  }

  private Write remove(UUID eventId, UUID optionId) {
    return new TransactionTemplate(transactions).execute(status -> options.remove(eventId, optionId));
  }

  private Write setStatus(StoredOption shuttle, Instant at) {
    return new TransactionTemplate(transactions)
        .execute(status -> options.setStatus(shuttle, UUID.randomUUID(), at));
  }

  private int departures(UUID optionId) {
    return jdbc.sql("SELECT count(*) FROM transport_departure WHERE option_id = :o").param("o", optionId)
        .query(Integer.class).single();
  }

  private int rows(UUID eventId) {
    return jdbc.sql("SELECT count(*) FROM transport_option WHERE event_id = :e").param("e", eventId)
        .query(Integer.class).single();
  }

  /** Runs {@code adds} at the same time, each in its own transaction. */
  private List<Added> together(List<BusRoute> adds) throws Exception {
    var start = new CountDownLatch(1);
    try (var pool = Executors.newFixedThreadPool(adds.size())) {
      var futures = new ArrayList<Future<Added>>();
      for (var route : adds) {
        futures.add(pool.submit(() -> {
          start.await();
          return add(route);
        }));
      }
      start.countDown();
      var results = new ArrayList<Added>();
      for (var future : futures) {
        results.add(future.get(30, TimeUnit.SECONDS));
      }
      return results;
    }
  }

  @Test
  @DisplayName("US-41 D4 a route is stored once per event")
  void oncePerEvent() {
    var eventId = event();
    var other = event();
    var now = Instant.now().truncatedTo(ChronoUnit.MICROS);

    assertThat(add(route(eventId, "500", now))).isEqualTo(Added.ADDED);
    assertThat(add(route(eventId, "500", now))).isEqualTo(Added.TAKEN);
    assertThat(add(route(other, "500", now))).isEqualTo(Added.ADDED);
    assertThat(rows(eventId)).isEqualTo(1);
  }

  @Test
  @DisplayName("US-41 D4 the 21st route is refused")
  void limit() {
    var eventId = event();
    var now = Instant.now().truncatedTo(ChronoUnit.MICROS);
    for (var i = 0; i < LIMIT; i++) {
      assertThat(add(route(eventId, "r" + i, now))).isEqualTo(Added.ADDED);
    }

    assertThat(add(route(eventId, "r20", now))).isEqualTo(Added.FULL);
    assertThat(rows(eventId)).isEqualTo(LIMIT);
  }

  @Test
  @DisplayName("US-41 D4 two adds of the same route at the same time store one row")
  void sameRouteTogether() throws Exception {
    var eventId = event();
    var now = Instant.now().truncatedTo(ChronoUnit.MICROS);

    var results = together(List.of(route(eventId, "500", now), route(eventId, "500", now)));

    assertThat(results).containsExactlyInAnyOrder(Added.ADDED, Added.TAKEN);
    assertThat(rows(eventId)).isEqualTo(1);
  }

  @Test
  @DisplayName("US-41 D4 twenty adds at the same time on an event with 19 routes store one")
  void limitTogether() throws Exception {
    var eventId = event();
    var now = Instant.now().truncatedTo(ChronoUnit.MICROS);
    for (var i = 0; i < LIMIT - 1; i++) {
      add(route(eventId, "r" + i, now));
    }
    var adds = new ArrayList<BusRoute>();
    for (var i = 0; i < LIMIT; i++) {
      adds.add(route(eventId, "new" + i, now));
    }

    var results = together(adds);

    assertThat(results).filteredOn(Added.ADDED::equals).hasSize(1);
    assertThat(results).filteredOn(Added.FULL::equals).hasSize(LIMIT - 1);
    assertThat(rows(eventId)).isEqualTo(LIMIT);
  }

  @Test
  @DisplayName("US-41 D6 a route changed later (US-37) keeps its place: the order is when it was added")
  void orderSurvivesAChange() {
    var eventId = event();
    var at = Instant.parse("2027-05-08T22:00:00Z");
    add(route(eventId, "500", at));
    add(route(eventId, "502", at.plusSeconds(60)));

    jdbc.sql("UPDATE transport_option SET last_updated_at = :later WHERE event_id = :e AND external_route = '500'")
        .param("later", java.sql.Timestamp.from(at.plusSeconds(3600))).param("e", eventId).update();

    assertThat(options.busRoutes(eventId)).extracting(BusRoute::externalRoute).containsExactly("500", "502");
  }

  @Test
  @DisplayName("US-41 D3 the event's status is checked again under the lock: closed, suspended or gone stores nothing")
  void statusUnderTheLock() {
    var now = Instant.now().truncatedTo(ChronoUnit.MICROS);
    var closed = UUID.randomUUID();
    copies.upsertIfNewer(new EventCopy(closed, EventStatus.Closed, 1));
    var suspended = UUID.randomUUID();
    copies.upsertIfNewer(new EventCopy(suspended, EventStatus.Suspended, 1));

    assertThat(add(route(closed, "500", now))).isEqualTo(Added.CLOSED);
    assertThat(add(route(suspended, "500", now))).isEqualTo(Added.GONE);
    assertThat(add(route(UUID.randomUUID(), "500", now))).isEqualTo(Added.GONE);
    assertThat(rows(closed) + rows(suspended)).isZero();
  }

  @Test
  @DisplayName("US-37 AC-1 a shuttle is stored with its stops and its departures")
  void shuttleStored() {
    var eventId = event();
    var stop = UUID.randomUUID();
    var at = Instant.parse("2027-05-08T22:00:00Z");
    var shuttle = StoredOption.newShuttle(UUID.randomUUID(), eventId,
        new NewShuttle("Shuttle Trindade", List.of(stop), List.of(new Departure("Trindade", at))));

    assertThat(addShuttle(shuttle, at)).isEqualTo(Added.ADDED);

    var stored = new TransactionTemplate(transactions)
        .execute(status -> options.find(eventId, shuttle.optionId())).orElseThrow();
    assertThat(stored).isEqualTo(shuttle);
    assertThat(options.busRoutes(eventId)).isEmpty();
  }

  @Test
  @DisplayName("US-37 D4 the 21st shuttle is refused, and the routes are counted apart")
  void shuttleLimit() {
    var eventId = event();
    var at = Instant.parse("2027-05-08T22:00:00Z");
    add(route(eventId, "500", at));
    for (var i = 0; i < LIMIT; i++) {
      assertThat(addShuttle(shuttle(eventId, "Shuttle " + i), at)).isEqualTo(Added.ADDED);
    }

    assertThat(addShuttle(shuttle(eventId, "One more"), at)).isEqualTo(Added.FULL);
    assertThat(rows(eventId)).isEqualTo(LIMIT + 1);
  }

  @Test
  @DisplayName("US-37 D6 a change replaces the name, the stops and the departures, once, under its version")
  void changeUnderItsVersion() {
    var eventId = event();
    var at = Instant.parse("2027-05-08T22:00:00Z");
    var first = shuttle(eventId, "Shuttle Trindade");
    addShuttle(first, at);
    var updated = first.changed(new OptionChange(1, "Shuttle Boavista", List.of(),
        List.of(new Departure("Boavista", at))));

    assertThat(change(updated, at)).isEqualTo(Write.DONE);
    // The second change was built from the same read, so it is the one that loses
    assertThat(change(first.changed(new OptionChange(1, "Shuttle Campanhã", List.of(), List.of())), at))
        .isEqualTo(Write.STALE);

    var stored = new TransactionTemplate(transactions)
        .execute(status -> options.find(eventId, first.optionId())).orElseThrow();
    assertThat(stored.name()).isEqualTo("Shuttle Boavista");
    assertThat(stored.version()).isEqualTo(2);
    assertThat(stored.departures()).containsExactly(new Departure("Boavista", at));
    assertThat(departures(first.optionId())).isEqualTo(1);
  }

  @Test
  @DisplayName("US-37 D7 a removal takes the option's departures and leaves the other options alone")
  void removal() {
    var eventId = event();
    var at = Instant.parse("2027-05-08T22:00:00Z");
    var shuttle = shuttle(eventId, "Shuttle Trindade");
    addShuttle(shuttle, at);
    add(route(eventId, "500", at));

    assertThat(remove(eventId, shuttle.optionId())).isEqualTo(Write.DONE);
    assertThat(remove(eventId, shuttle.optionId())).isEqualTo(Write.GONE);

    assertThat(departures(shuttle.optionId())).isZero();
    assertThat(rows(eventId)).isEqualTo(1);
  }

  @Test
  @DisplayName("US-37 D7 an option of another event is not found, changed or removed")
  void otherEvent() {
    var eventId = event();
    var other = event();
    var at = Instant.parse("2027-05-08T22:00:00Z");
    var shuttle = shuttle(eventId, "Shuttle Trindade");
    addShuttle(shuttle, at);

    Optional<StoredOption> elsewhere = new TransactionTemplate(transactions)
        .execute(status -> options.find(other, shuttle.optionId()));
    assertThat(elsewhere).isEmpty();
    assertThat(remove(other, shuttle.optionId())).isEqualTo(Write.GONE);
    assertThat(rows(eventId)).isEqualTo(1);
  }

  @Test
  @DisplayName("US-37 D8 the event's status is read under the lock for a change and a removal too")
  void writesUnderTheLock() {
    var eventId = event();
    var at = Instant.parse("2027-05-08T22:00:00Z");
    var shuttle = shuttle(eventId, "Shuttle Trindade");
    addShuttle(shuttle, at);
    copies.upsertIfNewer(new EventCopy(eventId, EventStatus.Closed, 2));

    assertThat(change(shuttle.changed(new OptionChange(1, "Other", List.of(), List.of())), at))
        .isEqualTo(Write.CLOSED);
    assertThat(remove(eventId, shuttle.optionId())).isEqualTo(Write.CLOSED);

    copies.upsertIfNewer(new EventCopy(eventId, EventStatus.Suspended, 3));
    assertThat(remove(eventId, shuttle.optionId())).isEqualTo(Write.EVENT_GONE);
    assertThat(remove(UUID.randomUUID(), shuttle.optionId())).isEqualTo(Write.EVENT_GONE);
    assertThat(rows(eventId)).isEqualTo(1);
  }

  @Test
  @DisplayName("US-38 AC-1 the status is stored with its author, and the expected times follow the delay")
  void shuttleStatus() {
    var eventId = event();
    var at = Instant.parse("2027-05-08T22:00:00Z");
    var shuttle = StoredOption.newShuttle(UUID.randomUUID(), eventId,
        new NewShuttle("Shuttle Trindade", List.of(), List.of(new Departure("Trindade", at))));
    addShuttle(shuttle, at);
    var by = UUID.randomUUID();

    var delayed = shuttle.delayed(ShuttleDelay.of(15, "driver on the way"), at);
    Write written = new TransactionTemplate(transactions).execute(tx -> options.setStatus(delayed, by, at));
    assertThat(written).isEqualTo(Write.DONE);

    var stored = new TransactionTemplate(transactions)
        .execute(status -> options.find(eventId, shuttle.optionId())).orElseThrow();
    assertThat(stored.status().status()).isEqualTo(ShuttleStatus.Delayed);
    assertThat(stored.status().delayMinutes()).isEqualTo(15);
    assertThat(stored.status().note()).isEqualTo("driver on the way");
    assertThat(stored.status().changedAt()).isEqualTo(at);
    assertThat(stored.departures()).containsExactly(new Departure("Trindade", at, at.plusSeconds(900)));
    assertThat(stored.version()).isEqualTo(1); // D5: the status leaves the version alone
    assertThat(jdbc.sql("SELECT status_changed_by FROM transport_option WHERE option_id = :o")
        .param("o", shuttle.optionId()).query(UUID.class).single()).isEqualTo(by);
  }

  @Test
  @DisplayName("US-38 D4 a delay built before a cancellation committed does not undo it: the write itself refuses "
      + "it, because the domain's check ran on a read taken before the lock")
  void aDelayDoesNotUndoACancellationItDidNotSee() {
    var eventId = event();
    var at = Instant.parse("2027-05-08T22:00:00Z");
    var shuttle = StoredOption.newShuttle(UUID.randomUUID(), eventId,
        new NewShuttle("Shuttle Trindade", List.of(), List.of(new Departure("Trindade", at))));
    addShuttle(shuttle, at);
    // What a delay holding a read from before the cancellation would send
    var delayed = shuttle.delayed(ShuttleDelay.of(15, null), at);
    assertThat(setStatus(shuttle.cancelled(at), at)).isEqualTo(Write.DONE);

    assertThat(setStatus(delayed, at.plusSeconds(1))).isEqualTo(Write.CANCELLED);

    var stored = new TransactionTemplate(transactions)
        .execute(status -> options.find(eventId, shuttle.optionId())).orElseThrow();
    assertThat(stored.status().status()).isEqualTo(ShuttleStatus.Cancelled);
    // A clear is the one write that may undo it (D4)
    assertThat(setStatus(shuttle.delayed(ShuttleDelay.of(0, null), at), at)).isEqualTo(Write.DONE);
  }

  @Test
  @DisplayName("US-38 D5 a change to a delayed shuttle works the expected times out again from the stored delay, "
      + "instead of leaving the reinserted departures on time")
  void aChangeKeepsTheStoredDelay() {
    var eventId = event();
    var at = Instant.parse("2027-05-08T22:00:00Z");
    var shuttle = StoredOption.newShuttle(UUID.randomUUID(), eventId,
        new NewShuttle("Shuttle Trindade", List.of(), List.of(new Departure("Trindade", at))));
    addShuttle(shuttle, at);
    assertThat(setStatus(shuttle.delayed(ShuttleDelay.of(15, null), at), at)).isEqualTo(Write.DONE);
    var moved = at.plusSeconds(600);

    // A PATCH built from the read, which carries no expected time of its own
    var updated = shuttle.changed(OptionChange.of(1L, "Shuttle Boavista", List.of(),
        List.of(new Departure("Trindade", moved))).forMode(TransportMode.Shuttle));
    assertThat(change(updated, at)).isEqualTo(Write.DONE);

    var stored = new TransactionTemplate(transactions)
        .execute(status -> options.find(eventId, shuttle.optionId())).orElseThrow();
    assertThat(stored.status().status()).isEqualTo(ShuttleStatus.Delayed);
    assertThat(stored.status().delayMinutes()).isEqualTo(15);
    assertThat(stored.departures()).containsExactly(new Departure("Trindade", moved, moved.plusSeconds(900)));
  }

  @Test
  @DisplayName("US-38 D5 a change to a shuttle that is not delayed leaves its departures with no expected time")
  void aChangeOfAScheduledShuttleClearsTheExpectedTimes() {
    var eventId = event();
    var at = Instant.parse("2027-05-08T22:00:00Z");
    var shuttle = StoredOption.newShuttle(UUID.randomUUID(), eventId,
        new NewShuttle("Shuttle Trindade", List.of(), List.of(new Departure("Trindade", at))));
    addShuttle(shuttle, at);

    var updated = shuttle.changed(OptionChange.of(1L, "Shuttle Boavista", List.of(),
        List.of(new Departure("Trindade", at))).forMode(TransportMode.Shuttle));
    assertThat(change(updated, at)).isEqualTo(Write.DONE);

    var stored = new TransactionTemplate(transactions)
        .execute(status -> options.find(eventId, shuttle.optionId())).orElseThrow();
    assertThat(stored.departures()).containsExactly(new Departure("Trindade", at, null));
  }

  @Test
  @DisplayName("US-38 D6 the status write reads the event's status under the lock and refuses an unknown option")
  void shuttleStatusUnderTheLock() {
    var eventId = event();
    var at = Instant.parse("2027-05-08T22:00:00Z");
    var shuttle = shuttle(eventId, "Shuttle Trindade");
    addShuttle(shuttle, at);
    var cancelled = shuttle.cancelled(at);

    var unknown = StoredOption.newShuttle(UUID.randomUUID(), eventId, new NewShuttle("Gone", List.of(), List.of()));
    assertThat(setStatus(unknown, at)).isEqualTo(Write.GONE);

    copies.upsertIfNewer(new EventCopy(eventId, EventStatus.Closed, 2));
    assertThat(setStatus(cancelled, at)).isEqualTo(Write.CLOSED);
    copies.upsertIfNewer(new EventCopy(eventId, EventStatus.Suspended, 3));
    assertThat(setStatus(cancelled, at)).isEqualTo(Write.EVENT_GONE);
    assertThat(jdbc.sql("SELECT status FROM transport_option WHERE option_id = :o").param("o", shuttle.optionId())
        .query(String.class).single()).isEqualTo("Scheduled");
  }

  @Test
  @DisplayName("US-41 D6 the routes come back in the order they were added, with what was stored")
  void order() {
    var eventId = event();
    var at = Instant.parse("2027-05-08T22:00:00Z");
    var first = new BusRoute(UUID.randomUUID(), eventId, "502", "Hospital S. João", at, UUID.randomUUID());
    add(route(eventId, "500", at.plusSeconds(60)));
    add(first);
    add(route(eventId, "200", at.plusSeconds(120)));

    var routes = options.busRoutes(eventId);

    assertThat(routes).extracting(BusRoute::externalRoute).containsExactly("502", "500", "200");
    assertThat(routes.getFirst()).isEqualTo(first);
    assertThat(options.busRoutes(UUID.randomUUID())).isEmpty();
  }

  private static final Instant T = Instant.parse("2027-05-08T18:00:00Z");

  private static StoredOption shuttle(UUID eventId, String name, List<Departure> departures) {
    return StoredOption.newShuttle(UUID.randomUUID(), eventId, new NewShuttle(name, List.of(), departures));
  }

  @Test
  @DisplayName("US-39 D2 the event's options come back in the order they were added, each with its own departures, by "
      + "time and then destination")
  void listed() {
    var eventId = event();
    var eleven = Instant.parse("2027-05-08T23:00:00Z");
    var later = Instant.parse("2027-05-08T23:30:00Z");
    var full = shuttle(eventId, "Shuttle B", List.of(new Departure("Trindade", later),
        new Departure("Trindade", eleven), new Departure("Boavista", eleven)));
    var route = route(eventId, "205", T.plusSeconds(2));
    // Stored out of order, so the order can only come from when each one was added
    add(route);
    addShuttle(full, T.plusSeconds(1));
    var empty = shuttle(eventId, "Shuttle A");
    addShuttle(empty, T);
    addShuttle(shuttle(event(), "Another event's", List.of(new Departure("Trindade", eleven))), T);

    var listed = options.list(eventId);

    assertThat(listed).extracting(item -> item.option().optionId())
        .containsExactly(empty.optionId(), full.optionId(), route.optionId());
    assertThat(listed.getFirst().option()).isEqualTo(empty);
    assertThat(listed.get(1).option().departures()).containsExactly(new Departure("Boavista", eleven),
        new Departure("Trindade", eleven), new Departure("Trindade", later));
    assertThat(listed.get(2).option().mode()).isEqualTo(TransportMode.ExternalBus);
    assertThat(listed.get(2).option().externalRoute()).isEqualTo("205");
    assertThat(listed.get(2).option().departures()).isEmpty();
  }

  private Instant lastUpdate(UUID eventId) {
    return options.list(eventId).getFirst().lastUpdatedAt();
  }

  @Test
  @DisplayName("US-39 D7 the last update is the later of the option's change and its status change")
  void lastUpdate() {
    var eventId = event();
    var eleven = Instant.parse("2027-05-08T23:00:00Z");
    var shuttle = shuttle(eventId, "Shuttle", List.of(new Departure("Trindade", eleven)));
    addShuttle(shuttle, T);
    assertThat(lastUpdate(eventId)).isEqualTo("2027-05-08T18:00:00Z");

    var renamed = shuttle.changed(OptionChange.of(1L, "Shuttle Trindade", List.of(), shuttle.departures()));
    assertThat(change(renamed, T.plusSeconds(60))).isEqualTo(Write.DONE);
    assertThat(lastUpdate(eventId)).isEqualTo("2027-05-08T18:01:00Z");

    var delayed = renamed.delayed(ShuttleDelay.of(15, null), T.plusSeconds(120));
    assertThat(setStatus(delayed, T.plusSeconds(120))).isEqualTo(Write.DONE);
    assertThat(lastUpdate(eventId)).isEqualTo("2027-05-08T18:02:00Z");

    var again = delayed.changed(OptionChange.of(2L, "Shuttle Campanhã", List.of(), shuttle.departures()));
    assertThat(change(again, T.plusSeconds(180))).isEqualTo(Write.DONE);
    assertThat(lastUpdate(eventId)).isEqualTo("2027-05-08T18:03:00Z");
    var status = options.list(eventId).getFirst().option().status();
    assertThat(status.changedAt()).isEqualTo("2027-05-08T18:02:00Z");
    assertThat(status.delayMinutes()).isEqualTo(15);
  }

  @Test
  @DisplayName("US-39 D8 a full event is read whole: 20 shuttles, each with its own 50 departures, and 20 routes")
  void fullEvent() {
    var eventId = event();
    for (var i = 0; i < 20; i++) {
      var name = "Shuttle " + i;
      addShuttle(shuttle(eventId, name, IntStream.range(0, 50)
          .mapToObj(minute -> new Departure(name, T.plusSeconds(60L * minute))).toList()), T.plusSeconds(i));
      add(route(eventId, "R" + i, T.plusSeconds(100 + i)));
    }

    var listed = options.list(eventId);

    assertThat(listed).hasSize(40);
    assertThat(listed.subList(0, 20)).extracting(ListedOption::option).allSatisfy(option -> {
      assertThat(option.departures()).hasSize(50).extracting(Departure::destination).containsOnly(option.name());
      assertThat(option.departures()).extracting(Departure::scheduledAt).isSorted();
    });
    assertThat(listed.subList(20, 40)).extracting(item -> item.option().departures()).containsOnly(List.of());
  }

  @Test
  @DisplayName("US-39 D2 an event with no option gives an empty list")
  void nothingListed() {
    assertThat(options.list(event())).isEmpty();
  }
}
