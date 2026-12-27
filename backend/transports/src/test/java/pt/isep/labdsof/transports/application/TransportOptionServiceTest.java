package pt.isep.labdsof.transports.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import pt.isep.labdsof.transports.application.AccessAudit.Refusal;
import pt.isep.labdsof.transports.application.FakeAccessAudit.Entry;
import pt.isep.labdsof.transports.application.TransportOptions.Added;
import pt.isep.labdsof.transports.application.TransportOptions.Write;
import pt.isep.labdsof.transports.domain.BusRoute;
import pt.isep.labdsof.transports.domain.Departure;
import pt.isep.labdsof.transports.domain.EventCopy;
import pt.isep.labdsof.transports.domain.EventStatus;
import pt.isep.labdsof.transports.domain.InvalidTransportOptionException;
import pt.isep.labdsof.transports.domain.ListedOption;
import pt.isep.labdsof.transports.domain.Membership;
import pt.isep.labdsof.transports.domain.Membership.Role;
import pt.isep.labdsof.transports.domain.Membership.Status;
import pt.isep.labdsof.transports.domain.NewBusRoute;
import pt.isep.labdsof.transports.domain.NewShuttle;
import pt.isep.labdsof.transports.domain.OptionChange;
import pt.isep.labdsof.transports.domain.OptionStatus;
import pt.isep.labdsof.transports.domain.Permission;
import pt.isep.labdsof.transports.domain.ShuttleCancelledException;
import pt.isep.labdsof.transports.domain.ShuttleDelay;
import pt.isep.labdsof.transports.domain.ShuttleStatus;
import pt.isep.labdsof.transports.domain.StoredOption;
import pt.isep.labdsof.transports.domain.Team;
import pt.isep.labdsof.transports.domain.TransportMode;
import pt.isep.labdsof.transports.domain.UnknownDepartureException;

class TransportOptionServiceTest {

  private static final Instant NOW = Instant.parse("2027-05-08T23:14:05Z");
  private static final UUID EVENT = UUID.fromString("0b6f3c1e-5a3b-4f0e-9d0e-6a1b2c3d4e5f");
  private static final UUID USER = UUID.fromString("7c9e6679-7425-40de-944b-e07fc1f90ae7");
  private static final UUID TEAM = UUID.fromString("16fd2706-8baf-433b-82eb-8c7fada847da");
  private static final UUID OPTION = UUID.fromString("3f2504e0-4f89-41d3-9a0c-0305e82c3301");
  private static final UUID STOP = UUID.fromString("d2b2c1a0-1111-4222-8333-444455556666");
  private static final NewBusRoute ROUTE = new NewBusRoute("500", "Hospital S. João", List.of());
  private static final NewShuttle SHUTTLE = new NewShuttle("Shuttle Trindade", List.of(STOP),
      List.of(new Departure("Trindade", NOW)));
  private static final OptionChange CHANGE = new OptionChange(1, "Shuttle Boavista", List.of(), List.of());

  private final FakeAccessAudit audit = new FakeAccessAudit();
  private final FakeLocalCopies copies = new FakeLocalCopies();
  private final FakeOptions options = new FakeOptions();
  private final TransportOptionService service =
      new TransportOptionService(copies, options, Clock.fixed(NOW, ZoneOffset.UTC), audit);

  private void given(EventStatus status, Role role, UUID... teams) {
    copies.event = Optional.of(new EventCopy(EVENT, status, 1));
    copies.membership = Optional.of(new Membership(EVENT, USER, role, Status.Active, Set.of(teams), 1));
  }

