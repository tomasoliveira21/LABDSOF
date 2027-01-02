package pt.isep.labdsof.reports.application;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.isep.labdsof.reports.application.LocalCopyService.Outcome;
import pt.isep.labdsof.reports.domain.AccountDeletion;
import pt.isep.labdsof.reports.domain.FieldTask;

/**
 * Applies UserDeleted (spec US-05 D6, D14): in one transaction with its processed_message row, the eight steps of D14,
 * in their order, across every event. A second UserDeleted for the account finds nothing left to change. Logs the
 * userId and the counts only (M-10), in the listener's log context, which holds the message's correlation id.
 */
@Service
public class AccountDeletionService {

  private static final Logger log = LoggerFactory.getLogger(AccountDeletionService.class);

  private final ProcessedMessages processed;
  private final AccountStatuses accounts;
  private final HelpRequests helpRequests;
  private final FieldTasks fieldTasks;
  private final CommunityReports reports;
  private final ReportTasks reportTasks;
  private final LocalCopies copies;
  private final Outbox outbox;
  private final Clock clock;

  public AccountDeletionService(ProcessedMessages processed, AccountStatuses accounts, HelpRequests helpRequests,
      FieldTasks fieldTasks, CommunityReports reports, ReportTasks reportTasks, LocalCopies copies, Outbox outbox,
      Clock clock) {
    this.processed = processed;
    this.accounts = accounts;
    this.helpRequests = helpRequests;
    this.fieldTasks = fieldTasks;
    this.reports = reports;
    this.reportTasks = reportTasks;
    this.copies = copies;
    this.outbox = outbox;
    this.clock = clock;
  }

  @Transactional
  public Outcome apply(UUID messageId, AccountDeletion deletion) {
    if (!processed.markProcessed(messageId)) {
      return Outcome.DUPLICATE;
    }
    var userId = deletion.userId();
    // Before the steps, the account's membership copies are locked: a member's write that holds one commits first, so
    // the steps below see it, and one that comes later waits, then finds no membership (review of #310)
    copies.lockMemberships(userId);
    // (1) The tombstone first: a MembershipChanged or UserStatusChanged that comes later is dropped (D3, D4)
    accounts.markDeleted(userId, deletion.version(), deletion.deletedAt());
    var now = clock.instant();
    var closed = closeOpenRequests(userId, now);
    var returned = returnAcceptedTasks(userId, now);
    // (4), (5) Marked with the account's deletion time; every request of the user is Closed by now, as an anonymised
    // one must be. A report that expires changes now, so the reviewers' next poll gets it however late this runs (D16)
    var anonymisedRequests = helpRequests.anonymiseRequester(userId, deletion.deletedAt());
    var anonymisedReports = reports.anonymiseReporter(userId, deletion.deletedAt(), now);
    // The tasks of their live reports, which have no point left, and those they accepted (US-52 D9, US-53 D4). After the
    // reports, the order every decision locks them in: a report, then its task (US-52 D10)
    reportTasks.cancelOfEndedReports(now);
    reportTasks.cancelAcceptedBy(userId, now);
    // (6) to (8) The name in the history, the copies, and the reporter of the events still to send (D10 keeps the sub)
    var names = helpRequests.forgetActorName(userId) + reports.forgetActorName(userId);
    var memberships = copies.deleteMemberships(userId);
    var events = outbox.forgetReporter(userId);
    log.info("Deleted account {}: {} requests closed, {} tasks returned, {} requests and {} reports anonymised,"
        + " {} history names removed, {} membership copies deleted, {} queued events scrubbed", userId, closed,
        returned, anonymisedRequests, anonymisedReports, names, memberships, events);
    return Outcome.APPLIED;
  }

  /**
   * (2) Each request that is not Closed is closed by the system, as the control room closes one (US-30): one history
   * entry by no one, and its live task cancelled under the request's lock (US-29 D7). No event is sent.
   */
  private int closeOpenRequests(String userId, Instant now) {
    var open = helpRequests.openOfRequesterForUpdate(userId);
    for (var request : open) {
      var decision = request.close(now);
      var closed = decision.request();
      helpRequests.saveSystemDecision(closed, decision.changes());
      fieldTasks.cancelLive(closed.eventId(), closed.id(), closed.updatedAt());
    }
    return open.size();
  }

  /**
   * (3) Each task the user Accepted is cancelled and its request goes back from OnTheWay to Seen, with no team, as for a
   * member who leaves the team (decision 4 of 15 December 2026, #278; spec D15). After step 2, so the task of a request
   * of the user's own is already cancelled. The request is locked first, then the task read again (the route's order,
   * US-29 D5): a task that ended since it was listed is left alone, with whatever the request has now. No history
   * entry: a system change (US-29 D6). An Accepted task is always the task of the team the request is routed to: the
   * route refuses a request that is OnTheWay and cancels the live tasks of one it routes (US-29), as a close and a
   * team deletion do. A task out of step with a finished request (G8 review of US-29) is cancelled and not counted:
   * the count is of the requests that went back.
   */
  private int returnAcceptedTasks(String userId, Instant now) {
    var returned = 0;
    for (var listed : fieldTasks.acceptedBy(userId)) {
      var eventId = listed.request().eventId();
      var request = helpRequests.findForUpdate(eventId, listed.request().id()).orElseThrow();
      if (fieldTasks.findTask(eventId, listed.id()).orElseThrow().status() != FieldTask.Status.Accepted) {
        continue;
      }
      fieldTasks.cancelLive(eventId, request.id(), now);
      var back = request.returnFrom(listed.teamId(), now);
      if (back != request) {
        helpRequests.saveDecision(back, null, List.of());
        returned++;
      }
    }
    return returned;
  }
}
