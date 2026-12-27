package pt.isep.labdsof.transports.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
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
import pt.isep.labdsof.transports.domain.EventCopy;
import pt.isep.labdsof.transports.domain.EventStatus;
import pt.isep.labdsof.transports.domain.ImportOutcome;
import pt.isep.labdsof.transports.domain.ListedOption;
import pt.isep.labdsof.transports.domain.Membership;
import pt.isep.labdsof.transports.domain.Membership.Role;
import pt.isep.labdsof.transports.domain.Membership.Status;
import pt.isep.labdsof.transports.domain.Permission;
import pt.isep.labdsof.transports.domain.SourceImport;
import pt.isep.labdsof.transports.domain.SourceStatus;
import pt.isep.labdsof.transports.domain.StoredOption;
import pt.isep.labdsof.transports.domain.Team;

class SourceStatusServiceTest {

  private static final Instant NOW = Instant.parse("2027-05-08T23:14:05Z");
  private static final UUID EVENT = UUID.fromString("0b6f3c1e-5a3b-4f0e-9d0e-6a1b2c3d4e5f");
  private static final UUID OTHER_EVENT = UUID.fromString("3f2b8c4d-1e6a-4b7c-9d8e-0f1a2b3c4d5e");
  private static final UUID USER = UUID.fromString("7c9e6679-7425-40de-944b-e07fc1f90ae7");
  private static final UUID TEAM = UUID.fromString("16fd2706-8baf-433b-82eb-8c7fada847da");

  private final FakeAccessAudit audit = new FakeAccessAudit();
  private final FakeLocalCopies copies = new FakeLocalCopies();
  private final RecordedImports imports = new RecordedImports();
  private final Routes options = new Routes();
  private final SourceStatusService service = new SourceStatusService(copies, options, imports,
      Clock.fixed(NOW, ZoneOffset.UTC), audit, Duration.ofMinutes(5));

  private void given(EventStatus status, Role role, Status membership, UUID... teams) {
    copies.event = Optional.of(new EventCopy(EVENT, status, 1));
    copies.membership = Optional.of(new Membership(EVENT, USER, role, membership, Set.of(teams), 1));
  }

  private void route(UUID eventId, String externalRoute) {
    options.routes.add(new BusRoute(UUID.randomUUID(), eventId, externalRoute, null, NOW, USER));
  }

  /** A run of the import that ended {@code secondsAgo} before the request. */
  private void run(ImportOutcome outcome, long secondsAgo) {
    var finished = NOW.minusSeconds(secondsAgo);
    var succeeded = outcome == ImportOutcome.Succeeded;
    imports.record(new SourceImport(finished.minusMillis(300), finished, outcome, succeeded ? 12 : null,
        succeeded ? null : "the body is not NGSI v2"));
  }

  @Test
  @DisplayName("US-43 AC-1 an EventAdmin is told the source is down from the first failed run, with the last valid "
      + "time")
  void downFromTheFirstFailedRun() {
    given(EventStatus.Published, Role.EventAdmin, Status.Active);
    route(EVENT, "500");
    run(ImportOutcome.Succeeded, 60);
    run(ImportOutcome.Invalid, 30);

    var status = service.status(EVENT, USER);

    assertThat(status).isEqualTo(new SourceStatus(false, Optional.of(NOW.minusSeconds(60)), 1));
    assertThat(audit.refusals).isEmpty();
  }

  @Test
  @DisplayName("US-43 AC-2 a success after the failure answers available")
  void availableAfterTheNextSuccess() {
    given(EventStatus.Published, Role.EventAdmin, Status.Active);
    route(EVENT, "500");
    run(ImportOutcome.Succeeded, 60);
    run(ImportOutcome.Invalid, 30);
    run(ImportOutcome.Succeeded, 5);

    var status = service.status(EVENT, USER);

    assertThat(status).isEqualTo(new SourceStatus(true, Optional.of(NOW.minusSeconds(5)), 1));
  }

