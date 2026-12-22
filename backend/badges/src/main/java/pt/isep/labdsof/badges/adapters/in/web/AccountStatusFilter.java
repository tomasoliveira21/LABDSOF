package pt.isep.labdsof.badges.adapters.in.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;
import pt.isep.labdsof.badges.application.AccountStatuses;
import pt.isep.labdsof.badges.application.DeletedAccountException;
import pt.isep.labdsof.badges.domain.AccountStatus;
import tools.jackson.databind.json.JsonMapper;

/**
 * Spec US-05 D5: a Deleted account is answered 401 and a Disabled one 403, with the problem texts of Auth &amp; Users,
 * on every request that carries a valid token: one lookup of the status copy by the token's sub. A user with no row
 * passes. Added to the API chain only, after the bearer authentication; not a bean of its own, so the servlet
 * container does not also register it for every path (as Reports, Events and Transports).
 */
final class AccountStatusFilter extends OncePerRequestFilter {

  private static final Logger log = LoggerFactory.getLogger(AccountStatusFilter.class);

  private final AccountStatuses statuses;
  private final JsonMapper json;
  private final RequestMatcher publicPaths;

  AccountStatusFilter(AccountStatuses statuses, JsonMapper json, RequestMatcher publicPaths) {
    this.statuses = statuses;
    this.json = json;
    this.publicPaths = publicPaths;
  }

  /** Spec US-05 D5: the paths that need no token are not filtered, whoever holds a token for them. */
  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    return publicPaths.matches(request);
  }

  @Override
  protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    if (SecurityContextHolder.getContext().getAuthentication() instanceof JwtAuthenticationToken token) {
      // The sub is a canonical UUID: SubjectValidator runs on every token
      var userId = UUID.fromString(token.getToken().getSubject());
      var status = statuses.find(userId).orElse(AccountStatus.Active);
      if (status == AccountStatus.Deleted) {
        refuse(request, response, userId, status, HttpStatus.UNAUTHORIZED, DeletedAccountException.DETAIL);
        return;
      }
      if (status == AccountStatus.Disabled) {
        refuse(request, response, userId, status, HttpStatus.FORBIDDEN, "The account is disabled.");
        return;
      }
    }
    chain.doFilter(request, response);
  }

  /** The userId is the opaque sub; nothing else about the account is logged (M-10). */
  private void refuse(HttpServletRequest request, HttpServletResponse response, UUID userId, AccountStatus status,
      HttpStatus code, String detail) throws IOException {
    log.atInfo()
        .addKeyValue("userId", userId.toString())
        .addKeyValue("status", status.name())
        .addKeyValue("httpStatus", code.value())
        .log("Request of a refused account answered");
    var problem = ProblemDetail.forStatusAndDetail(code, detail);
    problem.setInstance(URI.create(request.getRequestURI()));
    response.setStatus(code.value());
    if (code == HttpStatus.UNAUTHORIZED) {
      response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer error=\"invalid_token\"");
    }
    response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
    json.writeValue(response.getOutputStream(), problem);
  }
}
