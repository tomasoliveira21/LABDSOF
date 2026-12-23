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
import pt.isep.labdsof.transports.domain.BusRoute;
import pt.isep.labdsof.transports.domain.Departure;
import pt.isep.labdsof.transports.domain.EventCopy;
import pt.isep.labdsof.transports.domain.EventStatus;
import pt.isep.labdsof.transports.domain.ListedOption;
import pt.isep.labdsof.transports.domain.Membership;
import pt.isep.labdsof.transports.domain.Membership.Role;
import pt.isep.labdsof.transports.domain.Membership.Status;
import pt.isep.labdsof.transports.domain.OptionStatus;
import pt.isep.labdsof.transports.domain.Permission;
import pt.isep.labdsof.transports.domain.ShuttleStatus;
import pt.isep.labdsof.transports.domain.StopName;
import pt.isep.labdsof.transports.domain.StoredOption;
import pt.isep.labdsof.transports.domain.Team;
import pt.isep.labdsof.transports.domain.TransportMode;
import pt.isep.labdsof.transports.domain.TransportStop;

/** Spec US-39 D3, D4 and D6: who reads the event's transport options, and what each caller gets of them. */
class TransportOptionListServiceTest {

  private static final Instant NOW = Instant.parse("2027-05-08T21:45:00Z");
  private static final Instant CHANGED = Instant.parse("2027-05-08T21:40:00Z");
  private static final Instant ELEVEN = Instant.parse("2027-05-08T22:00:00Z");
  private static final UUID EVENT = UUID.fromString("0b6f3c1e-5a3b-4f0e-9d0e-6a1b2c3d4e5f");
  private static final UUID USER = UUID.fromString("7c9e6679-7425-40de-944b-e07fc1f90ae7");
  private static final UUID TEAM = UUID.fromString("16fd2706-8baf-433b-82eb-8c7fada847da");
  private static final UUID SHUTTLE = UUID.fromString("5d3c8a10-0f7b-4c55-8a53-0d5c6a1f2b3c");
  private static final UUID NORTH = UUID.fromString("a1000000-0000-4000-8000-000000000001");
  private static final UUID REMOVED = UUID.fromString("a1000000-0000-4000-8000-000000000002");

  private final FakeAccessAudit audit = new FakeAccessAudit();
  private final FakeLocalCopies copies = new FakeLocalCopies();
  private final Listed options = new Listed();
  private final TransportOptionListService service =
      new TransportOptionListService(copies, options, Clock.fixed(NOW, ZoneOffset.UTC), audit);

  private void given(EventStatus status, Role role, Status membership, UUID... teams) {
    copies.event = Optional.of(new EventCopy(EVENT, status, 1));
    copies.membership = Optional.of(new Membership(EVENT, USER, role, membership, Set.of(teams), 1));
  }

  private static ListedOption delayed(UUID optionId, String note, UUID... stops) {
    return new ListedOption(new StoredOption(optionId, EVENT, TransportMode.Shuttle, "Shuttle Trindade", null,
        List.of(stops), List.of(new Departure("Trindade", ELEVEN, ELEVEN.plusSeconds(900))), 3,
        new OptionStatus(ShuttleStatus.Delayed, 15, note, CHANGED)), CHANGED);
  }

  private void stop(UUID poiId, String name, boolean deleted) {
    copies.stops.put(poiId, new TransportStop(poiId, EVENT, 1, name, 0.5, 0.5, deleted, 1));
  }

  private String noteSeen() {
    return service.list(EVENT, USER).options().getFirst().option().status().note();
  }

  @Test
  @DisplayName("US-39 AC-4 a participant gets the shuttle without the team's note, and all the rest of it")
  void participantGetsNoNote() {
    given(EventStatus.Published, Role.RegularUser, Status.Active);
    options.listed.add(delayed(SHUTTLE, "driver on the way", NORTH));

    assertThat(service.list(EVENT, USER).options()).containsExactly(delayed(SHUTTLE, null, NORTH));
    assertThat(audit.refusals).isEmpty(); // Reading the list without Transport.Edit is not a refusal
  }

  @Test
  @DisplayName("US-39 AC-4 a member of a team without Transport.Edit, or of a deleted team that had it, gets no note")
  void otherTeamsGetNoNote() {
    given(EventStatus.Published, Role.RegularUser, Status.Active, TEAM);
    options.listed.add(delayed(SHUTTLE, "driver on the way"));

    copies.teams.put(TEAM, new Team(TEAM, EVENT, Set.of(Permission.MAP_EDIT), false, 1));
    assertThat(noteSeen()).isNull();
    copies.teams.put(TEAM, new Team(TEAM, EVENT, Set.of(Permission.TRANSPORT_EDIT), true, 2));
    assertThat(noteSeen()).isNull();
    assertThat(audit.refusals).isEmpty();
  }

