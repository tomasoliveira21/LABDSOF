package pt.isep.labdsof.authusers.adapters.in.web;

import jakarta.validation.ConstraintViolationException;
import java.net.URI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import pt.isep.labdsof.authusers.application.AccountDeletionPendingException;
import pt.isep.labdsof.authusers.application.AccountDisabledException;
import pt.isep.labdsof.authusers.application.AccountUnavailableException;
import pt.isep.labdsof.authusers.application.DeleteAccountService;
import pt.isep.labdsof.authusers.application.EventNotFoundException;
import pt.isep.labdsof.authusers.application.EventNotOpenException;
import pt.isep.labdsof.authusers.application.FriendLinkNotFoundException;
import pt.isep.labdsof.authusers.application.FriendRequestNotFoundException;
import pt.isep.labdsof.authusers.application.FriendshipNotFoundException;
import pt.isep.labdsof.authusers.application.LastEventAdminException;
import pt.isep.labdsof.authusers.application.LastFarolAdminException;
import pt.isep.labdsof.authusers.application.MissingEmailException;
import pt.isep.labdsof.authusers.application.AccountNotFoundException;
import pt.isep.labdsof.authusers.application.NotAFarolAdminException;
import pt.isep.labdsof.authusers.application.NotAnEventAdminException;
import pt.isep.labdsof.authusers.application.OwnFriendLinkException;
import pt.isep.labdsof.authusers.application.ReauthenticationRequiredException;

/**
 * Problem Details for every error (spec D9, API outline 1.7). The standard MVC exceptions come from the superclass;
 * the details added here are fixed texts, never an exception message that could hold an e-mail or a token.
 */
@RestControllerAdvice
class ProblemDetailsAdvice extends ResponseEntityExceptionHandler {

  private static final Logger log = LoggerFactory.getLogger(ProblemDetailsAdvice.class);
  private static final int MAX_CAUSE_DEPTH = 10;
  /** The refusals the web app has to tell apart by more than their status (US-05 D23, D28, D29; API outline §1.7). */
  private static final String PROBLEMS = "https://farol.test/problems/";

  @ExceptionHandler({MissingEmailException.class, AccountUnavailableException.class})
  ResponseEntity<ProblemDetail> unauthorized(RuntimeException e) {
    log.info("Request refused with 401: {}", e.getMessage());
    return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
        .header(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
        .body(ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED,
            "The token does not identify an available account."));
  }

  /** As any unavailable account, plus the type that lets the web app say the deletion is ending (US-05 D28). */
  @ExceptionHandler(AccountDeletionPendingException.class)
  ResponseEntity<ProblemDetail> deletionPending(AccountDeletionPendingException e) {
    log.info("Request refused with 401: the deletion of the account is pending");
    return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
        .header(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
        .body(typed(HttpStatus.UNAUTHORIZED, "account-deletion-pending", "The account is being deleted."));
  }

  /** The step-up answer of RFC 9470: log in again, no longer than {@code max_age} ago, and repeat (US-05 D29). */
  @ExceptionHandler(ReauthenticationRequiredException.class)
  ResponseEntity<ProblemDetail> reauthenticationRequired(ReauthenticationRequiredException e) {
    log.info("Request refused with 401: {}", e.getMessage());
    return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
        .header(HttpHeaders.WWW_AUTHENTICATE, "Bearer error=\"insufficient_user_authentication\", max_age="
            + DeleteAccountService.MAX_LOGIN_AGE.toSeconds())
        .body(typed(HttpStatus.UNAUTHORIZED, "reauthentication-required",
            "This operation needs a more recent login."));
  }

  /** The events are ones the caller administers, so naming them tells nothing new (US-05 AC-3, US-15 AC-3). */
  @ExceptionHandler(LastEventAdminException.class)
  ResponseEntity<ProblemDetail> lastEventAdmin(LastEventAdminException e) {
    var problem = typed(HttpStatus.UNPROCESSABLE_CONTENT, "last-event-admin",
        "The account is the last EventAdmin of these events. Name another EventAdmin first.");
    problem.setProperty("events", e.events());
    return ResponseEntity.status(HttpStatus.UNPROCESSABLE_CONTENT).body(problem);
  }

  @ExceptionHandler(LastFarolAdminException.class)
  ResponseEntity<ProblemDetail> lastFarolAdmin(LastFarolAdminException e) {
    return ResponseEntity.status(HttpStatus.UNPROCESSABLE_CONTENT)
        .body(typed(HttpStatus.UNPROCESSABLE_CONTENT, "last-farol-admin",
            "The account is the last FarolAdmin of the platform."));
  }

  private static ProblemDetail typed(HttpStatus status, String type, String detail) {
    var problem = ProblemDetail.forStatusAndDetail(status, detail);
    problem.setType(URI.create(PROBLEMS + type));
    return problem;
  }

  @ExceptionHandler(AccountDisabledException.class)
  ResponseEntity<ProblemDetail> disabled(AccountDisabledException e) {
    log.info("Request refused with 403: {}", e.getMessage());
    return ResponseEntity.status(HttpStatus.FORBIDDEN)
        .body(ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, "The account is disabled."));
  }

