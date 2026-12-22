package pt.isep.labdsof.transports.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** A UserDeleted of Auth &amp; Users (spec US-05 D7): the account is gone for good at {@code deletedAt}. */
public record AccountDeletion(UUID userId, Instant deletedAt, long version) {

  public AccountDeletion {
    Objects.requireNonNull(userId, "userId");
    Objects.requireNonNull(deletedAt, "deletedAt");
    if (version < 1) {
      throw new IllegalArgumentException("version must be at least 1");
    }
  }
}
