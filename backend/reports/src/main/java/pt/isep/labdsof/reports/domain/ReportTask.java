package pt.isep.labdsof.reports.domain;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * A Verify field task: a team checks on site whether a pending report is true (domain model FieldTask; spec US-52 D5,
 * D7). {@code found} is the answer, null until it is Answered. The report stays Pending: its reviewer decides.
 */
public record ReportTask(UUID id, UUID teamId, Status status, String acceptedBy, Boolean found, Instant dispatchedAt,
    Instant updatedAt, CommunityReport report) {

  /** The constants are the contract values (API, database), so they keep its PascalCase. */
  @SuppressWarnings("java:S115")
  public enum Status { Open, Accepted, Answered, Cancelled }

  /** A new check of the report by the team, Open. */
  public static ReportTask dispatch(UUID id, UUID teamId, CommunityReport report, Instant at) {
    return new ReportTask(id, teamId, Status.Open, null, null, at, at, report);
  }

  /** Whether the team still has it to do. */
  public boolean isLive() {
    return status == Status.Open || status == Status.Accepted;
  }

  /**
   * The member accepts the check: Open becomes Accepted by them; their own acceptance again is a retry and changes
   * nothing; another member's, or a check that ended, is a conflict, as is one whose report needs no check any more, and
   * the member's own report: the reviewer, who never sees the reporter, could not tell (D13).
   */
  public ReportTask accept(String userId, Instant now) {
    if (!isLive()) {
      throw new RequestConflictException("The task is no longer open");
    }
    report.requireCheckableAt(now);
    if (userId.equals(report.reporterId())) {
      throw new RequestConflictException("You made this report: another member must check it");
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
    if (status == Status.Cancelled) {
      throw new RequestConflictException("The task is no longer open");
    }
    if (status == Status.Open) {
      throw new RequestConflictException("Accept the task first");
    }
    if (!userId.equals(acceptedBy)) {
      throw new RequestConflictException("Another member accepted this task");
    }
    report.requireCheckableAt(now);
    if (status == Status.Accepted) {
      return change(Status.Answered, acceptedBy, answer, now);
    }
    if (!found.equals(answer)) {
      throw new RequestConflictException("You already answered this task");
    }
    return this;
  }

  private ReportTask change(Status to, String by, Boolean answer, Instant at) {
    return new ReportTask(id, teamId, to, by, answer, dispatchedAt, at.truncatedTo(ChronoUnit.MICROS), report);
  }
}
