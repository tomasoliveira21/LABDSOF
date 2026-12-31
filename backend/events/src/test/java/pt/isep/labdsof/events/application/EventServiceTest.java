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
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import pt.isep.labdsof.events.application.AccessAudit.Refusal;
import pt.isep.labdsof.events.application.InMemoryPorts.Created;
import pt.isep.labdsof.events.application.InMemoryPorts.EventWrite;
import pt.isep.labdsof.events.application.InMemoryPorts.PlatformRefused;
import pt.isep.labdsof.events.application.InMemoryPorts.Published;
import pt.isep.labdsof.events.application.InMemoryPorts.Refused;
import pt.isep.labdsof.events.domain.DateRange;
import pt.isep.labdsof.events.domain.Event;
import pt.isep.labdsof.events.domain.EventNotClosableException;
import pt.isep.labdsof.events.domain.EventNotDraftException;
import pt.isep.labdsof.events.domain.EventNotSuspendableException;
import pt.isep.labdsof.events.domain.EventNotSuspendedException;
import pt.isep.labdsof.events.domain.EventStatus;
import pt.isep.labdsof.events.domain.GlobalRole;
import pt.isep.labdsof.events.domain.GlobalRoleGrant;
import pt.isep.labdsof.events.domain.InvalidEventException;
import pt.isep.labdsof.events.domain.Membership;
import pt.isep.labdsof.events.domain.Membership.Role;
import pt.isep.labdsof.events.domain.Membership.Status;

/**
 * US-11 publishing an event, US-10 editing it, US-13 closing it and US-09 suspending and reactivating it, with
 * the ports faked (spec §4 F2).
 */
class EventServiceTest {

  private static final Instant NOW = Instant.parse("2027-05-08T23:14:05Z");
  private static final String CODE = "JOIN-CODE-1";
  private static final DateRange DATES = new DateRange(LocalDate.of(2027, 5, 2), LocalDate.of(2027, 5, 9));

  private final InMemoryPorts ports = new InMemoryPorts();
  private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
  private final EventService service = new EventService(new EventReader(ports, ports, ports, ports, clock), ports, ports,
      ports, ports, ports, clock);
  private final UUID admin = UUID.randomUUID();

  private Event event(EventStatus status) {
    var event = new Event(UUID.randomUUID(), "Queima das Fitas 2027", "FAP", DATES, "Semana academica", status,
        status == EventStatus.Suspended ? EventStatus.Published : null,
        status == EventStatus.Draft ? null : "OLD-CODE", 1);
    ports.events.put(event.eventId(), event);
    return event;
  }

  private void member(Event event, UUID user, Role role, Status status) {
    ports.upsertIfNewer(new Membership(event.eventId(), user, role, status, Set.of(), 1));
  }

  private Event draftOfAdmin() {
    var event = event(EventStatus.Draft);
    member(event, admin, Role.EventAdmin, Status.Active);
    return event;
  }

  private void assertNothingHappened() {
    assertThat(ports.eventWrites).isEmpty();
    assertThat(ports.published).isEmpty();
    assertThat(ports.publishes).isEmpty();
    assertThat(ports.statusChanges).isEmpty();
    assertThat(ports.edits).isEmpty();
  }

  /** An event of {@code status} whose EventAdmin is {@link #admin}, for the edit of US-10. */
  private Event eventOfAdmin(EventStatus status) {
    var event = event(status);
    member(event, admin, Role.EventAdmin, Status.Active);
    return event;
  }

  /** A suspended event that came from {@code previous}, stored as the row holds it (US-09). */
  private Event suspendedFrom(EventStatus previous) {
    var event = new Event(UUID.randomUUID(), "Queima das Fitas 2027", "FAP", DATES, "Semana academica",
        EventStatus.Suspended, previous, previous == EventStatus.Draft ? null : "OLD-CODE", 1);
    ports.events.put(event.eventId(), event);
    return event;
  }

  private UUID farolAdmin() {
    var farolAdmin = UUID.randomUUID();
    ports.farolAdmin(farolAdmin);
    return farolAdmin;
  }

  @ParameterizedTest(name = "{0}")
  @EnumSource(value = EventStatus.class, names = {"Draft", "Published"})
  @DisplayName("US-10 AC-1 the EventAdmin edits a draft or a published event, which is stored, published and recorded")
  void theEventAdminEditsADraftOrAPublishedEvent(EventStatus status) {
    var event = eventOfAdmin(status);
    var moved = new DateRange(LocalDate.of(2027, 6, 1), LocalDate.of(2027, 6, 3));

    var view = service.edit(admin, event.eventId(), 1, "Queima 2028", moved.start(), moved.end(), "Outra semana");

    assertThat(view).extracting(EventView::name, EventView::dates, EventView::description, EventView::status,
        EventView::version).containsExactly("Queima 2028", moved, "Outra semana", status, 2L);
    assertThat(ports.findById(event.eventId()).orElseThrow())
        .isEqualTo(event.edited("Queima 2028", moved, "Outra semana"));
    assertThat(ports.eventWrites).containsExactly(new EventWrite(event.eventId(), admin, NOW, 2));
    assertThat(ports.published).singleElement()
        .extracting(OutgoingEvent::type, OutgoingEvent::payload)
        .containsExactly("EventChanged", EventEvents.payload(view(event, "Queima 2028", moved, status)));
    assertThat(ports.edits).containsExactly(new InMemoryPorts.Edited(admin, event.eventId(), NOW,
        List.of("name", "dates", "description"), 2));
  }

