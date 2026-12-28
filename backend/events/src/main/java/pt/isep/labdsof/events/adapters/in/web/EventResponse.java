package pt.isep.labdsof.events.adapters.in.web;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import pt.isep.labdsof.events.adapters.in.web.generated.model.DateRange;
import pt.isep.labdsof.events.adapters.in.web.generated.model.Event;
import pt.isep.labdsof.events.adapters.in.web.generated.model.EventStatus;
import pt.isep.labdsof.events.adapters.in.web.generated.model.EventSummary;
import pt.isep.labdsof.events.application.EventSummaryView;
import pt.isep.labdsof.events.application.EventView;

/** Maps the use case's {@link EventView} to the contract's Event. No business rule here. */
final class EventResponse {

  /** Web app route that joins an event (US-12); the web app makes it absolute with its own origin for the QR code. */
  static final String JOIN_LINK = "/join/%s?code=%s";

  private EventResponse() {}

  /** The version is carried since US-10 (D3): its {@code PATCH} is guarded on the version its caller read here. */
  static Event of(EventView view) {
    return new Event(view.eventId(), view.name(), view.organiserName(),
        new DateRange(view.dates().start(), view.dates().end()), view.description(),
        EventStatus.fromValue(view.status().name()), view.version(),
        view.joinCode() == null ? null : JOIN_LINK.formatted(view.eventId(),
            URLEncoder.encode(view.joinCode(), StandardCharsets.UTF_8)));
  }

  /**
   * The FarolAdmin's view of one event (US-07). Deliberately not {@link #of}: no description and no join link
   * reach this body, because {@code features.md} §4.1 allows the role five fields and no more.
   */
  static EventSummary summaryOf(EventSummaryView view) {
    return new EventSummary(view.eventId(), view.name(), view.organiserName(),
        new DateRange(view.dates().start(), view.dates().end()),
        EventStatus.fromValue(view.status().name()), view.eventAdmins());
  }
}
