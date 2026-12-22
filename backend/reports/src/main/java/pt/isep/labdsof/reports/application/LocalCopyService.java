package pt.isep.labdsof.reports.application;

import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.isep.labdsof.reports.domain.EventState;
import pt.isep.labdsof.reports.domain.FieldTask;
import pt.isep.labdsof.reports.domain.HelpRequest;
import pt.isep.labdsof.reports.domain.Membership;
import pt.isep.labdsof.reports.domain.Permission;
import pt.isep.labdsof.reports.domain.Team;

/**
 * Applies MembershipChanged, TeamChanged and EventChanged (spec US-47 D6) to the local copies: idempotent and by version (ADR-004). A team that is
 * deleted, or no longer has HelpRequests.Respond, sends the requests routed to it back to the control room's queue and
 * cancels their tasks (US-29 D6, US-16; US-31 G8 review: no phone would list them). A member who leaves a team hands
 * back the tasks they accepted in it, the same way (#278).
 */
@Service
public class LocalCopyService {

  private static final Logger log = LoggerFactory.getLogger(LocalCopyService.class);

  public enum Outcome { APPLIED, STALE, DUPLICATE }

  private final ProcessedMessages processed;
  private final LocalCopies copies;
  private final HelpRequests helpRequests;
  private final FieldTasks fieldTasks;
  private final Clock clock;

  public LocalCopyService(ProcessedMessages processed, LocalCopies copies, HelpRequests helpRequests,
      FieldTasks fieldTasks, Clock clock) {
    this.processed = processed;
    this.copies = copies;
    this.helpRequests = helpRequests;
    this.fieldTasks = fieldTasks;
    this.clock = clock;
  }

  @Transactional
  public Outcome apply(UUID messageId, Membership membership) {
    if (!processed.markProcessed(messageId)) {
      return Outcome.DUPLICATE;
    }
    if (!copies.upsertIfNewer(membership)) {
      return Outcome.STALE;
    }
    handBackTasks(membership);
    return Outcome.APPLIED;
  }

  /**
   * #278 (decision 4 of 15 December 2026, option (a); spec 278 D1 to D5): each task the member Accepted in a team they
   * are no longer in goes back to the queue, as a deleted team's. The request is locked, then the task read again (the
   * route's order, US-29 D5): a task that ended since it was listed is left alone.
   */
  private void handBackTasks(Membership member) {
    fieldTasks.acceptedBy(member.eventId(), member.userId()).stream()
        .filter(listed -> member.status() != Membership.Status.Active || !member.teamIds().contains(listed.teamId()))
        .forEach(listed -> handBack(member, listed));
  }

  private void handBack(Membership member, FieldTask listed) {
    var request = helpRequests.findForUpdate(member.eventId(), listed.request().id()).orElseThrow();
    if (fieldTasks.findTask(member.eventId(), listed.id()).orElseThrow().status() == FieldTask.Status.Accepted) {
      returnToQueue(request, listed.teamId());
      log.info("Task {} of team {} in event {} handed back: its member left the team", listed.id(), listed.teamId(),
          member.eventId());
    }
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
    for (var id : helpRequests.routedTo(team.eventId(), team.teamId())) {
      var request = helpRequests.findForUpdate(team.eventId(), id).orElseThrow();
      if (team.teamId().equals(request.routedTeamId())) {
        returnToQueue(request, team.teamId());
      }
    }
  }

  /**
   * The locked request leaves the team for the control room's queue, and its live task is cancelled (US-29 D6). The
   * clock is read here, after the wait for the lock, so the polls' overlap still covers updatedAt (as US-50 D5).
   */
  private void returnToQueue(HelpRequest request, UUID teamId) {
    var now = clock.instant();
    var returned = request.returnFrom(teamId, now);
    if (returned != request) {
      helpRequests.saveDecision(returned, null, List.of());
    }
    fieldTasks.cancelLive(request.eventId(), request.id(), now);
  }
}
