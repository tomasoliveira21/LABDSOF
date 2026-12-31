package pt.isep.labdsof.events.application;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import pt.isep.labdsof.events.domain.Event;

/** Port: the events of this service's own database. */
public interface Events {

  /**
   * What a write did. As every write of this service (US-16 D3, decision 3 of 21 November 2026), the statement
   * carries the version it read, and a status change the status it read too: {@code WRONG_STATUS} means the row
   * moved on and is no longer in the status the write expected, {@code CONFLICT} that it is still in it but at
   * another version, and {@code GONE} that there is no such event. None of them writes anything.
   *
   * <p>It was {@code NOT_DRAFT} while the publish was the only status change (US-11 D4); US-09 added two more and
   * the three share the outcome, each turning {@code WRONG_STATUS} into the refusal its own operation names.
   */
  enum Write { STORED, WRONG_STATUS, CONFLICT, GONE }

  Optional<Event> findById(UUID eventId);

  /** Stores a new draft (US-06). Its id is the use case's, so no key is contended and two creates never wait. */
  void insert(Event event, UUID actor, Instant at);

  /**
   * Every event with the five fields {@code features.md} §4.1 allows the FarolAdmin, newest first (US-07). The
   * EventAdmins come from the membership copy and are empty for an event that has none yet (US-06 D12).
   */
  List<EventSummaryView> summaries();

  /**
   * Stores the published event — its status, its join code and its next version — only if the row is still the
   * draft the use case read (US-11 D4).
   */
  Write publish(Event event, UUID actor, Instant at);

  /**
   * Stores the edited name, dates and description with the next version, only if the row is still at the version
   * the use case read <em>and</em> still in a status that takes changes (US-10 D3, D4). It is the one write that
   * names <em>two</em> acceptable statuses, because it moves the event between none: a row that was suspended or
   * closed meanwhile is {@code WRONG_STATUS}, not a lost race.
   */
  Write edit(Event event, UUID actor, Instant at);

  /**
   * Stores the corrected organiser's name with the next version, in any status, only if the row is still at the
   * version the use case read (#335). A closed event keeps the time of its closure, which the retention of the
   * check-ins counts from (spec 346 D2).
   */
  Write correctOrganiser(Event event, UUID actor, Instant at);

  /**
   * Stores the closed event — {@code Closed} and its next version — only if the row is still the published event
   * the use case read (US-13 D4). The join code is left as it is, which the table requires of a closed event
   * (US-13 D5).
   */
  Write close(Event event, UUID actor, Instant at);

  /**
   * Stores the suspended event — {@code Suspended}, the status it came from and its next version — only if the
   * row is still in that status, and at the version the use case read (US-09 D4).
   */
  Write suspend(Event event, UUID actor, Instant at);

  /**
   * Stores the reactivated event — the status it returns to, no remembered status and its next version — only if
   * the row is still suspended from that same status, and at the version the use case read (US-09 D4).
   */
  Write reactivate(Event event, UUID actor, Instant at);
}
