package pt.isep.labdsof.events.application;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.isep.labdsof.events.application.AccessAudit.Refusal;
import pt.isep.labdsof.events.domain.DateRange;
import pt.isep.labdsof.events.domain.Event;
import pt.isep.labdsof.events.domain.EventNotDraftException;
import pt.isep.labdsof.events.domain.EventNotSuspendableException;
import pt.isep.labdsof.events.domain.EventNotSuspendedException;
import pt.isep.labdsof.events.domain.InvalidEventException;

/**
 * The writes and the platform reads of an event. US-06 creates the draft and US-07 lists every event with its
 * basic details, both for the FarolAdmin and both gated on the local copy of the role (US-06 D1); US-11 turns a
 * draft into a published event with the join code its link and QR code carry, for its EventAdmin; US-09 suspends
 * an event and reactivates it into the status it had before, for the FarolAdmin again. Every one of them writes
 * its EventChanged in the same transaction (D5) and the line that records who acted and when (D7).
 */
@Service
public class EventService {

  private final EventReader reader;
  private final Events events;
  private final GlobalRoles globalRoles;
  private final JoinCodes joinCodes;
  private final Outbox outbox;
  private final EventAudit audit;
  private final Clock clock;

  EventService(EventReader reader, Events events, GlobalRoles globalRoles, JoinCodes joinCodes, Outbox outbox,
      EventAudit audit, Clock clock) {
    this.reader = reader;
    this.events = events;
    this.globalRoles = globalRoles;
    this.joinCodes = joinCodes;
    this.outbox = outbox;
    this.audit = audit;
    this.clock = clock;
  }

  /**
   * Creates the draft the FarolAdmin asked for (US-06), with the first {@code EventChanged} any event ever gets
   * in the same transaction (D5) — which is what lets Auth &amp; Users stop answering {@code 404} to the call
   * that names its first EventAdmin.
   *
   * <p>The creator is <em>not</em> made a member (D3): the FarolAdmin administers the platform and reads this
   * event back only through {@link #list}, never through the event itself. The role comes from the local copy,
   * never from the token (D1).
   */
  @Transactional
  public EventView create(UUID userId, String name, String organiserName, LocalDate start, LocalDate end,
      String description) {
    var at = clock.instant();
    platformAdmin(userId, at, "createEvent");
    var event = Event.created(UUID.randomUUID(), name, organiserName, dateRange(start, end), description);
    events.insert(event, userId, at);
    outbox.add(EventEvents.changed(event, userId, at));
    audit.created(userId, event.eventId(), at);
    return EventView.of(event);
  }

  /**
   * Every event with the basic details of {@code features.md} §4.1 (US-07): the FarolAdmin's whole view of the
   * platform, and the only one. Opening any of these events is still the {@code 404} of US-14.
   */
  @Transactional(readOnly = true)
  public List<EventSummaryView> list(UUID userId) {
    platformAdmin(userId, clock.instant(), "listEvents");
    return events.summaries();
  }

  /**
   * The one rule of the body the generated bean validation cannot express (D8): a range that ends before it
   * starts. {@code DateRange} refuses it with an {@code IllegalArgumentException}, which would leave the request
   * as a {@code 500}; the caller described the event wrongly, so it is an {@link InvalidEventException} and a
   * {@code 400}.
   */
  private static DateRange dateRange(LocalDate start, LocalDate end) {
    if (start == null || end == null) {
      throw new InvalidEventException("dates are required");
    }
    if (end.isBefore(start)) {
      throw new InvalidEventException("an event cannot end before it starts");
    }
    return new DateRange(start, end);
  }

  /** The gate of D1, recorded when it refuses, as every refusal of this service is (US-14, #192 D8). */
  private void platformAdmin(UUID userId, Instant at, String operation) {
    if (!globalRoles.isFarolAdmin(userId)) {
      audit.notPlatformAdmin(userId, at, operation);
      throw new NotPlatformAdminException();
    }
  }

