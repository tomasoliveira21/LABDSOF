package pt.isep.labdsof.reports.domain;

/** Who made a recorded change (spec US-05 D17a): a member, a member whose account was deleted since, or the system. */
// The constants are the contract values (API), so they keep its PascalCase.
@SuppressWarnings("java:S115")
public enum ActorKind {
  Member,
  DeletedMember,
  System
}
