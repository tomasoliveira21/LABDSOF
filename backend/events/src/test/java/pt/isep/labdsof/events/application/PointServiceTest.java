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
import pt.isep.labdsof.events.application.InMemoryPorts.Refused;
import pt.isep.labdsof.events.domain.DateRange;
import pt.isep.labdsof.events.domain.Event;
import pt.isep.labdsof.events.domain.EventStatus;
import pt.isep.labdsof.events.domain.InvalidPointException;
import pt.isep.labdsof.events.domain.InvalidReferencePointsException;
import pt.isep.labdsof.events.domain.ReferencePoint;
import pt.isep.labdsof.events.domain.ReferencePointTest;
import pt.isep.labdsof.events.application.InMemoryPorts.ReferenceAudited;
import pt.isep.labdsof.events.domain.MapSourceType;
import pt.isep.labdsof.events.domain.Membership;
import pt.isep.labdsof.events.domain.Membership.Role;
import pt.isep.labdsof.events.domain.Membership.Status;
import pt.isep.labdsof.events.domain.PoiType;
import pt.isep.labdsof.events.domain.PointOfInterest;
import pt.isep.labdsof.events.domain.Team;
import pt.isep.labdsof.events.domain.Permission;
import pt.isep.labdsof.events.domain.TeamPermission;
import pt.isep.labdsof.events.domain.VenueMapVersion;

/** US-20: the points of interest of a map, with the ports faked (spec §4 F2). */
class PointServiceTest {

  private static final Instant NOW = Instant.parse("2027-04-30T10:15:30Z");
  private static final DateRange DATES = new DateRange(LocalDate.of(2027, 5, 2), LocalDate.of(2027, 5, 9));

  private final InMemoryPorts ports = new InMemoryPorts();
  private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
  private final PointService service = new PointService(
      new EventReader(ports, ports, ports, ports, clock), ports, ports, ports, clock);

  private final UUID admin = UUID.randomUUID();
  private final UUID event = UUID.randomUUID();

  /** An open event with one map version, and an EventAdmin of it — who has every permission (features.md §4.2). */
  private void eventWithAMap(EventStatus status) {
    ports.events.put(event, new Event(event, "Queima das Fitas 2027", "FAP", DATES, "", status,
        status == EventStatus.Suspended ? EventStatus.Published : null,
        status == EventStatus.Draft ? null : "CODE", 1));
    ports.upsertIfNewer(new Membership(event, admin, Role.EventAdmin, Status.Active, Set.of(), 1));
    ports.add(VenueMapVersion.uploaded(event, 1, MapSourceType.PNG, 1024, NOW, admin));
  }

  /** A member of a live team that grants exactly {@code permission}, and nothing else. */
  private UUID memberWith(Permission permission) {
    var user = UUID.randomUUID();
    var teamId = UUID.randomUUID();
    var team = Team.created(teamId, event, "Team " + permission.code())
        .withPermissions(List.of(new TeamPermission(permission, Set.of())));
    ports.teams.put(teamId, team);
    ports.upsertIfNewer(new Membership(event, user, Role.RegularUser, Status.Active, Set.of(teamId), 1));
    return user;
  }

  private PointOfInterest placed(String name) {
    return service.place(admin, event, 1, PoiType.FirstAid, name, 0.25, 0.75);
  }

  private void assertNothingHappened() {
    assertThat(ports.pointWrites).isEmpty();
    assertThat(ports.published).isEmpty();
    assertThat(ports.pointAudits).isEmpty();
  }

  @Test
  @DisplayName("US-20 AC-1 a placed point is stored, published and recorded, live at version 1")
  void aPlacedPointIsStoredPublishedAndRecorded() {
    eventWithAMap(EventStatus.Published);

    var point = placed("Posto medico");

    assertThat(point.type()).isEqualTo(PoiType.FirstAid);
    assertThat(point.name()).isEqualTo("Posto medico");
    assertThat(point.mapVersion()).isEqualTo(1);
    assertThat(point.version()).isEqualTo(1);
    assertThat(point.deleted()).isFalse();
    assertThat(ports.livePointsOf(event, 1)).containsExactly(point);
    assertThat(ports.published).singleElement().satisfies(sent -> {
      assertThat(sent.type()).isEqualTo("PointOfInterestChanged");
      assertThat(sent.routingKey()).isEqualTo("point-of-interest.changed");
      assertThat(sent.payload()).containsEntry("deleted", false).containsEntry("mapVersion", 1)
          .containsEntry("type", "FirstAid").containsEntry("name", "Posto medico");
    });
    assertThat(ports.pointAudits).singleElement().satisfies(line -> {
      assertThat(line.action()).isEqualTo("placed");
      assertThat(line.userId()).isEqualTo(admin);
      assertThat(line.type()).isEqualTo(PoiType.FirstAid);
    });
  }