  private Event view(Event event, String name, DateRange dates, EventStatus status) {
    return new Event(event.eventId(), name, "FAP", dates, "Outra semana", status, event.previousStatus(),
        event.joinCode(), 2);
  }

  @Test
  @DisplayName("US-10 AC-1 an edit names only the fields it changed, and the line never carries a value")
  void anEditRecordsOnlyTheFieldsItChanged() {
    var event = eventOfAdmin(EventStatus.Published);

    service.edit(admin, event.eventId(), 1, "Queima 2028", null, null, null);

    assertThat(ports.edits).singleElement()
        .extracting(InMemoryPorts.Edited::fields, InMemoryPorts.Edited::version)
        .containsExactly(List.of("name"), 2L);
    assertThat(ports.edits.getFirst().fields()).doesNotContain("Queima 2028");
  }

  @Test
  @DisplayName("US-10 AC-1 an edit that asks for nothing, or moves one end of the dates, writes nothing")
  void anEditThatAsksForNothingWritesNothing() {
    var event = eventOfAdmin(EventStatus.Published);

    assertThatThrownBy(() -> service.edit(admin, event.eventId(), 1, null, null, null, null))
        .isInstanceOf(InvalidEventException.class);
    assertThatThrownBy(() -> service.edit(admin, event.eventId(), 1, null, LocalDate.of(2027, 6, 1), null, null))
        .isInstanceOf(InvalidEventException.class);
    assertThatThrownBy(() -> service.edit(admin, event.eventId(), 1, null, null, LocalDate.of(2027, 6, 3), null))
        .isInstanceOf(InvalidEventException.class);
    assertThatThrownBy(() -> service.edit(admin, event.eventId(), 1, null,
        LocalDate.of(2027, 6, 3), LocalDate.of(2027, 6, 1), null)).isInstanceOf(InvalidEventException.class);
    assertNothingHappened();
  }

  @ParameterizedTest(name = "from {0} to {1}: allowed {2}")
  @CsvSource({
      "2027-05-20, 2027-05-08, false", // yesterday in Lisbon, still today in UTC
      "2027-05-20, 2026-05-20, false", // the mistyped year
      "2027-05-20, 2027-05-09, true", // today
      "2027-05-03, 2027-05-03, true", // over, and sent unchanged
      "2027-05-03, 2027-05-04, true", // over, and corrected to a later day
      "2027-05-03, 2027-05-02, false"})
  @DisplayName("346 AC-5 an end date is not moved back to a day that has passed")
  void anEndDateIsNotMovedIntoThePast(LocalDate current, LocalDate end, boolean allowed) {
    var start = LocalDate.of(2026, 5, 1);
    var event = new Event(UUID.randomUUID(), "Queima das Fitas 2027", "FAP", new DateRange(start, current), "",
        EventStatus.Published, "OLD-CODE", 1);
    ports.events.put(event.eventId(), event);
    member(event, admin, Role.EventAdmin, Status.Active);

    if (allowed) {
      assertThat(service.edit(admin, event.eventId(), 1, null, start, end, null).dates().end()).isEqualTo(end);
    } else {
      assertThatThrownBy(() -> service.edit(admin, event.eventId(), 1, null, start, end, null))
          .isInstanceOf(InvalidEventException.class)
          .hasMessage("the end date cannot be moved back to a day that has passed");
      assertNothingHappened();
    }
  }

  @Test
  @DisplayName("US-10 AC-1 an edit that sets the values the event already has is still a version and an event")
  void anEditThatChangesNothingStillCostsAVersion() {
    var event = eventOfAdmin(EventStatus.Published);

    var view = service.edit(admin, event.eventId(), 1, event.name(), DATES.start(), DATES.end(),
        event.description());

    assertThat(view.version()).isEqualTo(2);
    assertThat(ports.published).hasSize(1);
    assertThat(ports.edits).hasSize(1);
  }

  @ParameterizedTest(name = "{0}")
  @EnumSource(value = EventStatus.class, names = {"Suspended", "Closed"})
  @DisplayName("US-10 AC-1 a suspended or closed event takes no edit")
  void aSuspendedOrClosedEventTakesNoEdit(EventStatus status) {
    var event = eventOfAdmin(status);

    assertThatThrownBy(() -> service.edit(admin, event.eventId(), 1, "Queima 2028", null, null, null))
        .isInstanceOf(EventNotOpenException.class);
    assertNothingHappened();
  }

