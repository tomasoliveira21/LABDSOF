package pt.isep.labdsof.transports.domain;

import java.util.Objects;
import java.util.UUID;

/** A UserStatusChanged of Auth &amp; Users (spec US-05 D7): the account is Active or Disabled, by version. */
public record AccountStatusChange(UUID userId, AccountStatus status, long version) {

  public AccountStatusChange {
    Objects.requireNonNull(userId, "userId");
    if (status != AccountStatus.Active && status != AccountStatus.Disabled) {
      throw new IllegalArgumentException("status must be Active or Disabled, not " + status);
    }
    if (version < 1) {
      throw new IllegalArgumentException("version must be at least 1");
    }
  }
}