  @Test
  @DisplayName("US-20 AC-2 a point is moved and renamed, one version later, published and recorded")
  void aPointIsMovedAndRenamed() {
    eventWithAMap(EventStatus.Published);
    var point = placed("Posto medico");
    ports.published.clear();

    var changed = service.change(admin, event, 1, point.poiId(), "Posto medico norte", 0.4, 0.6);

    assertThat(changed.name()).isEqualTo("Posto medico norte");
    assertThat(changed.position().x()).isEqualTo(0.4);
    assertThat(changed.version()).isEqualTo(2);
    assertThat(ports.livePointsOf(event, 1)).containsExactly(changed);
    assertThat(ports.published).singleElement()
        .satisfies(sent -> assertThat(sent.payload()).containsEntry("version", 2L)
            .containsEntry("name", "Posto medico norte").containsEntry("deleted", false));
    assertThat(ports.pointAudits).last().satisfies(line -> assertThat(line.action()).isEqualTo("changed"));
  }

  @Test
  @DisplayName("US-20 AC-2 a removed point leaves the map as a soft delete, and the event carries deleted")
  void aRemovedPointIsSoftDeleted() {
    eventWithAMap(EventStatus.Published);
    var point = placed("Posto medico");
    ports.published.clear();

    service.remove(admin, event, 1, point.poiId());

    // The row is still there, so PointOfInterestChanged has something to carry (D4)
    assertThat(ports.livePointsOf(event, 1)).isEmpty();
    assertThat(ports.points).singleElement().satisfies(stored -> {
      assertThat(stored.deleted()).isTrue();
      assertThat(stored.version()).isEqualTo(2);
    });
    assertThat(ports.published).singleElement()
        .satisfies(sent -> assertThat(sent.payload()).containsEntry("deleted", true));
    assertThat(ports.pointAudits).last().satisfies(line -> assertThat(line.action()).isEqualTo("removed"));
  }

  @Test
  @DisplayName("US-20 AC-2 a point already removed is the same 404, and a second removal writes nothing")
  void aPointAlreadyRemovedIsNotFound() {
    eventWithAMap(EventStatus.Published);
    var point = placed("Posto medico");
    service.remove(admin, event, 1, point.poiId());
    var writes = ports.pointWrites.size();

    assertThatThrownBy(() -> service.remove(admin, event, 1, point.poiId()))
        .isInstanceOf(EventNotFoundException.class);
    assertThatThrownBy(() -> service.change(admin, event, 1, point.poiId(), "Outro", null, null))
        .isInstanceOf(EventNotFoundException.class);

    assertThat(ports.pointWrites).hasSize(writes);
  }

  @Test
  @DisplayName("US-20 AC-1 only the current map version takes writes: an older or unknown one is the same 404")
  void onlyTheCurrentVersionTakesWrites() {
    eventWithAMap(EventStatus.Published);
    var onFirst = placed("Posto medico");
    ports.add(VenueMapVersion.uploaded(event, 2, MapSourceType.PNG, 1024, NOW, admin));
    ports.pointWrites.clear();
    ports.published.clear();
    ports.pointAudits.clear();

    // Version 1 is now history: US-19 D8 keeps its points, and this story does not rewrite them
    assertThatThrownBy(() -> service.place(admin, event, 1, PoiType.Wc, "WC", 0.1, 0.1))
        .isInstanceOf(EventNotFoundException.class);
    assertThatThrownBy(() -> service.change(admin, event, 1, onFirst.poiId(), "Outro", null, null))
        .isInstanceOf(EventNotFoundException.class);
    assertThatThrownBy(() -> service.remove(admin, event, 1, onFirst.poiId()))
        .isInstanceOf(EventNotFoundException.class);
    assertThatThrownBy(() -> service.place(admin, event, 9, PoiType.Wc, "WC", 0.1, 0.1))
        .isInstanceOf(EventNotFoundException.class);

    assertNothingHappened();
    assertThat(ports.livePointsOf(event, 1)).containsExactly(onFirst); // untouched
  }