  @Test
  @DisplayName("US-10 AC-1 an edit from a version the event has moved past is a conflict, and writes nothing")
  void anEditFromAStaleVersionIsAConflict() {
    var event = eventOfAdmin(EventStatus.Published);

    assertThatThrownBy(() -> service.edit(admin, event.eventId(), 99, "Queima 2028", null, null, null))
        .isInstanceOf(EventChangedConcurrentlyException.class);
    assertNothingHappened();
  }

  @Test
  @DisplayName("US-10 AC-1 an edit that matched no row publishes and records nothing")
  void anEditThatMatchedNoRowPublishesNothing() {
    var event = eventOfAdmin(EventStatus.Published);
    ports.publishOutcome = Events.Write.CONFLICT;

    assertThatThrownBy(() -> service.edit(admin, event.eventId(), 1, "Queima 2028", null, null, null))
        .isInstanceOf(EventChangedConcurrentlyException.class);

    ports.publishOutcome = Events.Write.WRONG_STATUS;
    assertThatThrownBy(() -> service.edit(admin, event.eventId(), 1, "Queima 2028", null, null, null))
        .isInstanceOf(EventNotOpenException.class);

    ports.publishOutcome = Events.Write.GONE;
    assertThatThrownBy(() -> service.edit(admin, event.eventId(), 1, "Queima 2028", null, null, null))
        .isInstanceOf(EventNotFoundException.class);
    assertNothingHappened();
  }

  @ParameterizedTest(name = "{0}")
  @EnumSource(value = EventStatus.class, names = {"Draft", "Published"})
  @DisplayName("US-10 AC-2 a participant of a published event is refused, and one of a draft is not even told")
  void aParticipantIsRefusedAndOneOfADraftIsNotToldTheEventExists(EventStatus status) {
    var event = event(status);
    var participant = UUID.randomUUID();
    member(event, participant, Role.RegularUser, Status.Active);

    var thrown = org.assertj.core.api.Assertions.catchThrowable(
        () -> service.edit(participant, event.eventId(), 1, "Queima 2028", null, null, null));

    // Visibility runs first (US-11 D3), so a draft is a 404 and a published event the 403 of not administering it
    if (status == EventStatus.Draft) {
      assertThat(thrown).isInstanceOf(EventNotFoundException.class);
      assertThat(ports.refusals).containsExactly(new Refused(participant, event.eventId(), NOW,
          Refusal.NOT_VISIBLE));
    } else {
      assertThat(thrown).isInstanceOf(ForbiddenException.class);
      assertThat(ports.refusals).isEmpty();
    }
    assertNothingHappened();
  }

  @Test
  @DisplayName("US-10 AC-2 a non-member and a member of another event are the same not-found, and are recorded")
  void aNonMemberIsTheSameNotFound() {
    var event = event(EventStatus.Published);
    var stranger = UUID.randomUUID();

    assertThatThrownBy(() -> service.edit(stranger, event.eventId(), 1, "Queima 2028", null, null, null))
        .isInstanceOf(EventNotFoundException.class);

    assertThat(ports.refusals).containsExactly(new Refused(stranger, event.eventId(), NOW, Refusal.NOT_A_MEMBER));
    assertNothingHappened();
  }

  @Test
  @DisplayName("US-10 AC-2 an event that is not there is the same not-found for an edit, and is recorded")
  void anUnknownEventIsNotFoundForAnEdit() {
    var unknown = UUID.randomUUID();

    assertThatThrownBy(() -> service.edit(admin, unknown, 1, "Queima 2028", null, null, null))
        .isInstanceOf(EventNotFoundException.class);

    assertThat(ports.refusals).containsExactly(new Refused(admin, unknown, NOW, Refusal.NO_SUCH_EVENT));
    assertNothingHappened();
  }

  @Test
  @DisplayName("US-06 AC-1 the FarolAdmin creates a draft, with the first EventChanged, recorded and not joined")
  void creatingADraftStoresPublishesAndRecords() {
    var farolAdmin = UUID.randomUUID();
    ports.farolAdmin(farolAdmin);

    var created = service.create(farolAdmin, "Queima das Fitas 2027", "FAP", DATES.start(), DATES.end(), "Semana academica");

    assertThat(created.status()).isEqualTo(EventStatus.Draft);
    assertThat(created.joinCode()).isNull(); // only the publish generates one (US-11 D1)
    assertThat(created.name()).isEqualTo("Queima das Fitas 2027");
    assertThat(ports.inserted).singleElement()
        .satisfies(event -> assertThat(event.version()).isEqualTo(1));
    assertThat(ports.eventWrites).containsExactly(new EventWrite(created.eventId(), farolAdmin, NOW, 1));
    assertThat(ports.published).singleElement()
        .satisfies(event -> assertThat(event.type()).isEqualTo("EventChanged"));
    assertThat(ports.creations).containsExactly(new Created(farolAdmin, created.eventId(), NOW));
    // The creator is deliberately left out of the event (D3): no membership is written for them
    assertThat(ports.memberships).isEmpty();
    assertThat(ports.platformRefusals).isEmpty();
  }

