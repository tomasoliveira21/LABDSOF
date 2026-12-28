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
import org.springframework.amqp.rabbit.retry.RepublishMessageRecoverer;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.stereotype.Component;

/** ADR-004: confirm a persistent dead letter before acknowledging the original delivery. */
@Component
class DeadLetters implements MessageRecoverer {

  private static final String ERROR = "x-farol-error";
  private static final String EXCEPTION = "x-farol-exception";
  private final RabbitTemplate rabbit;

  DeadLetters(RabbitTemplate rabbit) {
    this.rabbit = rabbit;
  }

  void invalid(Message message, Throwable cause) {
    var properties = message.getMessageProperties();
    properties.setHeader(ERROR, invalidText(message));
    properties.setHeader(EXCEPTION, cause.getClass().getSimpleName());
    send(message);
  }

  @Override
  public void recover(Message message, Throwable cause) {
    var properties = message.getMessageProperties();
    // Publishing an invalid message can itself exhaust the listener's retries.
    if (!invalidText(message).equals(properties.getHeader(ERROR))) {
      properties.setHeader(ERROR, switch (properties.getConsumerQueue()) {
        case AccountListener.QUEUE -> "Account event processing failed after retries";
        case AttendanceListener.QUEUE -> "Attendance processing failed after retries";
        default -> "Report processing failed after retries";
      });
      properties.setHeader(EXCEPTION, NestedExceptionUtils.getMostSpecificCause(cause).getClass().getSimpleName());
    }
    send(message);
  }

  private static String invalidText(Message message) {
    return switch (message.getMessageProperties().getConsumerQueue()) {
      case AccountListener.QUEUE -> "Invalid account event";
      case AttendanceListener.QUEUE -> "Invalid attendance event";
      default -> "Invalid report decision";
    };
  }

  private void send(Message message) {
    var properties = message.getMessageProperties();
    properties.getHeaders().putIfAbsent(RepublishMessageRecoverer.X_ORIGINAL_ROUTING_KEY,
        properties.getReceivedRoutingKey());
    properties.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
    var correlation = new CorrelationData(UUID.randomUUID().toString());
    rabbit.send("farol.dead-letters", properties.getConsumerQueue() + ".dlq", message, correlation);
    try {
      if (!correlation.getFuture().get(5, TimeUnit.SECONDS).ack() || correlation.getReturned() != null) {
        throw new AmqpException("Dead letter was not stored");
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new AmqpException(e);
    } catch (ExecutionException | TimeoutException e) {
      throw new AmqpException(e);
    }
  }
}
