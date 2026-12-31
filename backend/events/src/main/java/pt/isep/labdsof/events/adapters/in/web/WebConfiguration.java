package pt.isep.labdsof.events.adapters.in.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import pt.isep.labdsof.events.adapters.in.web.generated.model.Announcement;
import pt.isep.labdsof.events.adapters.in.web.generated.model.Event;
import pt.isep.labdsof.events.adapters.in.web.generated.model.PointOfInterest;

@Configuration
class WebConfiguration {

  /** Before Spring Security, so that even a 401 of the security layer carries the correlation id. */
  @Bean
  FilterRegistrationBean<CorrelationIdFilter> correlationIdFilter() {
    var registration = new FilterRegistrationBean<>(new CorrelationIdFilter());
    registration.setOrder(SecurityFilterProperties.DEFAULT_FILTER_ORDER - 10);
    return registration;
  }

  /** Omit absent join links, expiry times and entrance statuses in HTTP responses. Keep outbox nulls unchanged. */
  @Bean
  JsonMapperBuilderCustomizer omitOptionalFields() {
    return builder -> builder.addMixIn(Event.class, OmitNulls.class).addMixIn(Announcement.class, OmitNulls.class)
        .addMixIn(PointOfInterest.class, OmitNulls.class);
  }

  @JsonInclude(JsonInclude.Include.NON_NULL)
  interface OmitNulls {}
}