  @Test
  @DisplayName("US-06 AC-2 a caller the role copy does not hold creates nothing, and the refusal is recorded")
  void aCallerWhoIsNotTheFarolAdminCreatesNothing() {
    var user = UUID.randomUUID();

    assertThatThrownBy(() -> service.create(user, "Queima", "FAP", DATES.start(), DATES.end(), null))
        .isInstanceOf(NotPlatformAdminException.class).hasMessage("not the FarolAdmin");

    assertThat(ports.inserted).isEmpty();
    assertThat(ports.platformRefusals)
        .containsExactly(new PlatformRefused(user, NOW, "createEvent"));
    assertNothingHappened();
  }

  @Test
  @DisplayName("US-06 AC-2 an EventAdmin of an event is still not the FarolAdmin, and a revoked one is not either")
  void anEventAdminIsNotTheFarolAdminAndARevokeTakesTheRoleAway() {
    var event = draftOfAdmin();
    var revoked = UUID.randomUUID();
    ports.farolAdmin(revoked);
    ports.upsertIfNewer(new GlobalRoleGrant(revoked, GlobalRole.FarolAdmin, false, 2));

    // The EventAdmin of the draft above holds no platform role: being an admin somewhere is not one
    assertThatThrownBy(() -> service.create(admin, "Queima", "FAP", DATES.start(), DATES.end(), null))
        .isInstanceOf(NotPlatformAdminException.class);
    assertThatThrownBy(() -> service.create(revoked, "Queima", "FAP", DATES.start(), DATES.end(), null))
        .isInstanceOf(NotPlatformAdminException.class);

    assertThat(event.status()).isEqualTo(EventStatus.Draft);
    assertThat(ports.inserted).isEmpty();
  }

  @Test
  @DisplayName("US-06 AC-1 a range that ends before it starts, or a missing date, is the caller's mistake")
  void anInvalidDateRangeIsTheCallersMistake() {
    var farolAdmin = UUID.randomUUID();
    ports.farolAdmin(farolAdmin);
    var start = LocalDate.of(2027, 5, 9);
    var end = LocalDate.of(2027, 5, 2);

    // Not an IllegalArgumentException, which would leave the request a 500 (D8)
    assertThatThrownBy(() -> service.create(farolAdmin, "Queima", "FAP", start, end, null))
        .isInstanceOf(InvalidEventException.class).hasMessage("an event cannot end before it starts");
    assertThatThrownBy(() -> service.create(farolAdmin, "Queima", "FAP", null, end, null))
        .isInstanceOf(InvalidEventException.class).hasMessage("dates are required");
    assertThatThrownBy(() -> service.create(farolAdmin, "Queima", "FAP", start, null, null))
        .isInstanceOf(InvalidEventException.class).hasMessage("dates are required");

    assertThat(service.create(farolAdmin, "Queima", "FAP", end, end, null).dates().start()).isEqualTo(end);
    assertThat(ports.inserted).hasSize(1); // only the single-day event above
  }

  @Test
  @DisplayName("US-07 AC-1 the FarolAdmin lists every event, and nobody else lists any")
  void theFarolAdminListsEveryEvent() {
    var farolAdmin = UUID.randomUUID();
    ports.farolAdmin(farolAdmin);
    var summary = new EventSummaryView(UUID.randomUUID(), "Queima das Fitas 2027", "FAP", DATES,
        EventStatus.Draft, List.of());
    ports.summaries.add(summary);

    assertThat(service.list(farolAdmin)).containsExactly(summary);

    var user = UUID.randomUUID();
    assertThatThrownBy(() -> service.list(user)).isInstanceOf(NotPlatformAdminException.class);
    assertThat(ports.platformRefusals)
        .containsExactly(new PlatformRefused(user, NOW, "listEvents"));
  }

  @Test
  @DisplayName("US-07 AC-1 an empty platform lists nothing rather than failing")
  void anEmptyPlatformListsNothing() {
    var farolAdmin = UUID.randomUUID();
    ports.farolAdmin(farolAdmin);

    assertThat(service.list(farolAdmin)).isEmpty();
  }

  @Test
  @DisplayName("US-11 AC-1 publishing a draft stores it, publishes EventChanged and records who and when")
  void publishingADraftStoresPublishesAndRecords() {
    var event = draftOfAdmin();

    var view = service.publish(admin, event.eventId());

    assertThat(view).isEqualTo(new EventView(event.eventId(), "Queima das Fitas 2027", "FAP", DATES,
        "Semana academica", EventStatus.Published, CODE, event.version() + 1));
    assertThat(ports.findById(event.eventId()).orElseThrow())
        .isEqualTo(event.published(CODE))
        .extracting(Event::status, Event::joinCode, Event::version)
        .containsExactly(EventStatus.Published, CODE, 2L);
    assertThat(ports.eventWrites).containsExactly(new EventWrite(event.eventId(), admin, NOW, 2));
    assertThat(ports.publishes)
        .containsExactly(new Published(admin, event.eventId(), NOW, EventStatus.Published, 2));
    assertThat(ports.published).singleElement().satisfies(published -> {
      assertThat(published.type()).isEqualTo("EventChanged");
      assertThat(published.routingKey()).isEqualTo("event.changed");
      assertThat(published.eventId()).isEqualTo(event.eventId());
      assertThat(published.actorUserId()).isEqualTo(admin.toString());
      assertThat(published.occurredAt()).isEqualTo(NOW);
      assertThat(published.payload()).containsEntry("status", "Published").containsEntry("version", 2L)
          .containsEntry("name", "Queima das Fitas 2027").containsEntry("organiserName", "FAP")
          .doesNotContainKeys("joinCode", "description");
    });
    assertThat(ports.refusals).isEmpty();
  }

