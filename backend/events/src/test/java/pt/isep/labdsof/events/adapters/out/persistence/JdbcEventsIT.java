package pt.isep.labdsof.events.adapters.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import pt.isep.labdsof.events.IntegrationTest;
import pt.isep.labdsof.events.application.Events;
import pt.isep.labdsof.events.application.Events.Write;
import pt.isep.labdsof.events.domain.Event;
import pt.isep.labdsof.events.domain.EventStatus;

/**
 * The event table through its port. The use case reads the event before it writes it, so the outcomes of a lost
 * race (US-11 D4) can only be reached here: by publishing twice from the same read, which is what two requests
 * arriving together do.
 */
class JdbcEventsIT extends IntegrationTest {

  private static final Instant AT = Instant.parse("2027-05-08T23:14:05Z");

  @Autowired Events events;

  private static String code() {
    return "je-" + UUID.randomUUID();
  }

  private Event draft() {
    return events.findById(insertEvent("Draft", null, null)).orElseThrow();
  }

  private String storedStatusAndCode(UUID eventId) {
    return jdbc.sql("SELECT status || ' ' || coalesce(join_code, '-') FROM event WHERE event_id = :id")
        .param("id", eventId).query(String.class).single();
  }

  private Event stored(String status, String previousStatus) {
    return events.findById(insertEvent(status, previousStatus, "Draft".equals(status) ? null : code()))
        .orElseThrow();
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @CsvSource({"Draft", "Published"})
  @DisplayName("US-10 AC-1 editing writes the details and the next version, and leaves the status and the code")
  void editingWritesTheDetailsAndTheNextVersion(String status) {
    var event = stored(status, null);
    var actor = UUID.randomUUID();

    assertThat(events.edit(event.edited("Queima 2028", null, "Outra semana"), actor, AT)).isEqualTo(Write.STORED);

    var edited = events.findById(event.eventId()).orElseThrow();
    assertThat(edited.name()).isEqualTo("Queima 2028");
    assertThat(edited.description()).isEqualTo("Outra semana");
    assertThat(edited.version()).isEqualTo(2);
    assertThat(edited.status()).isEqualTo(event.status());
    assertThat(edited.joinCode()).isEqualTo(event.joinCode());
    assertThat(jdbc.sql("SELECT updated_by FROM event WHERE event_id = :id").param("id", event.eventId())
        .query(UUID.class).single()).isEqualTo(actor);
  }

  @Test
  @DisplayName("US-10 AC-1 the second edit from the same read is refused as a conflict, and the first one stands")
  void secondEditFromTheSameReadIsAConflict() {
    var read = stored("Published", null);

    // Both edits start from the same read, as two requests arriving together do.
    assertThat(events.edit(read.edited("First", null, null), UUID.randomUUID(), AT)).isEqualTo(Write.STORED);
    assertThat(events.edit(read.edited("Second", null, null), UUID.randomUUID(), AT)).isEqualTo(Write.CONFLICT);

    var event = events.findById(read.eventId()).orElseThrow();
    assertThat(event.name()).isEqualTo("First");
    assertThat(event.version()).isEqualTo(2);
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @CsvSource({"Suspended,Published", "Closed,"})
  @DisplayName("US-10 AC-1 an edit of an event that takes no change writes nothing and names the status, not a "
      + "lost race")
  void anEditOfAnEventThatTakesNoChangeIsWrongStatus(String status, String previousStatus) {
    var event = stored(status, previousStatus);

    assertThat(events.edit(event.edited("Queima 2028", null, null), UUID.randomUUID(), AT))
        .isEqualTo(Write.WRONG_STATUS);

    assertThat(events.findById(event.eventId()).orElseThrow())
        .extracting(Event::name, Event::version).containsExactly("Queima das Fitas 2027", 1L);
  }

  @Test
  @DisplayName("US-10 AC-1 an event suspended between the read and the edit takes the edit no further")
  void anEventSuspendedBetweenTheReadAndTheEditIsRefused() {
    var read = stored("Published", null);

    assertThat(events.suspend(read.suspended(), UUID.randomUUID(), AT)).isEqualTo(Write.STORED);
    // The row is now Suspended at version 2: the edit matches neither the status nor the version it read
    assertThat(events.edit(read.edited("Queima 2028", null, null), UUID.randomUUID(), AT))
        .isEqualTo(Write.WRONG_STATUS);

    assertThat(events.findById(read.eventId()).orElseThrow())
        .extracting(Event::name, Event::status, Event::version)
        .containsExactly("Queima das Fitas 2027", EventStatus.Suspended, 2L);
  }

  @Test
  @DisplayName("US-10 AC-1 an edit of an event that is not there is reported as gone")
  void anEditOfAnEventThatIsNotThereIsGone() {
    var event = stored("Published", null);
    jdbc.sql("DELETE FROM event WHERE event_id = :id").param("id", event.eventId()).update();

    assertThat(events.edit(event.edited("Queima 2028", null, null), UUID.randomUUID(), AT)).isEqualTo(Write.GONE);
  }

  @ParameterizedTest(name = "[{index}] {0}")
  @CsvSource({"Draft,", "Published,", "Suspended,Published", "Closed,"})
  @DisplayName("#335 the organiser's name is corrected in any status, and a closed event keeps the time of its closure")
  void theOrganiserIsCorrectedInAnyStatus(String status, String previous) {
    var read = stored(status, previous, "Draft".equals(status) ? null : code());
    var closure = updatedAt(read.eventId());
    var actor = UUID.randomUUID();

    assertThat(events.correctOrganiser(read.organisedBy("AAUP"), actor, AT)).isEqualTo(Write.STORED);
    assertThat(events.correctOrganiser(read.organisedBy("AAUP"), actor, AT)).isEqualTo(Write.CONFLICT);

    assertThat(events.findById(read.eventId())).contains(read.organisedBy("AAUP"));
    // The check-in retention counts from it (spec 346 D2)
    assertThat(updatedAt(read.eventId())).isEqualTo("Closed".equals(status) ? closure : AT);
    jdbc.sql("DELETE FROM event WHERE event_id = :id").param("id", read.eventId()).update();
    assertThat(events.correctOrganiser(read.organisedBy("AAUP"), actor, AT)).isEqualTo(Write.GONE);
  }

  private Instant updatedAt(UUID eventId) {
    return jdbc.sql("SELECT updated_at FROM event WHERE event_id = :id").param("id", eventId)
        .query(java.sql.Timestamp.class).single().toInstant();
  }

  @Test
  @DisplayName("US-11 AC-1 publishing a draft writes the status, the join code and the next version")
  void publishingADraftWritesEverything() {
    var draft = draft();
    var actor = UUID.randomUUID();
    var joinCode = code();

    assertThat(events.publish(draft.published(joinCode), actor, AT)).isEqualTo(Write.STORED);

    var published = events.findById(draft.eventId()).orElseThrow();
    assertThat(published.status()).isEqualTo(EventStatus.Published);
    assertThat(published.joinCode()).isEqualTo(joinCode);
    assertThat(published.version()).isEqualTo(2);
    assertThat(published.name()).isEqualTo(draft.name());
    assertThat(jdbc.sql("SELECT updated_by FROM event WHERE event_id = :id").param("id", draft.eventId())
        .query(UUID.class).single()).isEqualTo(actor);
  }

  @Test
  @DisplayName("US-11 AC-1 the second publish from the same read is refused, and the first one stands")
  void secondPublishFromTheSameReadIsRefused() {
    var read = draft();
    var first = code();

    // Both publishes start from the same read, as two requests arriving together do.
    assertThat(events.publish(read.published(first), UUID.randomUUID(), AT)).isEqualTo(Write.STORED);
    assertThat(events.publish(read.published(code()), UUID.randomUUID(), AT)).isEqualTo(Write.WRONG_STATUS);

    // Without the guard the second would have stored version 2 a second time, with another join code, and every
    // consumer that applies only a strictly newer version would have kept whichever arrived first.
    assertThat(storedStatusAndCode(read.eventId())).isEqualTo("Published " + first);
    assertThat(events.findById(read.eventId()).orElseThrow().version()).isEqualTo(2);
  }

  @Test
  @DisplayName("US-11 AC-1 a publish that lands on a draft at another version is a conflict")
  void publishLandingOnAnotherVersionIsAConflict() {
    var draft = draft();

    // The row is still a draft, but at version 1, so a publish built from a read of version 2 cannot land.
    var fromALaterRead = new Event(draft.eventId(), draft.name(), draft.organiserName(), draft.dates(),
        draft.description(), EventStatus.Published, code(), 3);

    assertThat(events.publish(fromALaterRead, UUID.randomUUID(), AT)).isEqualTo(Write.CONFLICT);
    assertThat(storedStatusAndCode(draft.eventId())).isEqualTo("Draft -");
  }

  @ParameterizedTest(name = "[{index}] {0} after {1}")
  @CsvSource(value = {"Published,", "Suspended,Draft", "Suspended,Published", "Closed,"})
  @DisplayName("US-11 AC-1 a publish of an event that is not a draft writes nothing")
  void publishOfSomethingOtherThanADraftWritesNothing(String status, String previous) {
    var stored = "Published".equals(status) || "Published".equals(previous) || "Closed".equals(status)
        ? code() : null;
    var eventId = insertEvent(status, previous, stored);
    var event = events.findById(eventId).orElseThrow();
    var attempt = new Event(eventId, event.name(), event.organiserName(), event.dates(), event.description(),
        EventStatus.Published, code(), event.version() + 1);

    assertThat(events.publish(attempt, UUID.randomUUID(), AT)).isEqualTo(Write.WRONG_STATUS);
    assertThat(storedStatusAndCode(eventId)).isEqualTo(status + " " + (stored == null ? "-" : stored));
  }

  @Test
  @DisplayName("US-11 AC-1 a join code already in the table rolls the publish back instead of storing it")
  void joinCodeAlreadyInTheTableRollsThePublishBack() {
    var taken = code();
    insertEvent("Published", null, taken);
    var draft = draft();

    // event_join_code_unique: at 2⁻¹⁶⁰ per publish the collision is left to abort the transaction (US-11 D1),
    // because inside one it would poison every later statement (SQLState 25P02), retry included.
    assertThatThrownBy(() -> events.publish(draft.published(taken), UUID.randomUUID(), AT))
        .isInstanceOf(DuplicateKeyException.class);
    assertThat(storedStatusAndCode(draft.eventId())).isEqualTo("Draft -");
  }

  private Event stored(String status, String previousStatus, String joinCode) {
    return events.findById(insertEvent(status, previousStatus, joinCode)).orElseThrow();
  }

  private String storedStatusAndPrevious(UUID eventId) {
    return jdbc.sql("SELECT status || ' ' || coalesce(previous_status, '-') FROM event WHERE event_id = :id")
        .param("id", eventId).query(String.class).single();
  }

  @Test
  @DisplayName("US-13 AC-1 closing writes the status, keeps the join code and takes the next version")
  void closingWritesTheStatusAndKeepsTheJoinCode() {
    var joinCode = code();
    var event = stored("Published", null, joinCode);
    var actor = UUID.randomUUID();

    assertThat(events.close(event.closed(), actor, AT)).isEqualTo(Write.STORED);

    var closed = events.findById(event.eventId()).orElseThrow();
    assertThat(closed.status()).isEqualTo(EventStatus.Closed);
    assertThat(closed.previousStatus()).isNull();
    // event_join_code_once_published names Closed, so the code must stay: clearing it would be a 500 (D5)
    assertThat(closed.joinCode()).isEqualTo(joinCode);
    assertThat(closed.version()).isEqualTo(2);
    assertThat(jdbc.sql("SELECT updated_by FROM event WHERE event_id = :id").param("id", event.eventId())
        .query(UUID.class).single()).isEqualTo(actor);
  }

  @Test
  @DisplayName("US-13 AC-1 the second close from the same read is refused, and the first one stands")
  void secondCloseFromTheSameReadIsRefused() {
    var read = stored("Published", null, code());

    // Both closes start from the same read, as two requests arriving together do
    assertThat(events.close(read.closed(), UUID.randomUUID(), AT)).isEqualTo(Write.STORED);
    assertThat(events.close(read.closed(), UUID.randomUUID(), AT)).isEqualTo(Write.WRONG_STATUS);

    assertThat(storedStatusAndPrevious(read.eventId())).isEqualTo("Closed -");
    assertThat(events.findById(read.eventId()).orElseThrow().version()).isEqualTo(2);
  }

  @Test
  @DisplayName("US-13 AC-1 a close that lands on a published event at another version is a conflict")
  void closeLandingOnAnotherVersionIsAConflict() {
    var read = stored("Published", null, code());
    // Still published, but another request has moved it on, so a close built from the earlier read is a race
    var moved = read.edited("Queima 2029", null, null);
    assertThat(events.edit(moved, UUID.randomUUID(), AT)).isEqualTo(Write.STORED);

    assertThat(events.close(read.closed(), UUID.randomUUID(), AT)).isEqualTo(Write.CONFLICT);

    assertThat(storedStatusAndPrevious(read.eventId())).isEqualTo("Published -");
    assertThat(events.findById(read.eventId()).orElseThrow().version()).isEqualTo(2);
  }

  @Test
  @DisplayName("US-13 AC-1 a close of an event that is no longer published writes nothing")
  void closeOfAnEventThatIsNoLongerPublishedWritesNothing() {
    var read = stored("Published", null, code());
    // Suspended between the read and the write: the close must report the status it found, not a lost race
    assertThat(events.suspend(read.suspended(), UUID.randomUUID(), AT)).isEqualTo(Write.STORED);

    assertThat(events.close(read.closed(), UUID.randomUUID(), AT)).isEqualTo(Write.WRONG_STATUS);

    assertThat(storedStatusAndPrevious(read.eventId())).isEqualTo("Suspended Published");
    assertThat(events.findById(read.eventId()).orElseThrow().version()).isEqualTo(2);
  }

  @Test
  @DisplayName("US-13 AC-1 a close of an event that is not there is reported as gone")
  void closeOfAnEventThatIsNotThereIsGone() {
    var read = stored("Published", null, code());
    jdbc.sql("DELETE FROM event WHERE event_id = :id").param("id", read.eventId()).update();

    assertThat(events.close(read.closed(), UUID.randomUUID(), AT)).isEqualTo(Write.GONE);
  }

  @ParameterizedTest(name = "[{index}] from {0}")
  @CsvSource({"Draft", "Published"})
  @DisplayName("US-09 AC-1 suspending writes the status it came from, keeps the join code and takes the next "
      + "version")
  void suspendingWritesThePreviousStatusAndKeepsTheJoinCode(String from) {
    var joinCode = "Published".equals(from) ? code() : null;
    var event = stored(from, null, joinCode);
    var actor = UUID.randomUUID();

    assertThat(events.suspend(event.suspended(), actor, AT)).isEqualTo(Write.STORED);

    var suspended = events.findById(event.eventId()).orElseThrow();
    assertThat(suspended.status()).isEqualTo(EventStatus.Suspended);
    assertThat(suspended.previousStatus()).isEqualTo(EventStatus.valueOf(from));
    assertThat(suspended.joinCode()).isEqualTo(joinCode);
    assertThat(suspended.version()).isEqualTo(2);
    assertThat(jdbc.sql("SELECT updated_by FROM event WHERE event_id = :id").param("id", event.eventId())
        .query(UUID.class).single()).isEqualTo(actor);
  }

  @ParameterizedTest(name = "[{index}] back to {0}")
  @CsvSource({"Draft", "Published"})
  @DisplayName("US-09 AC-2 reactivating writes the status the event came from and forgets it")
  void reactivatingWritesTheRememberedStatusAndForgetsIt(String previous) {
    var joinCode = "Published".equals(previous) ? code() : null;
    var event = stored("Suspended", previous, joinCode);

    assertThat(events.reactivate(event.reactivated(), UUID.randomUUID(), AT)).isEqualTo(Write.STORED);

    var reactivated = events.findById(event.eventId()).orElseThrow();
    assertThat(reactivated.status()).isEqualTo(EventStatus.valueOf(previous));
    assertThat(reactivated.previousStatus()).isNull();
    assertThat(reactivated.joinCode()).isEqualTo(joinCode);
    assertThat(reactivated.version()).isEqualTo(2);
  }

  @Test
  @DisplayName("US-09 AC-1 the second suspend from the same read is refused, and the first one stands")
  void secondSuspendFromTheSameReadIsRefused() {
    var read = stored("Published", null, code());

    // Both suspends start from the same read, as two requests arriving together do
    assertThat(events.suspend(read.suspended(), UUID.randomUUID(), AT)).isEqualTo(Write.STORED);
    assertThat(events.suspend(read.suspended(), UUID.randomUUID(), AT)).isEqualTo(Write.WRONG_STATUS);

    assertThat(storedStatusAndPrevious(read.eventId())).isEqualTo("Suspended Published");
    assertThat(events.findById(read.eventId()).orElseThrow().version()).isEqualTo(2);
  }

  @Test
  @DisplayName("US-09 AC-2 the second reactivate from the same read is refused, and the first one stands")
  void secondReactivateFromTheSameReadIsRefused() {
    var read = stored("Suspended", "Published", code());

    assertThat(events.reactivate(read.reactivated(), UUID.randomUUID(), AT)).isEqualTo(Write.STORED);
    assertThat(events.reactivate(read.reactivated(), UUID.randomUUID(), AT)).isEqualTo(Write.WRONG_STATUS);

    assertThat(storedStatusAndPrevious(read.eventId())).isEqualTo("Published -");
    assertThat(events.findById(read.eventId()).orElseThrow().version()).isEqualTo(2);
  }

  @Test
  @DisplayName("US-09 AC-2 a reactivate that lands on a suspended event at another version is a conflict")
  void reactivateLandingOnAnotherVersionIsAConflict() {
    var read = stored("Suspended", "Published", code());
    // The row is still suspended, but another request has moved it on, so a reactivate built from the earlier
    // read cannot land: without the version guard it would write the status a second time (D4)
    jdbc.sql("UPDATE event SET version = 2 WHERE event_id = :id").param("id", read.eventId()).update();

    assertThat(events.reactivate(read.reactivated(), UUID.randomUUID(), AT)).isEqualTo(Write.CONFLICT);
    assertThat(storedStatusAndPrevious(read.eventId())).isEqualTo("Suspended Published");
  }

  @Test
  @DisplayName("US-09 AC-2 a reactivate does not land on an event suspended from another status meanwhile")
  void reactivateOfAnEventSuspendedFromAnotherStatusDoesNotLand() {
    var read = stored("Suspended", "Published", code());
    // Another request reactivated it to Published, published nothing new and suspended it again from a draft:
    // the row no longer returns to the status this request read, so its write must not land on it
    jdbc.sql("UPDATE event SET previous_status = 'Draft', join_code = NULL WHERE event_id = :id")
        .param("id", read.eventId()).update();

    assertThat(events.reactivate(read.reactivated(), UUID.randomUUID(), AT)).isEqualTo(Write.CONFLICT);
    assertThat(storedStatusAndPrevious(read.eventId())).isEqualTo("Suspended Draft");
  }

  @Test
  @DisplayName("US-09 AC-1 a suspend of an event that is not in the status it read writes nothing")
  void suspendOfAnEventInAnotherStatusWritesNothing() {
    var read = stored("Published", null, code());
    // Another request closed it, which is terminal: the suspend this one built from Published cannot land
    jdbc.sql("UPDATE event SET status = 'Closed' WHERE event_id = :id").param("id", read.eventId()).update();

    assertThat(events.suspend(read.suspended(), UUID.randomUUID(), AT)).isEqualTo(Write.WRONG_STATUS);
    assertThat(storedStatusAndPrevious(read.eventId())).isEqualTo("Closed -");
  }

  @ParameterizedTest(name = "[{index}] {0} after {1}")
  @CsvSource(value = {"Draft,", "Published,", "Closed,"})
  @DisplayName("US-09 AC-2 a reactivate of an event that is not suspended writes nothing")
  void reactivateOfSomethingThatIsNotSuspendedWritesNothing(String status, String previous) {
    var joinCode = "Draft".equals(status) ? null : code();
    var event = stored(status, previous, joinCode);
    // The event the use case would build from a suspended row, aimed at a row that is not suspended any more
    var attempt = new Event(event.eventId(), event.name(), event.organiserName(), event.dates(),
        event.description(), EventStatus.Published, joinCode, event.version() + 1);

    assertThat(events.reactivate(attempt, UUID.randomUUID(), AT)).isEqualTo(Write.WRONG_STATUS);
    assertThat(storedStatusAndPrevious(event.eventId())).isEqualTo(status + " -");
  }

  @Test
  @DisplayName("US-09 AC-1 a suspend and a reactivate of an event that is not there are both reported as gone")
  void statusChangesOfAnUnknownEventAreGone() {
    var unknown = stored("Published", null, code()).suspended();
    jdbc.sql("DELETE FROM event WHERE event_id = :id").param("id", unknown.eventId()).update();

    assertThat(events.suspend(unknown, UUID.randomUUID(), AT)).isEqualTo(Write.GONE);
    assertThat(events.reactivate(unknown.reactivated(), UUID.randomUUID(), AT)).isEqualTo(Write.GONE);
  }

  @Test
  @DisplayName("US-11 AC-1 a publish of an event that is not there is reported as gone")
  void publishOfAnUnknownEventIsGone() {
    var draft = draft();
    var unknown = new Event(UUID.randomUUID(), draft.name(), draft.organiserName(), draft.dates(),
        draft.description(), EventStatus.Published, code(), 2);

    assertThat(events.publish(unknown, UUID.randomUUID(), AT)).isEqualTo(Write.GONE);
  }
}
