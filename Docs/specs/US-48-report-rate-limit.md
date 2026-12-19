# US-48 (#106) · Report rate limit

> **Issue:** [#106](https://github.com/tomasoliveira21/LABDSOF/issues/106) · **Type:** user story (F12, community reports) · **Service:** Reports (owner area: Reports, the AI triage and observability, decision 13 of the [meeting of 15 November 2026](../Meetings/2026-11-15-sprint-a-review-and-sprint-b-planning.md); Sprint C split, decision 1 of the [meeting of 15 December 2026](../Meetings/2026-12-15-sprint-c-planning.md)) · **Spec rules:** [README](README.md)
> **Sources:** [`features.md`](../Product/features.md) US-48 and §7 *Why these numbers*; [ADR-013](../Technical/adr/0013-api-gateway.md) *Rate limits*, L-3 (`POST …/reports`, account + event, 5 per 10 min, enforced by Reports); the [meeting of 15 December 2026](../Meetings/2026-12-15-sprint-c-planning.md), decision 3 (*count as L-2 does: saved reports only, a retry with the same `clientRequestId` uses nothing up, `429` with `Retry-After`; the key of L-3 unchanged: the account and the event*); the [record of 24 November 2026](../Meetings/2026-11-24-help-request-rate-limit.md) and spec [US-23](US-23-ask-for-help.md) D3 to D6 (L-2, the way of counting this story reuses); spec [US-47](US-47-report-a-problem.md) D6 and D7 (the order of the checks, the retry); [API outline](../Technical/api-outline.md) §1.7 (errors), §4 *Community reports*; [security and privacy assessment](../Technical/security-and-privacy-assessment.md) T15.
> **Base:** `main` (`fb4590b`), which has US-47 (#293).

## 1. Source

**Story:** as a participant, I want a clear message when I report too often, so that I know when I can report again. Persona P1.

**This PR:** the limit L-3 on `POST /api/v1/events/{eventId}/reports`: `429` with `Retry-After` and a message that says when the participant can report again. **Not in it:** the page that shows the message (the web app's owner: what it needs is on the issue), and the k6 runs that may tune the values (#282).

| # | Acceptance criterion (#106) | Tests (name starts with `US-48 AC-1`) |
|---|---|---|
| AC-1 | Given I have sent 5 reports in the last 10 minutes, when I send another, then it is refused with a message saying when I can report again | `ReportServiceTest`, `ReportLimitIT`, `DocumentationIT`. The *[PROPOSED]* mark of the issue was settled on 15 December 2026 (decision 3): the 5 and the 10 minutes are ADR-013's, confirmed on 24 October 2026 (#137) |

## 2. Quality gates

The gates of [#194](194-reports-postgres-outbox.md) §2 for `backend/reports`, unchanged: `mvn verify` green, JaCoCo ≥ 90 % lines and branches, PIT `DEFAULTS` ≥ 80 % on `domain` and `application`, Testcontainers with the Compose images, the production migrations and the broker set-up, `ContractIT`, the `ci.yml` smoke on a fresh stack, `DocumentationIT` for this spec's tests, the diff guard, an independent review and green CI with SonarQube. No endpoint is added; the security matrix of `POST …/reports` is US-47's and runs unchanged.

## 3. Decisions

| # | Decision | Options weighed and why |
|---|---|---|
| D1 | **Reports enforces L-3**, in the submit transaction | ADR-013 already places L-3 in Reports; the gateway's L-1 (120 calls per minute) stays as it is |
| D2 | **Key: the account (the token's `sub`) and the event** | Decision 3 of 15 December 2026, ADR-013's key for L-3. A participant of two events has a quota in each |
| D3 | **Only saved reports count, whatever their status now.** A retry with a `clientRequestId` already saved returns that report (`200`) even at the limit and counts nothing; a report refused as invalid (`400`), from a non-member (`404`), to an event that does not take reports (`422`), with a reused ID and other content (`409`) or by the limit (`429`) is not saved and counts nothing. A report that was rejected since still counts: it was sent. Order of the checks: membership (`404`), the retry, the event's status (`422`), then the limit | Decision 3 (*count as L-2 does*); US-23 D3; US-47 D6 and D7 for the first checks. *Count only the reports still pending or confirmed:* a participant whose reports are rejected could send more of them, which is what the limit is for (`features.md` §6.4, misuse) |
| D4 | **The window, as L-2:** a report counts while its `submittedAt` is less than 10 minutes old (strictly after *now − 10 min*); the 6th is refused. `Retry-After` is the whole number of seconds, rounded up and at least 1, until the oldest of the last 5 leaves the window. The same `SubmitLimit` of the domain computes both limits | US-23 D4; ADR-013: `429` with `Retry-After` in `application/problem+json`. One rule, tested once in `SubmitLimitTest` |
| D5 | **The message says when:** the `detail` is *Too many reports: you can report again in N seconds*, with the same N as `Retry-After`, so the page can show it as it is or as a time | AC-1 (*a message saying when I can report again*); the help requests' message has the same form |
| D6 | **Two reports at once cannot both pass at 4:** the submit takes a lock per account and event (`pg_advisory_xact_lock`) before it reads the saved reports, and reads the clock only after it | US-23 D5. Without it, a double tap with two `clientRequestId`s, or two phones, could both see 4 and save 6. The lock is per account and event, so nobody else waits. It also replaces the wait on the unique key of US-47 D7: a second submit of the same ID waits for the lock and then finds the first |
| D7 | **The values are settings:** `farol.reports.limit` (5) and `farol.reports.limit-window` (10 min), in `application.properties`, which `DocumentationIT` checks. The integration tests' shared contexts lift the limit, as they send many reports from one account; `ReportLimitIT` runs with the production values. *A Compose variable, as `FAROL_HELPREQUESTS_LIMIT`:* added when a k6 profile of #282 needs it | US-23 D6; ADR-013: *the values are settings, tuned with the k6 results* |

## 4. Features (build order)

| # | Feature | Tests |
|---|---|---|
| F1 | Application: `ReportService.submit` checks the limit under the lock (D3 to D6); `TooManyReportsException`; the ports `lockReporter` and `submittedSince` | `ReportServiceTest` |
| F2 | Adapters: `JdbcCommunityReports` (the lock, the count), `ReportsConfiguration` (the settings), `ReportController` (`429` with `Retry-After`); `openapi.yaml` | `ReportLimitIT` |
| F3 | Documentation: the API outline, ADR-013 (a dated note), the assessment (T15), `CHANGELOG.md`, this spec | `DocumentationIT` |

No migration: the unique key `(event_id, reporter_id, client_request_id)` of V9 already serves the count by event and reporter.

## 5. Edge-case matrix

| Case | Expected | Test |
|---|---|---|
| 5 reports in 10 minutes, then a 6th; the 6th at the moment the first leaves the window | `429` with `Retry-After` and the message, nothing saved or logged as submitted; then saved | `ReportServiceTest` · `US-48 AC-1 the sixth report in ten minutes is refused with when to report again`; `ReportLimitIT` · `US-48 AC-1 the sixth report gets 429 with Retry-After and nothing is saved` |
| At the limit: a retry of a saved report; a report in another event; another account in the same event; a rejected report among the 5 | `200` with the saved report; saved; saved; still counted | `ReportServiceTest` · `US-48 AC-1 only saved reports in the event count, and a retry is answered at the limit`; `ReportLimitIT` · `US-48 AC-1 a retry at the limit is answered and another event or account is not limited` |
| At the limit: a non-member; a closed event | `404`; `422`, not `429` | `ReportServiceTest` · `US-48 AC-1 the limit is checked after membership and the event's status` |
| Two new reports at once with 4 saved | One `201`, one `429`; 5 saved | `ReportLimitIT` · `US-48 AC-1 two reports at once at four save one` |
| The bounds of the window and the rounding of `Retry-After` | As L-2 | `SubmitLimitTest` (US-23, unchanged) |
| The settings and the documentation | 5 and 10 min in `application.properties`; the changelog and the API outline have the story; every test named here exists | `DocumentationIT` · `US-48 AC-1 the changelog, the API outline and the settings have the story, and every test its spec names exists` |

## 6. Handoff

- Baseline on `main` (`fb4590b`): the run recorded in [spec US-50](US-50-confirm-or-reject-report.md) §6 on 17 December 2026, on the same commit and machine: 231 unit tests and 328 integration tests, JaCoCo 98.6 % lines and 96.6 % branches, PIT 336 of 336 mutations killed. It was not run again for this story.
- Built test first (§4): 2 of the 3 new unit tests failed while `submit` had no limit (the order test passed, as nothing was refused yet); the 3 tests of `ReportLimitIT` failed on the adapter's `UnsupportedOperationException` stubs.
- **G1**, **G2** on the final code: 234 unit tests and 332 integration tests, JaCoCo 98.6 % lines and 96.5 % branches (≥ 90 %), PIT 339 of 339 mutations killed (≥ 80 %). Real PostgreSQL (the Compose image, the production migrations); the concurrency test runs two HTTP calls against the advisory lock.
- **G3** No new endpoint. `POST …/reports` keeps the US-47 security matrix (`ReportsIT`), and a non-member at the limit still gets `404`, not `429` (`ReportServiceTest`).
- **G4** `openapi.yaml`: `429` on `submitReport`, with `Retry-After` and `application/problem+json`; `ContractIT` unchanged and green.
- **G5** smoke on a fresh stack (`down --volumes`, the Reports image built from this branch, `up -d --wait`, every check step of the `ci` job, `down --volumes`), 18 December 2026: 16 of 16 steps pass. The other seven Farol images were built the same evening from a tree whose code outside Reports is the same as `main`.
- **G6** guard: no blocking finding and no warning. Test census 1618 → 1625 declarations.
- **G7** `CHANGELOG.md`, ADR-013 (a dated note), the API outline (§4, a dated note), the security and privacy assessment (T15), `application.properties`, this spec; `DocumentationIT` checks them.
- **G8** independent review of `fb4590b...HEAD`: no correctness, concurrency, wiring or security finding; three low findings and a nit, all *fixed*: `US-48 AC-1 the limit is checked after membership and the event's status` now gives a removed member 5 saved reports, so it proves `404` before `429`; the `429` of the contract says the gateway's L-1 answers `429` too, so a page reads `Retry-After`; a comment marks the insert fallback as defensive (under the lock it is reached only by a caller without it, and the US-47 test of D7 still covers it); a blank line.
- **G9** pull request #299: `CI` and the SonarQube quality gate passed on `6a62817`, with 0 open issues. The first analysis found two issues (`java:S5778`, two calls in one `assertThatThrownBy` lambda), fixed in the code.
- The issue text still marks the 5 in 10 minutes *[PROPOSED]*; the meeting of 15 December 2026 settled it, and its record says the mark goes with US-48.
- **Page:** what the report page needs is on #106, for the web app's owner.
- Not done, and not claimed: a Compose variable for the limit (D7), the k6 runs (#282).