  @ParameterizedTest(name = "{0}")
  @EnumSource(value = EventStatus.class, names = {"Published", "Suspended", "Closed"})
  @DisplayName("US-11 AC-1 only a draft is published")
  void onlyADraftIsPublished(EventStatus status) {
    var event = event(status);
    member(event, admin, Role.EventAdmin, Status.Active);

    assertThatThrownBy(() -> service.publish(admin, event.eventId()))
        .isInstanceOf(EventNotDraftException.class).hasMessage("event is not a draft");
    assertThat(ports.findById(event.eventId()).orElseThrow()).isEqualTo(event);
    assertNothingHappened();
  }

  @Test
  @DisplayName("US-11 AC-1 a second publish is refused and publishes nothing")
  void secondPublishIsRefused() {
    var event = draftOfAdmin();
    var published = service.publish(admin, event.eventId());

    assertThatThrownBy(() -> service.publish(admin, event.eventId())).isInstanceOf(EventNotDraftException.class);
    assertThat(ports.findById(event.eventId()).orElseThrow().joinCode()).isEqualTo(published.joinCode());
    assertThat(ports.findById(event.eventId()).orElseThrow().version()).isEqualTo(2);
    assertThat(ports.eventWrites).hasSize(1);
    assertThat(ports.published).hasSize(1);
    assertThat(ports.publishes).hasSize(1);
  }

  @Test
  @DisplayName("US-11 AC-1 an event changed between the read and the write is a conflict, and nothing is "
      + "published")
  void eventChangedBetweenTheReadAndTheWriteIsAConflict() {
    var event = draftOfAdmin();
    ports.publishOutcome = Events.Write.CONFLICT;

    assertThatThrownBy(() -> service.publish(admin, event.eventId()))
        .isInstanceOf(EventChangedConcurrentlyException.class).hasMessage("event changed concurrently");
    assertNothingHappened();
  }

  @Test
  @DisplayName("US-11 AC-1 an event another request published between the read and the write is not a draft any "
      + "more, and nothing is published")
  void eventPublishedByAnotherRequestIsNotADraftAnyMore() {
    var event = draftOfAdmin();
    ports.publishOutcome = Events.Write.WRONG_STATUS;

    assertThatThrownBy(() -> service.publish(admin, event.eventId()))
        .isInstanceOf(EventNotDraftException.class).hasMessage("event is not a draft");
    assertNothingHappened();
  }

  @Test
  @DisplayName("US-11 AC-1 an event that is gone when the write lands is the same not-found, and is recorded")
  void eventGoneOnWriteIsNotFound() {
    var event = draftOfAdmin();
    ports.publishOutcome = Events.Write.GONE;

    assertThatThrownBy(() -> service.publish(admin, event.eventId()))
        .isInstanceOf(EventNotFoundException.class);
    assertThat(ports.refusals)
        .containsExactly(new Refused(admin, event.eventId(), NOW, Refusal.NO_SUCH_EVENT));
    assertNothingHappened();
  }

  @Test
  @DisplayName("US-11 AC-1 a RegularUser cannot see a draft, so publishing it is not found")
  void regularUserCannotSeeADraft() {
    var event = event(EventStatus.Draft);
    var user = UUID.randomUUID();
    member(event, user, Role.RegularUser, Status.Active);

    assertThatThrownBy(() -> service.publish(user, event.eventId())).isInstanceOf(EventNotFoundException.class);
    assertThat(ports.refusals).containsExactly(new Refused(user, event.eventId(), NOW, Refusal.NOT_VISIBLE));
    assertNothingHappened();
  }

  @Test
  @DisplayName("US-11 AC-1 a RegularUser of a published event has no permission to publish")
  void regularUserOfAPublishedEventIsForbidden() {
    var event = event(EventStatus.Published);
    var user = UUID.randomUUID();
    member(event, user, Role.RegularUser, Status.Active);

    assertThatThrownBy(() -> service.publish(user, event.eventId())).isInstanceOf(ForbiddenException.class);
    assertThat(ports.refusals).isEmpty();
    assertNothingHappened();
  }

