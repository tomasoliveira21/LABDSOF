package pt.isep.labdsof.events.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

class EventTest {

  @ParameterizedTest(name = "{0} -> {1}")
  @CsvSource({"Draft,false", "Published,true", "Suspended,false", "Closed,true"})
  @DisplayName("192 AC-5 participants see an event only when it is Published or Closed")
  void participantsSeePublishedAndClosed(EventStatus status, boolean visible) {
    assertThat(status.visibleToParticipants()).isEqualTo(visible);
  }

  private static Event event(EventStatus status) {
    return new Event(UUID.randomUUID(), "Queima das Fitas 2027", "FAP",
        new DateRange(LocalDate.of(2027, 5, 2), LocalDate.of(2027, 5, 9)), "Semana academica", status,
        status == EventStatus.Suspended ? EventStatus.Published : null,
        status == EventStatus.Draft ? null : "OLD-CODE", 3);
  }

  /** A suspended event that came from {@code previous}, which is what a reactivation returns it to (US-09). */
  private static Event suspendedFrom(EventStatus previous) {
    return new Event(UUID.randomUUID(), "Queima das Fitas 2027", "FAP",
        new DateRange(LocalDate.of(2027, 5, 2), LocalDate.of(2027, 5, 9)), "Semana academica",
        EventStatus.Suspended, previous, previous == EventStatus.Draft ? null : "OLD-CODE", 3);
  }

  @ParameterizedTest(name = "{0}")
  @EnumSource(value = EventStatus.class, names = {"Draft", "Published"})
  @DisplayName("US-10 AC-1 an edit changes only the details it names, one version later")
  void anEditChangesOnlyTheDetailsItNames(EventStatus status) {
    var event = event(status);
    var moved = new DateRange(LocalDate.of(2027, 6, 1), LocalDate.of(2027, 6, 3));

    assertThat(event.edited("Queima 2028", null, null))
        .isEqualTo(new Event(event.eventId(), "Queima 2028", event.organiserName(), event.dates(),
            event.description(), status, event.previousStatus(), event.joinCode(), 4));
    assertThat(event.edited(null, moved, null))
        .isEqualTo(new Event(event.eventId(), event.name(), event.organiserName(), moved, event.description(),
            status, event.previousStatus(), event.joinCode(), 4));
    assertThat(event.edited(null, null, "Outra semana"))
        .isEqualTo(new Event(event.eventId(), event.name(), event.organiserName(), event.dates(), "Outra semana",
            status, event.previousStatus(), event.joinCode(), 4));
    assertThat(event.edited("Queima 2028", moved, "Outra semana"))
        .extracting(Event::name, Event::dates, Event::description, Event::version)
        .containsExactly("Queima 2028", moved, "Outra semana", 4L);
  }

  @Test
  @DisplayName("US-10 AC-1 an edit never touches the status, the remembered status or the join code")
  void anEditNeverTouchesTheStatusOrTheJoinCode() {
    var published = event(EventStatus.Published);
    var suspended = suspendedFrom(EventStatus.Published);

    assertThat(published.edited("Queima 2028", null, null))
        .extracting(Event::status, Event::previousStatus, Event::joinCode)
        .containsExactly(EventStatus.Published, null, "OLD-CODE");
    // The domain takes the edit in any status: whether the status allows it is the use case's gate (D4)
    assertThat(suspended.edited("Queima 2028", null, null))
        .extracting(Event::status, Event::previousStatus, Event::joinCode)
        .containsExactly(EventStatus.Suspended, EventStatus.Published, "OLD-CODE");
  }

  @Test
  @DisplayName("US-10 AC-1 an empty description clears it, and an edit that asks for nothing is refused")
  void anEmptyDescriptionClearsItAndAnEmptyEditIsRefused() {
    var event = event(EventStatus.Published);

    assertThat(event.edited(null, null, "").description()).isEmpty();
    assertThat(event.edited(null, null, "").version()).isEqualTo(4);
    assertThatThrownBy(() -> event.edited(null, null, null))
        .isInstanceOf(InvalidEventException.class)
        .hasMessageContaining("an edit changes the name, the dates or the description");
    assertThat(event.version()).isEqualTo(3);
  }

