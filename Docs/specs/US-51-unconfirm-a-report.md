# US-51 (#109) · Unconfirm a report

> **Issue:** [#109](https://github.com/tomasoliveira21/LABDSOF/issues/109) · **Type:** user story (F13, report confirmation) · **Service:** Reports (owner area: Reports, the AI triage and observability, decision 13 of the [meeting of 15 November 2026](../Meetings/2026-11-15-sprint-a-review-and-sprint-b-planning.md); Sprint C split, decision 1 of the [meeting of 15 December 2026](../Meetings/2026-12-15-sprint-c-planning.md)) · **Spec rules:** [README](README.md)
> **Sources:** [`features.md`](../Product/features.md) US-51, §4.2 (`Reports.Review` *for chosen report types: confirm, reject and unconfirm*), §6.2 item 4 (*it disappears from the map, no longer counts for badges, and the reporter's badge levels are recalculated*); [domain model](../Technical/domain-model.md) ([ReportStatus](../Technical/domain-model.md#reportstatus): `Confirmed → Unconfirmed`, reviewer, US-51); [API outline](../Technical/api-outline.md) §4 *Community reports* (`unconfirm`), §7.3 to §7.5 (`ReportUnconfirmed`, `badges.reports-events`); [security and privacy assessment](../Technical/security-and-privacy-assessment.md) AC-10, M-7, M-8, T6, T7, T19; the [meeting of 15 December 2026](../Meetings/2026-12-15-sprint-c-planning.md), decisions 2 (expiry) and 6 (no one is shown the reporter); specs [US-50](US-50-confirm-or-reject-report.md) D2 to D11 and [US-28](US-28-priority-status-history.md) D5 (the actor's name from the token).
> **Base:** stacked on the branch of PR #295 (US-50, `bd62322`), green and not reviewed yet (`Docs/specs/README.md`, *Workflow*). It is rebased onto `main` once #295 is merged.

## 1. Source

**Story:** as a reviewer (`Reports.Review`), I want to unconfirm a report, so that a mistake or a false report stops being shown and rewarded. Persona P2.

**This PR:** `POST /api/v1/events/{eventId}/reports/{reportId}/unconfirm`; the event `ReportUnconfirmed` (`report.unconfirmed`) with its JSON Schema; the reviewer's name in the record of every decision on a report. **Not in it:** the confirmed reports on participants' maps and the `Expired` transition (US-49), Badges' consumer and the recalculation of the tiers (US-54, US-55), a page that shows the record, and the button on the backoffice page *Reports* (the web app's owner: what it needs is on the issue).

| # | Acceptance criterion (#109) | Tests (name starts with `US-51 AC-1`) |
|---|---|---|
| AC-1 | Given a confirmed report, when I unconfirm it, then it disappears from the map, no longer counts, and the change is recorded with my name and the time | `CommunityReportTest`, `ReportServiceTest`, `UnconfirmReportIT`, `ContractIT`. *It disappears from the map:* it is `Unconfirmed`, and the participants' map shows only confirmed reports (US-49, not built yet: until then only its reporter sees a confirmed report). *No longer counts:* `ReportUnconfirmed`, with a newer version than the `ReportConfirmed`, reaches Badges' queue once; the count itself is US-54. *Recorded:* one row with the reviewer's `sub`, name and the time |

## 2. Quality gates

