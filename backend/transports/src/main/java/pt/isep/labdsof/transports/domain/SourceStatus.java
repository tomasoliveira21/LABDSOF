package pt.isep.labdsof.transports.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Whether the bus source is available (US-43 D3, D4): the last run did not fail after the last valid import, and that
 * import is no older than the freshness limit (exactly the limit is still available). The team reads it as it is; for
 * the participant, the data of a source that is not available is stale ({@link BusView}, US-42 D2).
 * {@code busRouteCount} is how many bus routes the event has, so a caller can tell an event that uses the source from
 * one that does not.
 */
public record SourceStatus(boolean available, Optional<Instant> lastValidImportAt, int busRouteCount) {

  public SourceStatus {
    if (lastValidImportAt == null) {
      throw new IllegalArgumentException("the last valid import is an Optional, never null");
    }
    if (busRouteCount < 0) {
      throw new IllegalArgumentException("a route count cannot be negative");
    }
  }

  public static SourceStatus of(Optional<Instant> lastSucceededAt, boolean failedSince, int busRouteCount, Instant now,
      Duration freshness) {
    var available = lastSucceededAt.isPresent() && !failedSince
        && Duration.between(lastSucceededAt.get(), now).compareTo(freshness) <= 0;
    return new SourceStatus(available, lastSucceededAt, busRouteCount);
  }
}
