package pt.isep.labdsof.reports.application;

import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.isep.labdsof.reports.domain.AccountStatus;
import pt.isep.labdsof.reports.domain.AccountStatusChange;
import pt.isep.labdsof.reports.domain.EventState;
import pt.isep.labdsof.reports.domain.Membership;
import pt.isep.labdsof.reports.domain.Permission;
import pt.isep.labdsof.reports.domain.Team;

/**
 * Applies MembershipChanged, UserStatusChanged (spec US-05 D3), TeamChanged and EventChanged (spec US-47 D6) to the
 * local copies: idempotent and by version (ADR-004). A team that is deleted, or no longer has HelpRequests.Respond, sends the requests routed to it back to the control room's queue and
 * cancels their tasks (US-29 D6, US-16; US-31 G8 review: no phone would list them).
 */
@Service
public class LocalCopyService {

  public enum Outcome { APPLIED, STALE, DUPLICATE, DELETED_ACCOUNT }

  private static final Logger log = LoggerFactory.getLogger(LocalCopyService.class);

  private final ProcessedMessages processed;
  private final LocalCopies copies;
  private final HelpRequests helpRequests;
  private final FieldTasks fieldTasks;
  private final AccountStatuses accounts;
  private final Clock clock;

  public LocalCopyService(ProcessedMessages processed, LocalCopies copies, HelpRequests helpRequests,
      FieldTasks fieldTasks, AccountStatuses accounts, Clock clock) {
    this.processed = processed;
    this.copies = copies;
    this.helpRequests = helpRequests;
    this.fieldTasks = fieldTasks;
    this.accounts = accounts;
    this.clock = clock;
  }

  @Transactional
  public Outcome apply(UUID messageId, Membership membership) {
    if (!processed.markProcessed(messageId)) {
      return Outcome.DUPLICATE;
    }
    // A deleted account never gets a membership back (spec US-05 D4): the message is marked processed and dropped
    if (accounts.find(membership.userId()).filter(AccountStatus.Deleted::equals).isPresent()) {
      dropped("MembershipChanged", messageId, membership.userId(), membership.version());
      return Outcome.DELETED_ACCOUNT;
    }
    return copies.upsertIfNewer(membership) ? Outcome.APPLIED : Outcome.STALE;
  }

  /**
   * A UserStatusChanged (spec US-05 D3): by version, and never for an account already Deleted. Applied or dropped, it
   * writes one INFO line (AC-8, D4); a stale or duplicate one only the listener's DEBUG line.
   */
  @Transactional
  public Outcome apply(UUID messageId, AccountStatusChange change) {
    if (!processed.markProcessed(messageId)) {
      return Outcome.DUPLICATE;
    }
    if (accounts.upsertIfNewer(change, clock.instant())) {
      log.info("Applied UserStatusChanged {}: account {} is {}, version {}", messageId, change.userId(),
          change.status(), change.version());
      return Outcome.APPLIED;
    }
    if (accounts.find(change.userId()).filter(AccountStatus.Deleted::equals).isPresent()) {
      dropped("UserStatusChanged", messageId, change.userId(), change.version());
      return Outcome.DELETED_ACCOUNT;
    }
    return Outcome.STALE;
  }

  /**
   * The one INFO line of a late message about a deleted account (spec US-05 D4): the message, its type, the userId and
   * the version, nothing personal (M-10); the listener's log context adds the correlation id (AC-8).
   */
  private static void dropped(String type, UUID messageId, String userId, long version) {
    log.info("Dropped {} {} of deleted account {}, version {}", type, messageId, userId, version);
  }

  @Transactional
  public Outcome apply(UUID messageId, EventState event) {
    if (!processed.markProcessed(messageId)) {
      return Outcome.DUPLICATE;
    }
    return copies.upsertIfNewer(event) ? Outcome.APPLIED : Outcome.STALE;
  }

  @Transactional
  public Outcome apply(UUID messageId, Team team) {
    if (!processed.markProcessed(messageId)) {
      return Outcome.DUPLICATE;
    }
    if (!copies.upsertIfNewer(team)) {
      return Outcome.STALE;
    }
    // A deleted team grants nothing, so this covers the deletion too
    if (!team.grants(Permission.HELP_REQUESTS_RESPOND)) {
      returnToQueue(team);
    }
    return Outcome.APPLIED;
  }

  /**
   * For a team that is deleted or does not hold HelpRequests.Respond (US-31 D7), which also runs, and finds nothing,
   * for any change to a team that never responded. After the team's copy, which the upsert keeps locked: each request
   * routed to it, locked as a member's decision locks it, then its task (the route's order, D5). No history entry: a
   * system change (D6). The task is cancelled even when the request stays (Resolved or Closed), so no live task is
   * left with a team that cannot answer it (G8 review); a request routed elsewhere since it was listed is left alone.
   */
  private void returnToQueue(Team team) {
    var now = clock.instant();
    for (var id : helpRequests.routedTo(team.eventId(), team.teamId())) {
      var request = helpRequests.findForUpdate(team.eventId(), id).orElseThrow();
      if (!team.teamId().equals(request.routedTeamId())) {
        continue;
      }
      var returned = request.returnFrom(team.teamId(), now);
      if (returned != request) {
        helpRequests.saveDecision(returned, null, List.of());
      }
      fieldTasks.cancelLive(team.eventId(), id, now);
    }
  }
}
