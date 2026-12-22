package pt.isep.labdsof.reports.domain;

/** A UserStatusChanged of Auth & Users (spec US-05 D7): the account is {@code Active} or {@code Disabled}, by version. */
public record AccountStatusChange(String userId, AccountStatus status, long version) {

  public AccountStatusChange {
    if (userId == null || userId.isBlank()) {
      throw new IllegalArgumentException("userId is required");
    }
    if (status != AccountStatus.Active && status != AccountStatus.Disabled) {
      throw new IllegalArgumentException("status must be Active or Disabled, not " + status);
    }
    if (version < 1) {
      throw new IllegalArgumentException("version must be at least 1");
    }
  }
}
