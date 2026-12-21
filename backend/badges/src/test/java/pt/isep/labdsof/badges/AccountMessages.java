package pt.isep.labdsof.badges;

import java.util.UUID;

/**
 * The account events the tests publish, written as Auth &amp; Users publishes them (spec US-05 D9), so
 * {@code ConsumedContractIT} can check them against contracts/events.
 */
public final class AccountMessages {

  private AccountMessages() {}

  public static String envelope(UUID messageId, String type, String payload) {
    return """
        {"messageId":"%s","type":"%s","schemaVersion":1,"occurredAt":"2027-05-08T23:14:05Z",\
        "producer":"auth-users","eventId":null,"actorUserId":"%s","payload":%s}"""
        .formatted(messageId, type, UUID.randomUUID(), payload);
  }

  public static String status(UUID messageId, UUID user, String status, long version) {
    return envelope(messageId, "UserStatusChanged",
        "{\"userId\":\"%s\",\"status\":\"%s\",\"version\":%d}".formatted(user, status, version));
  }

  public static String deleted(UUID messageId, UUID user, long version) {
    return envelope(messageId, "UserDeleted",
        "{\"userId\":\"%s\",\"deletedAt\":\"2027-05-08T23:14:05Z\",\"version\":%d}".formatted(user, version));
  }
}
