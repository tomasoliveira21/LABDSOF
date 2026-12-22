package pt.isep.labdsof.reports.domain;

import java.time.Instant;

/** A UserDeleted of Auth & Users (spec US-05 D7): the account is gone for good at {@code deletedAt}. */
public record AccountDeletion(String userId, Instant deletedAt, long version) {

  public AccountDeletion {
    if (userId == null || userId.isBlank()) {
      throw new IllegalArgumentException("userId is required");
    }
    if (deletedAt == null) {
      throw new IllegalArgumentException("deletedAt is required");
    }
    if (version < 1) {
      throw new IllegalArgumentException("version must be at least 1");
    }
  }
}
