package pt.isep.labdsof.events.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import pt.isep.labdsof.events.domain.ReferencePointTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import pt.isep.labdsof.events.application.AccessAudit.Refusal;
import pt.isep.labdsof.events.application.InMemoryPorts.Refused;
import pt.isep.labdsof.events.domain.DateRange;
import pt.isep.labdsof.events.domain.Event;
import pt.isep.labdsof.events.domain.EventStatus;
import pt.isep.labdsof.events.domain.MapPosition;
import pt.isep.labdsof.events.domain.MapSourceType;
import pt.isep.labdsof.events.domain.Membership;
import pt.isep.labdsof.events.domain.Membership.Role;
import pt.isep.labdsof.events.domain.Membership.Status;
import pt.isep.labdsof.events.domain.PoiType;
import pt.isep.labdsof.events.domain.PointOfInterest;
import pt.isep.labdsof.events.domain.VenueMapVersion;

/**
 * US-21: opening the venue map, with the ports faked (spec §4 F2). The use case is {@code MapReader}, which
 * reached {@code main} under #274 rather than under this story — so these are the first tests named after it.
 */
class MapReaderTest {

  private static final Instant NOW = Instant.parse("2027-04-30T10:15:30Z");
  private static final DateRange DATES = new DateRange(LocalDate.of(2027, 5, 2), LocalDate.of(2027, 5, 9));

  private final InMemoryPorts ports = new InMemoryPorts();
  private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
  private final EventReader events = new EventReader(ports, ports, ports, ports, clock);
  private final MapReader reader = new MapReader(events, ports, ports);
  private final UUID rita = UUID.randomUUID();

  private Event event(EventStatus status) {
    var event = new Event(UUID.randomUUID(), "Queima das Fitas 2027", "FAP", DATES, "Semana academica", status,
        status == EventStatus.Suspended ? EventStatus.Published : null,
        status == EventStatus.Draft ? null : "CODE", 1);
    ports.events.put(event.eventId(), event);
    return event;
  }

  private void member(UUID eventId, UUID user, Role role) {
    ports.upsertIfNewer(new Membership(eventId, user, role, Status.Active, Set.of(), 1));
  }

  /** A version of that event, with its PNG on the fake volume as an upload would have left it. */
  private VenueMapVersion version(UUID eventId, int number) {
    var version = VenueMapVersion.uploaded(eventId, number, MapSourceType.PNG, 2048, NOW, UUID.randomUUID());
    ports.mapVersions.add(version);
    ports.write(version.imageFile(), new byte[] {1, 2, 3});
    return version;
  }

  private PointOfInterest point(UUID eventId, int mapVersion, PoiType type, String name, boolean deleted) {
    var point = new PointOfInterest(UUID.randomUUID(), eventId, mapVersion, type, name,
        new MapPosition(0.25, 0.5), deleted, 1);
    ports.points.add(point);
    return point;
  }

  /** An event with a map and Rita as a participant of it: the starting point of most cases here. */
  private UUID published() {
    var event = event(EventStatus.Published);
    member(event.eventId(), rita, Role.RegularUser);
    version(event.eventId(), 1);
    return event.eventId();
  }

  @Test
  @DisplayName("US-21 AC-1 a member opens the map and gets the current version with every live point")
  void aMemberGetsTheCurrentVersionWithItsPoints() {
    var event = published();
    var entrance = point(event, 1, PoiType.Entrance, "Entrada principal", false);
    var firstAid = point(event, 1, PoiType.FirstAid, "Posto medico", false);

    var map = reader.current(rita, event);

    assertThat(map.version()).isEqualTo(1);
    assertThat(map.uploadedAt()).isEqualTo(NOW);
    assertThat(map.pointsOfInterest()).extracting(PointOfInterest::poiId)
        .containsExactlyInAnyOrder(entrance.poiId(), firstAid.poiId());
    // The type and the name are what the page needs: it picks the icon from the type (D2)
    assertThat(map.pointsOfInterest()).extracting(PointOfInterest::type, PointOfInterest::name)
        .containsExactlyInAnyOrder(tuple(PoiType.Entrance, "Entrada principal"),
            tuple(PoiType.FirstAid, "Posto medico"));
    assertThat(map.pointsOfInterest()).allSatisfy(poi ->
        assertThat(poi.position()).isEqualTo(new MapPosition(0.25, 0.5)));
    assertThat(ports.refusals).isEmpty();
    // #251: none until a member with Map.Edit sets them
    assertThat(map.referencePoints()).isEmpty();
  }