  @ParameterizedTest(name = "{0}")
  @EnumSource(value = EventStatus.class, names = {"Draft", "Published"})
  @DisplayName("US-09 AC-1 the FarolAdmin suspends a draft or a published event, which is stored, published and "
      + "recorded")
  void suspendingStoresPublishesAndRecords(EventStatus status) {
    var farolAdmin = farolAdmin();
    var event = event(status);

    var view = service.suspend(farolAdmin, event.eventId());

    assertThat(view.status()).isEqualTo(EventStatus.Suspended);
    // A suspended event answers no join link, whatever the row still holds (EventView)
    assertThat(view.joinCode()).isNull();
    assertThat(ports.findById(event.eventId()).orElseThrow())
        .extracting(Event::status, Event::previousStatus, Event::version, Event::joinCode)
        .containsExactly(EventStatus.Suspended, status, 2L, event.joinCode());
    assertThat(ports.eventWrites).containsExactly(new EventWrite(event.eventId(), farolAdmin, NOW, 2));
    assertThat(ports.statusChanges)
        .containsExactly(new Published(farolAdmin, event.eventId(), NOW, EventStatus.Suspended, 2));
    assertThat(ports.publishes).isEmpty(); // the publish keeps its own line (US-11 D7)
    assertThat(ports.published).singleElement().satisfies(published -> {
      assertThat(published.type()).isEqualTo("EventChanged");
      assertThat(published.actorUserId()).isEqualTo(farolAdmin.toString());
      assertThat(published.payload()).containsEntry("status", "Suspended").containsEntry("version", 2L)
          .doesNotContainKeys("joinCode", "previousStatus");
    });
  }

  @ParameterizedTest(name = "back to {0}")
  @EnumSource(value = EventStatus.class, names = {"Draft", "Published"})
  @DisplayName("US-09 AC-2 reactivating returns the event to the status it had before, published and recorded")
  void reactivatingReturnsTheEventToItsPreviousStatus(EventStatus previous) {
    var farolAdmin = farolAdmin();
    var event = suspendedFrom(previous);

    var view = service.reactivate(farolAdmin, event.eventId());

    assertThat(view.status()).isEqualTo(previous);
    // A published event gets its join link back; a draft never had one (D5)
    assertThat(view.joinCode()).isEqualTo(previous == EventStatus.Published ? "OLD-CODE" : null);
    assertThat(ports.findById(event.eventId()).orElseThrow())
        .extracting(Event::status, Event::previousStatus, Event::version)
        .containsExactly(previous, null, 2L);
    assertThat(ports.statusChanges)
        .containsExactly(new Published(farolAdmin, event.eventId(), NOW, previous, 2));
    assertThat(ports.published).singleElement().satisfies(published ->
        assertThat(published.payload()).containsEntry("status", previous.name()).containsEntry("version", 2L));
  }

  @Test
  @DisplayName("US-09 AC-2 suspending and reactivating leaves a published event exactly where it was, two "
      + "versions on")
  void suspendAndReactivateIsARoundTrip() {
    var farolAdmin = farolAdmin();
    var event = event(EventStatus.Published);

    service.suspend(farolAdmin, event.eventId());
    var back = service.reactivate(farolAdmin, event.eventId());

    assertThat(back.status()).isEqualTo(EventStatus.Published);
    assertThat(back.joinCode()).isEqualTo(event.joinCode());
    assertThat(ports.findById(event.eventId()).orElseThrow().version()).isEqualTo(3);
    assertThat(ports.statusChanges).hasSize(2);
    assertThat(ports.published).hasSize(2); // one EventChanged per status change (D5)
  }

  @ParameterizedTest(name = "{0}")
  @EnumSource(value = EventStatus.class, names = {"Suspended", "Closed"})
  @DisplayName("US-09 AC-1 only a draft or a published event is suspended")
  void onlyADraftOrAPublishedEventIsSuspended(EventStatus status) {
    var farolAdmin = farolAdmin();
    var event = status == EventStatus.Suspended ? suspendedFrom(EventStatus.Published) : event(status);

    assertThatThrownBy(() -> service.suspend(farolAdmin, event.eventId()))
        .isInstanceOf(EventNotSuspendableException.class);
    assertThat(ports.findById(event.eventId()).orElseThrow()).isEqualTo(event);
    assertNothingHappened();
  }

  @ParameterizedTest(name = "{0}")
  @EnumSource(value = EventStatus.class, names = {"Draft", "Published", "Closed"})
  @DisplayName("US-09 AC-2 only a suspended event is reactivated")
  void onlyASuspendedEventIsReactivated(EventStatus status) {
    var farolAdmin = farolAdmin();
    var event = event(status);

    assertThatThrownBy(() -> service.reactivate(farolAdmin, event.eventId()))
        .isInstanceOf(EventNotSuspendedException.class);
    assertThat(ports.findById(event.eventId()).orElseThrow()).isEqualTo(event);
    assertNothingHappened();
  }