  @Test
  @DisplayName("US-41 AC-2 an EventAdmin's route is stored with who added it and when")
  void stored() {
    given(EventStatus.Published, Role.EventAdmin);

    var route = service.addBusRoute(EVENT, USER, ROUTE);

    assertThat(route.eventId()).isEqualTo(EVENT);
    assertThat(route.mode()).isEqualTo(TransportMode.ExternalBus);
    assertThat(route.externalRoute()).isEqualTo("500");
    assertThat(route.name()).isEqualTo("Hospital S. João");
    assertThat(route.version()).isEqualTo(1);
    assertThat(route.departures()).isEmpty();
    assertThat(options.added).singleElement().satisfies(added -> {
      assertThat(added.optionId()).isEqualTo(route.optionId());
      assertThat(added.addedAt()).isEqualTo(NOW);
      assertThat(added.addedBy()).isEqualTo(USER);
    });
    assertThat(options.limit).isEqualTo(NewBusRoute.MAX_PER_EVENT);
  }

  @Test
  @DisplayName("US-37 D9 a bus route's stops are checked against the copy and stored with it")
  void routeStops() {
    given(EventStatus.Published, Role.EventAdmin);
    var withStop = new NewBusRoute("500", null, List.of(STOP));

    assertThatThrownBy(() -> service.addBusRoute(EVENT, USER, withStop)).isInstanceOf(UnknownStopException.class);

    copies.liveStops.add(STOP);
    assertThat(service.addBusRoute(EVENT, USER, withStop).stopPoiIds()).containsExactly(STOP);
    assertThat(options.stops).containsExactly(STOP);
  }

  @Test
  @DisplayName("US-41 D3 a member of a team with Transport.Edit adds a route")
  void teamMember() {
    given(EventStatus.Draft, Role.RegularUser, TEAM);
    copies.teams.put(TEAM, new Team(TEAM, EVENT, Set.of(Permission.TRANSPORT_EDIT), false, 1));

    assertThat(service.addBusRoute(EVENT, USER, ROUTE).externalRoute()).isEqualTo("500");
  }

  @Test
  @DisplayName("US-41 AC-3 an outsider gets 404, whatever they send")
  void outsider() {
    copies.event = Optional.of(new EventCopy(EVENT, EventStatus.Published, 1));

    assertThatThrownBy(() -> service.addBusRoute(EVENT, USER, ROUTE)).isInstanceOf(EventNotFoundException.class);
    assertThatThrownBy(() -> service.addShuttle(EVENT, USER, SHUTTLE)).isInstanceOf(EventNotFoundException.class);
    assertThat(options.added).isEmpty();
    assertThat(options.shuttles).isEmpty();
    var refusal = new Entry(USER, EVENT, NOW, Refusal.NOT_A_MEMBER);
    assertThat(audit.refusals).containsExactly(refusal, refusal);
  }

  @Test
  @DisplayName("US-14 an unknown event has no authorization refusal to audit")
  void unknownEvent() {
    assertThatThrownBy(() -> service.addBusRoute(EVENT, USER, ROUTE)).isInstanceOf(EventNotFoundException.class);
    assertThat(audit.refusals).isEmpty();
    assertThat(options.added).isEmpty();
  }

  @Test
  @DisplayName("US-14 a suspended event is concealed and audited for its active administrator")
  void suspendedEvent() {
    given(EventStatus.Suspended, Role.EventAdmin);
    assertThatThrownBy(() -> service.addBusRoute(EVENT, USER, ROUTE)).isInstanceOf(EventNotFoundException.class);
    assertThat(audit.refusals).containsExactly(new Entry(USER, EVENT, NOW, Refusal.NOT_VISIBLE));
  }

  @Test
  @DisplayName("US-41 D3 a member without Transport.Edit gets 403, also for a shuttle")
  void forbidden() {
    given(EventStatus.Published, Role.RegularUser, TEAM);
    copies.teams.put(TEAM, new Team(TEAM, EVENT, Set.of(Permission.MAP_EDIT), false, 1));

    assertThatThrownBy(() -> service.addBusRoute(EVENT, USER, ROUTE)).isInstanceOf(ForbiddenException.class);
    assertThatThrownBy(() -> service.addShuttle(EVENT, USER, SHUTTLE)).isInstanceOf(ForbiddenException.class);
    assertThatThrownBy(() -> service.change(EVENT, USER, OPTION, CHANGE)).isInstanceOf(ForbiddenException.class);
    assertThatThrownBy(() -> service.remove(EVENT, USER, OPTION)).isInstanceOf(ForbiddenException.class);
    var refusal = new Entry(USER, EVENT, NOW, Refusal.MISSING_PERMISSION);
    assertThat(audit.refusals).containsExactly(refusal, refusal, refusal, refusal);
  }

