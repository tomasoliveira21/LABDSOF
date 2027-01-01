package pt.isep.labdsof.reports.domain;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * The field task of a report (domain model FieldTask). Verify: a team checks on site whether a pending report is true
 * (spec US-52 D5, D7); {@code found} is the answer, null until it is Answered, and the reviewer decides. Fix: a team
 * fixes the problem of a confirmed report and marks it resolved (spec US-53 D1, D2).
 */
public record ReportTask(UUID id, Purpose purpose, UUID teamId, Status status, String acceptedBy, Boolean found, Instant dispatchedAt,
    Instant updatedAt, CommunityReport report) {

  /** The constants are the contract values (API, database), so they keep its PascalCase. */
  @SuppressWarnings("java:S115")
  public enum Status { Open, Accepted, Answered, Resolved, Cancelled }

  /** What the team does about the report, with the word its messages use. */
  @SuppressWarnings("java:S115") // the contract values too
  public enum Purpose {
    Verify("check"), Fix("fix");

    private final String verb;

    Purpose(String verb) {
      this.verb = verb;
    }

    public String verb() {
      return verb;
    }

    /** A conflict unless the report can be sent for this at {@code at}, or its task go on (US-52 D2, US-53 D1). */
    public void requireReady(CommunityReport report, Instant at) {
      if (this == Verify) {
        report.requireCheckableAt(at);
      } else {
        report.requireFixableAt(at);
      }
    }
  }

  /** A new task of the team about the report, Open. */
  public static ReportTask dispatch(UUID id, Purpose purpose, UUID teamId, CommunityReport report, Instant at) {
    return new ReportTask(id, purpose, teamId, Status.Open, null, null, at, at, report);
  }

  /** Whether the team still has it to do. */
  public boolean isLive() {
    return status == Status.Open || status == Status.Accepted;
  }

  /**
   * The member accepts the task: Open becomes Accepted by them; their own acceptance again is a retry and changes
   * nothing; another member's, or a task that ended, is a conflict, as is one whose report does not need it any more,
   * and the member's own report: the reviewer, who never sees the reporter, could not tell, and the task settles its
   * badge credit (US-52 D13, US-53 D7).
   */
  public ReportTask accept(String userId, Instant now) {
    if (!isLive()) {
      throw new RequestConflictException("The task is no longer open");
    }
    if (purpose == Purpose.Fix && status == Status.Accepted) {
      report.requireResolvable(); // a retry, which the expiry does not end (US-53 D4)
    } else {
      purpose.requireReady(report, now);
    }
    if (userId.equals(report.reporterId())) {
      throw new RequestConflictException("You made this report: another member must " + purpose.verb() + " it");
    }
    if (status == Status.Open) {
      return change(Status.Accepted, userId, null, now);
    }
    if (!userId.equals(acceptedBy)) {
      throw new RequestConflictException("Another member already accepted this task");
    }
    return this;
  }

  /**
   * The member who accepted the check says whether the problem is there: Accepted becomes Answered. The same answer
   * again is a retry and changes nothing; another answer is a conflict, as the reviewer may have used the first.
   */
  public ReportTask answer(String userId, boolean answer, Instant now) {
    requireAcceptedBy(userId);
    report.requireCheckableAt(now);
    if (status == Status.Accepted) {
      return change(Status.Answered, acceptedBy, answer, now);
    }
    if (!found.equals(answer)) {
      throw new RequestConflictException("You already answered this task");
    }
    return this;
  }

  /**
   * The member who accepted the fix has done it: Accepted becomes Resolved, also when the report expired after they
   * accepted (US-53 D2, D4). Their own resolve again is a retry and changes nothing.
   */
  public ReportTask resolve(String userId, Instant now) {
    requireAcceptedBy(userId);
    if (status == Status.Resolved) {
      return this;
    }
    report.requireResolvable();
    return change(Status.Resolved, acceptedBy, null, now);
  }

  private void requireAcceptedBy(String userId) {
    if (status == Status.Cancelled) {
      throw new RequestConflictException("The task is no longer open");
    }
    if (status == Status.Open) {
      throw new RequestConflictException("Accept the task first");
    }
    if (!userId.equals(acceptedBy)) {
      throw new RequestConflictException("Another member accepted this task");
    }
  }

  private ReportTask change(Status to, String by, Boolean answer, Instant at) {
    return new ReportTask(id, purpose, teamId, to, by, answer, dispatchedAt, at.truncatedTo(ChronoUnit.MICROS), report);
  }
}