  @Test
  @DisplayName("US-20 AC-1 an event with no map version at all takes no point")
  void anEventWithNoMapTakesNoPoint() {
    ports.events.put(event, new Event(event, "Queima", "FAP", DATES, "", EventStatus.Published, "CODE", 1));
    ports.upsertIfNewer(new Membership(event, admin, Role.EventAdmin, Status.Active, Set.of(), 1));

    assertThatThrownBy(() -> service.place(admin, event, 1, PoiType.Wc, "WC", 0.1, 0.1))
        .isInstanceOf(EventNotFoundException.class);
    assertThatThrownBy(() -> service.place(admin, event, 0, PoiType.Wc, "WC", 0.1, 0.1))
        .isInstanceOf(EventNotFoundException.class);

    assertNothingHappened();
  }

  @Test
  @DisplayName("US-20 AC-1 a member with Map.Edit places, moves and removes; one without it gets 403")
  void mapEditIsWhatTheOperationsNeed() {
    eventWithAMap(EventStatus.Published);
    var editor = memberWith(Permission.MAP_EDIT);
    var outsider = memberWith(Permission.HELP_REQUESTS_TRIAGE);

    var point = service.place(editor, event, 1, PoiType.Wc, "WC norte", 0.1, 0.2);
    assertThat(service.change(editor, event, 1, point.poiId(), "WC sul", null, null).name()).isEqualTo("WC sul");

    assertThatThrownBy(() -> service.place(outsider, event, 1, PoiType.Wc, "WC", 0.1, 0.1))
        .isInstanceOf(ForbiddenException.class);
    assertThatThrownBy(() -> service.change(outsider, event, 1, point.poiId(), "WC", null, null))
        .isInstanceOf(ForbiddenException.class);
    assertThatThrownBy(() -> service.remove(outsider, event, 1, point.poiId()))
        .isInstanceOf(ForbiddenException.class);
  }

  @Test
  @DisplayName("US-20 AC-1 Transport.Edit places, changes and removes a TransportStop and no other type (D3)")
  void transportEditIsEnoughForAStopOnly() {
    eventWithAMap(EventStatus.Published);
    var transport = memberWith(Permission.TRANSPORT_EDIT);

    var stop = service.place(transport, event, 1, PoiType.TransportStop, "Paragem 1", 0.5, 0.5);
    assertThat(stop.type()).isEqualTo(PoiType.TransportStop);

    // Any other type needs Map.Edit, which this member does not have
    assertThatThrownBy(() -> service.place(transport, event, 1, PoiType.Stage, "Palco", 0.5, 0.5))
        .isInstanceOf(ForbiddenException.class);
    var stage = placed("Palco");
    assertThatThrownBy(() -> service.change(transport, event, 1, stage.poiId(), "Palco 2", null, null))
        .isInstanceOf(ForbiddenException.class);
    assertThatThrownBy(() -> service.remove(transport, event, 1, stage.poiId()))
        .isInstanceOf(ForbiddenException.class);

    assertThat(service.change(transport, event, 1, stop.poiId(), "Paragem 2", null, null).name())
        .isEqualTo("Paragem 2");
    service.remove(transport, event, 1, stop.poiId());
    assertThat(ports.findLivePoint(event, 1, stop.poiId())).isEmpty();
    assertThat(ports.findLivePoint(event, 1, stage.poiId())).contains(stage);
  }

  @ParameterizedTest(name = "{0}")
  @EnumSource(value = EventStatus.class, names = {"Suspended", "Closed"})
  @DisplayName("US-20 AC-1 an event that no longer accepts changes takes no point change")
  void aClosedOrSuspendedEventTakesNoPointChange(EventStatus status) {
    eventWithAMap(EventStatus.Published);
    var point = placed("Posto medico");
    ports.events.put(event, new Event(event, "Queima", "FAP", DATES, "", status,
        status == EventStatus.Suspended ? EventStatus.Published : null, "CODE", 2));
    ports.pointWrites.clear();
    ports.published.clear();
    ports.pointAudits.clear();

    assertThatThrownBy(() -> service.place(admin, event, 1, PoiType.Wc, "WC", 0.1, 0.1))
        .isInstanceOf(EventNotOpenException.class);
    assertThatThrownBy(() -> service.change(admin, event, 1, point.poiId(), "Outro", null, null))
        .isInstanceOf(EventNotOpenException.class);
    assertThatThrownBy(() -> service.remove(admin, event, 1, point.poiId()))
        .isInstanceOf(EventNotOpenException.class);

    assertNothingHappened();
  }

