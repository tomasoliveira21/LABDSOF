package pt.isep.labdsof.reports.adapters.in.web;

import static pt.isep.labdsof.reports.adapters.in.web.HelpRequestController.actor;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pt.isep.labdsof.reports.adapters.in.web.HelpRequestController.ListView;
import pt.isep.labdsof.reports.adapters.in.web.HelpRequestController.LocationBody;
import pt.isep.labdsof.reports.application.ClientRequestConflictException;
import pt.isep.labdsof.reports.application.EventNotOpenException;
import pt.isep.labdsof.reports.application.ForbiddenException;
import pt.isep.labdsof.reports.application.NotFoundException;
import pt.isep.labdsof.reports.application.ReportService;
import pt.isep.labdsof.reports.application.ReportTaskService;
import pt.isep.labdsof.reports.application.TooManyReportsException;
import pt.isep.labdsof.reports.domain.CommunityReport;
import pt.isep.labdsof.reports.domain.IneligibleTeamException;
import pt.isep.labdsof.reports.domain.Location;
import pt.isep.labdsof.reports.domain.ReportStatus;
import pt.isep.labdsof.reports.domain.ReportTask;
import pt.isep.labdsof.reports.domain.ReportType;
import pt.isep.labdsof.reports.domain.RequestConflictException;

/**
 * Community reports (API outline §4, contracts/openapi.yaml): make one and the live list (spec US-47), confirm or reject
 * one (spec US-50), unconfirm one (spec US-51), send one to a team to be checked on site (spec US-52) or fixed (spec
 * US-53). The caller is always the token's sub; no answer names the reporter (US-47 D4).
 */
@RestController
@RequestMapping("/api/v1/events/{eventId}/reports")
class ReportController {

  private final ReportService service;
  private final ReportTaskService tasks;

  ReportController(ReportService service, ReportTaskService tasks) {
    this.service = service;
    this.tasks = tasks;
  }

  /** A type and a point, nothing else: an unknown field is 400 (D1). */
  record SubmitBody(@NotNull ReportType type, @NotNull @Valid LocationBody location, @NotNull UUID clientRequestId) {}

  /**
   * A report as every caller sees it, without the reporter (D4). {@code check} and {@code fix} are only for who
   * reviews the type, once the report was sent to a team for it; they are left out of every other answer (US-52 D8,
   * US-53 D5).
   */
  record ReportView(UUID id, ReportType type, LocationBody location, ReportStatus status, Instant submittedAt,
      Instant updatedAt, Instant expiresAt, @JsonInclude(JsonInclude.Include.NON_NULL) CheckView check,
      @JsonInclude(JsonInclude.Include.NON_NULL) FixView fix) {}

  /** The last check of a report on site, without who sent or answered it (US-52 D8). */
  record CheckView(UUID taskId, UUID teamId, ReportTask.Status status, Boolean found, Instant dispatchedAt,
      Instant updatedAt) {}

  /** The last fix of a report, without who sent or did it (US-53 D5). */
  record FixView(UUID taskId, UUID teamId, ReportTask.Status status, Instant dispatchedAt, Instant updatedAt) {}

  record DispatchBody(@NotNull UUID teamId, @NotNull ReportTask.Purpose purpose) {}

  @PostMapping(consumes = "application/json", produces = "application/json")
  ResponseEntity<ReportView> submit(@PathVariable UUID eventId, @AuthenticationPrincipal Jwt jwt,
      @Valid @RequestBody SubmitBody body) {
    var location = new Location(body.location().mapVersion(), body.location().x(), body.location().y());
    var result = service.submit(eventId, actor(jwt).userId(), body.clientRequestId(), body.type(), location);
    return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
        .location(URI.create("/api/v1/events/" + eventId + "/reports/" + result.report().id()))
        .body(view(result.report(), List.of()));
  }

  /** One poll of the live list (D3, D5). */
  @GetMapping(produces = "application/json")
  ListView<ReportView> list(@PathVariable UUID eventId, @RequestParam(required = false) Instant updatedSince,
      @AuthenticationPrincipal Jwt jwt) {
    var changes = service.list(eventId, actor(jwt).userId(), updatedSince);
    var sent = tasks.sent(eventId, actor(jwt).userId(), changes.items());
    return new ListView<>(changes.items().stream().map(r -> view(r, sent.getOrDefault(r.id(), List.of()))).toList(),
        changes.serverTime());
  }

