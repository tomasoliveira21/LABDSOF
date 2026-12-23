package pt.isep.labdsof.transports.application;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.isep.labdsof.transports.domain.BusRoute;
import pt.isep.labdsof.transports.domain.EventCopy;
import pt.isep.labdsof.transports.domain.EventStatus;
import pt.isep.labdsof.transports.domain.NewBusRoute;
import pt.isep.labdsof.transports.domain.NewShuttle;
import pt.isep.labdsof.transports.domain.OptionChange;
import pt.isep.labdsof.transports.domain.OptionStatus;
import pt.isep.labdsof.transports.domain.ShuttleCancelledException;
import pt.isep.labdsof.transports.domain.ShuttleDelay;
import pt.isep.labdsof.transports.domain.StoredOption;
import pt.isep.labdsof.transports.domain.TransportMode;

/**
 * The event's transport options: its external bus routes (spec US-41 D2 to D4, D15) and its shuttles, with the
 * change and the removal of either (US-37 D4 to D10). The answers come in the order of US-41 D3 — 404, 403, 409 —
 * so an outsider never learns more than 404.
 */
@Service
public class TransportOptionService {

  private static final Logger log = LoggerFactory.getLogger(TransportOptionService.class);
  private static final String EVENT_ID = "eventId";
  private static final String OPTION_ID = "optionId";
  private static final String USER_ID = "userId";

  private final LocalCopies copies;
  private final TransportOptions options;
  private final Clock clock;
  private final AccessAudit audit;

  public TransportOptionService(LocalCopies copies, TransportOptions options, Clock clock, AccessAudit audit) {
    this.copies = copies;
    this.options = options;
    this.clock = clock;
    this.audit = audit;
  }

  /**
   * @throws EventNotFoundException, ForbiddenException, EventClosedException, UnknownStopException,
   *     BusRouteTakenException or BusRouteLimitException
   */
  @Transactional
  public StoredOption addBusRoute(UUID eventId, UUID userId, NewBusRoute route) {
    var event = mayEditTransport(eventId, userId);
    if (event.status() == EventStatus.Closed) {
      throw new EventClosedException();
    }
    requireLiveStops(eventId, route.stopPoiIds());
    var stored = new BusRoute(UUID.randomUUID(), eventId, route.externalRoute(), route.name(), clock.instant(),
        userId);
    switch (options.addBusRoute(stored, route.stopPoiIds(), NewBusRoute.MAX_PER_EVENT)) {
      case TAKEN -> throw new BusRouteTakenException();
      case FULL -> throw new BusRouteLimitException();
      case CLOSED -> throw new EventClosedException();
      case GONE -> throw new EventNotFoundException();
      case ADDED -> log.atInfo()
          .addKeyValue(EVENT_ID, eventId.toString())
          .addKeyValue(OPTION_ID, stored.optionId().toString())
          .addKeyValue("externalRoute", stored.externalRoute())
          .addKeyValue(USER_ID, userId.toString())
          .log("Bus route added to the event");
    }
    return new StoredOption(stored.optionId(), eventId, TransportMode.ExternalBus, stored.name(),
        stored.externalRoute(), route.stopPoiIds(), List.of(), 1, OptionStatus.scheduled());
  }

  /**
   * US-37 AC-1: the shuttle with its stops and departures, stored for the event.
   *
   * @throws EventNotFoundException, ForbiddenException, EventClosedException, UnknownStopException or
   *     ShuttleLimitException
   */
  @Transactional
  public StoredOption addShuttle(UUID eventId, UUID userId, NewShuttle shuttle) {
    var event = mayEditTransport(eventId, userId);
    if (event.status() == EventStatus.Closed) {
      throw new EventClosedException();
    }
    requireLiveStops(eventId, shuttle.stopPoiIds());
    var stored = StoredOption.newShuttle(UUID.randomUUID(), eventId, shuttle);
    switch (options.addShuttle(stored, userId, clock.instant(), NewShuttle.MAX_PER_EVENT)) {
      case FULL -> throw new ShuttleLimitException();
      case CLOSED -> throw new EventClosedException();
      case GONE -> throw new EventNotFoundException();
      // A shuttle has no unique field, so the insert cannot lose a race the way a bus route can
      case TAKEN, ADDED -> logged(stored, userId, "added");
    }
    return stored;
  }

  /**
   * US-37 AC-3: the option's new editable state, if the version the caller read is still the stored one (D6).
   *
   * @throws EventNotFoundException, ForbiddenException, TransportOptionNotFoundException, EventClosedException,
   *     UnknownStopException or OptionChangedException
   */
  @Transactional
  public StoredOption change(UUID eventId, UUID userId, UUID optionId, OptionChange change) {
    var live = editable(eventId, userId, optionId);
    var checked = change.forMode(live.mode()); // the mode's own 400s come before the 409s (D8)
    if (live.version() != change.version()) {
      throw new OptionChangedException(); // D6: the caller read an older version; the SQL guards the race itself
    }
    var at = clock.instant();
    var updated = live.changed(checked, at);
    // Only the stops this PATCH adds: the body carries the option's whole state (D6), so a stop removed in Events
    // after the option named it would otherwise refuse every later PATCH of that option, with nothing the caller
    // can send to get past it
    requireLiveStops(eventId, added(live.stopPoiIds(), updated.stopPoiIds()));
    switch (options.change(updated, userId, at)) {
      case STALE -> throw new OptionChangedException();
      case GONE -> throw new TransportOptionNotFoundException();
      case CLOSED -> throw new EventClosedException();
      case EVENT_GONE -> throw new EventNotFoundException();
      case CANCELLED -> throw new ShuttleCancelledException(); // setStatus only; a change never meets it
      case DONE -> logged(updated, userId, "changed");
    }
    return options.find(eventId, optionId).orElseThrow(TransportOptionNotFoundException::new);
  }

