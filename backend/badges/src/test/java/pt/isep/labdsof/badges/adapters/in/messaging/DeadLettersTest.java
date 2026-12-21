package pt.isep.labdsof.badges.adapters.in.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

class DeadLettersTest {

  @Test
  void failureToPublishAnInvalidDecisionKeepsTheOriginalDiagnostic() {
    var rabbit = mock(RabbitTemplate.class);
    doThrow(new AmqpException("Broker down")).when(rabbit)
        .send(anyString(), anyString(), any(Message.class), any(CorrelationData.class));
    var letters = new DeadLetters(rabbit);
    var message = new Message(new byte[0]);
    var properties = message.getMessageProperties();
    properties.setConsumerQueue("badges.reports-events");
    properties.setReceivedRoutingKey("report.unconfirmed");
    var invalid = new IllegalArgumentException("sensitive reporter data");
    assertThatThrownBy(() -> letters.invalid(message, invalid)).isInstanceOf(AmqpException.class);
    properties.setReceivedRoutingKey("badges.reports-events");
    assertThatThrownBy(() -> letters.recover(message, new AmqpException("retry failed")))
        .isInstanceOf(AmqpException.class);
    assertThat(properties.getHeaders())
        .containsEntry("x-farol-error", "Invalid report decision")
        .containsEntry("x-farol-exception", "IllegalArgumentException")
        .containsEntry("x-original-routingKey", "report.unconfirmed")
        .doesNotContainValue(invalid.getMessage());
  }
}
