package pt.isep.labdsof.reports.domain;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/** A field task as its team reads it, with the help request it targets (domain model FieldTask; US-31 D3). */
public record FieldTask(UUID id, UUID teamId, Status status, String acceptedBy, Instant dispatchedAt,
    Instant updatedAt, HelpRequest request) {

  /** The constants are the contract values (API, database), so they keep its PascalCase. */
  @SuppressWarnings("java:S115")
  public enum Status { Open, Accepted, Resolved, Cancelled }

  /**
   * The member accepts the task (US-32 D2): an Open task becomes Accepted by them; their own acceptance again is a
   * retry and changes nothing; another member's acceptance, or a task that ended, is a conflict.
   */
  public FieldTask accept(String userId, Instant now) {
    if (status == Status.Accepted && userId.equals(acceptedBy)) {
      return this;
    }
    if (status == Status.Accepted) {
      throw new RequestConflictException("Another member already accepted this task");
    }
    if (status != Status.Open) {
      throw new RequestConflictException("The task is no longer open");
    }
    return new FieldTask(id, teamId, Status.Accepted, userId, dispatchedAt, now.truncatedTo(ChronoUnit.MICROS),
        request);
  }
}