  /**
   * US-37 AC-3: the option and its departures removed, the stops left alone (D7).
   *
   * @throws EventNotFoundException, ForbiddenException, TransportOptionNotFoundException or EventClosedException
   */
  @Transactional
  public void remove(UUID eventId, UUID userId, UUID optionId) {
    var live = editable(eventId, userId, optionId);
    switch (options.remove(eventId, optionId)) {
      case GONE, STALE -> throw new TransportOptionNotFoundException();
      case CLOSED -> throw new EventClosedException();
      case EVENT_GONE -> throw new EventNotFoundException();
      case CANCELLED -> throw new ShuttleCancelledException(); // setStatus only; a removal never meets it
      case DONE -> logged(live, userId, "removed");
    }
  }

  /**
   * US-38 AC-1 and AC-2, #331 D1: the departures {@code delay} names delayed, or on time again when it clears them.
   *
   * @throws EventNotFoundException, ForbiddenException, TransportOptionNotFoundException, EventClosedException,
   *     InvalidTransportOptionException, ShuttleCancelledException or UnknownDepartureException
   */
  @Transactional
  public StoredOption delay(UUID eventId, UUID userId, UUID optionId, ShuttleDelay delay) {
    var at = clock.instant();
    return statusWritten(editable(eventId, userId, optionId).delayed(delay, at), userId, at,
        delay.departures().size());
  }

  /**
   * US-38 AC-1: the shuttle cancelled, with the time it was decided.
   *
   * @throws EventNotFoundException, ForbiddenException, TransportOptionNotFoundException, EventClosedException or
   *     InvalidTransportOptionException
   */
  @Transactional
  public StoredOption cancel(UUID eventId, UUID userId, UUID optionId) {
    var at = clock.instant();
    return statusWritten(editable(eventId, userId, optionId).cancelled(at), userId, at, null);
  }

  /**
   * The status of US-38, stored with its author and its time, and logged without the team's note (D7).
   *
   * @param named how many departures a delay named, for the log (#331 D8); null for a cancellation, which names none
   */
  private StoredOption statusWritten(StoredOption shuttle, UUID userId, Instant at, Integer named) {
    switch (options.setStatus(shuttle, userId, at)) {
      case GONE, STALE -> throw new TransportOptionNotFoundException();
      case CLOSED -> throw new EventClosedException();
      case EVENT_GONE -> throw new EventNotFoundException();
      // D4: the write's own guard; the domain has already refused it on the option read under the lock
      case CANCELLED -> throw new ShuttleCancelledException();
      case DONE -> statusLogged(shuttle, userId, named);
    }
    return options.find(shuttle.eventId(), shuttle.optionId()).orElseThrow(TransportOptionNotFoundException::new);
  }

  private void statusLogged(StoredOption shuttle, UUID userId, Integer named) {
    var line = log.atInfo()
        .addKeyValue(EVENT_ID, shuttle.eventId().toString())
        .addKeyValue(OPTION_ID, shuttle.optionId().toString())
        .addKeyValue("status", shuttle.status().status().name())
        .addKeyValue(USER_ID, userId.toString());
    // Left out on a clear or a cancel, rather than logged as the string "null"
    if (shuttle.status().delayMinutes() != null) {
      line = line.addKeyValue("delayMinutes", shuttle.status().delayMinutes().toString());
    }
    if (named != null) {
      line = line.addKeyValue("departures", named.toString());
    }
    line.log("Shuttle status written");
  }

  /**
   * The option this caller may change: their access, the event's status, and an option of this event (D7, D8). Read
   * under the event's lock, so the write that follows replaces the option this one read (#331 D3, D5, D7).
   */
  private StoredOption editable(UUID eventId, UUID userId, UUID optionId) {
    var event = mayEditTransport(eventId, userId);
    if (event.status() == EventStatus.Closed) {
      throw new EventClosedException();
    }
    return options.findForWriting(eventId, optionId).orElseThrow(TransportOptionNotFoundException::new);
  }

  /** D5: a stop the copy does not hold, or holds as removed, is a 409 — the copy can lag behind Events. */
  private void requireLiveStops(UUID eventId, List<UUID> stopPoiIds) {
    if (stopPoiIds.isEmpty()) {
      return; // No query for a PATCH that adds no stop
    }
    if (!copies.liveStopIds(eventId, stopPoiIds).containsAll(stopPoiIds)) {
      throw new UnknownStopException();
    }
  }

  /** The stops of {@code wanted} the option does not already hold, in the order they were sent. */
  private static List<UUID> added(List<UUID> held, List<UUID> wanted) {
    return wanted.stream().filter(stop -> !held.contains(stop)).toList();
  }

  /** D10: one line per write that happened, never the stop names or the destinations. */
  private void logged(StoredOption option, UUID userId, String action) {
    log.atInfo()
        .addKeyValue(EVENT_ID, option.eventId().toString())
        .addKeyValue(OPTION_ID, option.optionId().toString())
        .addKeyValue("mode", option.mode().name())
        .addKeyValue("action", action)
        .addKeyValue(USER_ID, userId.toString())
        .log("Transport option written");
  }

  private EventCopy mayEditTransport(UUID eventId, UUID userId) {
    return TransportEditAccess.require(copies, audit, clock.instant(), eventId, userId);
  }
}
