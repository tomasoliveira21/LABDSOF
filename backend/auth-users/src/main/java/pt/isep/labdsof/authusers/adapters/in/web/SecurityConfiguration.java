package pt.isep.labdsof.authusers.adapters.in.web;

import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.boot.actuate.autoconfigure.web.server.ConditionalOnManagementPort;
import org.springframework.boot.actuate.autoconfigure.web.server.ManagementPortType;
import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.servlet.HandlerExceptionResolver;
import pt.isep.labdsof.authusers.application.CallerService;

/**
 * Resource server (ADR-006): Boot's JwtDecoder checks signature, issuer, audience and expiry; every
 * {@link OAuth2TokenValidator} bean is added to those checks. Only the status and the contract are public.
 */
@Configuration
class SecurityConfiguration {

  private static final RequestMatcher PUBLIC = new OrRequestMatcher(
      PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, "/api/v1/status"),
      PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, "/openapi.yaml"));
  private static final RequestMatcher DELETE_ME =
      PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.DELETE, "/api/v1/me");

  /**
   * #148: health and metrics for Prometheus, without a token. In Compose they are only on the management port 8081,
   * which is never published (EndpointRequest then matches that port only); exposure is limited to these two.
   * Without a separate management port the chain does not exist, so the actuator on the API port needs a token.
   */
  @Bean
  @Order(1)
  @ConditionalOnManagementPort(ManagementPortType.DIFFERENT)
  SecurityFilterChain management(HttpSecurity http) {
    return http
        .securityMatcher(EndpointRequest.to("health", "prometheus"))
        .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
        .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .csrf(csrf -> csrf.disable()) // NOSONAR java:S4502 - read-only GET endpoints, no session
        .build();
  }

  @Bean
  @Order(2)
  SecurityFilterChain api(HttpSecurity http, SecurityProblems problems, CallerService callers,
      @Qualifier("handlerExceptionResolver") HandlerExceptionResolver answers) {
    return http
        // US-05 D28: after the token is validated, so the filter sees the caller's sub
        .addFilterAfter(new AccountStatusFilter(callers, answers, new OrRequestMatcher(PUBLIC, DELETE_ME)),
            BearerTokenAuthenticationFilter.class)
        .authorizeHttpRequests(auth -> auth
            .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
            .requestMatchers(PUBLIC).permitAll()
            .anyRequest().authenticated())
        .oauth2ResourceServer(oauth -> oauth.jwt(Customizer.withDefaults())
            .authenticationEntryPoint(problems).accessDeniedHandler(problems))
        .exceptionHandling(e -> e.authenticationEntryPoint(problems).accessDeniedHandler(problems))
        .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        // CSRF needs a browser that sends credentials by itself (a cookie or a session); this API is stateless and
        // accepts only an Authorization bearer token. With CSRF on, a POST without a token gets 403, not 401.
        .csrf(csrf -> csrf.disable()) // NOSONAR java:S4502 - stateless bearer-token API, reason above
        .build();
  }

  /** Spec D4: the user id is the token's sub, so a sub that is not a UUID is refused on every endpoint. */
  @Bean
  OAuth2TokenValidator<Jwt> subjectIsUuid() {
    return new SubjectValidator();
  }
}