The gates of [#194](194-reports-postgres-outbox.md) §2 for `backend/reports`, unchanged: `mvn verify` green, JaCoCo ≥ 90 % lines and branches, PIT `DEFAULTS` ≥ 80 % on `domain` and `application`, Testcontainers with the Compose images, the production migrations and the broker set-up, `ContractIT`, the `ci.yml` smoke on a fresh stack, `DocumentationIT` for this spec's tests, the diff guard, an independent review and green CI with SonarQube. The new endpoint gets the full security matrix (`UnconfirmReportIT`).

## 3. Decisions

*Proposed* marks what no document settles: it is built as written here and waits for the team's review.

| # | Decision | Options weighed and why |
|---|---|---|
| D1 | **One action without a body:** `unconfirm` (`Confirmed` → `Unconfirmed`), `200` with the report as every caller sees it, without the reporter and without who changed it | API outline §4 and US-50 D1: a body is not read, so no field of it can set anything (T7). *A reason:* free text that the criterion does not ask for |
| D2 | **Who may unconfirm:** the same rule as confirm (US-50 D2): a member who reviews the report's type now, and the EventAdmin for every type; `403` for a member who reviews no type, `404` for a report of another type, as for one that does not exist, and for a non-member. Each refusal is recorded | Domain model (*reviewer with `Reports.Review` for the type*) and `features.md` §4.2. One rule for every decision on a report, so the page shows the same buttons to the same members |
| D3 | **Only a `Confirmed` report before its `expiresAt` can be unconfirmed.** `Pending` is `409` *The report is not confirmed*; `Rejected`, `Expired` and `Resolved` are `409` *The report is already \<status\>*; a `Confirmed` one at or after its `expiresAt` is `409` *The report has expired*. *The expiry limit is Proposed* | Domain model: `Confirmed → Expired` keeps its badge credit, and `Expired` has no way out; until US-49 changes the status, the expiry time stands for it, as in US-50 D3. *Unconfirm after expiry too:* would take back the credit of a report found false later, but needs a transition `Expired → Unconfirmed` that the domain model does not have, so it goes to the team first |
| D4 | **Unconfirming an `Unconfirmed` report again answers `200` with the report as it is, and changes, records and publishes nothing**, whoever sends it, also after its expiry | US-50 D4, *Proposed* there: a retry after a lost answer is safe |
| D5 | **An `Unconfirmed` report cannot be confirmed again** (`409` *The report is already Unconfirmed*, from US-50 D3) | Domain model: no transition leaves `Unconfirmed`; whether a reviewer may reconfirm one was left to #198, which closed without adding it. *Allow it:* Badges would count it again from the newer version (§7.3), but nothing asks for it |
| D6 | **The row is locked** before its status is read, and the clock is read after the lock (US-50 D5). Of two reviewers unconfirming at once, one changes it and the other gets the `200` of D4; an unconfirm and a resolve (US-53) will meet the same lock | One code path for every decision on a report |
| D7 | **`ReportUnconfirmed` is published in the same transaction, through the outbox**, to `farol.reports` with `report.unconfirmed`: `{ reportId, reporterUserId, type, confirmed: false, revokedAt, version }`, with the reviewer as `actorUserId` of the envelope. As for `ReportConfirmed` (US-50 D6), `reporterUserId` goes only to `badges.reports-events`, never to an HTTP answer or a log, and the outbox row drops it once the message is published. The map point is not sent | Outline §7.4 (the payload) and §7.3 (*full state with a version*: Badges keeps one row per report and ignores an older version, so an unconfirm that overtakes its confirmation is not undone by it); M-8. The queue and its binding to `report.unconfirmed` already exist (#212) |
| D8 | **Every decision on a report records the member's name** next to their `sub`: a column `actor_name` in `community_report_change` (Flyway `V11`), copied from the token's `name` claim when the decision is saved, as for the help requests (US-28 D5, `Actor`: null without a name, cut at 200 characters). Confirm and reject record it too. No endpoint shows the record yet | AC-1 (*recorded with my name*). *Look the name up when it is shown:* Reports has no copy of the profiles for reports, and the record must say who acted under the name they had. *Only for unconfirm:* two kinds of rows in one table for the same question, *who decided this report*. Personal data: assessment §3 and M-7; removing it on `UserDeleted` (US-05) is not built for the help requests either |
| D9 | **The event's status is not checked, and a reviewer may unconfirm their own report** | US-50 D10 and D11 (*Proposed*), for the same reasons; an unconfirm takes credit away, so it cannot be used to earn any |
| D10 | **The lists:** an unconfirmed report is sent once more to the reviewers who poll with an `updatedSince` before the change, so the page drops it, and stays in its reporter's own list as `Unconfirmed` (US-47 D3, D5); other participants never get it | The list of US-47 already sends every report that left `Pending` and changed after `updatedSince`; nothing in it changes |

## 4. Features (build order)

| # | Feature | Tests |
|---|---|---|
| F1 | Domain: `CommunityReport.unconfirm` (D3, D4) | `CommunityReportTest` |
| F2 | Application: `ReportService.unconfirm` (D2, D4, D6, D7, D9), `OutgoingEvent.reportUnconfirmed` (D7); `saveReview` takes the `Actor` (D8) | `ReportServiceTest` |
| F3 | Out adapters: migration `V11__community_report_change_actor_name.sql`, `JdbcCommunityReports` | `UnconfirmReportIT` |
| F4 | In adapters: `ReportController` (`unconfirm`; the `Actor` for every decision); `openapi.yaml`, `report.unconfirmed.schema.json` | `UnconfirmReportIT`, `ContractIT` |
| F5 | Documentation and smoke: the API outline, the assessment, `local-delivery.md`, `CHANGELOG.md`, `reports_smoke.py`, this spec | `DocumentationIT` |

`V11`: PR #295 adds `V10`; the only other open pull request with a migration is #275 (`V8`), which must take a number above these.

## 5. Edge-case matrix

| Case | Expected | Test |
|---|---|---|
| A confirmed report is unconfirmed | `Unconfirmed`; new `updatedAt`, `version` + 1, the rest unchanged | `CommunityReportTest` · `US-51 AC-1 a confirmed report is unconfirmed with a new time and version` |
| Unconfirmed again, also after `expiresAt` | The same report, nothing written or published | `CommunityReportTest` · `US-51 AC-1 unconfirming again changes nothing`; `ReportServiceTest` · `US-51 AC-1 a repeated unconfirm is not recorded or published again`; `UnconfirmReportIT` · `US-51 AC-1 a repeated unconfirm answers the same report and is not published again` |
| `Pending`, `Rejected`, `Expired`, `Resolved`; a confirmed report 1 ms before, at and after `expiresAt`; a confirmed *Hazard* days later; confirming an `Unconfirmed` one | `409` with the message of D3; unconfirmed, `409`, `409`; unconfirmed; `409` | `CommunityReportTest` · `US-51 AC-1 only a confirmed report before its expiry can be unconfirmed`; `UnconfirmReportIT` · `US-51 AC-1 a report that is not confirmed or past its expiry gets 409` |
| Unconfirmed by a reviewer of its type | `200` without the reporter; one record with the reviewer's `sub`, name and time; Badges' queue gets `ReportConfirmed` (version 2) and then `ReportUnconfirmed` (version 3) with the reporter's account, which the outbox rows no longer have | `ReportServiceTest` · `US-51 AC-1 an unconfirmed report is recorded with the reviewer's name and published for its reporter`; `UnconfirmReportIT` · `US-51 AC-1 a reviewer unconfirms a confirmed report and Badges gets ReportUnconfirmed after ReportConfirmed` |
| The name in the record: a token with a name, without one; confirm and reject too | The name; null; every decision has it | `UnconfirmReportIT` · `US-51 AC-1 every decision is recorded with the reviewer's name and the time` |
| The lists after an unconfirm | The reporter sees it `Unconfirmed`; the reviewers get it once more, then no longer; other participants never | `UnconfirmReportIT` · `US-51 AC-1 an unconfirmed report leaves the lists and its reporter sees it Unconfirmed` |
| Two reviewers unconfirming at once | Two `200`, one record, one `ReportUnconfirmed` | `UnconfirmReportIT` · `US-51 AC-1 two reviewers unconfirming at once keep one change` |
| A participant, the reporter, a team without `Reports.Review`; a reviewer of other types; the EventAdmin; a reviewer's own report in a closed event | `403`; `404`; unconfirmed; unconfirmed | `ReportServiceTest` · `US-51 AC-1 only who reviews the type unconfirms, the EventAdmin every type`; `UnconfirmReportIT` · `US-51 AC-1 a member who does not review the type cannot unconfirm, an EventAdmin can` |
| Non-member, removed member, member of another event, a token without `sub`; an unknown report, another event's report | `404` with the same body | `UnconfirmReportIT` · `US-51 AC-1 another event's member or report gets 404 without revealing it` |
| No, expired, wrong-signature, wrong-issuer, wrong-audience, malformed token | `401` | `UnconfirmReportIT` · `US-51 AC-1 every bad token gets 401` |
| Malformed event or report ID, SQL text as the ID; a body that tries to set `status` | `400`; the body ignored | `UnconfirmReportIT` · `US-51 AC-1 a malformed event or report ID is rejected` |
| What the service answers and logs | Neither the reporter nor the reviewer | `UnconfirmReportIT` · `US-51 AC-1 no answer or log line names the reporter or the reviewer` |
| The contract | `unconfirmReport` in `openapi.yaml`; the published `ReportUnconfirmed` matches its schema, which refuses a location, a missing field or `confirmed: true` | `ContractIT` · `194 AC-6 every endpoint Reports serves is in openapi.yaml as implemented, and the reverse`, `US-51 AC-1 the ReportUnconfirmed the outbox sends matches its JSON Schema` |
| The documentation | The changelog and the API outline have the story; every test named here exists | `DocumentationIT` · `US-51 AC-1 the changelog and the API outline have the story, and every test its spec names exists` |

## 6. Handoff

- Baseline on the branch of #295 (`bd62322`), 18 December 2026: *running.*
