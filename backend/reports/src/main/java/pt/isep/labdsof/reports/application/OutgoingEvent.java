package pt.isep.labdsof.reports.application;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import pt.isep.labdsof.reports.domain.CommunityReport;
import pt.isep.labdsof.reports.domain.HelpRequest;

/** An event to publish, with the envelope fields of API outline §7.1. */
public record OutgoingEvent(
    UUID messageId,
    String exchange,
    String routingKey,
    String type,
    int schemaVersion,
    Instant occurredAt,
    UUID eventId,
    String actorUserId,
    Map<String, Object> payload) {

  public static final String REPORTS_EXCHANGE = "farol.reports";
  public static final String PRODUCER = "reports";

  /** Every Reports event belongs to a Farol event; the actor is empty when the system caused it (§7.1). */
  public OutgoingEvent {
    Objects.requireNonNull(messageId, "messageId");
    Objects.requireNonNull(eventId, "eventId");
    Objects.requireNonNull(actorUserId, "actorUserId");
    payload = Map.copyOf(payload);
  }

  /** Carries only the requestId: no help-request text in the broker (API outline §7.3, M-5, T11). */
  public static OutgoingEvent helpRequestSubmitted(UUID messageId, HelpRequest request) {
    return new OutgoingEvent(messageId, REPORTS_EXCHANGE, "help-request.submitted", "HelpRequestSubmitted",
        1, request.submittedAt(), request.eventId(), request.requesterId(),
        Map.of("requestId", request.id().toString()));
  }

  /**
   * A report just confirmed by {@code reviewerId}, for Badges (API outline §7.4, spec US-50 D6). The reporter's account
   * is in it because Badges counts per account; the map point is not (assessment M-8).
   */
  public static OutgoingEvent reportConfirmed(UUID messageId, CommunityReport report, String reviewerId) {
    return new OutgoingEvent(messageId, REPORTS_EXCHANGE, "report.confirmed", "ReportConfirmed",
        1, report.updatedAt(), report.eventId(), reviewerId,
        Map.of("reportId", report.id().toString(), "reporterUserId", reporterOf(report),
            "type", report.type().name(), "confirmed", true, "confirmedAt", report.updatedAt().toString(),
            "version", report.version()));
  }

  /** The reporter's account, or empty once they deleted it: Badges ignores a report with no one to count it for. */
  private static String reporterOf(CommunityReport report) {
    return report.reporterId() == null ? "" : report.reporterId();
  }

  /**
   * A report just unconfirmed by {@code reviewerId}: the same full state as {@link #reportConfirmed}, one version later,
   * so Badges removes it from the reporter's count (API outline §7.4, spec US-51 D7).
   */
  public static OutgoingEvent reportUnconfirmed(UUID messageId, CommunityReport report, String reviewerId) {
    return new OutgoingEvent(messageId, REPORTS_EXCHANGE, "report.unconfirmed", "ReportUnconfirmed",
        1, report.updatedAt(), report.eventId(), reviewerId,
        Map.of("reportId", report.id().toString(), "reporterUserId", reporterOf(report),
            "type", report.type().name(), "confirmed", false, "revokedAt", report.updatedAt().toString(),
            "version", report.version()));
  }
}