  @Test
  @DisplayName("US-20 AC-1 a non-member, a removed member and an unknown event are the same 404, recorded")
  void theRefusalsOfUs14Apply() {
    eventWithAMap(EventStatus.Published);
    var stranger = UUID.randomUUID();

    assertThatThrownBy(() -> service.place(stranger, event, 1, PoiType.Wc, "WC", 0.1, 0.1))
        .isInstanceOf(EventNotFoundException.class);
    assertThatThrownBy(() -> service.place(admin, UUID.randomUUID(), 1, PoiType.Wc, "WC", 0.1, 0.1))
        .isInstanceOf(EventNotFoundException.class);

    assertThat(ports.refusals).hasSize(2);
    assertNothingHappened();
  }

  @Test
  @DisplayName("US-20 AC-1 a wrong version and a point that is not live are recorded under their own names")
  void theRefusalsOfThisStoryAreRecordedUnderTheirOwnNames() {
    eventWithAMap(EventStatus.Published);
    var point = placed("Posto medico");
    ports.refusals.clear();

    // The same 404 to the caller, two different lines in the log: the answer hides which it was, US-14 must not
    assertThatThrownBy(() -> service.change(admin, event, 9, point.poiId(), "Outro", null, null))
        .isInstanceOf(EventNotFoundException.class);
    assertThatThrownBy(() -> service.change(admin, event, 1, UUID.randomUUID(), "Outro", null, null))
        .isInstanceOf(EventNotFoundException.class);
    assertThatThrownBy(() -> service.place(admin, event, 9, PoiType.Wc, "WC", 0.1, 0.1))
        .isInstanceOf(EventNotFoundException.class);

    assertThat(ports.refusals).extracting(Refused::refusal).containsExactly(
        Refusal.NO_SUCH_MAP_VERSION, Refusal.NO_SUCH_POINT, Refusal.NO_SUCH_MAP_VERSION);
    assertThat(ports.refusals).allMatch(refused -> refused.userId().equals(admin)
        && refused.eventId().equals(event) && refused.at().equals(NOW));
  }

  @Test
  @DisplayName("US-20 AC-1 a RegularUser member of a draft gets the same 404 as a non-member, not a 403")
  void aParticipantNeverLearnsADraftExists() {
    eventWithAMap(EventStatus.Draft);
    var participant = memberWith(Permission.MAP_EDIT);

    // The visibility of #192 D5 is checked before the permission (D6)
    assertThatThrownBy(() -> service.place(participant, event, 1, PoiType.Wc, "WC", 0.1, 0.1))
        .isInstanceOf(EventNotFoundException.class);
    assertNothingHappened();
  }

  @Test
  @DisplayName("US-20 AC-2 a change that asks for nothing costs no version and publishes nothing")
  void aChangeThatAsksForNothingCostsNothing() {
    eventWithAMap(EventStatus.Published);
    var point = placed("Posto medico");
    ports.pointWrites.clear();
    ports.published.clear();

    assertThatThrownBy(() -> service.change(admin, event, 1, point.poiId(), null, null, null))
        .isInstanceOf(InvalidPointException.class);

    assertThat(ports.pointWrites).isEmpty();
    assertThat(ports.published).isEmpty();
    assertThat(ports.livePointsOf(event, 1)).containsExactly(point);
  }

  @Test
  @DisplayName("US-20 AC-2 the loser of two changes from one read gets 409 and writes nothing")
  void theLoserOfARaceGets409() {
    eventWithAMap(EventStatus.Published);
    var point = placed("Posto medico");
    ports.published.clear();
    ports.pointWriteOutcome = VenueMaps.Write.CONFLICT;

    assertThatThrownBy(() -> service.change(admin, event, 1, point.poiId(), "Outro", null, null))
        .isInstanceOf(PointChangedConcurrentlyException.class).hasMessage("point changed concurrently");

    assertThat(ports.published).isEmpty();
  }

