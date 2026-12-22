package pt.isep.labdsof.reports.domain;

/** The status of an account as Auth & Users publishes it (spec US-05 D3): a Disabled or Deleted account is refused. */
// The constants are the contract values (events, database), so they keep its PascalCase.
@SuppressWarnings("java:S115")
public enum AccountStatus {
  Active,
  Disabled,
  Deleted
}
