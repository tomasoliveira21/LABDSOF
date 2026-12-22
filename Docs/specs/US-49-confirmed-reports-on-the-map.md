# US-49 (#107) · See confirmed reports on the map

> **Issue:** [#107](https://github.com/tomasoliveira21/LABDSOF/issues/107) · **Type:** user story (F12, community reports) · **Service:** Reports (owner area: Reports, the AI triage and observability, decision 13 of the [meeting of 15 November 2026](../Meetings/2026-11-15-sprint-a-review-and-sprint-b-planning.md); Sprint C split, decision 1 of the [meeting of 15 December 2026](../Meetings/2026-12-15-sprint-c-planning.md)) · **Spec rules:** [README](README.md)
> **Sources:** [`features.md`](../Product/features.md) US-49, §6.1 (the expiry of each type, decided on 15 December 2026, [record](../Meetings/2026-12-15-sprint-c-planning.md) decision 2), §6.2 items 1, 3 and 5 (*other participants see it only once it is confirmed*; *an expired confirmed report still counts for badges; it is only removed from the map*); [domain model](../Technical/domain-model.md) ([ReportStatus](../Technical/domain-model.md#reportstatus): `Pending → Expired`, `Confirmed → Expired`, `Expired → Unconfirmed` *Proposed*); [API outline](../Technical/api-outline.md) §4 *Community reports* (the live list, *Reports moves a pending or confirmed report to `Expired` automatically*); [security and privacy assessment](../Technical/security-and-privacy-assessment.md) §3 (*other participants: confirmed and active, without the reporter*), M-8; specs [US-47](US-47-report-a-problem.md) D2 to D5, [US-50](US-50-confirm-or-reject-report.md) D3, [US-51](US-51-unconfirm-a-report.md) D3, D4.
> **Base:** `main` at `8b6723d` (US-47, US-48, US-50 and US-51 merged).

## 1. Source

**Story:** as a participant, I want to see the confirmed reports on the map, so that I avoid queues and broken services. Persona P1.

**This PR:** the live list `GET /api/v1/events/{eventId}/reports?updatedSince=` gives every member the event's confirmed reports that have not expired; Reports moves a `Pending` or `Confirmed` report to `Expired` when the time of its type has passed; a report confirmed before it expired can still be unconfirmed. **Not in it:** the map page (the web app's owner: what it needs is on the issue), *still there* / *not there anymore* (§6.2 item 2, *Proposed* in `features.md`, no story), sending a report to a team and resolving it (US-52, US-53).

| # | Acceptance criterion (#107) | Tests (name starts with `US-49 AC-<n>`) |
|---|---|---|
| AC-1 | Given a report was confirmed, then it appears on every participant's map with its type and time, and without the reporter's name | `ReportServiceTest`, `ReportsMapIT`. Every member of the event gets it in the live list, any type, with `type`, `location`, `submittedAt`, `updatedAt` (when it was confirmed) and `expiresAt`, and no field about the reporter (US-47 D4) |
| AC-2 | Given a report reaches the expiry time of its type (§6.1), then it leaves the map | `CommunityReportTest`, `ReportServiceTest`, `ReportsMapIT`. The list leaves it out from its `expiresAt` on, by the service's clock; the expiry job then stores it as `Expired`. *Hazard* and *WrongInformation* never expire |

## 2. Quality gates

The gates of [#194](194-reports-postgres-outbox.md) §2 for `backend/reports`, unchanged: `mvn verify` green, JaCoCo ≥ 90 % lines and branches, PIT `DEFAULTS` ≥ 80 % on `domain` and `application`, Testcontainers with the Compose images, the production migrations and the broker set-up, `ContractIT`, the `ci.yml` smoke on a fresh stack, `DocumentationIT` for this spec's tests, the diff guard, an independent review and green CI with SonarQube. No new endpoint: the list's security matrix (US-47) stays, and `ReportsMapIT` adds another event's member and a non-member for the confirmed reports.

## 3. Decisions

*Proposed* marks what no document settles: it is built as written here and waits for the team's review.

| # | Decision | Options weighed and why |
|---|---|---|
| D1 | **The map is the live list of US-47, not a new endpoint.** Every poll of `GET …/reports` also answers every `Confirmed` report of the event whose `expiresAt` is null or after now (the service's clock), of any type, to any member, in the item shape of US-47 D4 (no reporter). The rest of the list is as before: the caller's own reports and the pending ones of the types they review; with `updatedSince`, the reviewed reports that left `Pending` and changed after it. The page replaces its rows with each answer (US-47 D5), so a report that expires or is unconfirmed is simply absent from the next answer | API outline §4 (one live list for US-47, US-49 and US-50; *participants see the confirmed, active reports without the reporter*); assessment §3. *A separate `…/reports/map`:* a second poll on the same rows, which the outline does not have. *Send a participant the reports that left `Confirmed`:* unneeded, the page replaces its rows; and an `Expired` report that was `Pending` must never reach them (§6.2 item 1) |
| D2 | **The time on the map is what the item already has:** `updatedAt` (when it was confirmed, while it is `Confirmed`), `submittedAt` and `expiresAt`. No new field | AC-1 (*with its type and time*). The page chooses which to show |
| D3 | **An expiry job stores `Expired`.** Every `farol.reports.expiry-interval` (30 s; first run one interval after start), one statement moves every `Pending` or `Confirmed` report whose `expiresAt` is at or before now to `Expired`, with `updatedAt` = now and `version` + 1, and records one change per report with the empty actor of a system change (API outline §7.1) and no name. Rows locked by a reviewer's decision are skipped (`SKIP LOCKED`) and expire at the next run; a confirm or reject that waits on the job's lock then reads `Expired` and answers `409` (US-50 D3); an unconfirm follows D4. Nothing is published: an expired confirmed report keeps its badge credit (§6.2 item 5), so Badges has nothing to change. One INFO line per run that expired something, with the count and a correlation ID of its own | Domain model (`Pending → Expired`, `Confirmed → Expired`, *Reports expires it*), API outline §4, US-50 D3 (*its status only becomes `Expired` with US-49*), US-47 D5 (the reporter's own report stays `Pending` until then). *Only filter by `expiresAt` when reading:* the reporter would see `Confirmed` forever, against the domain model. *Per event:* the job is the service's, not a member's read, as the outbox publisher; ADR-003 decision 3 is about what a member can read, and `ReportsMapIT` checks the list's isolation. The list filters by `expiresAt` too (D1), so the job's delay never keeps a report on the map |
| D4 | **A report confirmed before it expired can still be unconfirmed once it is `Expired`** (the domain model's `Expired → Unconfirmed`, *Proposed* in US-51 D3, built here as *Proposed*): `200`, `Unconfirmed`, recorded and published as US-51 D7. An `Expired` report that was never confirmed stays `409` *The report is already Expired*. *Was confirmed* is read from the report's record (a change to `Confirmed`) | US-51 D3 (decided on 19 December 2026: a confirmed report can be unconfirmed also after its `expiresAt`). Without D4 the job of D3 would end that within 30 s. *A column `confirmed_at`:* a migration for what the record already holds |
| D5 | **The lists after an expiry:** the reviewers who poll with an `updatedSince` before the job's run get the report once more as `Expired`, so their page drops it (US-47 D5, unchanged); the reporter sees their own as `Expired`; other members no longer get it (D1) | US-47 D3, D5 |
| D6 | **The reviewers' page now also gets the confirmed reports** of every type (D1), which it may show with *Unconfirm* when the caller reviews the type (US-51's hand-off) | Follows from D1; the item shape is the same for everyone |

## 4. Features (build order)

| # | Feature | Tests |
|---|---|---|
| F1 | Domain: `CommunityReport.unconfirm(at, confirmedBefore)` (D4) | `CommunityReportTest` |
| F2 | Application: `ReportService.list` (D1), `ReportService.expireDue` (D3), `ReportService.unconfirm` (D4); the ports `CommunityReports.expireDue` and `wasConfirmed` | `ReportServiceTest` |
| F3 | Out adapter: `JdbcCommunityReports` (`visible`, `expireDue`, `wasConfirmed`) | `ReportsMapIT` |
| F4 | In adapter: `ReportExpiryJob` (`@Scheduled`); `application.properties`; `openapi.yaml` (the list's description) | `ReportsMapIT`, `ContractIT` |
| F5 | Documentation: the API outline, the domain model, `CHANGELOG.md`, this spec | `DocumentationIT` |

No migration: the six states and the record table exist (V9 to V11).

## 5. Edge-case matrix

| Case | Expected | Test |
|---|---|---|
| A confirmed report, seen by a participant, the reporter, a reviewer of another type, the EventAdmin | Every one gets it, without the reporter | `ReportServiceTest` · `US-49 AC-1 every member gets the confirmed reports that have not expired`; `ReportsMapIT` · `US-49 AC-1 a confirmed report reaches every member's list without the reporter` |
| Pending, rejected, unconfirmed, expired reports of others | Not in a participant's list | `ReportsMapIT` · `US-49 AC-1 a participant gets no report that is not confirmed` |
| Another event's member, a non-member | The other event's confirmed reports are never listed; `404` | `ReportsMapIT` · `US-49 AC-1 another event's confirmed reports are never listed` |
| A confirmed report 1 ms before, at and after its `expiresAt`; a confirmed *Hazard* days later | Listed; not listed; not listed; listed | `CommunityReportTest` · `US-49 AC-2 a report is on the map while confirmed and before its expiry, and expires at it`; `ReportServiceTest` · `US-49 AC-2 a confirmed report leaves the list at its expiry, a Hazard never`; `ReportsMapIT` · `US-49 AC-2 a confirmed report leaves the map at its expiry` |
| The job: `Pending` and `Confirmed` past their time, a `Pending` not yet due, a *Hazard*, a `Rejected` past its time | The first two `Expired`, `updatedAt` = now, `version` + 1, one change each by the system; the others unchanged; nothing in the outbox | `ReportServiceTest` · `US-49 AC-2 the job expires the reports whose time has passed`; `ReportsMapIT` · `US-49 AC-2 the job stores Expired with one change by the system and publishes nothing` |
| The job runs again | Changes nothing | `ReportsMapIT` · `US-49 AC-2 the job stores Expired with one change by the system and publishes nothing` |
| The job in a running Reports process | Expires a due report by itself within a few intervals | `ReportsMapIT` · `US-49 AC-2 the scheduled job expires a due report` |
| A reviewer holds a report's lock when the job runs | The job skips it and does not wait | `ReportsMapIT` · `US-49 AC-2 the job skips a report a reviewer has locked` |
| The lists after the job | The reporter sees it `Expired`; the reviewers get it once more; other members never | `ReportsMapIT` · `US-49 AC-2 an expired report leaves the lists and its reporter sees it Expired` |
| Unconfirm an `Expired` report: confirmed before; never confirmed | `Unconfirmed`, recorded and published; `409` *The report is already Expired* | `CommunityReportTest` · `US-49 AC-2 an expired report is unconfirmed only if it was confirmed`; `ReportServiceTest` · `US-49 AC-2 an expired report that was confirmed can be unconfirmed`; `ReportsMapIT` · `US-49 AC-2 an expired report that was confirmed is unconfirmed and published` |
| The documentation | The changelog and the API outline have the story; every test named here exists | `DocumentationIT` · `US-49 AC-1 the changelog and the API outline have the story, and every test its spec names exists` |

## 6. Handoff

- (filled as the work goes)
