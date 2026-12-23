package pt.isep.labdsof.transports.domain;

/**
 * The status of an account as Auth &amp; Users publishes it (spec US-05 D3): a Disabled or Deleted account is refused
 * on every request. Deleted comes only from UserDeleted and never goes back.
 */
@SuppressWarnings("java:S115")
public enum AccountStatus { Active, Disabled, Deleted }