  @Test
  @DisplayName("US-41 D3 a closed event refuses a new route")
  void closed() {
    given(EventStatus.Closed, Role.EventAdmin);

    assertThatThrownBy(() -> service.addBusRoute(EVENT, USER, ROUTE)).isInstanceOf(EventClosedException.class);
    assertThat(options.added).isEmpty();
  }

  @Test
  @DisplayName("US-41 D4 a route already on the event, or one route too many, is a conflict")
  void conflicts() {
    given(EventStatus.Published, Role.EventAdmin);

    options.answer = Added.TAKEN;
    assertThatThrownBy(() -> service.addBusRoute(EVENT, USER, ROUTE)).isInstanceOf(BusRouteTakenException.class);
    options.answer = Added.FULL;
    assertThatThrownBy(() -> service.addBusRoute(EVENT, USER, ROUTE)).isInstanceOf(BusRouteLimitException.class);
  }

  @Test
  @DisplayName("US-41 D3 an event closed or suspended between the access check and the lock stores nothing")
  void changedBeforeTheLock() {
    given(EventStatus.Published, Role.EventAdmin);

    options.answer = Added.CLOSED;
    assertThatThrownBy(() -> service.addBusRoute(EVENT, USER, ROUTE)).isInstanceOf(EventClosedException.class);
    options.answer = Added.GONE;
    assertThatThrownBy(() -> service.addBusRoute(EVENT, USER, ROUTE)).isInstanceOf(EventNotFoundException.class);
  }

  @Test
  @DisplayName("US-37 AC-1 a shuttle is stored with its stops and departures, under the shuttle limit")
  void shuttleStored() {
    given(EventStatus.Published, Role.EventAdmin);
    copies.liveStops.add(STOP);

    var shuttle = service.addShuttle(EVENT, USER, SHUTTLE);

    assertThat(shuttle.eventId()).isEqualTo(EVENT);
    assertThat(shuttle.mode()).isEqualTo(TransportMode.Shuttle);
    assertThat(shuttle.name()).isEqualTo("Shuttle Trindade");
    assertThat(shuttle.externalRoute()).isNull();
    assertThat(shuttle.stopPoiIds()).containsExactly(STOP);
    assertThat(shuttle.departures()).containsExactly(new Departure("Trindade", NOW));
    assertThat(shuttle.version()).isEqualTo(1);
    assertThat(options.shuttles).containsExactly(shuttle);
    assertThat(options.limit).isEqualTo(NewShuttle.MAX_PER_EVENT);
    assertThat(options.by).isEqualTo(USER);
    assertThat(options.at).isEqualTo(NOW);
  }

  @Test
  @DisplayName("US-37 D5 a stop the copy does not hold, or holds as removed, refuses the shuttle")
  void unknownStop() {
    given(EventStatus.Published, Role.EventAdmin);

    assertThatThrownBy(() -> service.addShuttle(EVENT, USER, SHUTTLE)).isInstanceOf(UnknownStopException.class);
    assertThat(options.shuttles).isEmpty();
  }

  @Test
  @DisplayName("US-37 D4 a closed event, the shuttle limit, and an event changed before the lock")
  void shuttleConflicts() {
    given(EventStatus.Closed, Role.EventAdmin);
    assertThatThrownBy(() -> service.addShuttle(EVENT, USER, SHUTTLE)).isInstanceOf(EventClosedException.class);

    given(EventStatus.Published, Role.EventAdmin);
    copies.liveStops.add(STOP);
    options.answer = Added.FULL;
    assertThatThrownBy(() -> service.addShuttle(EVENT, USER, SHUTTLE)).isInstanceOf(ShuttleLimitException.class);
    options.answer = Added.CLOSED;
    assertThatThrownBy(() -> service.addShuttle(EVENT, USER, SHUTTLE)).isInstanceOf(EventClosedException.class);
    options.answer = Added.GONE;
    assertThatThrownBy(() -> service.addShuttle(EVENT, USER, SHUTTLE)).isInstanceOf(EventNotFoundException.class);
    assertThat(options.shuttles).isEmpty();
  }

