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

  /**
   * The member who accepted the task resolves it (US-33 D1, D2): Accepted becomes Resolved; their own resolve again is
   * a retry and changes nothing while the request is still Resolved; another member's task, an Open task or a
   * cancelled one is a conflict.
   */
  public FieldTask resolve(String userId, Instant now) {
    if (status == Status.Open) {
      throw new RequestConflictException("Accept the task first");
    }
    if (status == Status.Cancelled) {
      throw new RequestConflictException("The task is no longer open");
    }
    if (!userId.equals(acceptedBy)) {
      throw new RequestConflictException("Another member accepted this task");
    }
    if (status == Status.Resolved) {
      // A retry answers the task only while the request is Resolved: once closed, the routed team no longer reads its
      // description and point (review of PR #265; security and privacy assessment)
      if (request.status() != HelpRequestStatus.Resolved) {
        throw new RequestConflictException("The task is no longer open");
      }
      return this;
    }
    return new FieldTask(id, teamId, Status.Resolved, acceptedBy, dispatchedAt, now.truncatedTo(ChronoUnit.MICROS),
        request);
  }

  /** This task with its request as it is now. */
  public FieldTask withRequest(HelpRequest current) {
    return new FieldTask(id, teamId, status, acceptedBy, dispatchedAt, updatedAt, current);
  }
}
