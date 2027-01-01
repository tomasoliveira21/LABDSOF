# US-53 (#111) · Fix a report and mark it resolved

> **Issue:** [#111](https://github.com/tomasoliveira21/LABDSOF/issues/111) · **Type:** user story (F13, report confirmation) · **Service:** Reports (owner area: Reports, the AI triage and observability, decision 13 of the [meeting of 15 November 2026](../Meetings/2026-11-15-sprint-a-review-and-sprint-b-planning.md); Sprint C split, decision 1 of the [meeting of 15 December 2026](../Meetings/2026-12-15-sprint-c-planning.md)) · **Spec rules:** [README](README.md)
> **Sources:** [`features.md`](../Product/features.md) US-53, §4.2 and §6.2 item 7 (*it leaves the map and still counts for badges*); [domain model](../Technical/domain-model.md#reportstatus) (`Confirmed → Resolved`; a *Fix* task is `Accepted → Resolved`); [API outline](../Technical/api-outline.md) §4 (`dispatch` with `purpose: Fix`, `resolve`); decision 6 of the [meeting of 15 December 2026](../Meetings/2026-12-15-sprint-c-planning.md) (no one is shown the reporter); specs [US-33](US-33-resolve-field-task.md), [US-49](US-49-confirmed-reports-on-the-map.md), [US-51](US-51-unconfirm-a-report.md) and [US-52](US-52-check-a-report-on-site.md).
> **Base:** `feature/110-check-on-site` (#340) at `77e3e70`, which this story extends.

## 1. Source

**Story:** as a field-team member (`Reports.Respond`), I want to fix the problem of a confirmed report and mark it resolved, so that it leaves the map. Persona P5 (responder).

**This PR:** `purpose: Fix` in `POST …/reports/{reportId}/dispatch`; the *Fix* tasks in `GET …/field-tasks` and in `accept`; `POST …/field-tasks/{taskId}/resolve` for them; the state of the fix in the reviewers' reports list. **Not in it:** the pages (the web app's owner: what they need is on the issue).

| # | Acceptance criterion (#111) | Tests (name starts with the criterion) |
|---|---|---|
| AC-1 | Given a confirmed report was sent to my team to fix, when I mark it resolved, then it leaves the map and still counts for the reporter's badges | `ReportTaskTest`, `CommunityReportTest`, `ReportServiceTest`, `ReportTaskServiceTest`, `ReportFixIT`. *Leaves the map:* it is not in the participants' next poll of `GET …/reports`. *Still counts:* Badges takes the credit away only on `ReportUnconfirmed`, and a resolve publishes nothing |

## 2. Quality gates

The gates of [US-52](US-52-check-a-report-on-site.md) §2, unchanged. No new endpoint: the security matrix covers the new purpose of `dispatch` and the new tasks of `accept` and `resolve` (`ReportFixIT`).

## 3. Decisions

*Proposed* marks what no document settles: it is built as written here and waits for the team's review.

| # | Decision | Options weighed and why |
|---|---|---|
| D1 | **`dispatch` with `purpose: Fix`** has the access, the `422` for the team, the locks and the *sent again* rules of a check (US-52 D2 to D4, D10). Only a `Confirmed` report before its `expiresAt`: a pending one is `409` *The report is not confirmed*. The report stays `Confirmed` | API outline §4; one rule for both purposes |
| D2 | **`resolve` serves *Fix* tasks**, for the member who accepted one: the task and its report become `Resolved` together, and the report's history has the member, as any decision (US-50 D9). `409` *Accept the task first*, *Another member accepted this task* or *The task is no longer open*; the caller's own resolve again is `200` and changes nothing | US-33 D1 to D4, the same endpoint for both kinds of task |
| D3 | **Nothing is published.** Badges keeps the credit of `ReportConfirmed`, and a `Resolved` report can no longer be unconfirmed (US-51 D3) | `features.md` §6.2 item 7. *A `ReportResolved` event:* no consumer |
| D4 | **A live fix ends (`Cancelled`)** when its report is unconfirmed or anonymised, and in the cases of US-52 D9 that start at the team, the member or the account. When the report expires, an `Open` fix ends too, but **an `Accepted` one goes on**: it stays in the team's list, with its point, and its member can still resolve it (`Expired → Resolved`, a new transition of the domain model) | Agreed on 31 December 2026 by the owner of Reports, as the review of the pull request recommends. Five of the seven types last 20 to 60 minutes, so a repair often ends after the expiry, and the work was lost with a `409`. The report is off the map already and its credit does not change (D3). *End it at the expiry*, the first version of this decision: it lost that work. *Keep an `Open` fix too:* no one is on the way, and no one sees the problem any more |
| D5 | **The reviewers read the state of the fix as `fix` on the report**, `{ taskId, teamId, status, dispatchedAt, updatedAt }`, the last one sent, beside `check`, and only for who reviews the type | *Proposed*, as US-52 D8. *One field for both:* sending the fix would hide the answer of the check |
| D6 | **`resolve` needs `HelpRequests.Respond` or `Reports.Respond`** (`403` with neither), as the list and `accept`; a task that is not of a caller's team with the permission of its purpose is `404`, and so are a *Verify* task resolved and a *Fix* task answered | US-52 D6. *The permission of the task's kind:* a `403` for one kind and a `404` for the other would tell who guesses an ID that the task exists. It changes one answer of US-33: a member with only `Reports.Respond` gets `404`, not `403`, for a help request's task |
| D7 | **A member cannot fix the report they made:** `409` *You made this report: another member must fix it* | *Proposed*, from the independent review, as US-52 D13. A `Resolved` report can no longer be unconfirmed (D3), so the reporter could make the credit of a false report permanent. *Let a `Resolved` report be unconfirmed:* the domain model has no such transition, and another member has seen the problem |
| D8 | **No migration:** `V14` already allows a *Fix* task of a report, one live task per report whatever its purpose | US-52 D12 |
| D9 | **A code sent as a number is `400`**, in every body of the service (`fail-on-numbers-for-enums`) | Found by this story's tests: `"purpose": 1` was read as `Fix`, and `"type": 0` as `QueueAtEntrance`, against the contract |
| D10 | **The answer of a resolve, and of a check's `answer`, has no `location`** (`null`), the first time and in a retry | From the independent review; the check's `answer` from the review of the pull request (31 December 2026), as it still returned the point since US-52. The team reads the point only while its check or fix is live ([assessment](../Technical/security-and-privacy-assessment.md) §6), and a retry had no end. It also gives one answer once the reporter deletes the account, when the point is gone |

## 4. Features (build order)

| # | Feature | Tests |
|---|---|---|
| F1 | Domain: `ReportTask.Purpose`, `ReportTask.resolve`, `CommunityReport.requireFixableAt` and `resolve` | `ReportTaskTest`, `CommunityReportTest` |
| F2 | Application: `ReportService.dispatch` with its purpose, `ReportTaskService.resolve`, the ends of D4 | `ReportServiceTest`, `ReportTaskServiceTest`, `AccountDeletionServiceTest` |
| F3 | Adapters: `JdbcReportTasks`, `ReportController`, `HelpRequestController`, `openapi.yaml` | `ReportFixIT`, `ContractIT` |
| F4 | Documentation and smoke | `DocumentationIT`, `infra/tests/reports_smoke.py` |

## 5. Edge-case matrix

| Case | Expected | Test |
|---|---|---|
| A report in each status, 1 ms before and at `expiresAt`, and one without expiry | Only `Confirmed` before its expiry is sent to be fixed | `CommunityReportTest` · `US-53 AC-1 only a confirmed report before its expiry can be fixed` |
| An expired report resolved; again; an anonymised, a pending, a rejected and an unconfirmed one | `Resolved`; unchanged; `409` | `CommunityReportTest` · `US-53 AC-1 an expired report is resolved while it has its content` |
| Resolve an accepted fix; again; by another member; an open or a cancelled one | `Resolved`; unchanged; `409` | `ReportTaskTest` · `US-53 AC-1 a fix is resolved once, by the member who accepted it` |
| The report is unconfirmed when a fix is accepted or resolved, or past its expiry when it is accepted | `409` with the report's message | `ReportTaskTest` · `US-53 AC-1 a fix of a report no longer on the map takes no accept and no resolve` |
| The report expires, before and after the job, once the fix is accepted: the accept repeated, the resolve, another member's | Unchanged; `Resolved`; `409` | `ReportTaskTest` · `US-53 AC-1 a fix accepted before the report expired is still resolved` |
| The responder is the reporter | `409` | `ReportTaskTest` · `US-53 AC-1 a member cannot fix the report they made` |
| Send a confirmed report, a pending one; an ineligible team | One `Open` fix, the report unchanged, nothing published; `409`; `422` | `ReportServiceTest` · `US-53 AC-1 a reviewer sends a confirmed report to a team to be fixed` |
| Sent again: same team, another team, once accepted | Unchanged; moved; `409` | `ReportServiceTest` · `US-53 AC-1 a report sent again to be fixed keeps or moves its fix` |
| Unconfirm with a live fix; expiry with an `Open` and with an `Accepted` one | Cancelled; cancelled, kept | `ReportServiceTest` · `US-53 AC-1 an unconfirm ends a live fix, an expiry only one not accepted` |
| Who reads the fix, with the check before it | The reviewers of the type, both | `ReportServiceTest` · `US-53 AC-1 the reviewers read the fix beside the answer of the check` |
| The resolve; its retry; another team's; a member with only `HelpRequests.Respond`, with neither | Task and report `Resolved`, one change by the member; nothing; `404`; `404`; `403` | `ReportTaskServiceTest` · `US-53 AC-1 the member who accepted the fix resolves the report` |
| A check resolved, a fix answered | `404` | `ReportTaskServiceTest` · `US-53 AC-1 a check is not resolved and a fix is not answered` |
| The reporter's account is deleted with a live fix | The fix is cancelled | `AccountDeletionServiceTest` · `US-53 AC-1 a deleted reporter's report ends its fix` |
| The whole path over HTTP | On the phone with its type and point; off everyone's map; the reporter and the reviewers read `Resolved`; only `ReportConfirmed` in the outbox | `ReportFixIT` · `US-53 AC-1 the resolved report leaves the map and keeps its badge credit` |
| A check answered, and answered again the same | The same answer, without the point | `ReportCheckIT` · `US-52 AC-2 a check is answered once, by who accepted it` |
| Resolved, then unconfirmed or sent again; the resolve repeated, also once the reporter's account is deleted | `409`; the same answer, without the point | the same test |
| Two members resolving at once; an unconfirm and a resolve at once | One `200` and one `409`; exactly one of the two wins | `ReportFixIT` · `US-53 AC-1 a resolve and an unconfirm at once: one wins` |
| The same over HTTP: the report expires with an accepted fix; then its reporter's account is deleted | Off the map, still on the team's phones, resolved with `Expired → Resolved` in the history and nothing more published; an unresolved fix is cancelled | `ReportFixIT` · `US-53 AC-1 a fix accepted in time is resolved after the report expired` |
| An expired report with an accepted fix is unconfirmed | The fix is cancelled | `ReportFixIT` · `US-53 AC-1 an expired report whose fix is accepted can still be unconfirmed` |
| The report expires with an `Open` fix, is unconfirmed; the team is deleted, the member leaves or their account is deleted | Off the phones, `Cancelled`; it can be sent again while `Confirmed` | `ReportFixIT` · `US-53 AC-1 a fix that can no longer be done leaves the phones` |
| No, expired, wrong-signature, wrong-issuer, wrong-audience, malformed token | `401` | `ReportFixIT` · `US-53 AC-1 every bad token gets 401` |
| Neither permission; another type, team or event; non-member; a check resolved, a fix answered | `403`; `404` with one body | `ReportFixIT` · `US-53 AC-1 who cannot send, accept or resolve gets 403 or 404` |
| `purpose` missing, unknown, in another case, a number; a report type as a number | `400` | `ReportFixIT` · `US-53 AC-1 a malformed purpose or ID is rejected` |
| What the service answers and logs | Neither the reporter, the reviewer nor, to the reviewer, the responder | `ReportFixIT` · `US-53 AC-1 no answer or log line names the people of a fix` |
| The documentation | The changelog and the API outline have the story; every test named here exists | `DocumentationIT` · `US-53 AC-1 the changelog and the API outline have the story, and every test its spec names exists` |

## 6. Handoff

- Baseline: the CI of #340 at `77e3e70`, all jobs green (29 December 2026).
- Built in the order of §4. The tests of F1 to F3 were written with the code, not seen to fail first, except the one of D9, which found the defect; those of the review's findings were seen to fail on the old code.
- **G1**, **G2** 326 unit and 459 integration tests, JaCoCo 99.0 % lines and 97.6 % branches (≥ 90 %), PIT 542 of 542 mutations killed (≥ 80 %). Run in three parallel parts, with their coverage merged before JaCoCo's check.
- **G3** `ReportFixIT`, on `dispatch`, `accept` and `resolve`. **G4** `openapi.yaml`: `purpose: Fix`, `ReportFix`.
- **G5** smoke on a fresh stack with all images built: the 20 steps of the `ci` job pass.
- **G6** guard: no blocking finding, census 2542 → 2561. Two warnings: `@SuppressWarnings("java:S115")` on `ReportTask.Purpose`, whose constants are the contract values, as in `ReportTask.Status`; and `frontend/src/operations/types.ts`, one more value in a type.
- **G8** independent review: three findings, all fixed. A reporter could fix their own report and so make its credit permanent (D7); a repeated resolve answered a `null` point, against the contract, once the reporter's account was deleted, and gave the point to the team with no end (D10).
- **G9** the CI of the pull request and SonarQube Cloud, after the rebase on `main` with #339, #340 and #343.
- The same pull request carries the fixes of the first k6 trials (#282), recorded in [US-02](US-02-logout.md#first-k6-trials-282-29-december-2026). A second independent review covered them and the rebase: no blocking finding, two small ones fixed.
- **31 December 2026, review of the pull request:** D4 changed, so a fix accepted in time is not lost when the report expires; D10 extended to the check's answer.
- An accepted fix that its member forgets stays in the team's list after the expiry, with its point, until it is resolved, the report is unconfirmed or the event's data is deleted.
- **Open, for the team's review:** the *Proposed* D5 and D7.
- Not done, and not claimed: the pages; no page can send or resolve a fix yet.