  @ParameterizedTest(name = "name \"{0}\"")
  @CsvSource(value = {"''", "'   '", "NAME_101"})
  @DisplayName("US-10 AC-1 an edited event is as valid as a created one: a blank or over-long name is refused")
  void anEditedNameKeepsTheBounds(String name) {
    var event = event(EventStatus.Published);
    var edited = "NAME_101".equals(name) ? "n".repeat(101) : name;

    assertThatThrownBy(() -> event.edited(edited, null, null)).isInstanceOf(InvalidEventException.class);
  }

  @ParameterizedTest(name = "[{index}] blank \"{0}\"")
  @ValueSource(strings = {"\u3000", "\u2003", "\u2028", "\u3000\u2003", " \u3000 "})
  @DisplayName("US-10 AC-1 a name that is blank only to Unicode is refused, so no consumer can be poisoned by it")
  void aNameBlankOnlyToUnicodeIsRefused(String blank) {
    var event = event(EventStatus.Published);

    // trim() leaves all of these non-empty and the table's btrim accepts them, but Auth & Users reads the name
    // with isBlank and dead-letters the EventChanged — and then every later message for the event, the
    // suspension included, so it keeps a Published copy and goes on accepting joins (review of #337)
    assertThat(blank.trim()).isNotEmpty();
    assertThat(blank.isBlank()).isTrue();
    assertThatThrownBy(() -> event.edited(blank, null, null)).isInstanceOf(InvalidEventException.class);
    assertThatThrownBy(() -> Event.created(UUID.randomUUID(), blank, "FAP", event.dates(), ""))
        .isInstanceOf(InvalidEventException.class);
  }

  @Test
  @DisplayName("US-10 AC-1 a NUL in a name or a description is refused, because PostgreSQL cannot store it")
  void aNulIsRefused() {
    var event = event(EventStatus.Published);

    // In the middle and, as the boundary of indexOf(0) >= 0, at the very start
    for (var name : new String[] {"Queima\u00002028", "\u0000Queima 2028"}) {
      assertThatThrownBy(() -> event.edited(name, null, null)).isInstanceOf(InvalidEventException.class);
      assertThatThrownBy(() -> Event.created(UUID.randomUUID(), name, "FAP", event.dates(), ""))
          .isInstanceOf(InvalidEventException.class);
    }
    for (var description : new String[] {"Outra\u0000semana", "\u0000Outra semana"}) {
      assertThatThrownBy(() -> event.edited(null, null, description))
          .isInstanceOf(InvalidEventException.class);
    }
  }

  @Test
  @DisplayName("US-10 AC-1 an edited event keeps the description bound and the trimmed name of a created one")
  void anEditedEventKeepsTheBoundsOfACreatedOne() {
    var event = event(EventStatus.Published);

    assertThat(event.edited("  Queima 2028  ", null, null).name()).isEqualTo("Queima 2028");
    assertThat(event.edited(null, null, "d".repeat(2000)).description()).hasSize(2000);
    assertThatThrownBy(() -> event.edited(null, null, "d".repeat(2001)))
        .isInstanceOf(InvalidEventException.class);
    assertThat(event.edited("n".repeat(100), null, null).name()).hasSize(100);
  }

  @Test
  @DisplayName("US-13 AC-1 a closed event keeps its details and its join code, one version later")
  void closedEventKeepsItsDetailsAndItsJoinCode() {
    var published = event(EventStatus.Published);

    var closed = published.closed();

    assertThat(closed).isEqualTo(new Event(published.eventId(), published.name(), published.organiserName(),
        published.dates(), published.description(), EventStatus.Closed, published.joinCode(), 4));
    // Participants keep a closed event: unlike a suspension, closing ends the writes, not the reading (#192 D5)
    assertThat(closed.status().visibleToParticipants()).isTrue();
    // The code stays because event_join_code_once_published names Closed; EventView is what stops answering it
    assertThat(closed.joinCode()).isEqualTo(published.joinCode());
    assertThat(closed.previousStatus()).isNull();
    assertThat(published.status()).isEqualTo(EventStatus.Published); // the event itself is unchanged
  }

