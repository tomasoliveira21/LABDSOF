package pt.isep.labdsof.transports.adapters.in.messaging;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.annotation.RabbitListener;

/** What the listener declares. No other test would miss it: one consumer is also Spring's default. */
class LocalCopyListenerTest {

  @Test
  @DisplayName("US-05 D4 the queue of Auth & Users has one consumer, so UserDeleted keeps its place among the others")
  void oneConsumerForAuthUsers() {
    assertThat(Arrays.stream(LocalCopyListener.class.getDeclaredMethods())
        .map(method -> method.getAnnotation(RabbitListener.class)).filter(Objects::nonNull)
        .filter(listener -> List.of(listener.queues()).contains(LocalCopyListener.QUEUE_AUTH_USERS)))
        .singleElement().extracting(RabbitListener::concurrency).isEqualTo("1");
  }
}
