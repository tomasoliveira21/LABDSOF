package pt.isep.labdsof.events.adapters.in.web;

import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;
import pt.isep.labdsof.events.adapters.in.web.generated.api.EventsApi;
import pt.isep.labdsof.events.adapters.in.web.generated.model.Event;
import pt.isep.labdsof.events.adapters.in.web.generated.model.EventChange;
import pt.isep.labdsof.events.adapters.in.web.generated.model.EventSummary;
import pt.isep.labdsof.events.adapters.in.web.generated.model.NewEvent;
import pt.isep.labdsof.events.adapters.in.web.generated.model.OrganiserCorrection;
import pt.isep.labdsof.events.application.EventQueryService;
import pt.isep.labdsof.events.application.EventService;

@RestController
class EventsController implements EventsApi {

  private final EventQueryService events;
  private final EventService service;

  EventsController(EventQueryService events, EventService service) {
    this.events = events;
    this.service = service;
  }

  @Override
  public ResponseEntity<Event> getEvent(UUID eventId) {
    return ResponseEntity.ok(EventResponse.of(events.get(TokenIdentity.currentUserId(), eventId)));
  }

  /**
   * The draft as its creator sees it once (US-06): a {@code 201} with no join link, because only the publish
   * generates a join code. The FarolAdmin reads it back through {@link #listEvents}, never through the event.
   */
  @Override
  public ResponseEntity<Event> createEvent(NewEvent newEvent) {
    var created = service.create(TokenIdentity.currentUserId(), newEvent.name(), newEvent.organiserName(),
        newEvent.dates().start(), newEvent.dates().end(), newEvent.description());
    return ResponseEntity.status(HttpStatus.CREATED).body(EventResponse.of(created));
  }

  /** Every event with the five fields §4.1 allows the FarolAdmin (US-07). */
  @Override
  public ResponseEntity<List<EventSummary>> listEvents() {
    return ResponseEntity.ok(service.list(TokenIdentity.currentUserId()).stream()
        .map(EventResponse::summaryOf)
        .toList());
  }

  /**
   * The edited event, the same body GET answers (US-10). An absent {@code dates} arrives as a null and is the one
   * way to leave the range alone; a {@code dates} with only one end never reaches here at all, because the
   * contract makes both ends required and the generated {@code @NotNull} answers {@code 400} first (D2). The two
   * ends are passed on separately so the use case states the same rule for callers that are not the web layer.
   */
  @Override
  public ResponseEntity<Event> editEvent(UUID eventId, Long version, EventChange change) {
    var dates = change.dates();
    return ResponseEntity.ok(EventResponse.of(service.edit(TokenIdentity.currentUserId(), eventId, version,
        change.name(), dates == null ? null : dates.start(), dates == null ? null : dates.end(),
        change.description())));
  }

  /** The published event with its join link, the same body GET answers (US-11 D6). */
  @Override
  public ResponseEntity<Event> publishEvent(UUID eventId) {
    return ResponseEntity.ok(EventResponse.of(service.publish(TokenIdentity.currentUserId(), eventId)));
  }

  /**
   * The closed event, with no join link: it keeps its join code, because the table requires a closed event to,
   * and never answers it, because the link joins nothing any more (US-13 D5).
   */
  @Override
  public ResponseEntity<Event> closeEvent(UUID eventId) {
    return ResponseEntity.ok(EventResponse.of(service.close(TokenIdentity.currentUserId(), eventId)));
  }

  /** The suspended event, with no join link while it is suspended (US-09 D5, D6). */
  @Override
  public ResponseEntity<Event> suspendEvent(UUID eventId) {
    return ResponseEntity.ok(EventResponse.of(service.suspend(TokenIdentity.currentUserId(), eventId)));
  }

  /** The organiser's name, corrected by the FarolAdmin in any status (#335). */
  @Override
  public ResponseEntity<Void> correctOrganiser(UUID eventId, OrganiserCorrection organiserCorrection) {
    service.correctOrganiser(TokenIdentity.currentUserId(), eventId, organiserCorrection.organiserName());
    return ResponseEntity.noContent().build();
  }

  /** The event back in the status it had before, with the join link again if that status is Published (US-09). */
  @Override
  public ResponseEntity<Event> reactivateEvent(UUID eventId) {
    return ResponseEntity.ok(EventResponse.of(service.reactivate(TokenIdentity.currentUserId(), eventId)));
  }
}