  @Test
  @DisplayName("US-37 AC-3 a change replaces the name, the stops and the departures, one version later")
  void changed() {
    given(EventStatus.Published, Role.EventAdmin);
    options.stored = new StoredOption(OPTION, EVENT, TransportMode.Shuttle, "Shuttle Trindade", null, List.of(STOP),
        List.of(new Departure("Trindade", NOW)), 1, OptionStatus.scheduled());

    var changed = service.change(EVENT, USER, OPTION, CHANGE);

    assertThat(changed.name()).isEqualTo("Shuttle Boavista");
    assertThat(changed.stopPoiIds()).isEmpty();
    assertThat(changed.departures()).isEmpty();
    assertThat(changed.version()).isEqualTo(2);
    assertThat(options.changed).containsExactly(changed);
  }

  @Test
  @DisplayName("US-37 D6 an option of another event, a stale version and an event closed before the lock")
  void changeConflicts() {
    given(EventStatus.Published, Role.EventAdmin);

    assertThatThrownBy(() -> service.change(EVENT, USER, OPTION, CHANGE))
        .isInstanceOf(TransportOptionNotFoundException.class);

    options.stored = new StoredOption(OPTION, EVENT, TransportMode.Shuttle, "Shuttle", null, List.of(), List.of(), 1, OptionStatus.scheduled());
    options.write = Write.STALE;
    assertThatThrownBy(() -> service.change(EVENT, USER, OPTION, CHANGE)).isInstanceOf(OptionChangedException.class);
    options.write = Write.GONE;
    assertThatThrownBy(() -> service.change(EVENT, USER, OPTION, CHANGE))
        .isInstanceOf(TransportOptionNotFoundException.class);
    options.write = Write.CLOSED;
    assertThatThrownBy(() -> service.change(EVENT, USER, OPTION, CHANGE)).isInstanceOf(EventClosedException.class);
    options.write = Write.EVENT_GONE;
    assertThatThrownBy(() -> service.change(EVENT, USER, OPTION, CHANGE)).isInstanceOf(EventNotFoundException.class);
  }

  @Test
  @DisplayName("US-37 D5 a change that names a stop the copy does not hold is refused")
  void changeToUnknownStop() {
    given(EventStatus.Published, Role.EventAdmin);
    options.stored = new StoredOption(OPTION, EVENT, TransportMode.Shuttle, "Shuttle", null, List.of(), List.of(), 1, OptionStatus.scheduled());

    assertThatThrownBy(() -> service.change(EVENT, USER, OPTION,
        new OptionChange(1, "Shuttle", List.of(STOP), List.of()))).isInstanceOf(UnknownStopException.class);
    assertThat(options.changed).isEmpty();
  }

  @Test
  @DisplayName("US-37 AC-3 a removal takes the option; an unknown one and a closed event are refused")
  void removed() {
    given(EventStatus.Published, Role.EventAdmin);
    options.stored = new StoredOption(OPTION, EVENT, TransportMode.Shuttle, "Shuttle", null, List.of(), List.of(), 1, OptionStatus.scheduled());

    service.remove(EVENT, USER, OPTION);
    assertThat(options.removed).containsExactly(OPTION);

    options.write = Write.GONE;
    assertThatThrownBy(() -> service.remove(EVENT, USER, OPTION))
        .isInstanceOf(TransportOptionNotFoundException.class);
    options.write = Write.CLOSED;
    assertThatThrownBy(() -> service.remove(EVENT, USER, OPTION)).isInstanceOf(EventClosedException.class);
    options.write = Write.EVENT_GONE;
    assertThatThrownBy(() -> service.remove(EVENT, USER, OPTION)).isInstanceOf(EventNotFoundException.class);

    given(EventStatus.Closed, Role.EventAdmin);
    assertThatThrownBy(() -> service.remove(EVENT, USER, OPTION)).isInstanceOf(EventClosedException.class);
  }

