package pt.isep.labdsof.reports.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A participant's report of a problem at a point of the venue map (features.md §6, spec US-47 D1). The reporter's
 * account ID is kept for the limit (US-48) and the badges, and never shown (D4, decision 6 of 15 December 2026).
 * {@code version} is 1 when it is made and one more at each change (spec US-50 D8).
 */
public record CommunityReport(UUID id, UUID eventId, String reporterId, UUID clientRequestId, ReportType type,
    Location location, ReportStatus status, Instant submittedAt, Instant updatedAt, Instant expiresAt,
    long version) {

  public CommunityReport {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(eventId, "eventId");
    Objects.requireNonNull(type, "type");
    Objects.requireNonNull(status, "status");
    Objects.requireNonNull(submittedAt, "submittedAt");
    Objects.requireNonNull(updatedAt, "updatedAt");
    if (reporterId == null) {
      // Anonymised when the account was deleted (spec US-05 D13): no content is left, in any status
      if (clientRequestId != null || location != null) {
        throw new IllegalArgumentException("a report is whole or anonymised");
      }
    } else {
      Objects.requireNonNull(clientRequestId, "clientRequestId");
      Objects.requireNonNull(location, "location");
      if (reporterId.isBlank()) {
        throw new IllegalArgumentException("reporterId is required");
      }
    }
  }

  /** Whether the reporter's account was deleted and only the statistics are left (spec US-05 D13). */
  public boolean isAnonymised() {
    return reporterId == null;
  }

  /** A new report: Pending, with the expiry of its type (D2). */
  public static CommunityReport submit(UUID id, UUID eventId, String reporterId, UUID clientRequestId,
      ReportType type, Location location, Instant at) {
    Objects.requireNonNull(type, "type");
    return new CommunityReport(id, eventId, reporterId, clientRequestId, type, location, ReportStatus.Pending, at, at,
        type.expiresAt(at), 1);
  }

  /** Whether a retry with this report's clientRequestId sends the same report (D7). */
  public boolean sameContent(ReportType otherType, Location otherLocation) {
    return type == otherType && location.equals(otherLocation);
  }

  /** Pending becomes Confirmed at {@code at}: it counts for its reporter's badges (US-50, US-54). */
  public CommunityReport confirm(Instant at) {
    return change(ReportStatus.Pending, ReportStatus.Confirmed, at, true);
  }

  /** Pending becomes Rejected at {@code at}: no other participant ever sees it (US-50 AC-2). */
  public CommunityReport reject(Instant at) {
    return change(ReportStatus.Pending, ReportStatus.Rejected, at, true);
  }

  /**
   * Confirmed becomes Unconfirmed at {@code at}, also after its expiry: it leaves the map and stops counting (spec US-51
   * D3, D4). So does an Expired report when {@code confirmedBefore}: it was confirmed before its time was up (spec
   * US-49 D4).
   */
  public CommunityReport unconfirm(Instant at, boolean confirmedBefore) {
    if (status == ReportStatus.Pending) {
      throw new RequestConflictException("The report is not confirmed");
    }
    var from = status == ReportStatus.Expired && confirmedBefore ? ReportStatus.Expired : ReportStatus.Confirmed;
    return change(from, ReportStatus.Unconfirmed, at, false);
  }

  /**
   * Confirmed becomes Resolved at {@code at}: a field team fixed the problem, so it leaves the map and still counts for
   * the reporter's badges (US-53 AC-1). Also after its expiry, and from Expired: the member accepted the fix in time
   * (US-53 D4).
   */
  public CommunityReport resolve(Instant at) {
    if (status == ReportStatus.Resolved) {
      return this;
    }
    requireResolvable();
    return change(status, ReportStatus.Resolved, at, false);
  }

  /** Whether the report is on everyone's map at {@code now}: Confirmed and before its expiry (spec US-49 D1). */
  public boolean isOnMapAt(Instant now) {
    return status == ReportStatus.Confirmed && !isDueAt(now);
  }

  /** Pending or Confirmed becomes Expired at {@code at}, from its expiry on; otherwise this report (US-49 D3). */
  public CommunityReport expire(Instant at) {
    if ((status != ReportStatus.Pending && status != ReportStatus.Confirmed) || !isDueAt(at)) {
      return this;
    }
    return new CommunityReport(id, eventId, reporterId, clientRequestId, type, location, ReportStatus.Expired,
        submittedAt, at, expiresAt, version + 1);
  }

  /** A conflict unless the report can be sent to be checked, or its check go on: Pending, before its expiry (US-52 D2). */
  public void requireCheckableAt(Instant at) {
    requireBeforeExpiry(ReportStatus.Pending, at);
  }

  /** A conflict unless the report can be sent to be fixed, or its fix go on: Confirmed, before its expiry (US-53 D1). */
  public void requireFixableAt(Instant at) {
    if (status == ReportStatus.Pending) {
      throw new RequestConflictException("The report is not confirmed");
    }
    requireBeforeExpiry(ReportStatus.Confirmed, at);
  }

  /**
   * A conflict unless an accepted fix of the report can go on: Confirmed, or Expired with its content (US-53 D4). Only a
   * confirmed report is sent to be fixed, so an Expired one with an accepted fix was confirmed before.
   */
  public void requireResolvable() {
    if (status != ReportStatus.Confirmed && (status != ReportStatus.Expired || isAnonymised())) {
      throw new RequestConflictException("The report is already " + status);
    }
  }

  private void requireBeforeExpiry(ReportStatus expected, Instant at) {
    if (status != expected) {
      throw new RequestConflictException("The report is already " + status);
    }
    if (isDueAt(at)) {
      throw new RequestConflictException("The report has expired");
    }
  }

  /** Whether the time of its type is up at {@code at}; never for a type without expiry. */
  private boolean isDueAt(Instant at) {
    return expiresAt != null && !expiresAt.isAfter(at);
  }

  /**
   * {@code from} becomes {@code to}, if {@code beforeExpiry} only before the report's expiry (US-50 D3, US-51 D3); a
   * report already {@code to} is this report, unchanged (US-50 D4, US-51 D4); any other status is a conflict.
   */
  private CommunityReport change(ReportStatus from, ReportStatus to, Instant at, boolean beforeExpiry) {
    if (status == to) {
      return this;
    }
    if (status != from) {
      throw new RequestConflictException("The report is already " + status);
    }
    if (beforeExpiry && isDueAt(at)) {
      throw new RequestConflictException("The report has expired");
    }
    return new CommunityReport(id, eventId, reporterId, clientRequestId, type, location, to, submittedAt, at,
        expiresAt, version + 1);
  }
}