  /** The same 404 for an unknown event, a non-member, an unknown member and a team of another event (US-18 D2). */
  @ExceptionHandler(EventNotFoundException.class)
  ResponseEntity<ProblemDetail> notFound(EventNotFoundException e) {
    return ResponseEntity.status(HttpStatus.NOT_FOUND)
        .body(ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "Event not found."));
  }

  /** The words Events answers for the same rule (US-18 D11). */
  @ExceptionHandler(EventNotOpenException.class)
  ResponseEntity<ProblemDetail> eventNotOpen(EventNotOpenException e) {
    return ResponseEntity.status(HttpStatus.CONFLICT)
        .body(ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "This event is not open to changes."));
  }

  @ExceptionHandler(NotAFarolAdminException.class)
  ResponseEntity<ProblemDetail> notAFarolAdmin(NotAFarolAdminException e) {
    return ResponseEntity.status(HttpStatus.FORBIDDEN)
        .body(ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, "Only the FarolAdmin may do this."));
  }

  /** No account holds the e-mail looked up (US-06 D7). The address is never echoed back in the detail. */
  @ExceptionHandler(AccountNotFoundException.class)
  ResponseEntity<ProblemDetail> accountNotFound(AccountNotFoundException e) {
    return ResponseEntity.status(HttpStatus.NOT_FOUND)
        .body(ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "Account not found."));
  }

  @ExceptionHandler(NotAnEventAdminException.class)
  ResponseEntity<ProblemDetail> notAnEventAdmin(NotAnEventAdminException e) {
    return ResponseEntity.status(HttpStatus.FORBIDDEN)
        .body(ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, "No permission in this event."));
  }

  /** The same 404 for a replaced link, an unknown one and an owner who is not active (US-61 AC-3, D8). */
  @ExceptionHandler(FriendLinkNotFoundException.class)
  ResponseEntity<ProblemDetail> friendLinkNotFound(FriendLinkNotFoundException e) {
    return ResponseEntity.status(HttpStatus.NOT_FOUND)
        .body(ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "Friend link not found."));
  }

  /** The same 404 for whoever is not the person asked and for a request that is gone (US-61 D7). */
  @ExceptionHandler(FriendRequestNotFoundException.class)
  ResponseEntity<ProblemDetail> friendRequestNotFound(FriendRequestNotFoundException e) {
    return ResponseEntity.status(HttpStatus.NOT_FOUND)
        .body(ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "Friend request not found."));
  }

  /** The same 404 for a friendship of others, a request still pending and an id that is gone (US-62 D3). */
  @ExceptionHandler(FriendshipNotFoundException.class)
  ResponseEntity<ProblemDetail> friendshipNotFound(FriendshipNotFoundException e) {
    return ResponseEntity.status(HttpStatus.NOT_FOUND)
        .body(ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "Friendship not found."));
  }

  @ExceptionHandler(OwnFriendLinkException.class)
  ResponseEntity<ProblemDetail> ownFriendLink(OwnFriendLinkException e) {
    return ResponseEntity.status(HttpStatus.UNPROCESSABLE_CONTENT)
        .body(ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, "This is your own friend link."));
  }

  /** Never the violation text: for {@code GET /accounts} it would hold the e-mail sent. */
  @ExceptionHandler(ConstraintViolationException.class)
  ResponseEntity<ProblemDetail> invalidParameters(ConstraintViolationException e) {
    return ResponseEntity.badRequest()
        .body(ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Invalid request parameters."));
  }

  /**
   * A denial is not an error of ours: rethrowing the same exception leaves it unresolved here, so it reaches Spring
   * Security's translation filter and {@link SecurityProblems} answers the {@code 401} or {@code 403} of the
   * contract. Without this the catch-all below would turn every {@code @PreAuthorize} denial into a {@code 500}.
   */
  @ExceptionHandler({AccessDeniedException.class, AuthenticationException.class})
  ResponseEntity<ProblemDetail> denied(RuntimeException e) {
    throw e;
  }

  @ExceptionHandler(Exception.class)
  ResponseEntity<ProblemDetail> unexpected(Exception e) throws Exception {
    if (clientIsGone(e)) {
      // The client closed the connection: there is nobody to answer, and writing a body would fail again
      log.debug("The client closed the connection before the response was written");
      throw e;
    }
    log.error("Unexpected error answering the request", e);
    return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
        .body(ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, "Unexpected error."));
  }

  /** By name, so neither Tomcat nor the servlet async internals become a compile dependency of this class. */
  private static boolean clientIsGone(Throwable thrown) {
    var current = thrown;
    for (int depth = 0; current != null && depth < MAX_CAUSE_DEPTH; depth++) {
      var name = current.getClass().getSimpleName();
      if ("ClientAbortException".equals(name) || "AsyncRequestNotUsableException".equals(name)) {
        return true;
      }
      current = current.getCause() == current ? null : current.getCause();
    }
    return false;
  }
}