  @ParameterizedTest(name = "{0}")
  @EnumSource(value = EventStatus.class, names = {"Draft", "Suspended", "Closed"})
  @DisplayName("US-13 AC-1 only a published event is closed")
  void onlyAPublishedEventIsClosed(EventStatus status) {
    var event = event(status);

    assertThatThrownBy(event::closed).isInstanceOf(EventNotClosableException.class)
        .hasMessage("event is not published");
  }

  @Test
  @DisplayName("US-13 AC-1 a closed event takes no further change, because Closed is terminal")
  void aClosedEventTakesNoFurtherChange() {
    var closed = event(EventStatus.Published).closed();

    assertThatThrownBy(closed::closed).isInstanceOf(EventNotClosableException.class);
    assertThatThrownBy(closed::suspended).isInstanceOf(EventNotSuspendableException.class);
    assertThatThrownBy(closed::reactivated).isInstanceOf(EventNotSuspendedException.class);
    assertThatThrownBy(() -> closed.published("NEW-CODE")).isInstanceOf(EventNotDraftException.class);
    // The edit's gate is the use case's, not the domain's (US-10 D4), so acceptsChanges is what refuses it there
    assertThat(closed.status().acceptsChanges()).isFalse();
  }

  @ParameterizedTest(name = "{0}")
  @EnumSource(value = EventStatus.class, names = {"Draft", "Published"})
  @DisplayName("US-09 AC-1 a suspended event keeps its details and remembers the status it came from")
  void suspendedEventRemembersTheStatusItCameFrom(EventStatus status) {
    var event = event(status);

    var suspended = event.suspended();

    assertThat(suspended).isEqualTo(new Event(event.eventId(), event.name(), event.organiserName(),
        event.dates(), event.description(), EventStatus.Suspended, status, event.joinCode(), 4));
    assertThat(suspended.status().visibleToParticipants()).isFalse(); // participants can no longer open it
    assertThat(event.status()).isEqualTo(status); // the event itself is unchanged
    // The join code is kept, so a link printed before the suspension works again once the event is back (D5)
    assertThat(suspended.joinCode()).isEqualTo(event.joinCode());
  }

  @ParameterizedTest(name = "{0}")
  @EnumSource(value = EventStatus.class, names = {"Suspended", "Closed"})
  @DisplayName("US-09 AC-1 only a draft or a published event is suspended")
  void onlyADraftOrAPublishedEventIsSuspended(EventStatus status) {
    var event = event(status);

    assertThatThrownBy(event::suspended).isInstanceOf(EventNotSuspendableException.class)
        .hasMessage("event is not a draft or a published event");
  }

  @ParameterizedTest(name = "back to {0}")
  @EnumSource(value = EventStatus.class, names = {"Draft", "Published"})
  @DisplayName("US-09 AC-2 a reactivated event returns to the status it had before and remembers nothing")
  void reactivatedEventReturnsToTheStatusItHadBefore(EventStatus previous) {
    var suspended = suspendedFrom(previous);

    var reactivated = suspended.reactivated();

    assertThat(reactivated).isEqualTo(new Event(suspended.eventId(), suspended.name(),
        suspended.organiserName(), suspended.dates(), suspended.description(), previous, suspended.joinCode(), 4));
    assertThat(reactivated.previousStatus()).isNull();
    assertThat(reactivated.joinCode()).isEqualTo(suspended.joinCode());
  }

  @Test
  @DisplayName("US-09 AC-2 suspending and reactivating takes an event through two versions back to where it was")
  void suspendAndReactivateIsARoundTrip() {
    var published = event(EventStatus.Published);

    var back = published.suspended().reactivated();

    assertThat(back).isEqualTo(new Event(published.eventId(), published.name(), published.organiserName(),
        published.dates(), published.description(), EventStatus.Published, published.joinCode(), 5));
  }

  @ParameterizedTest(name = "{0}")
  @EnumSource(value = EventStatus.class, names = {"Draft", "Published", "Closed"})
  @DisplayName("US-09 AC-2 only a suspended event is reactivated")
  void onlyASuspendedEventIsReactivated(EventStatus status) {
    var event = event(status);

    assertThatThrownBy(event::reactivated).isInstanceOf(EventNotSuspendedException.class)
        .hasMessage("event is not suspended");
  }

