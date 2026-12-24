package pt.isep.labdsof.transports.application;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import pt.isep.labdsof.transports.domain.BusRoute;
import pt.isep.labdsof.transports.domain.ListedOption;
import pt.isep.labdsof.transports.domain.StoredOption;

/** Port: an event's transport options — its external bus routes (spec US-41 D2, D4) and its shuttles (US-37). */
public interface TransportOptions {

  /**
   * What adding an option did. {@code CLOSED} and {@code GONE}: the event's copy, read again under the lock, is
   * closed, or suspended or missing, so an {@code EventChanged} applied after the caller's access check still counts
   * (US-41 D3). {@code TAKEN} is a bus route the event already has, which no shuttle can be.
   */
  enum Added { ADDED, TAKEN, FULL, CLOSED, GONE }

  /**
   * What changing or removing an option did. {@code STALE}: the stored version is not the one the caller read
   * (US-37 D6). {@code GONE}: no such option in this event. {@code CLOSED} and {@code EVENT_GONE} are the status
   * read under the lock, as on {@link Added}. {@code CANCELLED}: the row was already cancelled when the write took
   * the lock, so a delay that is not a clear must not undo it (US-38 D4).
   */
  enum Write { DONE, STALE, GONE, CLOSED, EVENT_GONE, CANCELLED }

  /**
   * Stores the route unless the event already has it ({@code TAKEN}) or already holds {@code limit} routes
   * ({@code FULL}). Runs in the caller's transaction and locks the event's copy, so it also holds for requests at the
   * same time. The event's status is read under that lock ({@code CLOSED}, {@code GONE}).
   */
  Added addBusRoute(BusRoute route, List<UUID> stopPoiIds, int limit);

  /**
   * Stores the shuttle with its departures unless the event already holds {@code limit} shuttles ({@code FULL}),
   * under the same lock and with the same status check as {@link #addBusRoute} (US-37 D4, D8).
   */
  Added addShuttle(StoredOption shuttle, UUID by, Instant at, int limit);

  /** The event's option, whatever its mode; empty for an unknown id and for an option of another event (D7). */
  Optional<StoredOption> find(UUID eventId, UUID optionId);

  /**
   * As {@link #find}, once this transaction holds the event's lock. No other write of the event can come between this
   * read and the write that follows, so what the caller works out from the option — which departures are late, and the
   * status that follows from them — is worked out from the row it replaces (#331 D3, D5, D7).
   */
  Optional<StoredOption> findForWriting(UUID eventId, UUID optionId);

  /**
   * Replaces the option's name, stops, departures and status with {@code updated}, if the stored version is still the
   * one {@code updated} was built from ({@code STALE} otherwise, D6). {@code by} is recorded as who decided the status
   * only when the change moves it (#331 D5). Under the same lock and status check as the adds.
   */
  Write change(StoredOption updated, UUID by, Instant at);

  /** Removes the option and its departures, leaving the stops alone (D7). Under the same lock and status check. */
  Write remove(UUID eventId, UUID optionId);

  /**
   * Stores the shuttle's status, the member who decided it and when, and the expected times of its departures
   * (US-38 D1, D5). The option's version is not touched, and no version is compared: the last write wins. Under the
   * same lock and status check as the other writes.
   *
   * <p>The cancellation is guarded in the write itself, not only in the domain: a delay worked out from an option read
   * with {@link #find}, before the lock, would otherwise overwrite a cancellation committed in between with a 200, and
   * the {@code 409} of D4 would never happen. A delay that is not a clear against a cancelled row is
   * {@code CANCELLED}.
   */
  Write setStatus(StoredOption shuttle, UUID by, Instant at);

  /**
   * Every option of the event, in the order they were added, each with all its departures by scheduled time and then
   * destination (US-39 D2, D5). Read in one statement, so a delay and the expected times it wrote always come from the
   * same moment, and the cost does not grow with the number of options (D8).
   */
  List<ListedOption> list(UUID eventId);

  /** The event's external bus routes, in the order they were added. */
  List<BusRoute> busRoutes(UUID eventId);
}