  @ParameterizedTest(name = "{0}")
  @EnumSource(EventStatus.class)
  @DisplayName("#335 the FarolAdmin corrects the organiser's name in any status: stored, published and recorded")
  void theFarolAdminCorrectsTheOrganiserInAnyStatus(EventStatus status) {
    var farolAdmin = farolAdmin();
    var event = status == EventStatus.Suspended ? suspendedFrom(EventStatus.Published) : event(status);

    service.correctOrganiser(farolAdmin, event.eventId(), " Associação Académica ");

    var stored = ports.findById(event.eventId()).orElseThrow();
    assertThat(stored).isEqualTo(new Event(event.eventId(), event.name(), "Associação Académica", event.dates(),
        event.description(), status, event.previousStatus(), event.joinCode(), 2));
    assertThat(ports.published).singleElement().satisfies(published -> assertThat(published.payload())
        .containsEntry("organiserName", "Associação Académica").containsEntry("version", 2L));
    assertThat(ports.edits)
        .containsExactly(new InMemoryPorts.Edited(farolAdmin, event.eventId(), NOW, List.of("organiserName"), 2));
  }

  @Test
  @DisplayName("#335 only the FarolAdmin corrects it, with a valid name, on an event that is there")
  void aRefusedCorrectionOfTheOrganiserChangesNothing() {
    var event = eventOfAdmin(EventStatus.Published);
    var id = event.eventId();
    assertThatThrownBy(() -> service.correctOrganiser(admin, id, "Outra"))
        .isInstanceOf(NotPlatformAdminException.class);
    assertThat(ports.platformRefusals).containsExactly(new PlatformRefused(admin, NOW, "correctOrganiser"));

    var farolAdmin = farolAdmin();
    assertThatThrownBy(() -> service.correctOrganiser(farolAdmin, id, " "))
        .isInstanceOf(InvalidEventException.class);
    assertThatThrownBy(() -> service.correctOrganiser(farolAdmin, UUID.randomUUID(), "Outra"))
        .isInstanceOf(EventNotFoundException.class);
    ports.publishOutcome = Events.Write.CONFLICT;
    assertThatThrownBy(() -> service.correctOrganiser(farolAdmin, id, "Outra"))
        .isInstanceOf(EventChangedConcurrentlyException.class);
    assertNothingHappened();
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource({"suspendEvent", "reactivateEvent"})
  @DisplayName("US-09 AC-1 a caller who is not the FarolAdmin changes no status, and the refusal is recorded")
  void aCallerWhoIsNotTheFarolAdminChangesNoStatus(String operation) {
    var event = draftOfAdmin();
    var suspended = suspendedFrom(EventStatus.Published);
    var target = "suspendEvent".equals(operation) ? event.eventId() : suspended.eventId();

    // The EventAdmin of the event is not the FarolAdmin either: suspending is the platform's, not the event's
    assertThatThrownBy(() -> call(operation, admin, target)).isInstanceOf(NotPlatformAdminException.class);

    assertThat(ports.platformRefusals).containsExactly(new PlatformRefused(admin, NOW, operation));
    assertThat(ports.findById(target).orElseThrow().version()).isEqualTo(1);
    assertNothingHappened();
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource({"suspendEvent", "reactivateEvent"})
  @DisplayName("US-09 AC-1 an event that is not there is the same not-found for the FarolAdmin, and is recorded")
  void anUnknownEventIsTheSameNotFoundForTheFarolAdmin(String operation) {
    var farolAdmin = farolAdmin();
    var unknown = UUID.randomUUID();

    assertThatThrownBy(() -> call(operation, farolAdmin, unknown)).isInstanceOf(EventNotFoundException.class);

    assertThat(ports.refusals).containsExactly(new Refused(farolAdmin, unknown, NOW, Refusal.NO_SUCH_EVENT));
    assertNothingHappened();
  }

  @ParameterizedTest(name = "[{index}] {0} on {1}")
  @CsvSource({"WRONG_STATUS,suspendEvent", "CONFLICT,suspendEvent", "GONE,suspendEvent",
      "WRONG_STATUS,reactivateEvent", "CONFLICT,reactivateEvent", "GONE,reactivateEvent"})
  @DisplayName("US-09 AC-1 a status change that matched no row publishes and records nothing")
  void aStatusChangeThatMatchedNoRowChangesNothing(Events.Write outcome, String operation) {
    var farolAdmin = farolAdmin();
    var suspend = "suspendEvent".equals(operation);
    var event = suspend ? event(EventStatus.Published) : suspendedFrom(EventStatus.Published);
    ports.publishOutcome = outcome;

    // None of the three is reachable sequentially: they need a second request between the read and the write,
    // which is why the real outcomes live in JdbcEventsIT (US-09 D4)
    assertThatThrownBy(() -> call(operation, farolAdmin, event.eventId()))
        .isInstanceOf(switch (outcome) {
          case WRONG_STATUS -> suspend ? EventNotSuspendableException.class : EventNotSuspendedException.class;
          case CONFLICT -> EventChangedConcurrentlyException.class;
          default -> EventNotFoundException.class;
        });
    assertNothingHappened();
  }

  @Test
  @DisplayName("US-13 AC-1 closing a published event stores it, publishes it and records it")
  void closingAPublishedEventStoresPublishesAndRecords() {
    var event = eventOfAdmin(EventStatus.Published);

    var view = service.close(admin, event.eventId());

    assertThat(view.status()).isEqualTo(EventStatus.Closed);
    // A closed event answers no join link, though the row keeps the code the table requires of it (D5)
    assertThat(view.joinCode()).isNull();
    assertThat(ports.findById(event.eventId()).orElseThrow())
        .extracting(Event::status, Event::previousStatus, Event::version, Event::joinCode)
        .containsExactly(EventStatus.Closed, null, 2L, event.joinCode());
    assertThat(ports.eventWrites).containsExactly(new EventWrite(event.eventId(), admin, NOW, 2));
    assertThat(ports.statusChanges)
        .containsExactly(new Published(admin, event.eventId(), NOW, EventStatus.Closed, 2));
    assertThat(ports.publishes).isEmpty(); // the publish keeps its own line (US-11 D7)
    assertThat(ports.edits).isEmpty(); // and so does the edit (US-10 D7)
    assertThat(ports.published).singleElement().satisfies(published -> {
      assertThat(published.type()).isEqualTo("EventChanged");
      assertThat(published.actorUserId()).isEqualTo(admin.toString());
      assertThat(published.payload()).containsEntry("status", "Closed").containsEntry("version", 2L)
          .doesNotContainKeys("joinCode", "previousStatus");
    });
  }

  @ParameterizedTest(name = "{0}")
  @EnumSource(value = EventStatus.class, names = {"Draft", "Suspended", "Closed"})
  @DisplayName("US-13 AC-1 only a published event is closed")
  void onlyAPublishedEventIsClosed(EventStatus status) {
    var event = status == EventStatus.Suspended ? suspendedFrom(EventStatus.Published) : event(status);
    member(event, admin, Role.EventAdmin, Status.Active);

    assertThatThrownBy(() -> service.close(admin, event.eventId()))
        .isInstanceOf(EventNotClosableException.class);
    assertThat(ports.findById(event.eventId()).orElseThrow()).isEqualTo(event);
    assertNothingHappened();
  }

  @Test
  @DisplayName("US-13 AC-1 a participant may not close the event, and one who may not see it does not learn it "
      + "exists")
  void aParticipantMayNotCloseTheEvent() {
    var published = event(EventStatus.Published);
    var draft = event(EventStatus.Draft);
    var rita = UUID.randomUUID();
    member(published, rita, Role.RegularUser, Status.Active);
    member(draft, rita, Role.RegularUser, Status.Active);

    // The order of US-11 D3: visibility first, so a draft is the 404 of US-14 and never a 403 (D3)
    assertThatThrownBy(() -> service.close(rita, published.eventId()))
        .isInstanceOf(ForbiddenException.class);
    assertThatThrownBy(() -> service.close(rita, draft.eventId()))
        .isInstanceOf(EventNotFoundException.class);
    assertThat(ports.refusals).containsExactly(new Refused(rita, draft.eventId(), NOW, Refusal.NOT_VISIBLE));
    assertNothingHappened();
  }

  @ParameterizedTest(name = "{0}")
  @EnumSource(value = Events.Write.class, names = {"WRONG_STATUS", "CONFLICT", "GONE"})
  @DisplayName("US-13 AC-1 a close that matched no row publishes and records nothing")
  void aCloseThatMatchedNoRowChangesNothing(Events.Write outcome) {
    var event = eventOfAdmin(EventStatus.Published);
    ports.publishOutcome = outcome;

    // Not reachable sequentially: the real outcomes live in JdbcEventsIT (D4)
    assertThatThrownBy(() -> service.close(admin, event.eventId()))
        .isInstanceOf(switch (outcome) {
          case WRONG_STATUS -> EventNotClosableException.class;
          case CONFLICT -> EventChangedConcurrentlyException.class;
          default -> EventNotFoundException.class;
        });
    assertNothingHappened();
  }

  /** The operation named by the contract's operationId, so one test covers the suspend and the reactivate. */
  private void call(String operation, UUID userId, UUID eventId) {
    if ("suspendEvent".equals(operation)) {
      service.suspend(userId, eventId);
    } else {
      service.reactivate(userId, eventId);
    }
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource({"unknown event,NO_SUCH_EVENT", "non-member,NOT_A_MEMBER", "removed member,NOT_A_MEMBER",
      "admin of another event,NOT_A_MEMBER"})
  @DisplayName("US-11 AC-1 every refusal is the same not-found and is recorded")
  void everyRefusalIsTheSameNotFound(String label, Refusal refusal) {
    var event = draftOfAdmin();
    var user = UUID.randomUUID();
    var asked = event.eventId();
    switch (label) {
      case "unknown event" -> asked = UUID.randomUUID();
      case "removed member" -> member(event, user, Role.EventAdmin, Status.Removed);
      case "admin of another event" -> {
        var other = event(EventStatus.Draft);
        member(other, user, Role.EventAdmin, Status.Active);
      }
      default -> { /* a non-member has no membership copy at all */ }
    }
    var eventId = asked;

    assertThatThrownBy(() -> service.publish(user, eventId)).isInstanceOf(EventNotFoundException.class)
        .hasMessage("event not found");
    assertThat(ports.refusals).containsExactly(new Refused(user, eventId, NOW, refusal));
    assertNothingHappened();
  }
}