  /**
   * Publishes the draft and answers it as its EventAdmin now sees it, join link included (D6). The domain decides
   * that only a draft publishes, so an event that is not one is refused before anything is written — at the cost
   * of one join code made and dropped, which costs nothing and keeps the rule in one place (D2).
   */
  @Transactional
  public EventView publish(UUID userId, UUID eventId) {
    var event = reader.administrator(userId, eventId).event();
    var at = clock.instant();
    var published = event.published(joinCodes.next());
    stored(events.publish(published, userId, at), published, userId, EventNotDraftException::new);
    outbox.add(EventEvents.changed(published, userId, at));
    audit.published(userId, published.eventId(), at, published.status(), published.version());
    return EventView.of(published);
  }

  /**
   * Suspends the draft or published event the FarolAdmin named, so that an abandoned or misused event cannot be
   * used (US-09 AC-1), remembering the status it came from. Participants lose it at once: a suspended event is not
   * one they may see, so {@code GET /events/{eventId}} answers them the {@code 404} of US-14, while its EventAdmins
   * read it and see that it is suspended. Every other service learns it from the {@code EventChanged} below.
   *
   * <p>This is the FarolAdmin's operation, not the event's (API outline §3), so the event is read directly rather
   * than through {@link EventReader}: the FarolAdmin administers the platform and is a member of no event (US-06
   * D3), so the membership the reader needs would never be there (D3).
   */
  @Transactional
  public EventView suspend(UUID userId, UUID eventId) {
    var at = clock.instant();
    platformAdmin(userId, at, "suspendEvent");
    var suspended = platformEvent(userId, eventId).suspended();
    stored(events.suspend(suspended, userId, at), suspended, userId, EventNotSuspendableException::new);
    return changed(suspended, userId, at);
  }

  /**
   * Returns the suspended event to the status it had before (US-09 AC-2), which the row has remembered since it
   * was suspended. A draft goes back to being a draft, invisible to participants and waiting for its publish; a
   * published event goes back to being published, with the join link it already had (D5).
   */
  @Transactional
  public EventView reactivate(UUID userId, UUID eventId) {
    var at = clock.instant();
    platformAdmin(userId, at, "reactivateEvent");
    var reactivated = platformEvent(userId, eventId).reactivated();
    stored(events.reactivate(reactivated, userId, at), reactivated, userId, EventNotSuspendedException::new);
    return changed(reactivated, userId, at);
  }

  /**
   * The event itself, for the two operations of the FarolAdmin, who is a member of none (D3). An event that is
   * not there is the same {@code 404} as one a member may not see, and is recorded as a refusal like every other
   * (US-14, spec #192 D8).
   */
  private Event platformEvent(UUID userId, UUID eventId) {
    return events.findById(eventId)
        .orElseThrow(() -> reader.refused(userId, eventId, Refusal.NO_SUCH_EVENT));
  }

  /**
   * One EventChanged and one log line for a status change that happened, in the same transaction (D5, D7). The
   * publish keeps its own line (US-11 D7), because the two read differently in the logs.
   */
  private EventView changed(Event event, UUID userId, Instant at) {
    outbox.add(EventEvents.changed(event, userId, at));
    audit.statusChanged(userId, event.eventId(), at, event.status(), event.version());
    return EventView.of(event);
  }

  /**
   * The three outcomes of a status change that matched no row, which publish and record nothing: the event moved
   * on and is no longer in the status this write expected ({@code wrongStatus}, the refusal the operation names),
   * it is still in it but at another version (two writes from one read, D4), or there is no such event, which is
   * the same {@code 404} as one the caller may not see.
   */
  private void stored(Events.Write outcome, Event event, UUID userId,
      Supplier<RuntimeException> wrongStatus) {
    if (outcome == Events.Write.GONE) {
      throw reader.refused(userId, event.eventId(), Refusal.NO_SUCH_EVENT);
    }
    if (outcome == Events.Write.WRONG_STATUS) {
      throw wrongStatus.get();
    }
    if (outcome == Events.Write.CONFLICT) {
      throw new EventChangedConcurrentlyException();
    }
  }
}