  @Test
  @DisplayName("US-23 AC-2 a member with Map.Edit sets the three reference points and every member reads them")
  void theReferencePointsComeWithTheMap() {
    var event = published();
    ports.setReferencePoints(event, 1, ReferencePointTest.GOOD, UUID.randomUUID(), NOW);

    assertThat(reader.current(rita, event).referencePoints()).isEqualTo(ReferencePointTest.GOOD);
  }

  @Test
  @DisplayName("US-21 AC-1 a map with no points is the map, not a missing one")
  void aMapWithNoPointsIsStillTheMap() {
    var event = published();

    var map = reader.current(rita, event);

    assertThat(map.version()).isEqualTo(1);
    assertThat(map.pointsOfInterest()).isEmpty();
  }

  @Test
  @DisplayName("US-21 AC-1 a point that was removed is not on the map")
  void aRemovedPointIsNotOnTheMap() {
    var event = published();
    var live = point(event, 1, PoiType.Wc, "WC norte", false);
    point(event, 1, PoiType.Wc, "WC desmontado", true);

    var map = reader.current(rita, event);

    // A soft delete (US-20 D4) must not leave a WC on the participant's map
    assertThat(map.pointsOfInterest()).extracting(PointOfInterest::poiId).containsExactly(live.poiId());
  }

  @Test
  @DisplayName("US-21 AC-2 after a second upload the map is the new version, with the points copied onto it")
  void aSecondUploadIsWhatTheMemberSees() {
    var event = published();
    point(event, 1, PoiType.Stage, "Palco principal", false);
    version(event, 2);
    point(event, 2, PoiType.Stage, "Palco principal", false);

    var map = reader.current(rita, event);

    assertThat(map.version()).isEqualTo(2);
    assertThat(map.pointsOfInterest()).singleElement().satisfies(poi -> {
      assertThat(poi.name()).isEqualTo("Palco principal");
      assertThat(poi.mapVersion()).isEqualTo(2);
    });
    // The version before it keeps its own point, which is what US-27 reads back
    assertThat(ports.livePointsOf(event, 1)).hasSize(1);
  }

  @Test
  @DisplayName("US-21 AC-1 an event with no map version at all is the same 404 as an unknown event")
  void anEventWithNoMapIsNotFound() {
    var event = event(EventStatus.Published);
    member(event.eventId(), rita, Role.RegularUser);

    assertThatThrownBy(() -> reader.current(rita, event.eventId()))
        .isInstanceOf(EventNotFoundException.class);
    assertThatThrownBy(() -> reader.image(rita, event.eventId(), 1, false))
        .isInstanceOf(EventNotFoundException.class);
    // The event was readable, so this is not a refusal of US-14: there is simply no map
    assertThat(ports.refusals).isEmpty();
  }

  @Test
  @DisplayName("US-21 AC-1 the image of the current version is found on the volume")
  void theImageIsFound() {
    var event = published();

    var image = reader.image(rita, event, 1, false);

    var file = VenueMapVersion.imageFileOf(event, 1);
    assertThat(image).isEqualTo(Path.of("in-memory", file));
    assertThat(reader.image(rita, event, 1, true)).isEqualTo(image);
    ports.write(MapFiles.previewOf(file), new byte[] {4});
    assertThat(reader.image(rita, event, 1, true)).isEqualTo(Path.of("in-memory", MapFiles.previewOf(file)));
    assertThat(reader.image(rita, event, 1, false)).isEqualTo(image);
    ports.delete(file);
    assertThatThrownBy(() -> reader.image(rita, event, 1, true)).isInstanceOf(EventNotFoundException.class);
  }

  @Test
  @DisplayName("US-21 AC-1 a version that does not exist, and another event's version, have no image")
  void anUnknownVersionHasNoImage() {
    var event = published();
    var other = published();
    version(other, 2);

    assertThatThrownBy(() -> reader.image(rita, event, 2, false)).isInstanceOf(EventNotFoundException.class);
    assertThatThrownBy(() -> reader.image(rita, event, 99, false)).isInstanceOf(EventNotFoundException.class);
    // Version 2 is a real version — of the other event; the lookup takes both keys
    assertThat(reader.image(rita, other, 2, false)).isNotNull();
  }

