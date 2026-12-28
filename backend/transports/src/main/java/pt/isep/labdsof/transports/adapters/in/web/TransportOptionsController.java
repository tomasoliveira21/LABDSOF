package pt.isep.labdsof.transports.adapters.in.web;

import java.net.URI;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;
import pt.isep.labdsof.transports.adapters.in.web.generated.api.TransportOptionsApi;
import pt.isep.labdsof.transports.adapters.in.web.generated.model.Departure;
import pt.isep.labdsof.transports.adapters.in.web.generated.model.NewDeparture;
import pt.isep.labdsof.transports.adapters.in.web.generated.model.NewTransportOption;
import pt.isep.labdsof.transports.adapters.in.web.generated.model.ShuttleDelay;
import pt.isep.labdsof.transports.adapters.in.web.generated.model.ShuttleStatus;
import pt.isep.labdsof.transports.adapters.in.web.generated.model.TransportMode;
import pt.isep.labdsof.transports.adapters.in.web.generated.model.TransportOption;
import pt.isep.labdsof.transports.adapters.in.web.generated.model.TransportOptionList;
import pt.isep.labdsof.transports.adapters.in.web.generated.model.TransportOptionUpdate;
import pt.isep.labdsof.transports.adapters.in.web.generated.model.TransportStopName;
import pt.isep.labdsof.transports.application.TransportOptionListService;
import pt.isep.labdsof.transports.application.TransportOptionService;
import pt.isep.labdsof.transports.domain.NewBusRoute;
import pt.isep.labdsof.transports.domain.NewShuttle;
import pt.isep.labdsof.transports.domain.OptionChange;
import pt.isep.labdsof.transports.domain.StoredOption;

/**
 * The event's transport options: reading them (spec US-39), adding a shuttle or a bus route, changing one and removing
 * one (specs US-37 D4 to D10, US-41 D2). The body is checked before the caller's access (US-41 D3), since a 400 about
 * the body tells nothing about the event; the two checks that need the option's mode wait for the read, which needs
 * that access (US-37 D6).
 *
 * <p>The generated models and the domain both name a {@code Departure} and a {@code TransportMode}: the generated
 * ones are imported here, as everywhere in this adapter, and the domain's are written out.
 */
@RestController
class TransportOptionsController implements TransportOptionsApi {

  private final TransportOptionService service;
  private final TransportOptionListService lists;

  TransportOptionsController(TransportOptionService service, TransportOptionListService lists) {
    this.service = service;
    this.lists = lists;
  }

  @Override
  public ResponseEntity<TransportOptionList> listTransportOptions(UUID eventId) {
    var transport = lists.list(eventId, TokenIdentity.userId());
    return ResponseEntity.ok(new TransportOptionList(
        transport.options().stream().map(item -> option(item.option(), item.lastUpdatedAt())).toList(),
        transport.stops().stream().map(stop -> new TransportStopName(stop.poiId(), stop.name())).toList()));
  }

  @Override
  public ResponseEntity<TransportOption> createTransportOption(UUID eventId, NewTransportOption body) {
    var userId = TokenIdentity.userId();
    if (body.mode() == TransportMode.SHUTTLE) {
      var shuttle = service.addShuttle(eventId, userId,
          NewShuttle.of(body.name(), body.externalRoute(), body.stopPoiIds(), departures(body.departures())));
      return ResponseEntity.created(location(eventId, shuttle.optionId())).body(option(shuttle));
    }
    var route = service.addBusRoute(eventId, userId,
        NewBusRoute.of(body.externalRoute(), body.name(), body.stopPoiIds(), !body.departures().isEmpty()));
    return ResponseEntity.created(location(eventId, route.optionId())).body(option(route));
  }

  @Override
  public ResponseEntity<TransportOption> updateTransportOption(UUID eventId, UUID optionId,
      TransportOptionUpdate body) {
    var change = OptionChange.of(body.version(), body.name(), body.stopPoiIds(), departures(body.departures()));
    return ResponseEntity.ok(option(service.change(eventId, TokenIdentity.userId(), optionId, change)));
  }

  @Override
  public ResponseEntity<TransportOption> delayShuttle(UUID eventId, UUID optionId, ShuttleDelay body) {
    var delay = pt.isep.labdsof.transports.domain.ShuttleDelay.of(body.delayMinutes(),
        departures(body.departures()), body.note());
    return ResponseEntity.ok(option(service.delay(eventId, TokenIdentity.userId(), optionId, delay)));
  }

  @Override
  public ResponseEntity<TransportOption> cancelShuttle(UUID eventId, UUID optionId) {
    return ResponseEntity.ok(option(service.cancel(eventId, TokenIdentity.userId(), optionId)));
  }

  @Override
  public ResponseEntity<Void> deleteTransportOption(UUID eventId, UUID optionId) {
    service.remove(eventId, TokenIdentity.userId(), optionId);
    return ResponseEntity.noContent().build();
  }

  private static URI location(UUID eventId, UUID optionId) {
    return URI.create("/api/v1/events/" + eventId + "/transport-options/" + optionId);
  }

  private static List<pt.isep.labdsof.transports.domain.Departure> departures(List<NewDeparture> departures) {
    // A null element is left as null for the domain to refuse with its own 400; @Valid lets it through, and reading
    // destination() off it here would be a 500 instead
    return departures.stream()
        .map(departure -> departure == null ? null
            : new pt.isep.labdsof.transports.domain.Departure(departure.destination(),
                departure.scheduledAt() == null ? null : departure.scheduledAt().toInstant()))
        .toList(); // Stream.toList, unlike Collectors.toUnmodifiableList, keeps a null element
  }

  /** What a write answers: the option without its last update, which only the list sends (US-39 D7). */
  private static TransportOption option(StoredOption stored) {
    return option(stored, null);
  }

  private static TransportOption option(StoredOption stored, Instant lastUpdatedAt) {
    var mode = stored.mode() == pt.isep.labdsof.transports.domain.TransportMode.Shuttle
        ? TransportMode.SHUTTLE : TransportMode.EXTERNAL_BUS;
    var status = stored.status();
    return new TransportOption(stored.optionId(), stored.version(),
        ShuttleStatus.fromValue(status.status().name()), status.delayMinutes(), status.note(),
        utc(status.changedAt()), utc(lastUpdatedAt), mode, stored.name(), stored.externalRoute(), stored.stopPoiIds(),
        stored.departures().stream().map(TransportOptionsController::departure).toList());
  }

  private static Departure departure(pt.isep.labdsof.transports.domain.Departure stored) {
    return new Departure(stored.destination(), utc(stored.scheduledAt()), utc(stored.expectedAt()));
  }

  /** The time as the contract writes it, or null for one that is missing. */
  private static OffsetDateTime utc(Instant at) {
    return at == null ? null : at.atOffset(ZoneOffset.UTC);
  }
}