  @Test
  @DisplayName("US-09 AC-2 a suspended event remembers exactly one status, and no other event remembers any")
  void onlyASuspendedEventRemembersAPreviousStatus() {
    var eventId = UUID.randomUUID();
    var dates = new DateRange(LocalDate.of(2027, 5, 2), LocalDate.of(2027, 5, 9));

    // The invariant of event_previous_status_only_suspended and event_previous_status_value
    assertThatThrownBy(() -> new Event(eventId, "Queima", "FAP", dates, "", EventStatus.Suspended, null, "C", 1))
        .isInstanceOf(InvalidEventException.class)
        .hasMessage("a suspended event remembers the status it came from");
    assertThatThrownBy(() -> new Event(eventId, "Queima", "FAP", dates, "", EventStatus.Suspended,
        EventStatus.Closed, "C", 1)).isInstanceOf(InvalidEventException.class)
        .hasMessage("an event is only suspended from a draft or a published event");
    assertThatThrownBy(() -> new Event(eventId, "Queima", "FAP", dates, "", EventStatus.Suspended,
        EventStatus.Suspended, "C", 1)).isInstanceOf(InvalidEventException.class)
        .hasMessage("an event is only suspended from a draft or a published event");
    assertThatThrownBy(() -> new Event(eventId, "Queima", "FAP", dates, "", EventStatus.Published,
        EventStatus.Draft, "C", 1)).isInstanceOf(InvalidEventException.class)
        .hasMessage("only a suspended event remembers a previous status");

    // The eight-field constructor is the same event with nothing remembered, which is every status but Suspended
    assertThat(new Event(eventId, "Queima", "FAP", dates, "", EventStatus.Closed, "C", 1).previousStatus())
        .isNull();
  }

  @Test
  @DisplayName("US-11 AC-1 a published draft keeps its details and takes the join code, one version later")
  void publishedDraftTakesTheJoinCodeAndTheNextVersion() {
    var draft = event(EventStatus.Draft);

    var published = draft.published("JOIN-CODE-1");

    assertThat(published).isEqualTo(new Event(draft.eventId(), draft.name(), draft.organiserName(), draft.dates(),
        draft.description(), EventStatus.Published, "JOIN-CODE-1", 4));
    assertThat(draft.status()).isEqualTo(EventStatus.Draft);
    assertThat(draft.joinCode()).isNull();
  }

  @ParameterizedTest(name = "{0}")
  @EnumSource(value = EventStatus.class, names = {"Published", "Suspended", "Closed"})
  @DisplayName("US-11 AC-1 only a draft publishes, so an event is never published twice")
  void onlyADraftPublishes(EventStatus status) {
    var event = event(status);

    assertThatThrownBy(() -> event.published("JOIN-CODE-1")).isInstanceOf(EventNotDraftException.class)
        .hasMessage("event is not a draft");
  }

  @Test
  @DisplayName("US-11 AC-1 an event is never published without a join code, and never holds a version below 1")
  void joinCodeIsRequiredAndVersionsStartAtOne() {
    var draft = event(EventStatus.Draft);

    assertThatThrownBy(() -> draft.published(null)).isInstanceOf(NullPointerException.class)
        .hasMessage("joinCode");
    assertThatThrownBy(() -> new Event(draft.eventId(), draft.name(), draft.organiserName(), draft.dates(),
        draft.description(), EventStatus.Draft, null, 0)).isInstanceOf(IllegalArgumentException.class)
        .hasMessage("version must be at least 1");
  }

  @Test
  @DisplayName("US-06 AC-1 a created event is a draft at version 1, with no join code and the details given")
  void createdEventIsADraftAtVersionOne() {
    var eventId = UUID.randomUUID();
    var dates = new DateRange(LocalDate.of(2027, 5, 2), LocalDate.of(2027, 5, 9));

    var created = Event.created(eventId, "Queima das Fitas 2027", "FAP", dates, "Semana academica");

    assertThat(created).isEqualTo(new Event(eventId, "Queima das Fitas 2027", "FAP", dates, "Semana academica",
        EventStatus.Draft, null, 1));
    assertThat(created.status().visibleToParticipants()).isFalse(); // a draft participants cannot see
  }

