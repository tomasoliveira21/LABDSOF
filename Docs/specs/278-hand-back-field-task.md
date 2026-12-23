# #278 · Hand back a field task when its member leaves the team

> **Issue:** [#278](https://github.com/tomasoliveira21/LABDSOF/issues/278) · **Type:** bugfix · **Service:** Reports (owner area: Reports, the AI triage and observability, decision 13 of the [meeting of 15 November 2026](../Meetings/2026-11-15-sprint-a-review-and-sprint-b-planning.md); Sprint C split, decision 1 of the [meeting of 15 December 2026](../Meetings/2026-12-15-sprint-c-planning.md)) · **Spec rules:** [README](README.md)
> **Sources:** decision 4 of the [meeting of 15 December 2026](../Meetings/2026-12-15-sprint-c-planning.md) (option (a)); specs [US-29](US-29-route-help-request.md) D2, D5, D6, [US-31](US-31-field-team-tasks.md) D7, [US-32](US-32-accept-field-task.md) D6, [US-33](US-33-resolve-field-task.md) D1, D6; [API outline](../Technical/api-outline.md) §7.4 (`MembershipChanged`); [domain model](../Technical/domain-model.md) (FieldTaskStatus, HelpRequestStatus); review of PR #265.
> **Base:** `main` at `8b6723d`.

## 1. Source

**Outcome:** a help request whose member leaves the team while the task is `Accepted` no longer gets stuck in `OnTheWay`. Today teammates get `409` on that task (US-33 D1, D6), a route of an `OnTheWay` request is `409` (US-29 D2), and `MembershipChanged` only updates Reports' copy, so the only way out was a close.

**This PR:** when a `MembershipChanged` takes a member out of a team (or out of the event), each task of theirs in that team that is still `Accepted` is `Cancelled` and its request goes back from `OnTheWay` to `Seen`, with no team, in the control room's queue, as `returnToQueue` already does for a deleted team (option (a), decided on 15 December 2026). **Not in it:** routing an `OnTheWay` request (option (b), not chosen); the deletion of an account (US-05, #88), which does the same for every event and can call this use case (US-05 spec D15).

| # | Acceptance criterion | Tests (name starts with `278 AC-1`) |
|---|---|---|
| AC-1 | Given a member with an `Accepted` task, when a `MembershipChanged` takes them out of the task's team or out of the event, then the task is `Cancelled` and the request goes back to `Seen` in the control room's queue, with no team | `LocalCopyServiceTest`, `HandBackFieldTaskIT` (a real `MembershipChanged` through the broker) |

## 2. Quality gates

The gates of [#194](194-reports-postgres-outbox.md) §2 for `backend/reports`, unchanged: `mvn verify` green, JaCoCo ≥ 90 % lines and branches, PIT `DEFAULTS` ≥ 80 % on `domain` and `application`, Testcontainers with the Compose images, the production migrations and the broker set-up, `ContractIT`, the `ci.yml` smoke on a fresh stack, `DocumentationIT` for this spec's tests, the diff guard, an independent review and green CI with SonarQube. No endpoint and no contract change.

## 3. Decisions

| # | Decision | Options weighed and why |
|---|---|---|
| D1 | **Option (a): hand the task back on `MembershipChanged`** (decision 4 of 15 December 2026). When an applied `MembershipChanged` (newer version, not a duplicate) leaves the member `Removed`, or `Active` without the task's team, each of their `Accepted` tasks in that event and team is `Cancelled`, and its request goes `OnTheWay` → `Seen` with `routedTeamId` null, `updatedAt` = now and `version` + 1 | The record: *it needs no one to notice, and it keeps US-29 D2 (no route once a member has accepted)*. Option (b) would leave the request stuck until someone in the control room noticed |
| D2 | **The same code path as a deleted team** (`returnToQueue`, US-29 D6, US-31 D7): the request is locked first, then the task is read again (the route's order, US-29 D5); a task that is no longer `Accepted` (resolved, closed or handed back since it was listed) is left alone, with whatever its request has now. Requests are locked in id order, as a deleted team locks them, so the two never deadlock. **An acceptance waits for a membership change in flight** (found by the independent review): accepting or resolving a task first locks the member's copy for share, then the request, as the change does (the upsert, then the request); without it, an acceptance that read the copy before the change and committed after it would leave the task stuck again. A system change: no history entry, nothing published (US-29 D6) | One rule for every way a team loses a task. Reading the task again under the request's lock keeps a newer acceptance by a teammate, after a route back to the same team, from being cancelled |
| D3 | **Only the tasks of the teams the member left**, in the event of the message (ADR-003 decision 3): a member who stays in a team keeps its task; a member still in team A keeps A's task when leaving team B | The criterion is about the task's team. Per event: a `MembershipChanged` is about one event |
| D4 | **Open tasks are not touched**: an `Open` task belongs to the team, not to a member, so a member leaving changes nothing for it | US-31 D2 (a team's list); only an accepted task is tied to one member (US-32 D2) |
| D5 | **One INFO line per task handed back**, with the task, the team and the event, not the member | The other local-copy changes log the same way; the message's correlation ID is in the listener's log context |

## 4. Features (build order)

| # | Feature | Tests |
|---|---|---|
| F1 | Port `FieldTasks.acceptedBy(eventId, userId)` and its adapter | `HandBackFieldTaskIT` |
| F2 | `LocalCopyService.apply(Membership)` hands the tasks back (D1 to D5), sharing `returnToQueue` with a deleted team | `LocalCopyServiceTest` |
| F2b | `accept` and `resolve` lock the member's copy for share before the request (`LocalCopies.membershipForShare`), found by the independent review | `HandBackFieldTaskIT` |
| F3 | Documentation: the API outline (§7.4 note), `CHANGELOG.md`, this spec | `DocumentationIT` |

## 5. Edge-case matrix

| Case | Expected | Test |
|---|---|---|
| Taken out of the task's team, still in another team | The task in the team left is handed back; the task in the other team, and a teammate's task, stay | `LocalCopyServiceTest` · `278 AC-1 a member taken out of the team hands back their accepted tasks` |
| Removed from the event | Every accepted task of theirs in the event is handed back | `LocalCopyServiceTest` · `278 AC-1 a member removed from the event hands back every accepted task` |
| Still in the team; a duplicate or stale message | Nothing changes | `LocalCopyServiceTest` · `278 AC-1 a duplicate, stale or unchanged membership hands back nothing` |
| The task ended after it was listed, and a teammate accepted the request's new task | The teammate's task and the request stay | `LocalCopyServiceTest` · `278 AC-1 a task that ended after it was listed is left alone` |
| Through the broker: the control room and the participant | The request is `Seen` with no team in the control room's queue; the participant sees `Seen`; the task is `Cancelled`; no history entry for the system | `HandBackFieldTaskIT` · `278 AC-1 a member taken out of the team by MembershipChanged hands the request back to the queue` |
| An acceptance while the member's change is not committed yet | The acceptance waits; once the change commits it is refused (`403`, no `HelpRequests.Respond`) and the task stays `Open` | `HandBackFieldTaskIT` · `278 AC-1 an acceptance waits for a membership change in flight, so it never strands the task` |
| The hand-back, or a deleted team, waits for a request's lock longer than the polls' overlap | `updatedAt` is the time after the wait, so a poll with `updatedSince` still gets the change | `LocalCopyServiceTest` · `278 AC-1 a hand-back is stamped after it has waited for the request's lock` |
| Another event's tasks of the same member | Untouched | `HandBackFieldTaskIT` · `278 AC-1 another event's tasks of the member are untouched` |
| The documentation | The changelog and the API outline have the change; every test named here exists | `DocumentationIT` · `278 AC-1 the changelog and the API outline have the hand-back, and every test its spec names exists` |

## 6. Handoff

- **Test first:** `LocalCopyServiceTest` *leftTeam* and *removed* failed before F2 (nothing was handed back); `HandBackFieldTaskIT` *an acceptance waits for a membership change in flight* failed before F2b (the acceptance answered at once, while the change was still uncommitted). The other new tests check limits of the same code and passed from their first run.
- **G1, G2:** `mvn verify` on `backend/reports`, 22 December 2026: 259 unit and 363 integration tests, none failed or skipped; JaCoCo 98.6 % lines, 96.6 % branches; PIT 380 of 380 killed. Baseline on `main` (`8b6723d`): 255 unit, 359 integration, 98.6 % / 96.6 %, PIT 372 of 372.
- **G3, G4:** no endpoint and no contract changed (`MembershipChanged` keeps its schema); `ContractIT` passes.
- **G5:** the local smoke on a fresh stack was started twice on 22 December 2026 and stopped both times while the stack was starting, because the machine ran out of memory (about 1.4 GB free). The same check steps run in the `ci` job of the pull request, which is the evidence for this gate.
- **G6:** guard against `8b6723d`: no blocking finding, no warning; census 1811 → 1819 test declarations.
- **G8:** an independent review of the whole diff found three points. (1, medium) An acceptance that read the member's copy before a `MembershipChanged` and committed after it left the task stuck again: fixed by F2b, test first. (2, low) The hand-back locked requests in dispatch order and a deleted team in id order, so the two could deadlock when Auth & Users and Events send at once: `acceptedBy` now returns request order (D2). (3, low, kept) If a request were deleted between the listing and the lock, `orElseThrow` would roll the membership change back and the message would go to the dead-letter queue; no code deletes a help request today, so it is left to the first change that deletes one.
- **Review of #316 (22 December 2026):** the hand-back, and a deleted team's return, read the clock before waiting for each request's lock, so a long wait could stamp an `updatedAt` older than the polls' 5 s overlap. The clock is now read after the lock, for both; `LocalCopyServiceTest` *stampedAfterTheLock* failed before the change. `mvn verify` again: 260 unit and 363 integration tests, none failed or skipped; JaCoCo 98.6 % lines, 96.6 % branches; PIT 383 of 383 killed.
- **Merge with `main` (22 December 2026):** US-05 (#322) added the same lock for its own reason: `LocalCopies.membershipForShare` and `Members.accessToWrite`, used by every use case that writes. The acceptance now takes the copy through `accessToWrite`, and the overload of `Members.access` this issue had added is gone; `HandBackFieldTaskIT` still proves the order. `FieldTasks.acceptedBy` has two forms: per event, for this issue, and across events, for the deletion of an account.