  @Test
  @DisplayName("US-37 D6 a bus route keeps no departures and may lose its name; a shuttle may not")
  void modeRules() {
    given(EventStatus.Published, Role.EventAdmin);
    options.stored = new StoredOption(OPTION, EVENT, TransportMode.ExternalBus, "Hospital", "500", List.of(),
        List.of(), 1, OptionStatus.scheduled());

    assertThat(service.change(EVENT, USER, OPTION, new OptionChange(1, null, List.of(), List.of())).name()).isNull();
    assertThatThrownBy(() -> service.change(EVENT, USER, OPTION,
        new OptionChange(1, "Hospital", List.of(), List.of(new Departure("Trindade", NOW)))))
        .isInstanceOf(InvalidTransportOptionException.class);

    options.stored = new StoredOption(OPTION, EVENT, TransportMode.Shuttle, "Shuttle", null, List.of(), List.of(), 1, OptionStatus.scheduled());
    assertThatThrownBy(() -> service.change(EVENT, USER, OPTION, new OptionChange(1, null, List.of(), List.of())))
        .isInstanceOf(InvalidTransportOptionException.class);
  }

  @Test
  @DisplayName("US-38 AC-1 a delay and a cancellation are stored with the clock's time and the caller")
  void shuttleStatus() {
    given(EventStatus.Published, Role.EventAdmin);
    options.stored = new StoredOption(OPTION, EVENT, TransportMode.Shuttle, "Shuttle", null, List.of(),
        List.of(new Departure("Trindade", NOW)), 1, OptionStatus.scheduled());

    var delayed = service.delay(EVENT, USER, OPTION,
        ShuttleDelay.of(15, List.of(new Departure("Trindade", NOW)), "driver on the way"));

    assertThat(delayed.status().status()).isEqualTo(ShuttleStatus.Delayed);
    assertThat(delayed.status().changedAt()).isEqualTo(NOW);
    assertThat(delayed.departures()).containsExactly(new Departure("Trindade", NOW, NOW.plusSeconds(900)));
    assertThat(options.statusWritten).containsExactly(delayed);
    assertThat(options.by).isEqualTo(USER);

    options.stored = delayed;
    var cancelled = service.cancel(EVENT, USER, OPTION);
    assertThat(cancelled.status().status()).isEqualTo(ShuttleStatus.Cancelled);
  }

  @Test
  @DisplayName("#331 D3 a departure the shuttle does not have refuses the delay, and nothing is written")
  void unknownDeparture() {
    given(EventStatus.Published, Role.EventAdmin);
    options.stored = new StoredOption(OPTION, EVENT, TransportMode.Shuttle, "Shuttle", null, List.of(),
        List.of(new Departure("Trindade", NOW)), 1, OptionStatus.scheduled());
    var delay = ShuttleDelay.of(15, List.of(new Departure("Trindade", NOW), new Departure("Boavista", NOW)), null);

    assertThatThrownBy(() -> service.delay(EVENT, USER, OPTION, delay)).isInstanceOf(UnknownDepartureException.class);
    assertThat(options.statusWritten).isEmpty();
  }

