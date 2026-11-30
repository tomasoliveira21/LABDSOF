# US-32 (#79) · Accept a request

> **Issue:** [#79](https://github.com/tomasoliveira21/LABDSOF/issues/79) · **Type:** user story (F7, incident backoffice) · **Service:** Reports (owner area: Reports, the AI triage and observability, decision 13 of the [meeting of 15 November 2026](../Meetings/2026-11-15-sprint-a-review-and-sprint-b-planning.md)) · **Spec rules:** [README](README.md)
> **Sources:** [`features.md`](../Product/features.md) US-32 and §4.2 (`HelpRequests.Respond`); [domain model](../Technical/domain-model.md) (FieldTask: accepted by one member of its team); [API outline](../Technical/api-outline.md) §2 (`409` *a field task already accepted*), §4 (`POST …/field-tasks/{taskId}/accept`: *for Assist, the help request becomes On the way; `409` if another member already accepted it*; member of the task's team) and §4.1 (the status set, decision 6 of 15 November 2026: `Submitted → Seen → OnTheWay → Resolved → Closed`); [`contracts/openapi.yaml`](../../backend/reports/contracts/openapi.yaml) (`acceptFieldTask`, planned US-32); [user workflow W3](../Product/user-workflows.md#w3--control-room-handles-a-help-request); specs [US-24](US-24-follow-help-request.md) (D7: the participant's *On the way*), [US-28](US-28-priority-status-history.md) (status history entries), [US-29](US-29-route-help-request.md) (D2: no re-route once accepted; D6: a deleted team's requests go back to the queue, `OnTheWay` → `Seen`; D7: a close cancels the live task) and [US-31](US-31-field-team-tasks.md) (the team's list, which already carries `Accepted` tasks and `acceptedBy`).
> **Base:** `feature/78-field-team-tasks` (`e00f2ee`), the branch of PR #261 (US-31), approved and not yet merged: this story needs its `FieldTask` read model and `FieldTasks.live`. Stacked as `Docs/specs/README.md` allows; once #261 is merged, the PR's base becomes `main` and `main` is merged in (no rebase).

## 1. Source

**Story:** as a field-team member, I want to accept a request, so that the control room and the participant know someone is on the way. Persona P5.

**This PR:** `POST …/field-tasks/{taskId}/accept`: the task becomes `Accepted` by the caller and its help request `OnTheWay`, recorded as the member's change. **Not in it:** resolving (US-33), the phone page and the participant's message (the web app's owner, decision 13: what the pages need is in §6 for the issue's hand-off).

| # | Acceptance criterion (#79) | Tests (name starts with `US-32 AC-<n>`) |
|---|---|---|
| AC-1 | Given I accept a request, then its status becomes *On the way* and the participant sees "Help is on the way" | `AcceptFieldTaskIT`, `HelpRequestServiceTest`, `HelpRequestTest`, `FieldTaskTest` |
| AC-2 | Given another member of my team already accepted it, then I see that and cannot accept it too | `AcceptFieldTaskIT`, `HelpRequestServiceTest`, `FieldTaskTest` |

AC-1's participant message is the page's text for the `OnTheWay` status their list already returns (US-24 D7); the backend's part is the status, in the participant's next poll.

## 2. Quality gates

The gates of [#194](194-reports-postgres-outbox.md) §2 for `backend/reports`, unchanged: `mvn verify` green, JaCoCo ≥ 90 % lines and branches, PIT `DEFAULTS` ≥ 80 % on `domain` and `application`, Testcontainers with the Compose images, the production migrations and the broker set-up, `ContractIT`, the `ci.yml` smoke on a fresh stack, `DocumentationIT` for this spec's tests, the diff guard, an independent review and green CI with SonarQube. The new endpoint gets the full security matrix of G3 (`AcceptFieldTaskIT`).

## 3. Decisions

D1 and D3 are marked *Proposed, for the owner's review*: the documents leave them open and they change what a client sees; D3's `Submitted → OnTheWay` also extends the state machine of decision 6 of 15 November 2026, so it is *for the team's review* too. The run that built this story was unattended, so the recommended option was taken.

| # | Decision | Options weighed and why |
|---|---|---|
| D1 | **Who may accept.** *Proposed, for the owner's review.* `HelpRequests.Respond` in the event (`403` without it, as the list, US-31 D1), and the task must be of one of the caller's own teams that are not deleted and respond (`EventAccess.respondingTeamIds`). Any other task (unknown, of another event, of another team) is `404`, the same body, and so is an EventAdmin who is not in the task's team. A non-member, a removed member, a member of another event or a valid token without `sub` gets `404`; every bad token `401`; a malformed event or task ID `400` | API outline §4: *member of the task's team*. *`403` for another team's task:* it tells a member of one team that a task ID of another team exists. *An EventAdmin accepts any task:* the list shows them none (US-31 D1), and an acceptance says a member of that team is on the way |
| D2 | **Only an `Open` task is accepted:** it becomes `Accepted`, `acceptedBy` the caller's user ID, `updatedAt` now. A task another member accepted is `409` *Another member already accepted this task* (AC-2); the team's list already shows it `Accepted` with its `acceptedBy` (US-31 D3), so the phone sees who. A task the caller already accepted answers `200` with the task as it is and writes nothing, so a retry after a lost answer is safe. A `Cancelled` or `Resolved` task is `409` *The task is no longer open* | API outline §2 and §4. *`409` for the caller's own retry too:* a phone that lost the answer would show an error for an acceptance that happened |
| D3 | **The help request becomes `OnTheWay`, recorded as the accepting member's change**, in the same transaction, from `Seen` and also from `Submitted` (*Proposed, for the team's review*: decision 6 records only `Seen → OnTheWay`, but routing keeps the status, US-29, so a request routed without an acknowledge is still `Submitted` when a member accepts it): a `status` history entry (`Submitted` or `Seen` → `OnTheWay`) with the member's ID and name (US-28 D5), and `updatedAt` moved, so the control room's list (US-26) and the participant's list (US-24) show `OnTheWay` in their next poll. The control room sees who is on the way in the request's history; **no `acceptedBy` is added to the control room's view.** *Proposed, for the owner's review* | Decision 6 of 15 November 2026: the status set has `OnTheWay`, and accepting is what moves it. *`acceptedBy` on the control room's view:* a change to a contract every control-room client reads, and the readable name needs `UserProfileChanged` (API outline D4), which is not built; the history already carries the ID and the name from the token. *Refuse the accept of a `Submitted` request (`409`):* the responder would be held back by an acknowledge the control room skipped, after it had already routed the request. *Write `Submitted → Seen → OnTheWay`:* a `Seen` the control room never did, attributed to the field member |
| D4 | **Two members accepting at once: exactly one wins.** The request is locked (`SELECT … FOR UPDATE`), the lock every change of a request and its task takes (route, close, a team's deletion: request, then task, US-29 D5), and the task is read again under it, so the second member reads `Accepted` and gets `409`. The task's update also requires `status = 'Open'`, so it can never overwrite another acceptance. An accept racing a re-route, a close or the team's deletion comes out as one of them in order: the later route gets `409` (US-29 D2), the later close cancels the accepted task (US-29 D7), the later deletion sends the request back to the queue as `Seen` and cancels the task (US-29 D6, US-31 D7); the later accept gets `409` | *An optimistic version check on the task only:* the request's status would have to be checked apart, with a window between the two |
| D5 | **One log line per accept** with the task's and request's IDs and the status change, as the control room's status actions (US-30 D6); no description, no name. The correlation-ID filter tags it | DoD: structured logs with a correlation ID for the new behaviour |
| D6 | **A member who leaves the team keeps the task they accepted;** the control room can still close the request, which cancels it (US-29 D7). Not changed here. Once out of the team they no longer list it (US-31 D1), and a retry of their accept gets `404`, as for any task of a team that is not theirs (G8 review) | No criterion asks for it; resolving is only by the member who accepted (US-33), so a reassignment is a decision for that story or later |

## 4. Features (build order)

| # | Feature | Tests |
|---|---|---|
| F1 | Domain: `FieldTask.accept` (D2), `HelpRequest.putOnTheWay` (D3) | `FieldTaskTest`, `HelpRequestTest` |
| F2 | Application: `HelpRequestService.accept` with `FieldTasks.findTask` and `FieldTasks.accept` (D1 to D5) | `HelpRequestServiceTest` |
| F3 | Out adapter: `JdbcFieldTasks.findTask` and `accept` (D2, D4) | `AcceptFieldTaskIT` |
| F4 | In adapter: the endpoint, the contract marked implemented (D1, D2); a smoke check through the gateway | `AcceptFieldTaskIT`, `ContractIT` |
| F5 | Documentation | `DocumentationIT` |

## 5. Edge-case matrix

| Case | Expected | Test |
|---|---|---|
| A member of the task's team accepts its `Open` task | `200`: the task `Accepted`, `acceptedBy` the member, `updatedAt` now; the request `OnTheWay`, one `status` history entry by the member | `FieldTaskTest` · `US-32 AC-1 an open task is accepted by the member`; `HelpRequestServiceTest` · `US-32 AC-1 accepting an open task puts the request on the way`; `AcceptFieldTaskIT` · `US-32 AC-1 accepting a task puts the request on the way for the control room and the participant` |
| The request is `Submitted` (routed without an acknowledge) or `Seen` | `OnTheWay` either way (D3) | `HelpRequestTest` · `US-32 AC-1 a Submitted or Seen request goes on the way, recorded as a status change` |
| The request is not `Submitted` or `Seen` (a task left live by mistake) | `409`, nothing written | `HelpRequestTest` · `US-32 AC-2 only a Submitted or Seen request can go on the way` |
| The control room's and the participant's next poll | The request `OnTheWay` in both; the history names the member | `AcceptFieldTaskIT` · `US-32 AC-1 accepting a task puts the request on the way for the control room and the participant` |
| Another member of my team already accepted it | `409` *Another member already accepted this task*; my list shows it `Accepted` with their ID; nothing written | `FieldTaskTest` · `US-32 AC-2 a task accepted by another member cannot be accepted`; `HelpRequestServiceTest` · `US-32 AC-2 a task another member accepted cannot be accepted`; `AcceptFieldTaskIT` · `US-32 AC-2 a second member gets 409 and sees who accepted` |
| Two members accept at once | Exactly one `200`, the other `409`; one history entry | `AcceptFieldTaskIT` · `US-32 AC-2 two members accepting at once: exactly one wins` |
| I accept a task I already accepted (a retry) | `200` with the same task, nothing written | `FieldTaskTest` · `US-32 AC-1 accepting again is a retry`; `HelpRequestServiceTest` · `US-32 AC-1 a retry of my own accept changes nothing`; `AcceptFieldTaskIT` · `US-32 AC-1 a retry of my own accept answers the same task` |
| The task was cancelled (routed away, closed, team deleted) or resolved | `409` *The task is no longer open* | `FieldTaskTest` · `US-32 AC-2 a cancelled or resolved task cannot be accepted`; `HelpRequestServiceTest` · `US-32 AC-2 a cancelled task cannot be accepted`; `AcceptFieldTaskIT` · `US-32 AC-2 a task routed away or closed cannot be accepted` |
| After the accept: a re-route, a close, the team deleted | Route `409`; close cancels the task; deletion: request back to the queue as `Seen`, task `Cancelled` | `AcceptFieldTaskIT` · `US-32 AC-2 once accepted, a route is refused and a close or the team's deletion ends the task` |
| A member without `HelpRequests.Respond` (a participant, the control room) | `403` | `HelpRequestServiceTest` · `US-32 AC-2 only a member of the task's team may accept`; `AcceptFieldTaskIT` · `US-32 AC-2 a member of another team or without HelpRequests.Respond cannot accept` |
| A member of another responding team; an EventAdmin not in the task's team; an unknown task ID; a task of another event | `404`, same body | `HelpRequestServiceTest` · `US-32 AC-2 only a member of the task's team may accept`; `AcceptFieldTaskIT` · `US-32 AC-2 a member of another team or without HelpRequests.Respond cannot accept` |
| Non-member, removed member, member of another event, a valid token without `sub` | `404`, same body | `AcceptFieldTaskIT` · `US-32 AC-2 another event's member gets 404 without revealing it` |
| No, expired, wrong-signature, wrong-issuer, wrong-audience, malformed token | `401` | `AcceptFieldTaskIT` · `US-32 AC-2 every bad token gets 401` |
| Malformed event or task ID | `400` | `AcceptFieldTaskIT` · `US-32 AC-2 a malformed event or task ID is rejected` |

## 6. Handoff

_Filled as the work goes on._
