package pt.isep.labdsof.reports.adapters.in.web;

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
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import pt.isep.labdsof.reports.application.AccountStatuses;
import tools.jackson.databind.json.JsonMapper;

/**
 * Resource server (ADR-006 decision 3, spec D10): signature, issuer, audience and expiry are checked by
 * Spring Security from the spring.security.oauth2.resourceserver.jwt.* properties. Bearer tokens only.
 */
@Configuration
class SecurityConfiguration {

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
        .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .csrf(csrf -> csrf.disable()) // NOSONAR java:S4502 - read-only GET endpoints, no session
        .build();
  }

  @Bean
  @Order(2)
  SecurityFilterChain api(HttpSecurity http, AccountStatuses statuses, JsonMapper json) {
    return http
        .addFilterAfter(new AccountStatusFilter(statuses, json), BearerTokenAuthenticationFilter.class)
        .authorizeHttpRequests(auth -> auth
            .requestMatchers(HttpMethod.GET, "/api/v1/status", "/openapi.yaml", "/swagger-ui.html",
                "/swagger-ui/**", "/v3/api-docs/swagger-config").permitAll()
            .requestMatchers("/error").permitAll()
            .anyRequest().authenticated())
        .oauth2ResourceServer(oauth -> oauth.jwt(Customizer.withDefaults()))
        .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        // CSRF needs a browser that sends credentials by itself (a cookie or a session); this API is stateless and
        // accepts only an Authorization bearer token, which a cross-site page cannot add. With CSRF on, a POST
        // without a token would get 403 instead of 401 (AC-4). Spec D10.
        .csrf(csrf -> csrf.disable()) // NOSONAR java:S4502 - stateless bearer-token API, reason above
        .build();
  }
}
