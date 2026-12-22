package pt.isep.labdsof.authusers.adapters.in.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;
import pt.isep.labdsof.authusers.application.CallerService;

/**
 * US-05 D28, and D5 for this service: an account that is deleted, being deleted or disabled is refused on every
 * request that carries a valid token, with the answers of {@link ProblemDetailsAdvice}. The paths in {@code exempt}
 * are the public ones and {@code DELETE /me}, which a pending deletion may repeat. Added to the API chain only, after
 * the bearer authentication; not a bean of its own, so the servlet container does not register it for every path.
 */
final class AccountStatusFilter extends OncePerRequestFilter {

  private final CallerService callers;
  private final HandlerExceptionResolver problems;
  private final RequestMatcher exempt;

  AccountStatusFilter(CallerService callers, HandlerExceptionResolver problems, RequestMatcher exempt) {
    this.callers = callers;
    this.problems = problems;
    this.exempt = exempt;
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    return exempt.matches(request);
  }

  @Override
  protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    if (SecurityContextHolder.getContext().getAuthentication() instanceof JwtAuthenticationToken token) {
      try {
        callers.requireUsable(TokenIdentity.of(token.getToken()).userId());
      } catch (RuntimeException e) {
        // A refusal, or an error such as a database that is down: both are answered as in a controller
        if (problems.resolveException(request, response, null, e) == null) {
          throw e;
        }
        return;
      }
    }
    chain.doFilter(request, response);
  }
}
