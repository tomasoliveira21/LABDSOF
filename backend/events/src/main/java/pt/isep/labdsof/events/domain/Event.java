package pt.isep.labdsof.events.domain;

import java.util.Objects;
import java.util.UUID;

/**
 * An event; the join code is null until it is published (US-11), and {@code previousStatus} holds the status a
 * suspended event returns to when it is reactivated (US-09).
 */
public record Event(UUID eventId, String name, String organiserName, DateRange dates, String description,
    EventStatus status, EventStatus previousStatus, String joinCode, long version) {

  /** The database's event_name and event_organiser_name checks: 1 to 100 characters once trimmed. */
  public static final int MAX_NAME_LENGTH = 100;

  /** The database's event_description check. */
  public static final int MAX_DESCRIPTION_LENGTH = 2000;

  public Event {
    Objects.requireNonNull(eventId, "eventId");
    name = bounded(name, "a name");
    organiserName = bounded(organiserName, "an organiser name");
    Objects.requireNonNull(dates, "dates");
    description = boundedDescription(description);
    Objects.requireNonNull(status, "status");
    requirePreviousStatusOfASuspendedEvent(status, previousStatus);
    if (version < 1) {
      throw new IllegalArgumentException("version must be at least 1");
    }
  }

  /**
   * An event in any status but {@code Suspended}, which is every one that has no status to return to (US-09 D3).
   * It keeps the call sites of the eight fields the record had before US-09 unchanged.
   */
  public Event(UUID eventId, String name, String organiserName, DateRange dates, String description,
      EventStatus status, String joinCode, long version) {
    this(eventId, name, organiserName, dates, description, status, null, joinCode, version);
  }

  /**
   * A new event as US-06 creates it: a draft, version 1, with no join code, which only the publish generates
   * (US-11 D1). The creator is deliberately not made a member of it — the first EventAdmin is named in
   * Auth &amp; Users (US-06 D3), so a FarolAdmin reads this event back only through the list of US-07.
   *
   * <p>A null description is read as the empty string, which is what the column's default and the contract's
   * {@code Event.description} (*empty when none was given*) both say.
   */
  public static Event created(UUID eventId, String name, String organiserName, DateRange dates,
      String description) {
    return new Event(eventId, name, organiserName, dates, description == null ? "" : description,
        EventStatus.Draft, null, 1);
  }

  /**
   * The same event published with the join code the participants' link carries (US-11), one version later. Only a
   * draft publishes: the state machine of the domain model has the one {@code Draft -> Published} edge, so a
   * second publish is refused here and never reaches the database (US-11 D2).
   */
  public Event published(String joinCode) {
    Objects.requireNonNull(joinCode, "joinCode");
    if (status != EventStatus.Draft) {
      throw new EventNotDraftException();
    }
    return new Event(eventId, name, organiserName, dates, description, EventStatus.Published, joinCode,
        version + 1);
  }

  /**
   * The same event with the details its EventAdmin changed, one version later (US-10 AC-1). A null argument leaves
   * that field as it is, which is how an absent field of the {@code PATCH} reaches here (US-10 D6); all three null
   * is a request that asks for nothing and must not cost a version, so it is refused here (US-10 D8).
   *
   * <p>The status, the remembered status and the join code are untouched: this is the one write of an event that
   * changes no status at all, and whether the status allows the change is the use case's gate (US-10 D4). The
   * constructor re-checks the bounds and the range's order, so an edited event is as valid as a created one.
   */
  public Event edited(String name, DateRange dates, String description) {
    if (name == null && dates == null && description == null) {
      throw new InvalidEventException("an edit changes the name, the dates or the description");
    }
    return new Event(eventId, name == null ? this.name : name, organiserName, dates == null ? this.dates : dates,
        description == null ? this.description : description, status, previousStatus, joinCode, version + 1);
  }

  /**
   * The same event with its organiser's name corrected, one version later (#335). Every status takes it: the name
   * identifies the organiser to participants, who still read a closed event.
   */
  public Event organisedBy(String organiserName) {
    return new Event(eventId, name, organiserName, dates, description, status, previousStatus, joinCode, version + 1);
  }

  /**
   * The same event closed, which is how its EventAdmin ends it when it is over (US-13 AC-1), one version later.
   * Only a published event closes: a draft was never open to anyone, a suspended event has to be reactivated
   * first and a closed one is terminal, so all three are refused here and never reach the database (US-13 D2).
   *
   * <p>The join code is kept, and that is not a choice: {@code event_join_code_once_published} is an equivalence
   * that names {@code Closed}, so a closed event must hold the code it published with — clearing it would break
   * the constraint and leave the close a {@code 500}. Nothing is handed out, because {@code EventView} carries
   * the join link only while the event is published and Auth &amp; Users joins nothing else (US-13 D5).
   */
  public Event closed() {
    if (status != EventStatus.Published) {
      throw new EventNotClosableException();
    }
    return new Event(eventId, name, organiserName, dates, description, EventStatus.Closed, joinCode, version + 1);
  }

  /**
   * The same event suspended, remembering the status it came from so that a reactivation can restore it
   * (US-09 AC-1), one version later. Only a draft or a published event is suspended: a closed event is terminal
   * and a suspended one is already suspended, so both are refused here and never reach the database (US-09 D2).
   *
   * <p>The join code is kept as it is: an event suspended after it was published keeps the link it printed, so
   * reactivating it does not break the QR codes already in the street (US-09 D5). It is simply not answered while
   * the event is suspended, because {@code EventView} only carries it for a published event.
   */
  public Event suspended() {
    if (!status.acceptsChanges()) {
      throw new EventNotSuspendableException();
    }
    return new Event(eventId, name, organiserName, dates, description, EventStatus.Suspended, status, joinCode,
        version + 1);
  }

  /**
   * The same event back in the status it was suspended from, which is what US-09 AC-2 asks for, one version
   * later. Only a suspended event is reactivated: nothing else has a status to return to (US-09 D2).
   */
  public Event reactivated() {
    if (status != EventStatus.Suspended) {
      throw new EventNotSuspendedException();
    }
    return new Event(eventId, name, organiserName, dates, description, previousStatus, null, joinCode,
        version + 1);
  }

  /**
   * The invariant of the database's {@code event_previous_status_only_suspended} and
   * {@code event_previous_status_value}: a suspended event remembers exactly one status, a draft or a published
   * one, and no other event remembers any.
   */
  private static void requirePreviousStatusOfASuspendedEvent(EventStatus status, EventStatus previousStatus) {
    if (status == EventStatus.Suspended) {
      if (previousStatus == null) {
        throw new InvalidEventException("a suspended event remembers the status it came from");
      }
      if (!previousStatus.acceptsChanges()) {
        throw new InvalidEventException("an event is only suspended from a draft or a published event");
      }
    } else if (previousStatus != null) {
      throw new InvalidEventException("only a suspended event remembers a previous status");
    }
  }

  /**
   * A name or an organiser name, checked as {@code Announcement} checks its message and for the same reasons
   * (found in the review of #337).
   *
   * <p>{@code isBlank} and {@code strip}, not {@code isEmpty} and {@code trim}: {@code trim} only removes
   * characters up to U+0020, so a name of one ideographic space (U+3000) used to pass here — and the table's
   * {@code btrim} strips ordinary spaces only, so it passed there too. **Auth &amp; Users reads the name with
   * {@code isBlank}**, which is true for it, so it refused the {@code EventChanged} and dead-lettered it. Because
   * the copy is a full-state upsert, every later message for that event carried the same name and was refused
   * too — including a suspension, leaving Auth &amp; Users with a {@code Published} copy that goes on accepting
   * joins (US-09 AC-1 defeated). Only the FarolAdmin could set a name before US-10, and only at creation; an
   * EventAdmin can now set one at any time, and cannot correct it once the event is suspended, because edits are
   * then {@code 409}.
   *
   * <p>A NUL is refused for a plainer reason: PostgreSQL cannot store it in a {@code text} column, so it would
   * leave the request as a {@code 500} instead of the {@code 400} the caller earned.
   */
  private static String bounded(String value, String what) {
    var stripped = Objects.requireNonNull(value, what).strip();
    if (stripped.isBlank() || stripped.length() > MAX_NAME_LENGTH || stripped.indexOf(0) >= 0) {
      throw new InvalidEventException(what + " has 1 to " + MAX_NAME_LENGTH + " characters");
    }
    return stripped;
  }

  /** The description may be empty — that is how it is cleared (US-10 D6) — so only its length and NUL are checked. */
  private static String boundedDescription(String description) {
    Objects.requireNonNull(description, "description");
    if (description.length() > MAX_DESCRIPTION_LENGTH || description.indexOf(0) >= 0) {
      throw new InvalidEventException("a description has at most " + MAX_DESCRIPTION_LENGTH + " characters");
    }
    return description;
  }
}