  @Test
  @DisplayName("US-39 D4 an EventAdmin and a member of a team with Transport.Edit get the note")
  void editorsGetTheNote() {
    options.listed.add(delayed(SHUTTLE, "driver on the way"));

    given(EventStatus.Published, Role.EventAdmin, Status.Active);
    assertThat(noteSeen()).isEqualTo("driver on the way");

    given(EventStatus.Published, Role.RegularUser, Status.Active, TEAM);
    copies.teams.put(TEAM, new Team(TEAM, EVENT, Set.of(Permission.TRANSPORT_EDIT), false, 1));
    assertThat(noteSeen()).isEqualTo("driver on the way");
  }

  @Test
  @DisplayName("US-39 D6 a stop two shuttles name comes once, and a removed one not at all")
  void stopsNamedOnce() {
    given(EventStatus.Published, Role.RegularUser, Status.Active);
    stop(NORTH, "Paragem Norte", false);
    stop(REMOVED, "Paragem Sul", true);
    options.listed.add(delayed(SHUTTLE, null, NORTH, REMOVED));
    options.listed.add(delayed(TEAM, null, NORTH));

    var transport = service.list(EVENT, USER);

    assertThat(transport.stops()).containsExactly(new StopName(NORTH, "Paragem Norte"));
    assertThat(transport.options()).extracting(item -> item.option().stopPoiIds())
        .containsExactly(List.of(NORTH, REMOVED), List.of(NORTH));
  }

  @Test
  @DisplayName("US-39 D3 an EventAdmin reads a draft, a published and a closed event; a RegularUser a published and a "
      + "closed one")
  void readers() {
    options.listed.add(delayed(SHUTTLE, null));

    for (var status : List.of(EventStatus.Draft, EventStatus.Published, EventStatus.Closed)) {
      given(status, Role.EventAdmin, Status.Active);
      assertThat(service.list(EVENT, USER).options()).as("EventAdmin, " + status).hasSize(1);
    }
    for (var status : List.of(EventStatus.Published, EventStatus.Closed)) {
      given(status, Role.RegularUser, Status.Active);
      assertThat(service.list(EVENT, USER).options()).as("RegularUser, " + status).hasSize(1);
    }
  }

  private void assertNotFound() {
    assertThatThrownBy(() -> service.list(EVENT, USER)).isInstanceOf(EventNotFoundException.class);
  }

  @Test
  @DisplayName("US-39 AC-3 an outsider and a removed member get 404, audited NOT_A_MEMBER; a RegularUser of a draft "
      + "and a member of a suspended event get 404, audited NOT_VISIBLE; an unknown event gets 404 with no audit")
  void notFound() {
    assertNotFound();
    assertThat(audit.refusals).isEmpty();

    given(EventStatus.Published, Role.EventAdmin, Status.Removed);
    assertNotFound();
    copies.membership = Optional.empty();
    assertNotFound();
    var outsider = new Entry(USER, EVENT, NOW, Refusal.NOT_A_MEMBER);
    assertThat(audit.refusals).containsExactly(outsider, outsider);

    audit.refusals.clear();
    given(EventStatus.Draft, Role.RegularUser, Status.Active);
    assertNotFound();
    given(EventStatus.Suspended, Role.EventAdmin, Status.Active);
    assertNotFound();
    var hidden = new Entry(USER, EVENT, NOW, Refusal.NOT_VISIBLE);
    assertThat(audit.refusals).containsExactly(hidden, hidden);
  }

  /** The event's options as the list reads them; this use case touches nothing else of the port. */
  private static final class Listed implements TransportOptions {
    final List<ListedOption> listed = new ArrayList<>();

    @Override
    public List<ListedOption> list(UUID eventId) {
      return eventId.equals(EVENT) ? List.copyOf(listed) : List.of();
    }

    @Override
    public Added addBusRoute(BusRoute route, List<UUID> stopPoiIds, int limit) {
      throw new UnsupportedOperationException();
    }

    @Override
    public Added addShuttle(StoredOption shuttle, UUID by, Instant at, int limit) {
      throw new UnsupportedOperationException();
    }

    @Override
    public Optional<StoredOption> find(UUID eventId, UUID optionId) {
      throw new UnsupportedOperationException();
    }

    @Override
    public Optional<StoredOption> findForWriting(UUID eventId, UUID optionId) {
      throw new UnsupportedOperationException();
    }

    @Override
    public Write change(StoredOption updated, UUID by, Instant at) {
      throw new UnsupportedOperationException();
    }

    @Override
    public Write remove(UUID eventId, UUID optionId) {
      throw new UnsupportedOperationException();
    }

    @Override
    public Write setStatus(StoredOption shuttle, UUID by, Instant at) {
      throw new UnsupportedOperationException();
    }

    @Override
    public List<BusRoute> busRoutes(UUID eventId) {
      throw new UnsupportedOperationException();
    }
  }
}