  @Test
  @DisplayName("US-43 D2 a member of a team with Transport.Edit reads the status; a closed event is answered")
  void teamMemberAndClosedEvent() {
    copies.teams.put(TEAM, new Team(TEAM, EVENT, Set.of(Permission.TRANSPORT_EDIT), false, 1));
    run(ImportOutcome.Succeeded, 20);

    given(EventStatus.Draft, Role.RegularUser, Status.Active, TEAM);
    assertThat(service.status(EVENT, USER).available()).isTrue();
    given(EventStatus.Closed, Role.RegularUser, Status.Active, TEAM);
    assertThat(service.status(EVENT, USER).available()).isTrue();
    given(EventStatus.Closed, Role.EventAdmin, Status.Active);
    assertThat(service.status(EVENT, USER).lastValidImportAt()).contains(NOW.minusSeconds(20));
    assertThat(audit.refusals).isEmpty();
  }

  @Test
  @DisplayName("US-43 AC-3 a member without Transport.Edit gets 403, audited MISSING_PERMISSION")
  void forbidden() {
    given(EventStatus.Published, Role.RegularUser, Status.Active, TEAM);
    copies.teams.put(TEAM, new Team(TEAM, EVENT, Set.of(Permission.MAP_EDIT), false, 1));
    assertThatThrownBy(() -> service.status(EVENT, USER)).isInstanceOf(ForbiddenException.class);

    copies.teams.put(TEAM, new Team(TEAM, EVENT, Set.of(Permission.TRANSPORT_EDIT), true, 2));
    assertThatThrownBy(() -> service.status(EVENT, USER)).isInstanceOf(ForbiddenException.class);

    var refusal = new Entry(USER, EVENT, NOW, Refusal.MISSING_PERMISSION);
    assertThat(audit.refusals).containsExactly(refusal, refusal);
  }

  @Test
  @DisplayName("US-43 AC-3 an outsider, a removed member and a suspended event get 404, audited; an unknown event "
      + "gets 404 with no audit")
  void notFound() {
    assertThatThrownBy(() -> service.status(EVENT, USER)).isInstanceOf(EventNotFoundException.class);
    assertThat(audit.refusals).isEmpty();

    copies.event = Optional.of(new EventCopy(EVENT, EventStatus.Published, 1));
    assertThatThrownBy(() -> service.status(EVENT, USER)).isInstanceOf(EventNotFoundException.class);
    given(EventStatus.Published, Role.EventAdmin, Status.Removed);
    assertThatThrownBy(() -> service.status(EVENT, USER)).isInstanceOf(EventNotFoundException.class);
    given(EventStatus.Suspended, Role.EventAdmin, Status.Active);
    assertThatThrownBy(() -> service.status(EVENT, USER)).isInstanceOf(EventNotFoundException.class);

    var notAMember = new Entry(USER, EVENT, NOW, Refusal.NOT_A_MEMBER);
    assertThat(audit.refusals).containsExactly(notAMember, notAMember,
        new Entry(USER, EVENT, NOW, Refusal.NOT_VISIBLE));
  }

  @Test
  @DisplayName("US-43 D4 busRouteCount counts the event's ExternalBus routes, 0 when there is none")
  void busRouteCount() {
    given(EventStatus.Published, Role.EventAdmin, Status.Active);
    route(OTHER_EVENT, "205");

    assertThat(service.status(EVENT, USER)).isEqualTo(new SourceStatus(false, Optional.empty(), 0));

    route(EVENT, "500");
    route(EVENT, "502");

    assertThat(service.status(EVENT, USER).busRouteCount()).isEqualTo(2);
  }

  /** The event's external bus routes, as {@link TransportOptions#busRoutes} gives them. */
  private static final class Routes implements TransportOptions {
    final List<BusRoute> routes = new ArrayList<>();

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
    public List<ListedOption> list(UUID eventId) {
      throw new UnsupportedOperationException();
    }

    @Override
    public List<BusRoute> busRoutes(UUID eventId) {
      return routes.stream().filter(r -> r.eventId().equals(eventId)).toList();
    }
  }
}
