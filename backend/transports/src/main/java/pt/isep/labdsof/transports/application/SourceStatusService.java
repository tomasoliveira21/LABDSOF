package pt.isep.labdsof.transports.application;

import java.time.Clock;
import java.time.Duration;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.isep.labdsof.transports.domain.SourceStatus;

/**
 * Whether the bus source is available, for the team's warning (spec US-43 D2 to D5, D8): read on each request from the
 * import record and the event's routes, nothing stored. An answered read writes no log line; a refusal is audited.
 */
@Service
public class SourceStatusService {

  private final LocalCopies copies;
  private final TransportOptions options;
  private final SourceImports imports;
  private final Clock clock;
  private final AccessAudit audit;
  private final Duration freshness;

  public SourceStatusService(LocalCopies copies, TransportOptions options, SourceImports imports, Clock clock,
      AccessAudit audit, @Value("${farol.transport.source.freshness}") Duration freshness) {
    this.copies = copies;
    this.options = options;
    this.imports = imports;
    this.clock = clock;
    this.audit = audit;
    this.freshness = freshness;
  }

  /**
   * @throws EventNotFoundException or ForbiddenException when the caller may not change the event's transport (D2,
   *     AC-3)
   */
  @Transactional(readOnly = true)
  public SourceStatus status(UUID eventId, UUID userId) {
    var now = clock.instant();
    TransportEditAccess.require(copies, audit, now, eventId, userId);
    var lastSucceededAt = imports.lastSucceededAt();
    // Before any success there is nothing to have failed after (D5)
    var failedSince = lastSucceededAt.map(imports::failedAfter).orElse(false);
    return SourceStatus.of(lastSucceededAt, failedSince, options.busRoutes(eventId).size(), now, freshness);
  }
}
