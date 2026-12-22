package pt.isep.labdsof.transports.application;

import java.time.Clock;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.isep.labdsof.transports.domain.EventTransport;
import pt.isep.labdsof.transports.domain.ListedOption;

/** What a member reads of the event's shuttles and bus routes (spec US-39 D2 to D8): nothing is stored. */
@Service
public class TransportOptionListService {

  private final LocalCopies copies;
  private final TransportOptions options;
  private final Clock clock;
  private final AccessAudit audit;

  public TransportOptionListService(LocalCopies copies, TransportOptions options, Clock clock, AccessAudit audit) {
    this.copies = copies;
    this.options = options;
    this.clock = clock;
    this.audit = audit;
  }

  /**
   * The event's options with the names of their stops. The team's note is left out for a caller who may not change
   * the transport (D4): hiding it on the page alone would still send it to every phone.
   *
   * @throws EventNotFoundException when the caller may not read the event (D3, AC-3)
   */
  @Transactional(readOnly = true)
  public EventTransport list(UUID eventId, UUID userId) {
    var reader = EventReadAccess.require(copies, audit, clock.instant(), eventId, userId);
    var stored = options.list(eventId);
    var listed = TransportEditAccess.isAllowed(copies, reader)
        ? stored : stored.stream().map(ListedOption::withoutNote).toList();
    var named = stored.stream().flatMap(item -> item.option().stopPoiIds().stream()).collect(Collectors.toSet());
    return new EventTransport(listed, copies.liveStops(eventId, named));
  }
}