  @Test
  @DisplayName("US-20 AC-2 a point deleted between the read and the write is the 404 of a point that is gone")
  void aPointGoneBetweenTheReadAndTheWriteIsNotFound() {
    eventWithAMap(EventStatus.Published);
    var point = placed("Posto medico");
    ports.published.clear();
    ports.pointWriteOutcome = VenueMaps.Write.GONE;

    assertThatThrownBy(() -> service.remove(admin, event, 1, point.poiId()))
        .isInstanceOf(EventNotFoundException.class);

    assertThat(ports.published).isEmpty();
  }

  @Test
  @DisplayName("US-20 AC-1 two points of one version are both stored, each with its own id")
  void twoPointsAreBothStored() {
    eventWithAMap(EventStatus.Published);

    var first = placed("Posto medico");
    var second = service.place(admin, event, 1, PoiType.Wc, "WC norte", 0.9, 0.9);

    assertThat(first.poiId()).isNotEqualTo(second.poiId());
    assertThat(ports.livePointsOf(event, 1)).containsExactlyInAnyOrder(first, second);
    assertThat(ports.published).hasSize(2);
  }

  @Test
  @DisplayName("US-20 AC-1 the name of a point never reaches the record of the change (M-10)")
  void theNameIsNeverRecorded() {
    eventWithAMap(EventStatus.Published);

    placed("Posto do Dr. Silva");

    assertThat(ports.pointAudits).singleElement()
        .satisfies(line -> assertThat(line.toString()).doesNotContain("Silva"));
  }

  /** #251: the three reference points of the current version, as US-23 AC-2's spec names them. */
  private static final List<ReferencePoint> THREE = ReferencePointTest.GOOD;

  @Test
  @DisplayName("US-23 AC-2 setting the points writes one audit line without coordinates")
  void referencePointsAreStoredAndAudited() {
    eventWithAMap(EventStatus.Published);
    var poi = placed("Posto medico");
    ports.published.clear();

    var map = service.setReferencePoints(admin, event, 1, THREE);

    assertThat(map.version()).isEqualTo(1);
    assertThat(map.referencePoints()).isEqualTo(THREE);
    assertThat(map.pointsOfInterest()).containsExactly(poi);
    assertThat(ports.referencePointsOf(event, 1)).isEqualTo(THREE);
    assertThat(ports.referenceAudits).singleElement().isEqualTo(new ReferenceAudited(admin, event, NOW, 1));
    // Nothing on the bus: only the pages read them, through Events (D6)
    assertThat(ports.published).isEmpty();
    // Set again: the new three replace the old
    var moved = List.of(THREE.get(1), THREE.get(2), THREE.get(0));
    assertThat(service.setReferencePoints(memberWith(Permission.MAP_EDIT), event, 1, moved).referencePoints())
        .isEqualTo(moved);
    assertThat(ports.referencePointsOf(event, 1)).isEqualTo(moved);
  }

  @Test
  @DisplayName("US-23 AC-2 only Map.Edit sets the points, on the current version of an open event")
  void onlyMapEditOnTheCurrentVersion() {
    eventWithAMap(EventStatus.Published);
    ports.add(VenueMapVersion.uploaded(event, 2, MapSourceType.PNG, 1024, NOW, admin));

    assertThatThrownBy(() -> service.setReferencePoints(admin, event, 1, THREE))
        .isInstanceOf(EventNotFoundException.class);
    assertThat(ports.refusals).extracting(Refused::refusal).containsExactly(Refusal.NO_SUCH_MAP_VERSION);
    assertThatThrownBy(() -> service.setReferencePoints(memberWith(Permission.TRANSPORT_EDIT), event, 2, THREE))
        .isInstanceOf(ForbiddenException.class);
    assertThatThrownBy(() -> service.setReferencePoints(admin, event, 2, THREE.subList(0, 2)))
        .isInstanceOf(InvalidReferencePointsException.class);
    assertThat(ports.referencePointsOf(event, 1)).isEmpty();
    assertThat(ports.referencePointsOf(event, 2)).isEmpty();
    assertThat(ports.referenceAudits).isEmpty();
  }

  @ParameterizedTest
  @EnumSource(value = EventStatus.class, names = {"Suspended", "Closed"})
  @DisplayName("US-23 AC-2 only Map.Edit sets the points, on the current version of an open event")
  void notOnAClosedEvent(EventStatus status) {
    eventWithAMap(status);
    assertThatThrownBy(() -> service.setReferencePoints(admin, event, 1, THREE))
        .isInstanceOf(EventNotOpenException.class);
    assertThat(ports.referencePointsOf(event, 1)).isEmpty();
  }
}
