package pt.isep.labdsof.transports.adapters.in.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import pt.isep.labdsof.transports.adapters.in.web.generated.model.BusObservation;
import pt.isep.labdsof.transports.adapters.in.web.generated.model.BusObservations;
import pt.isep.labdsof.transports.adapters.in.web.generated.model.BusRouteSummary;
import pt.isep.labdsof.transports.adapters.in.web.generated.model.Departure;
import pt.isep.labdsof.transports.adapters.in.web.generated.model.TransportOption;
import pt.isep.labdsof.transports.adapters.in.web.generated.model.TransportSourceStatus;
import tools.jackson.databind.cfg.CoercionAction;
import tools.jackson.databind.cfg.CoercionInputShape;
import tools.jackson.databind.type.LogicalType;

@Configuration
class WebConfiguration {

  /** Before Spring Security, so that even a 401 of the security layer carries the correlation id. */
  @Bean
  FilterRegistrationBean<CorrelationIdFilter> correlationIdFilter() {
    var registration = new FilterRegistrationBean<>(new CorrelationIdFilter());
    registration.setOrder(SecurityFilterProperties.DEFAULT_FILTER_ORDER - 10);
    return registration;
  }

  /**
   * The contract's optional fields are absent, never {@code null} (spec US-41 D6: {@code dataAsOf} before the first
   * valid import, a route's {@code name}, a bus's {@code fleetVehicleId}; US-43 D4: {@code lastValidImportAt} before
   * the first valid import), as Auth &amp; Users does for its models.
   */
  @Bean
  JsonMapperBuilderCustomizer omitMissingOptionalFields() {
    return builder -> builder.addMixIn(BusObservations.class, OmitNulls.class)
        .addMixIn(BusObservation.class, OmitNulls.class)
        .addMixIn(BusRouteSummary.class, OmitNulls.class)
        .addMixIn(TransportOption.class, OmitNulls.class)
        // US-37: a departure has no expectedAt until the shuttle is marked delayed (US-38)
        .addMixIn(Departure.class, OmitNulls.class)
        .addMixIn(TransportSourceStatus.class, OmitNulls.class);
  }

  /**
   * An integer in the contract is an integer in the body (US-38 D3). Jackson truncates a float and reads a string,
   * so {@code {"delayMinutes": 0.5}} and {@code {"delayMinutes": "0"}} both arrived as a valid {@code 0}, which D4
   * makes clear a cancellation: a {@code 200} that un-cancels a shuttle where the contract promises a {@code 400}.
   * Both shapes now fail, and the generic {@code Invalid request content.} of the contract's own check answers them.
   */
  @Bean
  JsonMapperBuilderCustomizer refuseCoercedIntegers() {
    return builder -> builder.withCoercionConfig(LogicalType.Integer, config -> config
        .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
        .setCoercion(CoercionInputShape.String, CoercionAction.Fail));
  }

  @JsonInclude(JsonInclude.Include.NON_NULL)
  interface OmitNulls {}
}