  /** A reviewer of the type confirms a pending report (US-50 AC-1, spec D1 to D6). */
  @PostMapping(value = "/{reportId}/confirm", produces = "application/json")
  ReportView confirm(@PathVariable UUID eventId, @PathVariable UUID reportId, @AuthenticationPrincipal Jwt jwt) {
    return reviewed(jwt, service.confirm(eventId, actor(jwt), reportId));
  }

  /** A reviewer of the type rejects a pending report (US-50 AC-2, spec D1 to D5, D7). */
  @PostMapping(value = "/{reportId}/reject", produces = "application/json")
  ReportView reject(@PathVariable UUID eventId, @PathVariable UUID reportId, @AuthenticationPrincipal Jwt jwt) {
    return reviewed(jwt, service.reject(eventId, actor(jwt), reportId));
  }

  /** A reviewer of the type unconfirms a confirmed report (US-51 AC-1, spec D1 to D7). */
  @PostMapping(value = "/{reportId}/unconfirm", produces = "application/json")
  ReportView unconfirm(@PathVariable UUID eventId, @PathVariable UUID reportId, @AuthenticationPrincipal Jwt jwt) {
    return reviewed(jwt, service.unconfirm(eventId, actor(jwt), reportId));
  }

  /** A reviewer sends a report to a team, to be checked on site (US-52 AC-1) or fixed (US-53 AC-1, spec D1). */
  @PostMapping(value = "/{reportId}/dispatch", consumes = "application/json", produces = "application/json")
  ReportView dispatch(@PathVariable UUID eventId, @PathVariable UUID reportId, @AuthenticationPrincipal Jwt jwt,
      @Valid @RequestBody DispatchBody body) {
    return reviewed(jwt, service.dispatch(eventId, actor(jwt), reportId, body.teamId(), body.purpose()));
  }

  /** The report after a reviewer's action, with its last check and fix. */
  private ReportView reviewed(Jwt jwt, CommunityReport report) {
    return view(report, tasks.sent(report.eventId(), actor(jwt).userId(), List.of(report))
        .getOrDefault(report.id(), List.of()));
  }

  /** {@code sent}: at most one task of each purpose. */
  private static ReportView view(CommunityReport r, List<ReportTask> sent) {
    CheckView check = null;
    FixView fix = null;
    for (var t : sent) {
      if (t.purpose() == ReportTask.Purpose.Verify) {
        check = new CheckView(t.id(), t.teamId(), t.status(), t.found(), t.dispatchedAt(), t.updatedAt());
      } else {
        fix = new FixView(t.id(), t.teamId(), t.status(), t.dispatchedAt(), t.updatedAt());
      }
    }
    return new ReportView(r.id(), r.type(), LocationBody.of(r.location()), r.status(), r.submittedAt(),
        r.updatedAt(), r.expiresAt(), check, fix);
  }

  /** L-3 (ADR-013, spec US-48 D4, D5): 429 with Retry-After in seconds; the page says when to report again. */
  @ExceptionHandler(TooManyReportsException.class)
  ResponseEntity<ProblemDetail> tooMany(TooManyReportsException e) {
    return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
        .header(HttpHeaders.RETRY_AFTER, Long.toString(e.retryAfter().toSeconds()))
        .body(ProblemDetail.forStatusAndDetail(HttpStatus.TOO_MANY_REQUESTS, e.getMessage()));
  }

  @ExceptionHandler({EventNotOpenException.class, IneligibleTeamException.class})
  ResponseEntity<ProblemDetail> unprocessable(RuntimeException e) {
    return problem(HttpStatus.UNPROCESSABLE_CONTENT, e.getMessage());
  }

  @ExceptionHandler({ClientRequestConflictException.class, RequestConflictException.class})
  ResponseEntity<ProblemDetail> conflict(RuntimeException e) {
    return problem(HttpStatus.CONFLICT, e.getMessage());
  }

  @ExceptionHandler(ForbiddenException.class)
  ResponseEntity<ProblemDetail> forbidden() {
    return problem(HttpStatus.FORBIDDEN, "Forbidden");
  }

  @ExceptionHandler(NotFoundException.class)
  ResponseEntity<ProblemDetail> notFound() {
    return problem(HttpStatus.NOT_FOUND, "Not found");
  }

  private static ResponseEntity<ProblemDetail> problem(HttpStatus status, String detail) {
    return ResponseEntity.status(status).body(ProblemDetail.forStatusAndDetail(status, detail));
  }
}
