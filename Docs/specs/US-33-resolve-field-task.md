# US-33 (#80) · Mark a request resolved

> **Issue:** [#80](https://github.com/tomasoliveira21/LABDSOF/issues/80) · **Type:** user story (F7, incident backoffice) · **Service:** Reports (owner area: Reports, the AI triage and observability, decision 13 of the [meeting of 15 November 2026](../Meetings/2026-11-15-sprint-a-review-and-sprint-b-planning.md)) · **Spec rules:** [README](README.md)
> **Sources:** [`features.md`](../Product/features.md) US-33 and §4.2 (`HelpRequests.Respond`: *accept them and mark them resolved*); the meeting of 15 November 2026, decision 6 and §4 (`OnTheWay → Resolved` (US-33); FieldTask `Accepted → Resolved` for an *Assist* task); [domain model](../Technical/domain-model.md) (RequestStatus: *the field-team member who accepted the task resolves it*; FieldTaskStatus: *the member who accepted an Assist or Fix task resolves it, and Reports resolves the target*); [API outline](../Technical/api-outline.md) §4 (`POST …/field-tasks/{taskId}/resolve`, *member who accepted it*); [`contracts/openapi.yaml`](../../backend/reports/contracts/openapi.yaml) (`resolveFieldTask`, planned US-33: *409 when the task is not Accepted*); [user workflow W3](../Product/user-workflows.md#w3--control-room-handles-a-help-request) (*the participant sees two changes: On the way and Resolved*); specs [US-24](US-24-follow-help-request.md) (D7: the participant's *Resolved*), [US-28](US-28-priority-status-history.md) (status history entries, D5 the name), [US-29](US-29-route-help-request.md) (D2: no route once `Resolved`; D6: a deleted team leaves a `Resolved` request as it is), [US-30](US-30-close-help-request.md) (`Resolved → Closed`), [US-31](US-31-field-team-tasks.md) (the team's list shows only live tasks) and [US-32](US-32-accept-field-task.md) (accept, its access rule D1 and its lock D4).
> **Base:** `main` (`382405e`, US-32 merged).

## 1. Source

**Story:** as a field-team member, I want to mark a request resolved, so that the control room and the participant know it is over. Persona P5.

**This PR:** `POST …/field-tasks/{taskId}/resolve`: the task the caller accepted becomes `Resolved` and its help request `Resolved`, recorded as the member's change. **Not in it:** the phone page and the participant's message (the web app's owner, decision 13: what the pages need is on the issue), *Fix* tasks of community reports (US-53).

| # | Acceptance criterion (#80) | Tests (name starts with `US-33 AC-<n>`) |
|---|---|---|
| AC-1 | Given I accepted a request, when I mark it resolved, then the participant and the control room see it *Resolved*, and the change is recorded | `ResolveFieldTaskIT`, `HelpRequestServiceTest`, `HelpRequestTest`, `FieldTaskTest` |

The criterion has one *Given*; the refusals (a task not accepted, or accepted by someone else, the security matrix) carry the AC-1 prefix too, as the cases that keep the *Given* true.

## 2. Quality gates

The gates of [#194](194-reports-postgres-outbox.md) §2 for `backend/reports`, unchanged: `mvn verify` green, JaCoCo ≥ 90 % lines and branches, PIT `DEFAULTS` ≥ 80 % on `domain` and `application`, Testcontainers with the Compose images, the production migrations and the broker set-up, `ContractIT`, the `ci.yml` smoke on a fresh stack, `DocumentationIT` for this spec's tests, the diff guard, an independent review and green CI with SonarQube. The new endpoint gets the full security matrix of G3 (`ResolveFieldTaskIT`).

## 3. Decisions

D1 and D6 are marked *Proposed, for the owner's review*: the documents leave them open and they change what a client sees. The recommended option was taken.

| # | Decision | Options weighed and why |
|---|---|---|
| D1 | **Who may resolve: the member who accepted the task, while still in its team.** The access rule is US-32 D1's: `HelpRequests.Respond` in the event (`403` without it), and a task of one of the caller's own teams that are not deleted and respond (any other task, or a non-member, `404` with the same body). Then the task must be `Accepted` by the caller: **another member's task is `409` *Another member accepted this task*** (*Proposed, for the owner's review*) | API outline §4: *member who accepted it*. *`403` for another member's task:* the team's list already shows that member's ID on it (US-31 D3), so a `409` reveals nothing, and it tells the phone the task's state, as US-32's *Another member already accepted this task*; the contract keeps `403` for a missing permission, as every other endpoint. *Any member of the team may resolve:* the domain model, the outline and the contract name only the member who accepted it |
| D2 | **Only an `Accepted` task is resolved:** it becomes `Resolved`, `acceptedBy` kept, `updatedAt` now. An `Open` task is `409` *Accept the task first*. A `Cancelled` task is `409` *The task is no longer open*, the message of US-32 D2. A task the caller already resolved answers `200` with the task as it is and writes nothing, so a retry after a lost answer is safe while the member is still in the team (D6) | Contract: *409 when the task is not Accepted*. *Resolve an `Open` task in one step:* the participant and the control room would never see *On the way*, which W3 shows as one of the two changes. *`409` for the caller's own retry:* a phone that lost the answer would show an error for a request it resolved |
| D3 | **The help request becomes `Resolved`, recorded as the member's change**, in the same transaction, only from `OnTheWay` (decision 6): one `status` history entry (`OnTheWay` → `Resolved`) with the member's ID and name (US-28 D5), `version` + 1, `updatedAt` moved, so the control room's list (US-26) and the participant's list (US-24) show `Resolved` in their next poll. Any other request status is `409` *The request can no longer be resolved*, nothing written (only reachable if a task outlives its request's status by mistake: a close, a re-route or a team's deletion end the task first). The task leaves the team's list, which shows only live tasks (US-31 D2). The request stays in the control room's list until it is closed (US-30, `Resolved → Closed`); no automatic close | Decision 6 of 15 November 2026: `OnTheWay → Resolved` (US-33), and `Closed` stays the control room's. *Close it at once:* the control room would lose the *Resolved* the criterion asks it to see |
| D4 | **A resolve races a close, a re-route or the team's deletion: one wins, in order.** As US-32 D4: the request is locked (`SELECT … FOR UPDATE`), the lock every change of a request and its task takes, and the task is read again under it. A close first cancels the task (US-29 D7), so the resolve gets `409`; a resolve first leaves a `Resolved` request the control room may still close (no live task to cancel). A route of an `OnTheWay` or `Resolved` request is `409` (US-29 D2). A deletion first sends the request back to the queue as `Seen` and cancels the task (US-29 D6), so the resolve gets `409`; a resolve first leaves the `Resolved` request as it is. Two resolves of the same member at once: the second reads `Resolved` and is the retry of D2. The task's update also requires `status = 'Accepted'` and `accepted_by` the caller, so it never overwrites another state | *An optimistic version check on the task only:* the request's status would have to be checked apart, with a window between the two |
| D5 | **One log line per resolve** with the task's and request's IDs and the status change, as the accept (US-32 D5); no description, no name. The correlation-ID filter tags it | DoD: structured logs with a correlation ID for the new behaviour |
| D6 | **A member who left the team can no longer resolve the task they accepted** (`404`, as their accept retry, US-32 D6; `403` when they are in no responding team any more, as for any member without `HelpRequests.Respond`). The same holds for a retry of a resolve that succeeded before they left: the request is `Resolved` all the same, and the phone no longer lists the task (G8 review); the control room closes the request (US-30), which cancels the task (US-29 D7). *Proposed, for the owner's review* | *Let them resolve while they are a member of the event with `HelpRequests.Respond`:* a second access rule only for this endpoint, for a case the control room already handles. *Hand the task to another member of the team:* a reassignment no criterion asks for |

## 4. Features (build order)

| # | Feature | Tests |
|---|---|---|
| F1 | Domain: `FieldTask.resolve` (D1, D2), `HelpRequest.resolve` (D3) | `FieldTaskTest`, `HelpRequestTest` |
| F2 | Application: `HelpRequestService.resolve` with `FieldTasks.resolve` (D1 to D5) | `HelpRequestServiceTest` |
| F3 | Out adapter: `JdbcFieldTasks.resolve` (D2, D4) | `ResolveFieldTaskIT` |
| F4 | In adapter: the endpoint, the contract marked implemented (D1, D2); a smoke check through the gateway | `ResolveFieldTaskIT`, `ContractIT` |
| F5 | Documentation | `DocumentationIT` |

## 5. Edge-case matrix

| Case | Expected | Test |
|---|---|---|
| The member who accepted the task resolves it | `200`: the task `Resolved`, `acceptedBy` kept, `updatedAt` now; the request `Resolved`, one `status` history entry `OnTheWay` → `Resolved` by the member, with their name | `FieldTaskTest` · `US-33 AC-1 an accepted task is resolved by the member who accepted it`; `HelpRequestServiceTest` · `US-33 AC-1 resolving my task resolves the request`; `ResolveFieldTaskIT` · `US-33 AC-1 resolving a task shows the request Resolved to the control room and the participant` |
| The control room's and the participant's next poll; the team's list | The request `Resolved` in both lists, the history names the member; the task is no longer in the team's list | `ResolveFieldTaskIT` · `US-33 AC-1 resolving a task shows the request Resolved to the control room and the participant` |
| The request is `OnTheWay` | `Resolved`, `version` + 1, one `status` change | `HelpRequestTest` · `US-33 AC-1 an OnTheWay request is resolved, recorded as a status change` |
| The request is `Submitted`, `Seen`, `Resolved` or `Closed` | `409` *The request can no longer be resolved* | `HelpRequestTest` · `US-33 AC-1 only an OnTheWay request can be resolved` |
| I resolve a task I already resolved (a retry) | `200` with the same task, nothing written | `FieldTaskTest` · `US-33 AC-1 resolving again is a retry`; `HelpRequestServiceTest` · `US-33 AC-1 a retry of my own resolve changes nothing`; `ResolveFieldTaskIT` · `US-33 AC-1 a retry of my own resolve answers the same task` |
| Another member of my team accepted the task (`Accepted` or `Resolved` by them) | `409` *Another member accepted this task*, nothing written | `FieldTaskTest` · `US-33 AC-1 a task another member accepted cannot be resolved by me`; `HelpRequestServiceTest` · `US-33 AC-1 only the member who accepted the task may resolve it`; `ResolveFieldTaskIT` · `US-33 AC-1 a task not accepted, or accepted by another member, cannot be resolved` |
| The task is `Open` (nobody accepted it) | `409` *Accept the task first* | `FieldTaskTest` · `US-33 AC-1 an open task must be accepted first`; `ResolveFieldTaskIT` · `US-33 AC-1 a task not accepted, or accepted by another member, cannot be resolved` |
| The task was cancelled after my accept: the control room closed the request, or my team was deleted | Closed: `409` *The task is no longer open*, the request `Closed`. Deleted: the request back in the queue as `Seen` (US-29 D6), and I get `403` if that was my only responding team, else `404` (D1, D6); nothing written either way | `FieldTaskTest` · `US-33 AC-1 a cancelled task cannot be resolved`; `HelpRequestServiceTest` · `US-33 AC-1 a task the control room closed cannot be resolved`; `ResolveFieldTaskIT` · `US-33 AC-1 a task closed or taken from a deleted team cannot be resolved` |
| After the resolve: a route, a close, the team deleted | Route `409`; close `Resolved → Closed`; deletion leaves the request `Resolved` | `ResolveFieldTaskIT` · `US-33 AC-1 once resolved, a route is refused, a close is allowed and the team's deletion changes nothing` |
| A resolve and a close at once | Either the request `Resolved` then `Closed` (both `200`), or `Closed` with the task `Cancelled` and the resolve `409`; never a `Resolved` task on a `Closed` request without its entry | `ResolveFieldTaskIT` · `US-33 AC-1 a resolve and a close at once: one order wins` |
| The adapter asked to resolve a task that is not `Accepted` by that member, or not `Assist` | `IllegalStateException`, nothing written | `ResolveFieldTaskIT` · `US-33 AC-1 a task not accepted, or accepted by another member, cannot be resolved` |
| A member without `HelpRequests.Respond` (a participant, the control room) | `403` | `HelpRequestServiceTest` · `US-33 AC-1 only the member who accepted the task may resolve it`; `ResolveFieldTaskIT` · `US-33 AC-1 a member of another team or without HelpRequests.Respond cannot resolve` |
| A member of another responding team; an EventAdmin not in the task's team; a member who left the team (D6); an unknown task ID; a task of another event | `404`, same body | `HelpRequestServiceTest` · `US-33 AC-1 only the member who accepted the task may resolve it`; `ResolveFieldTaskIT` · `US-33 AC-1 a member of another team or without HelpRequests.Respond cannot resolve` |
| Non-member, removed member, member of another event, a valid token without `sub` | `404`, same body | `ResolveFieldTaskIT` · `US-33 AC-1 another event's member gets 404 without revealing it` |
| No, expired, wrong-signature, wrong-issuer, wrong-audience, malformed token | `401` | `ResolveFieldTaskIT` · `US-33 AC-1 every bad token gets 401` |
| Malformed event or task ID | `400` | `ResolveFieldTaskIT` · `US-33 AC-1 a malformed event or task ID is rejected` |

## 6. Handoff

_Filled in as the work proceeds._
