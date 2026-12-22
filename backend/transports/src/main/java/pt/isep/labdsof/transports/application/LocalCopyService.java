package pt.isep.labdsof.transports.application;

import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.isep.labdsof.transports.domain.EventCopy;
import pt.isep.labdsof.transports.domain.Membership;
import pt.isep.labdsof.transports.domain.Team;
import pt.isep.labdsof.transports.domain.TransportStop;

/** Applies the consumed events to the local copies: idempotent by messageId and by version (ADR-004, spec D3). */
@Service
public class LocalCopyService {

  /**
   * {@code OTHER_EVENT}: a TeamChanged or a PointOfInterestChanged for a copy stored under another event
   * (#214 D7, US-37 D2), a producer bug.
   * {@code NOT_A_STOP}: a PointOfInterestChanged for a point Transports keeps nothing of (US-37 D2).
   */
  public enum Outcome { APPLIED, STALE, DUPLICATE, OTHER_EVENT, NOT_A_STOP }

  private final ProcessedMessages processed;
  private final LocalCopies copies;

  public LocalCopyService(ProcessedMessages processed, LocalCopies copies) {
    this.processed = processed;
    this.copies = copies;
  }

  @Transactional
  public Outcome apply(UUID messageId, Membership membership) {
    if (!processed.markProcessed(messageId)) {
      return Outcome.DUPLICATE;
    }
    return copies.upsertIfNewer(membership) ? Outcome.APPLIED : Outcome.STALE;
  }

  @Transactional
  public Outcome apply(UUID messageId, EventCopy event) {
    if (!processed.markProcessed(messageId)) {
      return Outcome.DUPLICATE;
    }
    return copies.upsertIfNewer(event) ? Outcome.APPLIED : Outcome.STALE;
  }

  @Transactional
  public Outcome apply(UUID messageId, Team team) {
    if (!processed.markProcessed(messageId)) {
      return Outcome.DUPLICATE;
    }
    var stored = copies.team(team.teamId());
    if (stored.isPresent() && !stored.get().eventId().equals(team.eventId())) {
      return Outcome.OTHER_EVENT;
    }
    return copies.upsertIfNewer(team) ? Outcome.APPLIED : Outcome.STALE;
  }

  /** US-37 D2: the event's transport stops, so a shuttle can name them. */
  @Transactional
  public Outcome apply(UUID messageId, TransportStop stop) {
    if (!processed.markProcessed(messageId)) {
      return Outcome.DUPLICATE;
    }
    var stored = copies.stop(stop.poiId());
    if (stored.isPresent() && !stored.get().eventId().equals(stop.eventId())) {
      return Outcome.OTHER_EVENT; // A stop no more moves to another event than a team does (#214 D7)
    }
    return copies.upsertIfNewer(stop) ? Outcome.APPLIED : Outcome.STALE;
  }

  /**
   * A point of interest of another type: nothing to keep, and the message must not be read again (US-37 D2). The
   * messageId is marked all the same, so a redelivery is as cheap as a duplicate of a stop.
   */
  @Transactional
  public Outcome ignorePoint(UUID messageId) {
    return processed.markProcessed(messageId) ? Outcome.NOT_A_STOP : Outcome.DUPLICATE;
  }
}
