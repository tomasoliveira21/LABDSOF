# US-52 (#110) · Send a report to be checked on site

> **Issue:** [#110](https://github.com/tomasoliveira21/LABDSOF/issues/110) · **Type:** user story (F13, report confirmation) · **Service:** Reports (owner area: Reports, the AI triage and observability, decision 13 of the [meeting of 15 November 2026](../Meetings/2026-11-15-sprint-a-review-and-sprint-b-planning.md); Sprint C split, decision 1 of the [meeting of 15 December 2026](../Meetings/2026-12-15-sprint-c-planning.md)) · **Spec rules:** [README](README.md)
> **Sources:** [`features.md`](../Product/features.md) US-52, §4.2 and §6.2 item 2 (*if it cannot be checked from the control room, they send it to a team with `Reports.Respond`*); [domain model](../Technical/domain-model.md#fieldtaskstatus) (`Verify`, `Accepted → Answered`; a report stays `Pending` through its check); [API outline](../Technical/api-outline.md) §4 (`dispatch`, `field-tasks`, `answer`) and its decision D11 (a field task, not a separate resource); [security and privacy assessment](../Technical/security-and-privacy-assessment.md) §6 (who sees a community report), AC-10, M-7, M-8; decision 6 of the [meeting of 15 December 2026](../Meetings/2026-12-15-sprint-c-planning.md) (no one is shown the reporter); specs [US-29](US-29-route-help-request.md), [US-31](US-31-field-team-tasks.md), [US-32](US-32-accept-field-task.md), [US-50](US-50-confirm-or-reject-report.md) and [#278](278-hand-back-field-task.md).
> **Base:** `main` at `a382dc4`.

## 1. Source

**Story:** as a reviewer, I want to send a report to a field team to check it on site, so that reports I cannot check from the control room still get an answer. Personas P2 (operator) and P5 (responder).

**This PR:** `POST …/reports/{reportId}/dispatch` with `purpose: Verify`; the *Verify* tasks in `GET …/field-tasks` and `POST …/field-tasks/{taskId}/accept`; `POST …/field-tasks/{taskId}/answer`; the check and its answer in the reviewers' reports list. **Not in it:** `purpose: Fix` and the resolve of a report (US-53); the pages (the web app's owner: what they need is on the issue).

| # | Acceptance criterion (#110) | Tests (name starts with the criterion) |
|---|---|---|
| AC-1 | Given a pending report, when I send it to a team with `Reports.Respond`, then its members get it on their phone with its point on the map | `ReportTaskTest`, `CommunityReportTest`, `EventAccessTest`, `ReportServiceTest`, `ReportTaskServiceTest`, `ReportCheckIT`. *On their phone:* in the next answer of `GET …/field-tasks`, which the phone polls every 2 s |
| AC-2 | Given a member answers "true" or "not true", then the answer comes back to me, and I confirm or reject the report | `ReportTaskTest`, `ReportServiceTest`, `ReportTaskServiceTest`, `ReportCheckIT`. *Comes back to me:* in the reviewers' next poll of `GET …/reports` |

## 2. Quality gates

The gates of [#194](194-reports-postgres-outbox.md) §2 for `backend/reports`, unchanged: `mvn verify` green, JaCoCo ≥ 90 % lines and branches, PIT `DEFAULTS` ≥ 80 % on `domain` and `application`, Testcontainers with the Compose images, the production migrations and the broker set-up, `ContractIT`, the `ci.yml` smoke on a fresh stack, `DocumentationIT`, the diff guard, an independent review and green CI with SonarQube. Both new endpoints get the full security matrix (`ReportCheckIT`).

## 3. Decisions

*Proposed* marks what no document settles: it is built as written here and waits for the team's review.

| # | Decision | Options weighed and why |
|---|---|---|
| D1 | **`dispatch` takes `{ teamId, purpose }`, and `purpose` is only `Verify`** for now; `Fix` is `400` until US-53. It answers `200` with the report, still `Pending` | API outline §4; as the route of a help request (US-29) |
| D2 | **Who may send:** the rule of confirm (US-50 D2): a reviewer of the report's type and the EventAdmin; `403` for who reviews no type, `404` for a report of another type or event and for a non-member. **Only a `Pending` report before its `expiresAt`**, else `409` with the messages of US-50 D3 | One rule for every decision on a report |
| D3 | **The team** must be of the event, not deleted, with `Reports.Respond`; any other is one `422`, which says nothing about other events' teams. A report that cannot be checked is answered first, with its `409`, whatever the team | US-29 D1 |
| D4 | **One live check per report** (a partial unique index). Sent again to the same team while live: `200`, nothing changes, so a retry is safe. To another team: an `Open` check is cancelled and a new one made; an `Accepted` one is `409`, as someone is on the way. After an answer or a cancelled check it can be sent again | *Proposed.* US-29 D2 and D4, the same rules as a routed help request |
| D5 | **The task's target** is `{ kind: "CommunityReport", id, type, location }`: no reporter, no reviewer | Decision 6 of 15 December 2026; M-8 |
| D6 | **One list and one accept for every field task.** Both need `HelpRequests.Respond` **or** `Reports.Respond` in the event (`403` with neither), and each task is of one of the caller's own teams that holds the permission of its purpose; any other is `404`. Accepting a check does not change the report | API outline §4 (*Requires*) and its D11. *Two lists:* two polls on the same phone screen |
| D7 | **`answer` takes `{ found }`**, from the member who accepted the check: `Accepted → Answered`. `409` *Accept the task first*, *Another member accepted this task* or *The task is no longer open*. The same answer again is `200` and changes nothing; another value is `409` *You already answered this task* | Domain model. *Change an answer:* the reviewer may have decided on it already; they can send the report again |
| D8 | **The answer reaches the reviewer as `check` on the report** in `GET …/reports` and in the answers of the report's actions: `{ taskId, teamId, status, found, dispatchedAt, updatedAt }`, the last check sent. Only for who reviews the type; every other caller, the reporter included, gets the report without the field, and so does a report never sent | *Proposed.* A pending report is in every poll of its reviewers, so no new endpoint, event or `updatedSince` rule is needed. *A null field for everyone:* it would tell the page of a participant that the field exists. *Name who answered:* nothing asks for it (M-7); `accepted_by` keeps it |
| D9 | **A check ends (`Cancelled`) when it can no longer be useful:** its report is confirmed or rejected, expires, or is anonymised; its team is deleted or loses `Reports.Respond`; the member who accepted it leaves the team, or their account is disabled or deleted. An `Answered` check stays. The report stays `Pending`, so the reviewer sees the check `Cancelled` and can send it again | *Proposed.* The rules of a help request's task: US-29 D6, D7, #278, US-05 D14. No live task is left on a phone that cannot end it, and the team stops reading the point |
| D10 | **Locks:** the caller's membership, the team (dispatch only), the report, then its task. An accept or answer reads the account's status again once it holds the membership, so one that waited for a disable is `403`. The changes of D9 that start at a team, a member or an account update the tasks in one statement without the report's lock; an accept or answer writes only over the status it read, and otherwise is `409` *The task is no longer open*. Every transaction locks a report before its task, and one that ends several checks locks them by id, so none wait for each other | US-29 D5, #278. *Lock every report of a deleted team:* more locks for the same result |
| D11 | **Record (AC-10):** the task keeps who sent it (`dispatched_by`), who accepted and answered it (`accepted_by`), the answer and the times; one `INFO` line per step with the task, the report and the answer, and no person | Only the opaque `sub`, kept after an account's deletion as `accepted_by` is (US-05 D10) |
| D12 | **Storage:** `field_task` (V14) gains `report_id`, `found` and `dispatched_by`; `help_request_id` becomes nullable; checks keep exactly one target, `Assist` for a request only, and an answer only in an `Answered` task | Domain model (*targets exactly one HelpRequest or CommunityReport*) |
| D13 | **A member cannot accept the check of a report they made:** `409` *You made this report: another member must check it* | *Proposed*, from the independent review. The reviewer never sees the reporter (D5), so could not tell that the "true" came from who gains the badge credit; US-50 D11 stops the same for a reviewer. *Tell the reviewer:* it would name the reporter |
| D14 | **The web app's field-team page lists only the *Assist* tasks** until it can answer a check | The page would show a check as a request with deleted content, tell the member that a participant sees them coming, and offer only *resolve*, which is `404`. The page of the checks is the web app owner's (on the issue) |

## 4. Features (build order)

| # | Feature | Tests |
|---|---|---|
| F1 | Domain: `ReportTask`, `CommunityReport.requireCheckable`, `EventAccess.checkingTeamIds` (D2, D6, D7) | `ReportTaskTest`, `CommunityReportTest`, `EventAccessTest` |
| F2 | Application: port `ReportTasks`; `ReportService.dispatch` and the check of each report; `ReportTaskService` (list, accept, answer); the ends of D9 in `ReportService`, `LocalCopyService` and `AccountDeletionService` | `ReportServiceTest`, `ReportTaskServiceTest`, `LocalCopyServiceTest`, `AccountDeletionServiceTest` |
| F3 | Adapters: `V14__report_field_task.sql`, `JdbcReportTasks`, `ReportController`, `HelpRequestController` (the field-task endpoints), `openapi.yaml` | `ReportCheckIT`, `ContractIT` |
| F4 | Documentation and smoke | `DocumentationIT`, `infra/tests/reports_smoke.py` |

## 5. Edge-case matrix

| Case | Expected | Test |
|---|---|---|
| Accept an open check; again by the same member; by another; a cancelled or answered one | Accepted; unchanged; `409`; `409` | `ReportTaskTest` · `US-52 AC-1 an open check is accepted by one member, whose retry changes nothing` |
| Answer true, not true; the same again; another value | `Answered` with the value; unchanged; `409` | `ReportTaskTest` · `US-52 AC-2 the member who accepted the check answers true or not true, once` |
| Answer an open or cancelled check, or another member's | `409` | `ReportTaskTest` · `US-52 AC-2 only an accepted check of that member is answered` |
| The report is decided or past its expiry when a check is accepted or answered | `409` with the report's message | `ReportTaskTest` · `US-52 AC-2 a check of a report already decided or expired takes no accept and no answer` |
| Send a report in each status, 1 ms before and at `expiresAt`, and one without expiry | Only `Pending` before its expiry | `CommunityReportTest` · `US-52 AC-1 only a pending report before its expiry can be checked` |
| Teams without `Reports.Respond`, deleted; an EventAdmin in no team | Not their tasks | `EventAccessTest` · `US-52 AC-1 a member's checking teams have Reports.Respond and are not deleted` |
| A report sent by a reviewer | One `Open` check with who sent it; the report unchanged, nothing published | `ReportServiceTest` · `US-52 AC-1 a reviewer sends a pending report to a team that can check it` |
| Unknown, other event's, deleted or non-checking team | `422`, nothing saved | `ReportServiceTest` · `US-52 AC-1 a team that cannot check a report is refused`; `ReportCheckIT` · `US-52 AC-1 a team that cannot check the report gets 422 and nothing is saved` |
| Sent again: same team, another team, once accepted, after the answer | Unchanged; moved; `409`; a new check | `ReportServiceTest` · `US-52 AC-1 a report sent again keeps, moves or renews its check` |
| Who reads the check | The reviewers of the type and the EventAdmin; not the reporter, the participants or a reviewer of other types | `ReportServiceTest` · `US-52 AC-2 only the reviewers of the type read the check` |
| Confirm, reject or expiry with a live check, and with an answered one | Cancelled; kept | `ReportServiceTest` · `US-52 AC-2 a decision or an expiry ends a live check and keeps an answer` |
| List and accept by a member of the team, of another team, with neither permission | The check; `404`; `403` | `ReportTaskServiceTest` · `US-52 AC-1 a check is listed and accepted only by a member of its team` |
| The answer; its retry; a member without `Reports.Respond`; another team's | Saved once; not saved again; `403`; `404` | `ReportTaskServiceTest` · `US-52 AC-2 the answer is saved once for the member who accepted` |
| The check is cancelled between the read and the write | `409`, never a `500` | `ReportTaskServiceTest` · `US-52 AC-2 a check cancelled meanwhile is a conflict` |
| A team deleted, one that loses the permission, one that keeps it | Live checks cancelled; cancelled; kept | `LocalCopyServiceTest` · `US-52 AC-1 a team that can no longer check loses its live checks` |
| The member leaves the team or the event; stays in it | The check they accepted is cancelled; kept | `LocalCopyServiceTest` · `US-52 AC-1 a member who leaves the team hands back the check they accepted` |
| The responder is the reporter | `409` | `ReportTaskTest` · `US-52 AC-2 a member cannot check the report they made` |
| The account of the responder is disabled | The check is cancelled | `LocalCopyServiceTest` · `US-52 AC-1 a disabled account hands back the checks it accepted` |
| The account is disabled while its accept waits for the membership's lock | `403`; the check stays open for the rest of the team | `ReportCheckIT` · `US-52 AC-1 an accept that waits for the disable of its account is refused`; `ReportTaskServiceTest` · `US-52 AC-1 an account disabled after the filter let it in accepts and answers nothing` |
| An account is deleted while a decision holds its report | Neither blocks the other | `ReportCheckIT` · `US-52 AC-1 a deleted account and a decision on its report do not block each other` |
| The account of the responder or of the reporter is deleted | The check is cancelled | `AccountDeletionServiceTest` · `US-52 AC-1 a deleted account ends the checks it accepted and those of its reports` |
| The whole path over HTTP, true and not true | On the phone with its type and point; the answer in the reviewer's next poll; confirmed, rejected | `ReportCheckIT` · `US-52 AC-1 the team gets the report on its phone with its type and point, never the reporter`, `US-52 AC-2 the answer reaches the reviewer, who confirms or rejects the report` |
| A member with both permissions | Requests and checks in one list, oldest dispatch first; each accepted with its own rule | `ReportCheckIT` · `US-52 AC-1 a member with both permissions gets requests and checks in one list` |
| Two reviewers sending at once; two members accepting at once | One live check; one `200` and one `409` | `ReportCheckIT` · `US-52 AC-1 two reviewers sending at once leave one live check`, `US-52 AC-1 two members accepting at once: one gets the check` |
| The report is decided or expires, the team is deleted, a member leaves, an account is deleted | The check leaves the phones, `Cancelled` | `ReportCheckIT` · `US-52 AC-1 a check that can no longer be useful leaves the phones` · `US-52 AC-1 a check nobody can answer any more can be sent again` |
| The same answer again, the other one, another member's, or one after the decision | The same task; `409` for the rest | `ReportCheckIT` · `US-52 AC-2 a check is answered once, by who accepted it` |
| No, expired, wrong-signature, wrong-issuer, wrong-audience, malformed token | `401` | `ReportCheckIT` · `US-52 AC-1 every bad token gets 401` |
| No permission; a reviewer of other types; non-member, another event's member or report or task; an Assist task answered, a check resolved | `403`; `404` with one body | `ReportCheckIT` · `US-52 AC-1 who cannot send, accept or answer gets 403 or 404` |
| Malformed IDs; missing, unknown or wrong fields; `purpose: Fix` | `400` | `ReportCheckIT` · `US-52 AC-1 a malformed ID or body is rejected` |
| What the service answers and logs | Neither the reporter, the reviewer nor, to the reviewer, the responder | `ReportCheckIT` · `US-52 AC-2 no answer or log line names the people of a check` |
| Rows without exactly one target, an `Assist` for a report, an answer without its value | Refused by the table | `ReportCheckIT` · `US-52 AC-1 the table refuses a task without one target or an answer without its value` |
| The documentation | The changelog and the API outline have the story; every test named here exists | `DocumentationIT` · `US-52 AC-1 the changelog and the API outline have the story, and every test its spec names exists` |

## 6. Handoff

- Baseline on `main` at `a382dc4`, 28 December 2026: `mvn -B -ntp -f backend/reports/pom.xml verify` ran 295 unit and 434 integration tests, JaCoCo 98.8 % lines and 97.5 % branches, PIT 442 of 442 mutations killed.
- Built in the order of §4. The tests of F1 to F3 were written with the code, not seen to fail first; those of the review's findings were seen to fail for the expected reason before the fix.
- **G1**, **G2** 314 unit and 450 integration tests, JaCoCo 98.9 % lines and 97.6 % branches (≥ 90 %), PIT 517 of 517 mutations killed (≥ 80 %). Run in three parallel parts (unit tests with PIT, and two halves of the integration tests), with the coverage of the three merged before JaCoCo's check. Run again in full after the fixes of G9.
- **G3** `ReportCheckIT`, on `dispatch`, `accept` and `answer`.
- **G4** `openapi.yaml`: `dispatchReport`, `answerFieldTask`, `HelpRequestTarget`, `ReportTarget` and `ReportCheck`.
- **G5** smoke on a fresh stack with all images built: 19 of the 20 steps of the `ci` job pass, with the four new checks through the gateway. The last one, the observability profile, which this change does not touch, was stopped because the machine ran out of memory: the CI run is its check.
- **G6** guard: no blocking finding. Two warnings: `@SuppressWarnings("java:S115")` on `ReportTask.Status`, whose constants are the contract values, as in `FieldTask.Status`; and two web app files, for D14. Census 2474 → 2509.
- **G8** independent review: five findings, all fixed. The field-team page showed a check as a deleted request (D14); an account deletion locked tasks before reports, and two bulk cancels had no common order, so both could deadlock (D10); a member could check their own report (D13); a disabled account kept its check, so the report could not be sent to anyone else (D9). The bulk order by id has no test of its own.
- **G9** the first SonarQube analysis failed the gate on S2077 (the SQL of the cancels was put together at run time) and listed eight other issues. All fixed in the code, with no new suppression: the statements are compile-time constants, and two long integration tests became four, with their assertions kept.
- **Pull request review:** an accept that waited behind a disable was still saved for the disabled account. Reproduced by `ReportCheckIT` (`200` instead of `403`) before the fix (D10).
- **CI, changed in this pull request at the request of the Reports owner:** the `CI` job was cancelled twice at its 20-minute limit, with no test failing, as had also happened on `main`. Its modules now run in a job each, beside the job of the stack ([ADR-010](../Technical/adr/0010-cicd-strategy.md) point 11). Every check stays; the test of `ComposeConfigIT` that read the old loop now reads the matrix.
- Two existing tests, `AcceptFieldTaskIT` and `ResolveFieldTaskIT`, inserted a *Verify* task of a help request, which V14 refuses: they insert one of a report, with the same assertions.
- **Open, for the team's review:** the *Proposed* D4, D8, D9 and D13. A help request accepted by an account that is then disabled still stays *on the way*: outside this story.
- Not done, and not claimed: `purpose: Fix` (US-53) and the pages; no page can send or answer a check yet.
