package pt.isep.labdsof.reports.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A participant's report of a problem at a point of the venue map (features.md §6, spec US-47 D1). The reporter's
 * account ID is kept for the limit (US-48) and the badges, and never shown (D4, decision 6 of 15 December 2026).
 */
public record CommunityReport(UUID id, UUID eventId, String reporterId, UUID clientRequestId, ReportType type,
    Location location, ReportStatus status, Instant submittedAt, Instant updatedAt, Instant expiresAt) {

  public CommunityReport {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(eventId, "eventId");
    Objects.requireNonNull(clientRequestId, "clientRequestId");
    Objects.requireNonNull(type, "type");
    Objects.requireNonNull(location, "location");
    Objects.requireNonNull(status, "status");
    Objects.requireNonNull(submittedAt, "submittedAt");
    Objects.requireNonNull(updatedAt, "updatedAt");
    if (reporterId == null || reporterId.isBlank()) {
      throw new IllegalArgumentException("reporterId is required");
    }
  }

  /** A new report: Pending, with the expiry of its type (D2). */
  public static CommunityReport submit(UUID id, UUID eventId, String reporterId, UUID clientRequestId,
      ReportType type, Location location, Instant at) {
    Objects.requireNonNull(type, "type");
    return new CommunityReport(id, eventId, reporterId, clientRequestId, type, location, ReportStatus.Pending, at, at,
        type.expiresAt(at));
  }

  /** Whether a retry with this report's clientRequestId sends the same report (D7). */
  public boolean sameContent(ReportType otherType, Location otherLocation) {
    return type == otherType && location.equals(otherLocation);
  }
}
