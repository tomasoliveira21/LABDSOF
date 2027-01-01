package pt.isep.labdsof.events.application;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.isep.labdsof.events.application.AccessAudit.Refusal;
import pt.isep.labdsof.events.domain.DateRange;
import pt.isep.labdsof.events.domain.Event;
import pt.isep.labdsof.events.domain.EventNotClosableException;
import pt.isep.labdsof.events.domain.EventNotDraftException;
import pt.isep.labdsof.events.domain.EventNotSuspendableException;
import pt.isep.labdsof.events.domain.EventNotSuspendedException;
import pt.isep.labdsof.events.domain.InvalidEventException;

/**
 * The writes and the platform reads of an event. US-06 creates the draft and US-07 lists every event with its
 * basic details, both for the FarolAdmin and both gated on the local copy of the role (US-06 D1); US-11 turns a
 * draft into a published event with the join code its link and QR code carry, for its EventAdmin; US-10 edits its
 * details and US-13 closes it when it is over, both for its EventAdmin; US-09 suspends an event and reactivates it
 * into the status it had before, for the FarolAdmin again. Every one of them writes its EventChanged in the same
 * transaction (D5) and the line that records who acted and when (D7).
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
   * Edits the name, the dates or the description of a draft or published event, for its EventAdmin (US-10 AC-1).
   * This is the one write of an event that changes no status, so it is also the first one whose caller has to say
   * which version it read: without that comparison the {@code ?version=} of D3 would be a parameter the service
   * ignores, because {@link Event#edited} takes its next version from the row this transaction just read.
   *
   * <p>The order is the one US-11 D3 fixed and {@code TeamService} follows: who may see the event, then whether
   * they administer it, then whether its status takes changes at all (D4) — so a participant of a draft is the
   * {@code 404} of US-14 and one of a published event the {@code 403} of not being an EventAdmin (D9). The guarded
   * write then protects against a change between that read and this write, including a suspend that lands in
   * between (D3).
   */
  @Transactional
  public EventView edit(UUID userId, UUID eventId, long version, String name, LocalDate start, LocalDate end,
      String description) {
    var event = reader.administrator(userId, eventId).event();
    if (!event.status().acceptsChanges()) {
      throw new EventNotOpenException();
    }
    if (event.version() != version) {
      throw new EventChangedConcurrentlyException();
    }
    var at = clock.instant();
    var edited = event.edited(name, editedRange(start, end), description);
    requireNoEarlierPastEnd(event.dates().end(), edited.dates().end(), LocalDate.ofInstant(at, CheckInRetention.ZONE));
    stored(events.edit(edited, userId, at), edited, userId, EventNotOpenException::new);
    outbox.add(EventEvents.changed(edited, userId, at));
    audit.edited(userId, edited.eventId(), at, changedFields(name, start, description), edited.version());
    return EventView.of(edited);
  }

  /**
   * The dates of an edit: both ends or neither (D2). Neither end means the range is left alone. Over HTTP a lone
   * end is already {@code 400} from the generated {@code @NotNull} on the contract's required ends, so the refusal
   * below is this layer stating the same rule for any caller that does not come through the web adapter — it is
   * not the only thing standing between the API and a half-given range.
   */
  private static DateRange editedRange(LocalDate start, LocalDate end) {
    if (start == null && end == null) {
      return null;
    }
    return dateRange(start, end);
  }

  /**
   * The retention jobs of Events and Reports count from the end date and cannot be undone, so a mistyped one must not
   * put the event's end in the past (spec 346 D14). Unchanged, or moved later, it only keeps the data longer.
   */
  private static void requireNoEarlierPastEnd(LocalDate current, LocalDate end, LocalDate today) {
    if (end.isBefore(current) && end.isBefore(today)) {
      throw new InvalidEventException("the end date cannot be moved back to a day that has passed");
    }
  }

  /**
   * The field names of D7, in the order of the contract, for the one line this edit writes. The values never
   * reach it, so the dates are one field here, as they are one field in the body.
   */
  private static List<String> changedFields(String name, LocalDate start, String description) {
    var fields = new ArrayList<String>(3);
    if (name != null) fields.add("name");
    if (start != null) fields.add("dates");
    if (description != null) fields.add("description");
    return List.copyOf(fields);
  }

  /**
   * Closes the published event, which is how its EventAdmin ends it when it is over (US-13 AC-1). Participants
   * keep it — a closed event is one they may see (#192 D5), so they read it and see that it is closed, with its
   * map and its own past requests — and stop being able to write to it: Auth &amp; Users joins only a published
   * event (US-12) and Reports takes help requests and reports only for one (US-13 D7), both from the
   * {@code EventChanged} below.
   *
   * <p>This is the event's own operation, so it goes through {@link EventReader} in the order of US-11 D3 — who
   * may see the event, then whether they administer it — unlike the suspend, which is the platform's (US-09 D3).
   * It takes no {@code ?version=}: the write names the status it expects, so the transition is atomic without one
   * (US-13 D4).
   */
  @Transactional
  public EventView close(UUID userId, UUID eventId) {
    var event = reader.administrator(userId, eventId).event();
    var at = clock.instant();
    var closed = event.closed();
    stored(events.close(closed, userId, at), closed, userId, EventNotClosableException::new);
    return changed(closed, userId, at);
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
   * Corrects the organiser's name, which only the FarolAdmin sets, in any status (#335): nobody else can, and
   * participants still read it on a closed event. Answers nothing, because the FarolAdmin sees an event only through
   * {@link #list} (US-07).
   */
  @Transactional
  public void correctOrganiser(UUID userId, UUID eventId, String organiserName) {
    var at = clock.instant();
    platformAdmin(userId, at, "correctOrganiser");
    var corrected = platformEvent(userId, eventId).organisedBy(organiserName);
    // No status refuses it, so the only miss of an event that is still there is a lost race
    stored(events.correctOrganiser(corrected, userId, at), corrected, userId, EventChangedConcurrentlyException::new);
    outbox.add(EventEvents.changed(corrected, userId, at));
    audit.edited(userId, eventId, at, List.of("organiserName"), corrected.version());
  }

  /**
   * The event itself, for the three operations of the FarolAdmin, who is a member of none (D3). An event that is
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
