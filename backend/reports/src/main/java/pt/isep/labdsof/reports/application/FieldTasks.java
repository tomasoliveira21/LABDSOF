package pt.isep.labdsof.reports.application;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import pt.isep.labdsof.reports.domain.FieldTask;

/** Port: the field tasks of Reports' own database (domain model FieldTask; US-29 D4). */
public interface FieldTasks {

  /** Dispatches an Assist task, Open, of the request to the team; a request has at most one live task. */
  void dispatch(UUID taskId, UUID eventId, UUID requestId, UUID teamId, Instant at);

  /** Cancels the request's live task (Open or Accepted), if it has one (US-29 D2, D6). */
  void cancelLive(UUID eventId, UUID requestId, Instant at);

  /** The live tasks (Open, Accepted) of these teams of the event, with their requests, oldest dispatch first. */
  List<FieldTask> live(UUID eventId, Collection<UUID> teamIds);

  /** The task of the event with its request; empty for an unknown task or one of another event (US-32 D1). */
  Optional<FieldTask> findTask(UUID eventId, UUID taskId);

  /**
   * Accepts the Open task for the member at {@code at} (US-32 D2). Called under the request's lock; a task that is no
   * longer Open is never overwritten (D4).
   */
  void accept(UUID eventId, UUID taskId, String userId, Instant at);

  /**
   * Resolves the task the member accepted, at {@code at} (US-33 D2). Called under the request's lock; a task not
   * Accepted by that member is never overwritten (D4).
   */
  void resolve(UUID eventId, UUID taskId, String userId, Instant at);

  /** The member's Accepted tasks of the event, with their requests, in request order, the order a deleted team locks them (spec 278 D2). */
  List<FieldTask> acceptedBy(UUID eventId, String userId);

  /**
   * The tasks the member Accepted and has not ended, in every event, with their requests (spec US-05 D14 step 3).
   * Account-wide: a deliberate exception to ADR-003's per-event filter (decision 3), run only by the
   * {@code UserDeleted} handler (decision 5), never from a member's request.
   */
  List<FieldTask> acceptedBy(String userId);
}
