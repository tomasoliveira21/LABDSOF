package pt.isep.labdsof.reports.domain;

import java.time.Duration;
import java.time.Instant;

/**
 * The seven report types of features.md §6.1, with the codes confirmed on 21 November 2026, and how long a report of
 * each type stays, decided on 15 December 2026 (decision 2; spec US-47 D2). Hazard and WrongInformation stay until
 * the team closes them.
 */
// The constants are the contract values (API, events, database), so they keep its PascalCase.
@SuppressWarnings("java:S115")
public enum ReportType {
  QueueAtEntrance(Duration.ofMinutes(30)),
  CrowdedArea(Duration.ofMinutes(20)),
  WcProblem(Duration.ofMinutes(60)),
  NoWater(Duration.ofMinutes(60)),
  Hazard(null),
  TransportProblem(Duration.ofMinutes(30)),
  WrongInformation(null);

  private final Duration lifetime;

  ReportType(Duration lifetime) {
    this.lifetime = lifetime;
  }

  /** When a report of this type made at {@code submittedAt} expires; null when it has no limit. */
  public Instant expiresAt(Instant submittedAt) {
    return lifetime == null ? null : submittedAt.plus(lifetime);
  }
}
