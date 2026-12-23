package pt.isep.labdsof.transports.application;

import java.time.Duration;
import java.time.Instant;
import pt.isep.labdsof.transports.domain.SourceStatus;

/**
 * The state of the bus source now, read from the import record: the one rule behind the team's warning (spec US-43 D3,
 * D5) and the participant's (US-42 D2, D3), so the two never disagree.
 */
final class CurrentSource {

  private CurrentSource() {}

  static SourceStatus read(SourceImports imports, int busRouteCount, Instant now, Duration freshness) {
    var lastSucceededAt = imports.lastSucceededAt();
    // Before any success there is nothing to have failed after (US-43 D5)
    var failedSince = lastSucceededAt.map(imports::failedAfter).orElse(false);
    return SourceStatus.of(lastSucceededAt, failedSince, busRouteCount, now, freshness);
  }
}
