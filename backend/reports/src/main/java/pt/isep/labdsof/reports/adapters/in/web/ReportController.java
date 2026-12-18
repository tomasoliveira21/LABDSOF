package pt.isep.labdsof.reports.adapters.in.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.net.URI;
import java.time.Instant;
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
import pt.isep.labdsof.reports.application.NotFoundException;
import pt.isep.labdsof.reports.application.ReportService;
import pt.isep.labdsof.reports.application.TooManyReportsException;
import pt.isep.labdsof.reports.domain.CommunityReport;
import pt.isep.labdsof.reports.domain.Location;
import pt.isep.labdsof.reports.domain.ReportStatus;
import pt.isep.labdsof.reports.domain.ReportType;

/**
 * Community reports (API outline §4, contracts/openapi.yaml; spec US-47): make one, and the live list. The caller is
 * always the token's sub; no answer names the reporter (D4).
 */
@RestController
@RequestMapping("/api/v1/events/{eventId}/reports")
class ReportController {

  private final ReportService service;

  ReportController(ReportService service) {
    this.service = service;
  }

  /** A type and a point, nothing else: an unknown field is 400 (D1). */
  record SubmitBody(@NotNull ReportType type, @NotNull @Valid LocationBody location, @NotNull UUID clientRequestId) {}

  /** A report as every caller sees it, without the reporter (D4). */
  record ReportView(UUID id, ReportType type, LocationBody location, ReportStatus status, Instant submittedAt,
      Instant updatedAt, Instant expiresAt) {}

  @PostMapping(consumes = "application/json", produces = "application/json")
  ResponseEntity<ReportView> submit(@PathVariable UUID eventId, @AuthenticationPrincipal Jwt jwt,
      @Valid @RequestBody SubmitBody body) {
    var location = new Location(body.location().mapVersion(), body.location().x(), body.location().y());
    var result = service.submit(eventId, caller(jwt), body.clientRequestId(), body.type(), location);
    return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
        .location(URI.create("/api/v1/events/" + eventId + "/reports/" + result.report().id()))
        .body(view(result.report()));
  }

  /** One poll of the live list (D3, D5). */
  @GetMapping(produces = "application/json")
  ListView<ReportView> list(@PathVariable UUID eventId, @RequestParam(required = false) Instant updatedSince,
      @AuthenticationPrincipal Jwt jwt) {
    var changes = service.list(eventId, caller(jwt), updatedSince);
    return new ListView<>(changes.items().stream().map(ReportController::view).toList(), changes.serverTime());
  }

  /** A valid token without a sub names nobody: the 404 of a non-member (as HelpRequestController#actor). */
  private static String caller(Jwt jwt) {
    var subject = jwt.getSubject();
    if (subject == null || subject.isBlank()) {
      throw new NotFoundException();
    }
    return subject;
  }

  private static ReportView view(CommunityReport r) {
    return new ReportView(r.id(), r.type(), new LocationBody(r.location().mapVersion(), r.location().x(),
        r.location().y()), r.status(), r.submittedAt(), r.updatedAt(), r.expiresAt());
  }

  /** L-3 (ADR-013, spec US-48 D4, D5): 429 with Retry-After in seconds; the page says when to report again. */
  @ExceptionHandler(TooManyReportsException.class)
  ResponseEntity<ProblemDetail> tooMany(TooManyReportsException e) {
    return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
        .header(HttpHeaders.RETRY_AFTER, Long.toString(e.retryAfter().toSeconds()))
        .body(ProblemDetail.forStatusAndDetail(HttpStatus.TOO_MANY_REQUESTS, e.getMessage()));
  }

  @ExceptionHandler(EventNotOpenException.class)
  ResponseEntity<ProblemDetail> notOpen(EventNotOpenException e) {
    return problem(HttpStatus.UNPROCESSABLE_CONTENT, e.getMessage());
  }

  @ExceptionHandler(ClientRequestConflictException.class)
  ResponseEntity<ProblemDetail> conflict(ClientRequestConflictException e) {
    return problem(HttpStatus.CONFLICT, e.getMessage());
  }

  @ExceptionHandler(NotFoundException.class)
  ResponseEntity<ProblemDetail> notFound() {
    return problem(HttpStatus.NOT_FOUND, "Not found");
  }

  private static ResponseEntity<ProblemDetail> problem(HttpStatus status, String detail) {
    return ResponseEntity.status(status).body(ProblemDetail.forStatusAndDetail(status, detail));
  }
}
