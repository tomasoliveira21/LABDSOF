package pt.isep.labdsof.reports.domain;

/** The status of an account as Auth & Users publishes it (spec US-05 D3): a Disabled or Deleted account is refused. */
public enum AccountStatus {
  Active,
  Disabled,
  Deleted
}
