package pt.isep.labdsof.badges.adapters.in.messaging;

import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.retry.MessageRecoverer;
import org.springframework.stereotype.Component;

/** ADR-004: confirm a persistent dead letter before acknowledging the original delivery. */
@Component
class DeadLetters implements MessageRecoverer {

  private final RabbitTemplate rabbit;

  DeadLetters(RabbitTemplate rabbit) {
    this.rabbit = rabbit;
  }

  void invalid(Message message) {
    send(message, "Invalid report decision");
  }

  @Override
  public void recover(Message message, Throwable cause) {
    send(message, "Report processing failed after retries");
  }

  private void send(Message message, String reason) {
    var properties = message.getMessageProperties();
    properties.setHeader("x-farol-error", reason);
    properties.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
    var correlation = new CorrelationData(UUID.randomUUID().toString());
    rabbit.send("farol.dead-letters", properties.getConsumerQueue() + ".dlq", message, correlation);
    try {
      if (!correlation.getFuture().get(5, TimeUnit.SECONDS).ack() || correlation.getReturned() != null) {
        throw new AmqpException("Report dead letter was not stored");
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new AmqpException(e);
    } catch (ExecutionException | TimeoutException e) {
      throw new AmqpException(e);
    }
  }
}
