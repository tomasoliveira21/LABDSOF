package pt.isep.labdsof.badges.adapters.in.messaging;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.amqp.core.Message;
import pt.isep.labdsof.badges.AccountMessages;
import pt.isep.labdsof.badges.application.AccountService;
import pt.isep.labdsof.badges.domain.AccountDeletion;
import pt.isep.labdsof.badges.domain.AccountStatus;
import pt.isep.labdsof.badges.domain.AccountStatusChange;
import tools.jackson.databind.json.JsonMapper;

class AccountListenerTest {

  private static final UUID ID = UUID.randomUUID();
  private static final UUID USER = UUID.fromString("0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d");

  private final AccountService accounts = mock(AccountService.class);
  private final DeadLetters deadLetters = mock(DeadLetters.class);
  private final AccountListener listener = new AccountListener(accounts, deadLetters, new JsonMapper());

  private Message receive(String body) {
    var message = new Message(body.getBytes(StandardCharsets.UTF_8));
    listener.receive(message);
    return message;
  }

  private void refused(String body) {
    var message = receive(body);
    verify(deadLetters).invalid(eq(message), any());
    verifyNoInteractions(accounts);
  }

  @Test
  @DisplayName("US-05 D20 the two account events reach the service")
  void valid() {
    when(accounts.apply(any(), any(AccountStatusChange.class))).thenReturn(AccountService.Outcome.APPLIED);
    when(accounts.apply(any(), any(AccountDeletion.class)))
        .thenReturn(new AccountService.Result(AccountService.Outcome.APPLIED, 0, 0, 0));

    receive(AccountMessages.status(ID, USER, "Disabled", 2));
    receive(AccountMessages.deleted(ID, USER, 3));

    verify(accounts).apply(ID, new AccountStatusChange(USER, AccountStatus.Disabled, 2));
    verify(accounts).apply(ID, new AccountDeletion(USER, Instant.parse("2027-05-08T23:14:05Z"), 3));
    verifyNoInteractions(deadLetters);
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "{\"userId\":\"not-a-uuid\",\"status\":\"Disabled\",\"version\":2}",
      "{\"userId\":\"0A1B2C3D-4E5F-4A6B-8C7D-9E0F1A2B3C4D\",\"status\":\"Disabled\",\"version\":2}",
      "{\"status\":\"Disabled\",\"version\":2}",
      "{\"userId\":\"0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d\",\"status\":\"Deleted\",\"version\":2}",
      "{\"userId\":\"0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d\",\"status\":\"Gone\",\"version\":2}",
      "{\"userId\":\"0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d\",\"status\":null,\"version\":2}",
      "{\"userId\":\"0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d\",\"status\":\"Disabled\",\"version\":0}",
      "{\"userId\":\"0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d\",\"status\":\"Disabled\",\"version\":\"2\"}",
      "{\"userId\":\"0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d\",\"status\":\"Disabled\",\"version\":2.5}",
      "{\"userId\":\"0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d\",\"status\":\"Disabled\"}",
      "null"})
  @DisplayName("US-05 D7 an invalid UserStatusChanged is dead-lettered and changes nothing")
  void invalidStatus(String payload) {
    refused(AccountMessages.envelope(ID, "UserStatusChanged", payload));
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "{\"userId\":\"not-a-uuid\",\"deletedAt\":\"2027-05-08T23:14:05Z\",\"version\":3}",
      "{\"userId\":\"0A1B2C3D-4E5F-4A6B-8C7D-9E0F1A2B3C4D\",\"deletedAt\":\"2027-05-08T23:14:05Z\",\"version\":3}",
      "{\"deletedAt\":\"2027-05-08T23:14:05Z\",\"version\":3}",
      "{\"userId\":\"0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d\",\"deletedAt\":\"yesterday\",\"version\":3}",
      "{\"userId\":\"0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d\",\"version\":3}",
      "{\"userId\":\"0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d\",\"deletedAt\":\"2027-05-08T23:14:05Z\",\"version\":0}",
      "{\"userId\":\"0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d\",\"deletedAt\":\"2027-05-08T23:14:05Z\"}",
      "null"})
  @DisplayName("US-05 D7 an invalid UserDeleted is dead-lettered and changes nothing")
  void invalidDeletion(String payload) {
    refused(AccountMessages.envelope(ID, "UserDeleted", payload));
  }

  @ParameterizedTest
  @ValueSource(strings = {"\"producer\":\"auth-users\"|\"producer\":\"reports\"", "\"schemaVersion\":1|\"schemaVersion\":2",
      "\"occurredAt\":\"2027-05-08T23:14:05Z\",|", "\"type\":\"UserDeleted\",|", "\"actorUserId\"|\"actor\"",
      "\"messageId\"|\"id\""})
  @DisplayName("US-05 D7 an account event with an invalid envelope, or from another producer, is dead-lettered")
  void invalidEnvelope(String change) {
    var parts = change.split("\\|", -1);
    var body = AccountMessages.deleted(ID, USER, 3);
    refused(body.replace(parts[0], parts[1]));
  }

  @ParameterizedTest
  @ValueSource(strings = {"not json", "null"})
  @DisplayName("US-05 D7 a body that is not an event is dead-lettered")
  void notAnEvent(String body) {
    refused(body);
  }

  @Test
  @DisplayName("US-05 D20 another type is acknowledged and changes nothing")
  void otherType() {
    receive(AccountMessages.envelope(ID, "SomethingNew", "{}"));
    verifyNoInteractions(accounts, deadLetters);
  }
}