  @Test
  @DisplayName("US-06 AC-1 a created event takes no description as the empty one, and trims what it is given")
  void createdEventTakesNoDescriptionAsEmptyAndTrims() {
    var dates = new DateRange(LocalDate.of(2027, 5, 2), LocalDate.of(2027, 5, 9));

    assertThat(Event.created(UUID.randomUUID(), "Queima", "FAP", dates, null).description()).isEmpty();
    assertThat(Event.created(UUID.randomUUID(), "  Queima  ", "  FAP  ", dates, "").name()).isEqualTo("Queima");
    assertThat(Event.created(UUID.randomUUID(), "  Queima  ", "  FAP  ", dates, "").organiserName())
        .isEqualTo("FAP");
  }

  @ParameterizedTest(name = "{0} characters")
  @CsvSource({"1", "100"})
  @DisplayName("US-06 AC-1 a name and an organiser name of 1 and of 100 characters are both accepted")
  void nameBoundsAreInclusive(int length) {
    var dates = new DateRange(LocalDate.of(2027, 5, 2), LocalDate.of(2027, 5, 9));
    var value = "x".repeat(length);

    assertThat(Event.created(UUID.randomUUID(), value, value, dates, null).name()).hasSize(length);
  }

  @Test
  @DisplayName("US-06 AC-1 a blank or over-long name, organiser name or description is refused in the domain")
  void boundsAreRefusedInTheDomain() {
    var eventId = UUID.randomUUID();
    var dates = new DateRange(LocalDate.of(2027, 5, 2), LocalDate.of(2027, 5, 9));
    var tooLong = "x".repeat(101);

    assertThatThrownBy(() -> Event.created(eventId, "   ", "FAP", dates, null))
        .isInstanceOf(InvalidEventException.class).hasMessage("a name has 1 to 100 characters");
    assertThatThrownBy(() -> Event.created(eventId, tooLong, "FAP", dates, null))
        .isInstanceOf(InvalidEventException.class).hasMessage("a name has 1 to 100 characters");
    assertThatThrownBy(() -> Event.created(eventId, "Queima", "", dates, null))
        .isInstanceOf(InvalidEventException.class).hasMessage("an organiser name has 1 to 100 characters");
    assertThatThrownBy(() -> Event.created(eventId, "Queima", tooLong, dates, null))
        .isInstanceOf(InvalidEventException.class).hasMessage("an organiser name has 1 to 100 characters");
    assertThatThrownBy(() -> Event.created(eventId, "Queima", "FAP", dates, "x".repeat(2001)))
        .isInstanceOf(InvalidEventException.class).hasMessage("a description has at most 2000 characters");
    assertThat(Event.created(eventId, "Queima", "FAP", dates, "x".repeat(2000)).description()).hasSize(2000);
  }

  @Test
  @DisplayName("US-06 AC-1 a created event needs an id, a name, an organiser name and dates")
  void createdEventNeedsItsParts() {
    var dates = new DateRange(LocalDate.of(2027, 5, 2), LocalDate.of(2027, 5, 9));

    assertThatThrownBy(() -> Event.created(null, "Queima", "FAP", dates, null))
        .isInstanceOf(NullPointerException.class).hasMessage("eventId");
    assertThatThrownBy(() -> Event.created(UUID.randomUUID(), null, "FAP", dates, null))
        .isInstanceOf(NullPointerException.class).hasMessage("a name");
    assertThatThrownBy(() -> Event.created(UUID.randomUUID(), "Queima", null, dates, null))
        .isInstanceOf(NullPointerException.class).hasMessage("an organiser name");
    assertThatThrownBy(() -> Event.created(UUID.randomUUID(), "Queima", "FAP", null, null))
        .isInstanceOf(NullPointerException.class).hasMessage("dates");
  }

  @Test
  @DisplayName("192 AC-5 an event's dates may be a single day but never end before they start")
  void datesMayBeOneDayButNeverEndBeforeTheyStart() {
    var day = LocalDate.of(2027, 5, 2);

    assertThat(new DateRange(day, day).end()).isEqualTo(day);
    assertThat(new DateRange(day, day.plusDays(7)).start()).isEqualTo(day);
    assertThatThrownBy(() -> new DateRange(day, day.minusDays(1)))
        .isInstanceOf(IllegalArgumentException.class).hasMessage("the event cannot end before it starts");
    assertThatThrownBy(() -> new DateRange(null, day)).isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> new DateRange(day, null)).isInstanceOf(NullPointerException.class);
  }
}