  @Test
  @DisplayName("US-38 D2, D4, D6 a bus route, a cancelled shuttle, an unknown option and a closed event are refused")
  void shuttleStatusRefusals() {
    given(EventStatus.Published, Role.EventAdmin);
    var delay = ShuttleDelay.of(15, List.of(new Departure("Trindade", NOW)), null);

    assertThatThrownBy(() -> service.delay(EVENT, USER, OPTION, delay))
        .isInstanceOf(TransportOptionNotFoundException.class);

    options.stored = new StoredOption(OPTION, EVENT, TransportMode.ExternalBus, "Hospital", "500", List.of(),
        List.of(), 1, OptionStatus.scheduled());
    assertThatThrownBy(() -> service.delay(EVENT, USER, OPTION, delay))
        .isInstanceOf(InvalidTransportOptionException.class);
    assertThatThrownBy(() -> service.cancel(EVENT, USER, OPTION))
        .isInstanceOf(InvalidTransportOptionException.class);

    options.stored = new StoredOption(OPTION, EVENT, TransportMode.Shuttle, "Shuttle", null, List.of(), List.of(), 1,
        new OptionStatus(ShuttleStatus.Cancelled, null, null, NOW));
    assertThatThrownBy(() -> service.delay(EVENT, USER, OPTION, delay))
        .isInstanceOf(ShuttleCancelledException.class);

    options.write = Write.CLOSED;
    assertThatThrownBy(() -> service.cancel(EVENT, USER, OPTION)).isInstanceOf(EventClosedException.class);
    options.write = Write.EVENT_GONE;
    assertThatThrownBy(() -> service.cancel(EVENT, USER, OPTION)).isInstanceOf(EventNotFoundException.class);
    options.write = Write.GONE;
    assertThatThrownBy(() -> service.cancel(EVENT, USER, OPTION))
        .isInstanceOf(TransportOptionNotFoundException.class);
    assertThat(options.statusWritten).isEmpty();

    given(EventStatus.Closed, Role.EventAdmin);
    assertThatThrownBy(() -> service.cancel(EVENT, USER, OPTION)).isInstanceOf(EventClosedException.class);
  }

  private static final class FakeOptions implements TransportOptions {
    Added answer = Added.ADDED;
    Write write = Write.DONE;
    StoredOption stored;
    final List<BusRoute> added = new ArrayList<>();
    final List<StoredOption> shuttles = new ArrayList<>();
    final List<StoredOption> changed = new ArrayList<>();
    final List<UUID> removed = new ArrayList<>();
    final List<UUID> stops = new ArrayList<>();
    final List<StoredOption> statusWritten = new ArrayList<>();
    int limit;
    UUID by;
    Instant at;

    @Override
    public Added addBusRoute(BusRoute route, List<UUID> stopPoiIds, int limit) {
      this.limit = limit;
      if (answer == Added.ADDED) {
        added.add(route);
        stops.addAll(stopPoiIds);
      }
      return answer;
    }

    @Override
    public Added addShuttle(StoredOption shuttle, UUID by, Instant at, int limit) {
      this.limit = limit;
      this.by = by;
      this.at = at;
      if (answer == Added.ADDED) {
        shuttles.add(shuttle);
      }
      return answer;
    }

    @Override
    public Optional<StoredOption> find(UUID eventId, UUID optionId) {
      return Optional.ofNullable(stored)
          .filter(option -> option.eventId().equals(eventId) && option.optionId().equals(optionId));
    }

    @Override
    public Optional<StoredOption> findForWriting(UUID eventId, UUID optionId) {
      return find(eventId, optionId);
    }

    @Override
    public Write change(StoredOption updated, UUID by, Instant at) {
      if (write == Write.DONE) {
        changed.add(updated);
        stored = updated; // The row the service reads again after the write, as the adapter leaves it
      }
      return write;
    }

    @Override
    public Write remove(UUID eventId, UUID optionId) {
      if (write == Write.DONE) {
        removed.add(optionId);
      }
      return write;
    }

    @Override
    public Write setStatus(StoredOption shuttle, UUID by, Instant at) {
      this.by = by;
      this.at = at;
      if (write == Write.DONE) {
        statusWritten.add(shuttle);
        stored = shuttle;
      }
      return write;
    }

    @Override
    public List<ListedOption> list(UUID eventId) {
      throw new UnsupportedOperationException();
    }

    @Override
    public List<BusRoute> busRoutes(UUID eventId) {
      return added.stream().filter(r -> r.eventId().equals(eventId)).toList();
    }
  }
}
