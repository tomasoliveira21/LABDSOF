package pt.isep.labdsof.transports.domain;

import java.time.Instant;

/**
 * An option as the event's list shows it (spec US-39 D2, D7): what is stored, and when it was last updated, the later
 * of its last change (US-37) and its last status change (US-38).
 */
public record ListedOption(StoredOption option, Instant lastUpdatedAt) {

  /** What a caller who may not change the event's transport gets: everything but the team's note (D4). */
  public ListedOption withoutNote() {
    var status = option.status();
    return new ListedOption(new StoredOption(option.optionId(), option.eventId(), option.mode(), option.name(),
        option.externalRoute(), option.stopPoiIds(), option.departures(), option.version(),
        new OptionStatus(status.status(), status.delayMinutes(), null, status.changedAt())), lastUpdatedAt);
  }
}
