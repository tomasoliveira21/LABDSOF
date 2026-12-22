package pt.isep.labdsof.badges.adapters.in.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.DisplayName;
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

  @Test
  @DisplayName("US-05 D20 a failed account event is not labelled a report decision")
  void accountEventsHaveTheirOwnDiagnostic() {
    var rabbit = mock(RabbitTemplate.class);
    doThrow(new AmqpException("Broker down")).when(rabbit)
        .send(anyString(), anyString(), any(Message.class), any(CorrelationData.class));
    var letters = new DeadLetters(rabbit);

    var refused = accountEvent();
    var invalid = new IllegalArgumentException("sensitive user data");
    assertThatThrownBy(() -> letters.invalid(refused, invalid)).isInstanceOf(AmqpException.class);
    assertThatThrownBy(() -> letters.recover(refused, new AmqpException("retry failed")))
        .isInstanceOf(AmqpException.class);
    assertThat(refused.getMessageProperties().getHeaders())
        .containsEntry("x-farol-error", "Invalid account event")
        .containsEntry("x-farol-exception", "IllegalArgumentException")
        .doesNotContainValue(invalid.getMessage());

    var failed = accountEvent();
    assertThatThrownBy(() -> letters.recover(failed, new IllegalStateException("database down")))
        .isInstanceOf(AmqpException.class);
    assertThat(failed.getMessageProperties().getHeaders())
        .containsEntry("x-farol-error", "Account event processing failed after retries")
        .containsEntry("x-farol-exception", "IllegalStateException");
  }

  private static Message accountEvent() {
    var message = new Message(new byte[0]);
    message.getMessageProperties().setConsumerQueue("badges.auth-users-events");
    message.getMessageProperties().setReceivedRoutingKey("user.deleted");
    return message;
  }
}