  @Test
  @DisplayName("US-21 AC-1 a row whose file is gone from the volume is a 404, not a failure")
  void aMissingFileIsNotFound() {
    var event = published();
    ports.delete(VenueMapVersion.imageFileOf(event, 1));

    // The row and the file can only disagree if the volume was reset (US-19 D9)
    assertThatThrownBy(() -> reader.image(rita, event, 1, false)).isInstanceOf(EventNotFoundException.class);
    // The metadata still reads: the version is in the database either way
    assertThat(reader.current(rita, event).version()).isEqualTo(1);
  }

  @ParameterizedTest(name = "[{index}] a RegularUser of a {0} event")
  @CsvSource({"Published, true", "Closed, true", "Draft, false", "Suspended, false"})
  @DisplayName("US-21 AC-1 a participant sees the map of the statuses they may see, and nothing of the others")
  void aParticipantSeesWhatTheyMaySee(EventStatus status, boolean visible) {
    var event = event(status);
    member(event.eventId(), rita, Role.RegularUser);
    version(event.eventId(), 1);

    if (visible) {
      // A closed event's map stays readable: its help requests and reports still point at it (D3)
      assertThat(reader.current(rita, event.eventId()).version()).isEqualTo(1);
      assertThat(reader.image(rita, event.eventId(), 1, false)).isNotNull();
      assertThat(ports.refusals).isEmpty();
    } else {
      assertThatThrownBy(() -> reader.current(rita, event.eventId()))
          .isInstanceOf(EventNotFoundException.class);
      assertThat(ports.refusals).extracting(Refused::refusal).containsOnly(Refusal.NOT_VISIBLE);
    }
  }

  @ParameterizedTest(name = "[{index}] an EventAdmin of a {0} event")
  @EnumSource(EventStatus.class)
  @DisplayName("US-21 AC-1 an EventAdmin reads the map of their event in every status")
  void anEventAdminReadsItInEveryStatus(EventStatus status) {
    var event = event(status);
    var sofia = UUID.randomUUID();
    member(event.eventId(), sofia, Role.EventAdmin);
    version(event.eventId(), 1);

    assertThat(reader.current(sofia, event.eventId()).version()).isEqualTo(1);
    assertThat(reader.image(sofia, event.eventId(), 1, false)).isNotNull();
    assertThat(ports.refusals).isEmpty();
  }

  @Test
  @DisplayName("US-21 AC-1 a non-member, another event's member, a removed member and an unknown event are the "
      + "same 404, each recorded")
  void everyRefusalIsTheSame404() {
    var event = published();
    var stranger = UUID.randomUUID();
    var otherEvent = published();
    var elsewhere = UUID.randomUUID();
    member(otherEvent, elsewhere, Role.EventAdmin);
    var removed = UUID.randomUUID();
    member(event, removed, Role.EventAdmin);
    ports.upsertIfNewer(new Membership(event, removed, Role.EventAdmin, Status.Removed, Set.of(), 2));

    for (var user : List.of(stranger, elsewhere, removed)) {
      assertThatThrownBy(() -> reader.current(user, event)).isInstanceOf(EventNotFoundException.class);
      assertThatThrownBy(() -> reader.image(user, event, 1, false)).isInstanceOf(EventNotFoundException.class);
    }
    assertThatThrownBy(() -> reader.current(rita, UUID.randomUUID()))
        .isInstanceOf(EventNotFoundException.class);

    assertThat(ports.refusals).extracting(Refused::refusal)
        .containsOnly(Refusal.NOT_A_MEMBER, Refusal.NO_SUCH_EVENT);
    assertThat(ports.refusals).allSatisfy(refused -> assertThat(refused.at()).isEqualTo(NOW));
    assertThat(ports.refusals).filteredOn(refused -> refused.refusal() == Refusal.NO_SUCH_EVENT).hasSize(1);
  }

  @Test
  @DisplayName("US-21 AC-1 a FarolAdmin who is not a member gets the same 404: the role gives no event data")
  void aFarolAdminWhoIsNotAMemberIsRefused() {
    var event = published();
    var daniel = UUID.randomUUID();
    ports.farolAdmin(daniel);

    // features.md §4.1, confirmed on 15 November 2026: the FarolAdmin reaches no event's data (US-14)
    assertThatThrownBy(() -> reader.current(daniel, event)).isInstanceOf(EventNotFoundException.class);
    assertThatThrownBy(() -> reader.image(daniel, event, 1, false)).isInstanceOf(EventNotFoundException.class);
    assertThat(ports.refusals).extracting(Refused::refusal).containsOnly(Refusal.NOT_A_MEMBER);
  }
}
