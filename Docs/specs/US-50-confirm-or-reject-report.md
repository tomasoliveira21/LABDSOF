# US-50 (#108) · Confirm or reject a report

> **Issue:** [#108](https://github.com/tomasoliveira21/LABDSOF/issues/108) · **Type:** user story (F13, report confirmation) · **Service:** Reports (owner area: Reports, the AI triage and observability, decision 13 of the [meeting of 15 November 2026](../Meetings/2026-11-15-sprint-a-review-and-sprint-b-planning.md); Sprint C split, decision 1 of the [meeting of 15 December 2026](../Meetings/2026-12-15-sprint-c-planning.md)) · **Spec rules:** [README](README.md)
> **Sources:** [`features.md`](../Product/features.md) US-50, §4.2 (`Reports.Review` *for chosen report types*), §6.2 (*Only a member with `Reports.Review` for its type (or an EventAdmin) confirms or rejects it*; *a confirmed report counts for the reporter's badges*) and §6.4 (misuse); [domain model](../Technical/domain-model.md) ([ReportStatus](../Technical/domain-model.md#reportstatus), `AuditEntry`); [API outline](../Technical/api-outline.md) §1.3 (actions), §1.7 (errors), §4 *Community reports* (`confirm`, `reject`), §7.1 to §7.5 (envelope, `ReportConfirmed`, `badges.reports-events`); [security and privacy assessment](../Technical/security-and-privacy-assessment.md) AC-3, AC-10, M-7, M-8, T6, T7, T19; the [meeting of 15 December 2026](../Meetings/2026-12-15-sprint-c-planning.md), decisions 2 (expiry), 6 (no one is shown the reporter) and 7 (confirm and reject are on the backoffice page *Reports*); specs [US-47](US-47-report-a-problem.md) D3 to D5 and D8, [US-32](US-32-accept-field-task.md) D1, D3 and D4 (the access rule, the repeat and the lock of an action).
> **Base:** `main` (`fb4590b`), which has US-47 (#293).

## 1. Source

**Story:** as a reviewer (`Reports.Review`), I want to confirm or reject a report, so that only true information is shown and rewarded. Persona P2.

**This PR:** `POST /api/v1/events/{eventId}/reports/{reportId}/confirm` and `…/reject`; the event `ReportConfirmed` (`report.confirmed`) with its JSON Schema; the record of who decided and when. **Not in it:** the confirmed reports on the participants' map and the `Expired` transition (US-49), unconfirm (US-51), sending a report to a team (US-52), the report limit (US-48), Badges' consumer (US-54), and the page (the web app's owner: what it needs is on the issue).

| # | Acceptance criterion (#108) | Tests (name starts with `US-50 AC-<n>`) |
|---|---|---|
| AC-1 | Given a pending report of a type I review, when I confirm it, then it is shown on participants' maps (US-49) and counts as a confirmed report of the reporter | `CommunityReportTest`, `ReportServiceTest`, `ReviewReportIT`, `ContractIT`. It counts because `ReportConfirmed` with the reporter's account reaches Badges' queue, once; showing it on the map is US-49 and the count itself US-54 |
| AC-2 | Given a pending report, when I reject it, then it never appears on participants' maps and does not count | `CommunityReportTest`, `ReportServiceTest`, `ReviewReportIT` |
| AC-3 | Given a report of a type I do not review, then I cannot confirm or reject it (an EventAdmin can) | `ReportServiceTest`, `ReviewReportIT` |

## 2. Quality gates

The gates of [#194](194-reports-postgres-outbox.md) §2 for `backend/reports`, unchanged: `mvn verify` green, JaCoCo ≥ 90 % lines and branches, PIT `DEFAULTS` ≥ 80 % on `domain` and `application`, Testcontainers with the Compose images, the production migrations and the broker set-up, `ContractIT`, the `ci.yml` smoke on a fresh stack, `DocumentationIT` for this spec's tests, the diff guard, an independent review and green CI with SonarQube. Both new endpoints get the full security matrix (`ReviewReportIT`).

## 3. Decisions

*Proposed* marks what no document settles: it is built as written here and waits for the team's review.

| # | Decision | Options weighed and why |
|---|---|---|
| D1 | **Two actions without a body:** `confirm` (`Pending` → `Confirmed`) and `reject` (`Pending` → `Rejected`). Both answer `200` with the report as every caller sees it (US-47 D4), without the reporter and without who decided | API outline §1.3 and §4. A body is not read, as in every other action of Reports, so no field of it can set anything (T7). *A reason for the rejection:* free text that no criterion asks for |
| D2 | **Who may decide:** a member who reviews the report's type now, as the list of US-47 (D3) decides it, and the EventAdmin for every type. **A member who reviews no type at all gets `403`; a reviewer of other types gets `404`**, the same as for a report that does not exist; a non-member gets `404`. Each refusal is recorded (`MISSING_PERMISSION`, `NOT_VISIBLE`, `NOT_A_MEMBER`). *The 403/404 split is Proposed* | AC-3, outline §1.7, and the rule of the field tasks (US-32 D1): the `403` does not depend on the report's ID, and the `404` does not say that a report the caller may not see exists (T6). *`403` for every report of another type:* tells a member that an ID they may not see is real |
| D3 | **Only a `Pending` report that has not passed its `expiresAt` can be decided.** Any other status is `409` *The report is already \<status\>*; a `Pending` one at or after its `expiresAt` is `409` *The report has expired*, though its status only becomes `Expired` with US-49 | Domain model, *ReportStatus*; `features.md` §6.2 item 7 (*a report nobody confirms is removed when it expires and earns nothing*). It is the same limit as the reviewers' list (US-47 D5), so a page that has not polled yet cannot confirm what the list no longer shows |
| D4 | **The same decision again answers `200` with the report as it is, and changes, records and publishes nothing**, whoever sends it; the other decision is `409`. *Proposed* | A retry after a lost answer is safe, and two reviewers who agree both get what they asked for. *`409` for every repeat, as acknowledge (US-28):* the page could not tell a lost answer from a disagreement. *`200` only to who decided, as the accept (US-32 D3):* there the second member must know the task is not theirs; a report belongs to no reviewer |
| D5 | **The row is locked** (`SELECT … FOR UPDATE`) before its status is read, and the clock is read after the lock. Of two reviewers deciding at once the first keeps its decision: the other gets the `409` or the `200` of D4 | US-35 D4, US-26 D3: `updatedAt` is stamped when the change can commit, so the polls' 5 s overlap still covers it |
| D6 | **`ReportConfirmed` is published in the same transaction, through the outbox**, to `farol.reports` with `report.confirmed`: `{ reportId, reporterUserId, type, confirmed: true, confirmedAt, version }`, with the reviewer as `actorUserId` of the envelope. **`reporterUserId` is the one place where the reporter leaves Reports:** Badges counts per account, so the contract needs it; it goes only to `badges.reports-events`, never to an HTTP answer or a log (the publisher logs the message's ID and type). The map point is not sent. **Once the message is published, the outbox row drops `reporterUserId`** | Outline §7.4 and M-8 (*Badges receives the reporter, type and status of a report, not its location*). Badges has no consumer before US-54: its queue is durable, so what is confirmed until then waits there (§7.2). *Keep the row whole, as the other events:* Reports never deletes its outbox, so the reporter would stay there after the report or the account is deleted (assessment §7; found by the independent review) |
| D7 | **A rejection publishes nothing** | §7.4 has no such event, and Badges has nothing to remove: a rejected report was never counted |
| D8 | **Each report has a `version`**, 1 when made and one more at each change, sent in the payload | §7.4: *every payload except `HelpRequestSubmitted` also carries `version`*, and §7.3: the consumer ignores an older one. US-51 will publish the same report again, so Badges needs the order |
| D9 | **Every decision is recorded** in `community_report_change`: the report, who (`sub`), when, the old and the new status. Rows are only added. No endpoint shows them, and the member's **name is not copied** | AC-10 (*changes to help requests and reports: actor, time, old and new values* is *Decided*) and T19. *The name too, as the help requests' history (US-28 D5):* M-7 copies names only where they are shown, and nothing shows this yet; US-51 asks for the name on an unconfirm and can add the column. *`reviewed_by` on the report:* holds one decision, and US-51 adds a second |
| D10 | **The event's status is not checked:** a report sent before the event closed can still be decided. *Proposed* | No document limits it: §7.4 refuses *new* help requests and reports, and every other action of the team works the same way today. What a suspended event refuses is US-09 (#91), for the whole service |
| D11 | **A reviewer may decide their own report.** *Proposed* | AC-1 has no exception. Refusing it would leave an event with one reviewer unable to confirm what that person saw; a wrong use is visible, because the record of D9 has the reviewer and the report its reporter |

## 4. Features (build order)

| # | Feature | Tests |
|---|---|---|
| F1 | Domain: `CommunityReport.confirm` and `reject`, `version` (D3, D4, D8) | `CommunityReportTest` |
| F2 | Application: `ReportService.confirm` and `reject` (D2, D4 to D7), `OutgoingEvent.reportConfirmed` (D6), the ports `findReportForUpdate` and `saveReview` (D5, D9) | `ReportServiceTest` |
| F3 | Out adapters: migration `V10__community_report_review.sql` (`version`, `community_report_change`), `JdbcCommunityReports` | `ReviewReportIT` |
| F4 | In adapters: `ReportController`; `openapi.yaml`, `report.confirmed.schema.json` | `ReviewReportIT`, `ContractIT` |
| F5 | Documentation and smoke: the API outline, the assessment, `local-delivery.md`, `CHANGELOG.md`, `reports_smoke.py`, this spec | `DocumentationIT` |

`V10`: the highest migration on `main` is `V9`; the only open pull request with one is #275 (`V8`).

## 5. Edge-case matrix

| Case | Expected | Test |
|---|---|---|
| A pending report is confirmed; rejected | `Confirmed`; `Rejected`; new `updatedAt`, `version` + 1, the rest unchanged | `CommunityReportTest` · `US-50 AC-1 a pending report is confirmed with a new time and version`, `US-50 AC-2 a pending report is rejected with a new time and version` |
| The same decision again, also after `expiresAt` | The same report, nothing written or published | `CommunityReportTest` · `US-50 AC-1 the same decision again changes nothing`; `ReportServiceTest` · `US-50 AC-1 a repeated decision is not recorded or published again, the other one is a conflict`; `ReviewReportIT` · `US-50 AC-1 a repeated decision answers the same report and is not published again` |
| The other decision; a report `Expired`, `Resolved` or `Unconfirmed` | `409`, nothing written or published | `CommunityReportTest` · `US-50 AC-1 only a pending report can be decided`; `ReviewReportIT` · `US-50 AC-1 a report that is no longer pending or past its expiry gets 409` |
| A pending report 1 ms before, at, and after `expiresAt`; a type without expiry, days later | Decided; `409`; `409`; decided | `CommunityReportTest` · `US-50 AC-1 a pending report can be decided until its expiry`; `ReviewReportIT` · `US-50 AC-1 a report that is no longer pending or past its expiry gets 409` |
| Confirmed by a reviewer of its type | `200` without the reporter; the reporter sees it `Confirmed`; the other reviewers get it once more and then no longer; one record; one message in `badges.reports-events` with the reporter's account, which the outbox row no longer has | `ReportServiceTest` · `US-50 AC-1 a confirmed report is recorded and published for its reporter`; `ReviewReportIT` · `US-50 AC-1 a reviewer confirms a pending report and Badges gets one ReportConfirmed for the reporter`, `US-50 AC-1 a confirmed report leaves the reviewers' list and its reporter sees it Confirmed` |
| Rejected, with a body that tries to set `status` | `200` `Rejected`, the body ignored; no other participant ever gets it; its reporter sees it `Rejected`; one record; nothing published | `ReportServiceTest` · `US-50 AC-2 a rejected report is recorded and nothing is published`; `ReviewReportIT` · `US-50 AC-2 a rejected report never reaches other participants and is not published` |
| Two reviewers at once: confirm and reject; confirm and confirm; a confirm while a rejection has not committed yet | One `200` and one `409`; two `200`; it waits, then `409`. One record; at most one message | `ReviewReportIT` · `US-50 AC-1 two reviewers deciding at once keep one decision`, `US-50 AC-1 the second decision waits for the first one's transaction` |
| A participant, the reporter, a team without `Reports.Review`; a reviewer of other types; the EventAdmin | `403`; `404`; decided | `ReportServiceTest` · `US-50 AC-3 only who reviews the type decides, the EventAdmin every type`; `ReviewReportIT` · `US-50 AC-3 a member who does not review the type cannot decide, an EventAdmin can` |
| A reviewer's own report; a report of an event closed since (D10, D11) | Decided and published | `ReportServiceTest` · `US-50 AC-1 a reviewer may decide their own report, also after the event closed` |
| Non-member, removed member, member of another event, a token without `sub`; an unknown report, another event's report | `404` with the same body | `ReviewReportIT` · `US-50 AC-3 another event's member or report gets 404 without revealing it` |
| No, expired, wrong-signature, wrong-issuer, wrong-audience, malformed token | `401` on both | `ReviewReportIT` · `US-50 AC-3 every bad token gets 401` |
| Malformed event or report ID, SQL text as the ID | `400` | `ReviewReportIT` · `US-50 AC-3 a malformed event or report ID is rejected` |
| What the service answers and logs | Neither the reporter nor the reviewer | `ReviewReportIT` · `US-50 AC-1 no answer or log line names the reporter or the reviewer` |
| The contract | Both operations implemented in `openapi.yaml`; the published `ReportConfirmed` matches its schema, which refuses a location or a missing field | `ContractIT` · `194 AC-6 every endpoint Reports serves is in openapi.yaml as implemented, and the reverse`, `US-50 AC-1 the ReportConfirmed the outbox sends matches its JSON Schema` |
| The documentation | The changelog and the API outline have the story; every test named here exists | `DocumentationIT` · `US-50 AC-1 the changelog and the API outline have the story, and every test its spec names exists` |

## 6. Handoff

- Baseline on `main` (`fb4590b`), 17 December 2026: `mvn -B -ntp -f backend/reports/pom.xml verify` ran 231 unit tests and 328 integration tests, JaCoCo 98.6 % lines and 96.6 % branches, PIT 336 of 336 mutations killed.
- Built test first (§4): the 10 unit tests failed on stubs that threw `UnsupportedOperationException`; `ReviewReportIT` and `ContractIT` failed while the endpoints and the schema did not exist (only the `401` test passed, the security filter being global).
- **G1**, **G2** on the final code: 241 unit tests and 342 integration tests, JaCoCo 98.6 % lines and 96.6 % branches (≥ 90 %), PIT 361 of 361 mutations killed (≥ 80 %). Real PostgreSQL and RabbitMQ (the Compose images, the production migrations, `setup.sh`); the confirmed report is read from `badges.reports-events`. No database or broker mock.
- **G3** `ReviewReportIT`, on both endpoints: every bad token → `401`; a member who reviews no type → `403`, the same for an unknown ID; a reviewer of other types, a non-member, a removed member, another event's member, a token without `sub`, and the report asked for through another event → `404` with one body; a malformed or SQL-text ID → `400`; a body is not read.
- **G4** `openapi.yaml`: `confirmReport` and `rejectReport`; `report.confirmed.schema.json`, checked against the row the outbox writes. No other service changed: Badges' queue and its binding to `report.confirmed` already exist (#212).
- **G5** smoke on a fresh stack (`down --volumes`, all eight Farol images built again, the gateway included, `up -d --wait`, every check step of the `ci` job, `down --volumes`), 17 December 2026: 16 of 16 steps pass, with the four new checks through the gateway. It ran before the fix of the review finding below, which changes one statement of the outbox; the `ci` job runs the same steps on the final code.
- **G6** guard: no blocking finding and no warning. Test census 1618 → 1642 declarations.
- **G7** `CHANGELOG.md`, the API outline (§4, a dated note), the security and privacy assessment (§3), `local-delivery.md`, this spec; `DocumentationIT` checks them.
- **G8** independent review (`code-review` at `high`), one finding, *fixed, test first:* the outbox kept the reporter of each confirmed report for ever. `markPublished` now removes `reporterUserId` from the row (D6). The fix itself was not reviewed again.
- **G9** pull request #295: `CI` and the SonarQube quality gate passed on `7a91346`, with six new issues, fixed in the code (two repeated literals, two lambdas, one test split in two).
- **Open, for the team's review:** the *Proposed* parts of D2 (403 or 404), D4 (the repeat), D10 (a closed or suspended event) and D11 (a reviewer's own report).
- **Page:** what the backoffice page *Reports* needs is on #108, for the web app's owner.
- Not done, and not claimed: US-48, US-49, US-51 to US-53, and Badges' consumer (US-54). Until US-49, a confirmed report is seen only by its reporter.
