package pt.isep.labdsof.events.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import pt.isep.labdsof.events.application.AccessAudit.Refusal;
import pt.isep.labdsof.events.application.InMemoryPorts.EntranceAudited;
import pt.isep.labdsof.events.application.InMemoryPorts.Refused;
import pt.isep.labdsof.events.domain.DateRange;
import pt.isep.labdsof.events.domain.EntranceState;
import pt.isep.labdsof.events.domain.EntranceStatus;
import pt.isep.labdsof.events.domain.Event;
import pt.isep.labdsof.events.domain.EventStatus;
import pt.isep.labdsof.events.domain.MapSourceType;
import pt.isep.labdsof.events.domain.Membership;
import pt.isep.labdsof.events.domain.Membership.Role;
import pt.isep.labdsof.events.domain.Membership.Status;
import pt.isep.labdsof.events.domain.Permission;
import pt.isep.labdsof.events.domain.PoiType;
import pt.isep.labdsof.events.domain.PointOfInterest;
import pt.isep.labdsof.events.domain.Team;
import pt.isep.labdsof.events.domain.TeamPermission;
import pt.isep.labdsof.events.domain.VenueMapVersion;

class EntranceServiceTest {

  private static final Instant NOW = Instant.parse("2027-05-02T22:15:30Z");
  private static final DateRange DATES = new DateRange(LocalDate.of(2027, 5, 2), LocalDate.of(2027, 5, 9));

  private final InMemoryPorts ports = new InMemoryPorts();
  private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
  private final EntranceService service =
      new EntranceService(new EventReader(ports, ports, ports, ports, clock), ports, ports, clock);
  private final UUID event = UUID.randomUUID();

  private UUID memberWith(Permission permission) {
    var user = UUID.randomUUID();
    var teamId = UUID.randomUUID();
    ports.teams.put(teamId, Team.created(teamId, event, "Team " + permission.code())
        .withPermissions(List.of(new TeamPermission(permission, Set.of()))));
    ports.upsertIfNewer(new Membership(event, user, Role.RegularUser, Status.Active, Set.of(teamId), 1));
    return user;
  }

  private PointOfInterest mapWith(EventStatus status, PoiType type) {
    ports.events.put(event, new Event(event, "Queima das Fitas 2027", "FAP", DATES, "", status,
        status == EventStatus.Suspended ? EventStatus.Published : null,
        status == EventStatus.Draft ? null : "CODE", 1));
    ports.add(VenueMapVersion.uploaded(event, 1, MapSourceType.PNG, 1024, NOW, UUID.randomUUID()));
    var point = PointOfInterest.placed(UUID.randomUUID(), event, 1, type, "Porta 2", 0.25, 0.75);
    ports.addPoint(point, UUID.randomUUID(), NOW);
    return point;
  }

  private void assertNothingSet() {
    assertThat(ports.points).allSatisfy(point -> assertThat(point.entrance()).isNull());
    assertThat(ports.entranceAudits).isEmpty();
  }

  @Test
  @DisplayName("US-59 AC-1 a member with Entrances.Update sets Gate 2 to long queue, saved with the time")
  void setsTheStatus() {
    var gate = mapWith(EventStatus.Published, PoiType.Entrance);
    var ines = memberWith(Permission.ENTRANCES_UPDATE);

    var set = service.set(ines, event, 1, gate.poiId(), EntranceState.LongQueue);

    var status = new EntranceStatus(EntranceState.LongQueue, NOW, ines);
    assertThat(set).isEqualTo(gate.withEntrance(status));
    assertThat(set.version()).isEqualTo(gate.version());
    assertThat(ports.livePointsOf(event, 1)).containsExactly(set);
    assertThat(ports.entranceAudits).containsExactly(new EntranceAudited(event, 1, gate.poiId(), status));
    assertThat(ports.published).as("D3: no other service needs it").isEmpty();
  }

  @ParameterizedTest
  @EnumSource(value = Permission.class, names = "ENTRANCES_UPDATE", mode = EnumSource.Mode.EXCLUDE)
  @DisplayName("US-59 AC-1 no other permission sets a status")
  void otherPermissionsAreRefused(Permission permission) {
    var gate = mapWith(EventStatus.Published, PoiType.Entrance);
    var member = memberWith(permission);

    assertThatThrownBy(() -> service.set(member, event, 1, gate.poiId(), EntranceState.Closed))
        .isInstanceOf(ForbiddenException.class);
    assertNothingSet();
  }

  @ParameterizedTest
  @EnumSource(value = EventStatus.class, names = {"Suspended", "Closed"})
  @DisplayName("US-59 D6 an event that is suspended or closed takes no status")
  void closedEvents(EventStatus status) {
    var gate = mapWith(status, PoiType.Entrance);
    var admin = UUID.randomUUID();
    ports.upsertIfNewer(new Membership(event, admin, Role.EventAdmin, Status.Active, Set.of(), 1));

    assertThatThrownBy(() -> service.set(admin, event, 1, gate.poiId(), EntranceState.Closed))
        .isInstanceOf(EventNotOpenException.class);
    assertNothingSet();
  }

  @Test
  @DisplayName("US-59 D1 a point that is not an entrance, an unknown one and another map version are the same 404")
  void notAnEntrance() {
    var stage = mapWith(EventStatus.Published, PoiType.Stage);
    var ines = memberWith(Permission.ENTRANCES_UPDATE);

    assertThatThrownBy(() -> service.set(ines, event, 1, stage.poiId(), EntranceState.Closed))
        .isInstanceOf(EventNotFoundException.class);
    assertThatThrownBy(() -> service.set(ines, event, 1, UUID.randomUUID(), EntranceState.Closed))
        .isInstanceOf(EventNotFoundException.class);
    assertThatThrownBy(() -> service.set(ines, event, 2, stage.poiId(), EntranceState.Closed))
        .isInstanceOf(EventNotFoundException.class);

    assertThat(ports.refusals).extracting(Refused::refusal)
        .containsExactly(Refusal.NO_SUCH_POINT, Refusal.NO_SUCH_POINT, Refusal.NO_SUCH_MAP_VERSION);
    assertNothingSet();
  }

  @Test
  @DisplayName("US-59 D1 an entrance removed while its status is being set is a 404 that is not a refusal")
  void removedMeanwhile() {
    var gate = mapWith(EventStatus.Published, PoiType.Entrance);
    var ines = memberWith(Permission.ENTRANCES_UPDATE);
    ports.entranceVanishesOnWrite = true;

    assertThatThrownBy(() -> service.set(ines, event, 1, gate.poiId(), EntranceState.Closed))
        .isInstanceOf(EventNotFoundException.class);
    assertThat(ports.refusals).isEmpty();
    assertNothingSet();
  }
}
