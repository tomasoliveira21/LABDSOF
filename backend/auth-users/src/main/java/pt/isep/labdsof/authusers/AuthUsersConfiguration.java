package pt.isep.labdsof.authusers;

import java.time.Clock;
import org.springframework.amqp.rabbit.config.ContainerCustomizer;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import pt.isep.labdsof.authusers.domain.BootstrapAdmin;

// Two jobs are scheduled: the outbox publisher (farol.outbox.enabled) and the retry of pending account deletions
// (farol.account-deletion.retry-enabled). Each has a thread (spring.task.scheduling), so a slow Keycloak holds up only
// the second
@EnableScheduling
@Configuration
class AuthUsersConfiguration {

  @Bean
  Clock clock() {
    return Clock.systemUTC();
  }

  @Bean
  BootstrapAdmin bootstrapAdmin(@Value("${farol.bootstrap-farol-admin-email:}") String email) {
    return BootstrapAdmin.of(email);
  }

  /** The broker can refuse this user until rabbitmq-setup provisions it. */
  @Bean
  ContainerCustomizer<SimpleMessageListenerContainer> retryRefusedLogin() {
    return container -> container.setPossibleAuthenticationFailureFatal(false);
  }
}
