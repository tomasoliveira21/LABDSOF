package pt.isep.labdsof.events.application;

import java.util.UUID;
import pt.isep.labdsof.events.domain.DateRange;
import pt.isep.labdsof.events.domain.Event;
import pt.isep.labdsof.events.domain.EventStatus;

/**
 * What a reader of an event gets. {@code joinCode} is null unless the event is Published; F03 turns it
 * into joinLink.
 *
 * <p>{@code version} is carried since US-10 (D3): the edit is guarded on the version its caller read, so the read
 * has to answer it or the guard is a parameter nobody can supply. The FarolAdmin's {@link EventSummaryView}
 * deliberately does not have it — {@code features.md} §4.1 allows that role five fields, and it does not edit.
 */
public record EventView(UUID eventId, String name, String organiserName, DateRange dates, String description,
    EventStatus status, String joinCode, long version) {

  static EventView of(Event event) {
    var joinCode = event.status() == EventStatus.Published ? event.joinCode() : null;
    return new EventView(event.eventId(), event.name(), event.organiserName(), event.dates(),
        event.description(), event.status(), joinCode, event.version());
  }
}
