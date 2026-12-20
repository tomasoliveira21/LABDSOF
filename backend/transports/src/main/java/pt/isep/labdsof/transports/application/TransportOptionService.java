package pt.isep.labdsof.transports.application;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.isep.labdsof.transports.application.AccessAudit.Refusal;
import pt.isep.labdsof.transports.domain.BusRoute;
import pt.isep.labdsof.transports.domain.EventAccess;
import pt.isep.labdsof.transports.domain.EventCopy;
import pt.isep.labdsof.transports.domain.EventStatus;
import pt.isep.labdsof.transports.domain.Membership;
import pt.isep.labdsof.transports.domain.NewBusRoute;
import pt.isep.labdsof.transports.domain.NewShuttle;
import pt.isep.labdsof.transports.domain.OptionChange;
import pt.isep.labdsof.transports.domain.OptionStatus;
import pt.isep.labdsof.transports.domain.ShuttleDelay;
import pt.isep.labdsof.transports.domain.StoredOption;
import pt.isep.labdsof.transports.domain.Team;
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
    var updated = live.changed(checked);
    requireLiveStops(eventId, updated.stopPoiIds());
    switch (options.change(updated, userId, clock.instant())) {
      case STALE -> throw new OptionChangedException();
      case GONE -> throw new TransportOptionNotFoundException();
      case CLOSED -> throw new EventClosedException();
      case EVENT_GONE -> throw new EventNotFoundException();
      case DONE -> logged(updated, userId, "changed");
    }
    return updated;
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
      case DONE -> logged(live, userId, "removed");
    }
  }

  /**
   * US-38 AC-1 and AC-2: the shuttle delayed by {@code delay}, or scheduled again when it clears it.
   *
   * @throws EventNotFoundException, ForbiddenException, TransportOptionNotFoundException, EventClosedException,
   *     InvalidTransportOptionException or ShuttleCancelledException
   */
  @Transactional
  public StoredOption delay(UUID eventId, UUID userId, UUID optionId, ShuttleDelay delay) {
    var at = clock.instant();
    return statusWritten(editable(eventId, userId, optionId).delayed(delay, at), userId, at);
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
    return statusWritten(editable(eventId, userId, optionId).cancelled(at), userId, at);
  }

  /** The status of US-38, stored with its author and its time, and logged without the team's note (D7). */
  private StoredOption statusWritten(StoredOption shuttle, UUID userId, Instant at) {
    switch (options.setStatus(shuttle, userId, at)) {
      case GONE, STALE -> throw new TransportOptionNotFoundException();
      case CLOSED -> throw new EventClosedException();
      case EVENT_GONE -> throw new EventNotFoundException();
      case DONE -> log.atInfo()
          .addKeyValue(EVENT_ID, shuttle.eventId().toString())
          .addKeyValue(OPTION_ID, shuttle.optionId().toString())
          .addKeyValue("status", shuttle.status().status().name())
          .addKeyValue("delayMinutes", String.valueOf(shuttle.status().delayMinutes()))
          .addKeyValue(USER_ID, userId.toString())
          .log("Shuttle status written");
    }
    return shuttle;
  }

  /** The option this caller may change: their access, the event's status, and an option of this event (D7, D8). */
  private StoredOption editable(UUID eventId, UUID userId, UUID optionId) {
    var event = mayEditTransport(eventId, userId);
    if (event.status() == EventStatus.Closed) {
      throw new EventClosedException();
    }
    return options.find(eventId, optionId).orElseThrow(TransportOptionNotFoundException::new);
  }

  /** D5: a stop the copy does not hold, or holds as removed, is a 409 — the copy can lag behind Events. */
  private void requireLiveStops(UUID eventId, List<UUID> stopPoiIds) {
    if (!copies.liveStopIds(eventId, stopPoiIds).containsAll(stopPoiIds)) {
      throw new UnknownStopException();
    }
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
    var event = copies.event(eventId);
    Optional<Membership> membership = copies.membership(eventId, userId);
    List<Team> teams = membership
        .map(m -> m.teamIds().stream().map(copies::team).flatMap(Optional::stream).toList())
        .orElse(List.of());
    return switch (EventAccess.canEditTransport(membership, event, teams)) {
      case NOT_FOUND -> {
        if (event.isPresent()) {
          var refusal = EventAccess.isActiveMemberOf(eventId, membership) ? Refusal.NOT_VISIBLE : Refusal.NOT_A_MEMBER;
          audit.refused(userId, eventId, clock.instant(), refusal);
        }
        throw new EventNotFoundException();
      }
      case FORBIDDEN -> {
        audit.refused(userId, eventId, clock.instant(), Refusal.MISSING_PERMISSION);
        throw new ForbiddenException();
      }
      case ALLOWED -> event.orElseThrow();
    };
  }
}
