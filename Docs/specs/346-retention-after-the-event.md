# #346 · Delete help requests, reports and check-ins 30 days after the event ends

> **Issue:** [#346](https://github.com/tomasoliveira21/LABDSOF/issues/346) · **Type:** task · **Services:** Reports (the new job) and Events (the rule of the job it already has) · **Spec rules:** [README](README.md)
> **Sources:** the live sign-up terms, version `2026-12-29`; NFR-19 ([non-functional requirements](../Product/non-functional-requirements.md)); [assessment §7](../Technical/security-and-privacy-assessment.md#7-retention-and-deletion); [ADR-003](../Technical/adr/0003-database-and-data-ownership.md) (D5: *30 days after the event ends*); specs [US-05](US-05-delete-my-account.md) D12 to D16, [US-10](US-10-edit-event-details.md), [US-13](US-13-close-an-event.md) §6, [283](283-remaining-nfr-checks.md) §8, [US-58](US-58-check-in-at-the-venue.md); [API outline](../Technical/api-outline.md) §7.4 (`EventChanged`).
> **Base:** `main` at `cf5d6c6`.

## 1. Source

**Outcome:** what the terms promise becomes true. They say that help requests and reports go 30 days after the event ends, and nothing deletes either. Check-ins are deleted 30 days after the event is *closed*, which is optional, so an event nobody closes keeps them for ever.

**This PR:** one rule for the three kinds of data, counted from the event's **end date** (D1) or from an earlier closure (D13), a retention job in Reports, and the same rule in the job Events already has. **Not in it:** closing an event automatically, `Suspended → Closed`, a change to the terms, account deletion (US-05).

| # | Acceptance criterion | Tests (names start with `346 AC-n`) |
|---|---|---|
| AC-1 | Given an event that ended more than 30 days ago, by its end date or by an earlier closure, when the Reports job runs, then its help requests keep only anonymous statistics, whatever the event's status | `EventRetentionIT` |
| AC-2 | Given the same event, when the job runs, then its community reports are deleted, with their history and their checks | `EventRetentionIT` |
| AC-3 | Given an event still inside the 30 days, or one whose end is not known, when the job runs, then nothing of it changes; a new end date moves the limit | `EventRetentionIT`, `LocalCopiesIT` |
| AC-4 | Given check-ins of an event, when the Events job runs, then the same rule decides, and a closure before the end date only makes it earlier | `CheckInRetentionIT` (Events) |
| AC-5 | Given an event, when its EventAdmin moves the end date back to a day that has passed, then it is refused and nothing changes; added in the review | `EventServiceTest`, `EditEventIT` (Events) |

## 2. Quality gates

The gates of [#194](194-reports-postgres-outbox.md) §2 for `backend/reports` and of the [README](README.md) for `backend/events`, unchanged: `mvn verify` green, JaCoCo ≥ 90 % lines and branches, PIT ≥ 80 % on `domain` and `application`, Testcontainers with the production migrations, `ContractIT`, the `ci.yml` smoke, `DocumentationIT`, the diff guard, an independent review, and green CI with SonarQube. No new endpoint; the edit of an event has one more `400` (D14).

## 3. Decisions

**All of them were approved by the team** in the [meeting of 31 December 2026](../Meetings/2026-12-31-approval-of-proposed-decisions.md). The issue asked for a decision with a record because the terms are live.

| # | Decision | Options weighed and why |
|---|---|---|
| D1 | **The 30 days count from the event's end date, and need no closure**, for help requests, reports and check-ins (an earlier closure only brings them forward, D13) | (a) From the closure, as today: closing is optional (US-13), so an event never closed would keep the data for ever. (b) A job that closes finished events: it changes the state machine and has to settle `Suspended → Closed` first. (c) **The end date**: every event has one, it needs no one to act, and *30 dias depois do fim do evento* is what the terms say. The terms need no change: for reports and help requests they say *fim do evento*, and D13 keeps what they say of check-ins |
| D2 | **Whole days in Europe/Lisbon.** The end date is a local date (US-06) and the event lasts to the end of it. Day 30 after it is still kept; the data goes on the first run of day 31. An event that ends on 9 May keeps its data through 8 June and loses it on 9 June | An exact instant would need an end time, which events do not have. Counting the day in UTC would start the deletion an hour early in summer. Rounding goes in favour of keeping, since a deletion cannot be undone |
| D3 | **The event's status does not hold the deletion back**: Published, Suspended and Closed all follow the end date | The promise is to the participant, who does not control the status. This replaces *"an old end date or a suspension cannot trigger cleanup"* of [283](283-remaining-nfr-checks.md) §8 |
| D4 | **A record is also at least 30 whole days old.** Each request, report, check-in and message is only touched if it was itself made before the first day still kept | An event not closed still takes help requests after its end date (US-13 gates on the status). Without this, a request sent on day 40 would lose its text within minutes, while someone is waiting for help. It also limits the damage of an end date typed wrong (US-10): what was sent in the last 30 days survives it |
| D5 | **Reports keeps the end date and the closure in its copy of the event** (`event_copy.end_date` and `closed_at`, `V15`), read from `EventChanged`, which Events already sends: `payload.dates.end`, and the `occurredAt` of the message with status `Closed`, which is final. A newer version replaces the end date, so a changed date moves the limit at once; a message without dates keeps the last one known, and the first closure stays | No contract changes for the producer. Asking Events over REST would couple the two services at runtime (ADR-004) |
| D6 | **No known end, no deletion.** A copy written before `V15` has neither date until the event's next change. An event that never changes again needs the one-off update of [local delivery](../Technical/local-delivery.md) | Guessing a date could delete too early, and that cannot be undone. All stored data is synthetic (assessment M-13), so a job to backfill it is not worth its cost |
| D7 | **An extended event does not get data back.** If the end date moves later after the deletion, the new date only counts for what is still stored | There is no copy to restore from, on purpose |
| D8 | **What stays of a help request** is what US-05 keeps: category, priority, status, times, teams, and the triage state with its suggested category and priority. The requester, the text, the map point with its source and accuracy, the retry key and the AI's reason go. **Beyond US-05**, its history and its field tasks are deleted too: they hold the `sub` of accounts that still exist | The assessment lists the *triage suggestion* among what is deleted. Its two codes say nothing about a person and measure the AI, and one anonymised shape instead of two keeps every reader working, so §7 now says so |
| D9 | **A request still open becomes `Closed`**, with a new version and time; one already closed keeps its own. The row's `requester_deleted_at` holds when it was anonymised | The database and the domain only accept an anonymised request that is `Closed` (US-05 D13): nobody can attend a request with no text and no place. The cost is that the statistics do not tell it was never closed |
| D10 | **Reports are deleted whole**, by the foreign keys' cascade with their history and checks | The terms promise no statistics for reports. Badges keeps its credit (assessment §7) |
| D11 | **The local outbox goes too.** Its rows name the account that asked for help next to the request's id, which would undo D8. `HelpRequestSubmitted` goes in any state, as nothing can use it after the triage deadline of 30 s. The two report events go only once published | A confirmation not published yet is a badge credit still owed to the reporter; it goes on the first run after it is sent |
| D12 | **Every 10 minutes, one transaction, idempotent.** A run that finds nothing writes nothing. A failure rolls back everything, and the next run catches up, also after days switched off. A run that changed something logs one line with totals and a correlation id | Same shape as the job in Events, which stays at one minute. The rule works in days, so 10 minutes is prompt enough. Reports gets a scheduler thread per job (`spring.task.scheduling.pool.size=4`: outbox, report expiry, retention and the AI's keep-loaded, which can take 20 s): with the one it had, a long clean-up would hold the outbox, and a new request would miss its triage (found by the independent review) |
| D13 | **The closure, if it came first**, in both services and in the same whole days. `CheckInRetentionJob` (Events) now also reads `event.end_date`, and still counts from an earlier closure; Reports does the same with `closed_at` | The issue asks for one rule for the three kinds, so an event never closed must follow its end date. But the live terms promise check-ins *30 dias após o encerramento do evento*: counting only from the end date would keep those of an event cancelled and closed early for longer than promised (found by the independent review). The change in Events is a commit of its own, so its owner can take it out if the team refuses D1. **Reports, from the review of 31 December 2026:** it counted only from the end date, so an event planned until 30 September and closed on 5 May would have kept its help requests, which can describe someone's health, until 31 October |
| D14 | **`PATCH /events/{eventId}` refuses, with `400`, an end date moved back to a day that has passed** (Europe/Lisbon). The same date sent again, a later one, and today are accepted | A mistyped year deleted the data of a long event within minutes, for good. Refused where it is written, it protects both services, and any date still accepted leaves at least 30 days to notice the mistake. An event that ended early is closed (US-13), which D13 already counts from. *A confirmation in the page:* it does not protect the API. *A grace period in the jobs:* one more date to keep in both services. *Refuse every past date:* an event that is over could no longer have its date corrected to a later one |

## 4. Features (build order)

| # | Feature | Tests |
|---|---|---|
| F1 | `V15`, `EventState.endDate` and `closedAt`, the listener and the consumed JSON Schema (D5) | `LocalCopiesIT`, `ContractIT` |
| F2 | Reports: `EventRetention`, its adapter and `EventRetentionJob` (D1 to D4, D8 to D12) | `EventRetentionIT` |
| F3 | Events: the rule of `CheckInRetentionJob` (D13) | `CheckInRetentionIT` |
| F4 | Documentation: assessment §7, NFR-19, API outline §7.4, local delivery, specs 283, US-13 and US-58, `CHANGELOG.md` | `DocumentationIT` |

## 5. Edge-case matrix

| Case | Expected | Test |
|---|---|---|
| The last microsecond of day 30, and the first instant of day 31, in Lisbon in summer time | Kept; then deleted | `EventRetentionIT` · `346 AC-1 the content stays through day 30 after the end date and goes on day 31` |
| Published, Suspended and Closed events, all ended | The same for the three | `EventRetentionIT` · `346 AC-1 an event that was never closed, or is suspended, follows its end date too` |
| An event closed before its end date, on the last microsecond of a day and on the next one | 30 days after the closure, by the day it fell on; a later message does not move it | `EventRetentionIT` · `346 AC-1 an event closed before its end date counts from the closure` |
| Everything a request holds | Only the statistics of D8 stay; no history, task or outbox row names an account | `EventRetentionIT` · `346 AC-1 a help request keeps only its anonymous statistics` |
| A request still open, one closed, one already anonymised by US-05 | Closed now; its own times; its deletion time stays and its tasks go | `EventRetentionIT` · `346 AC-1 an open request is closed, and an earlier anonymisation keeps its time` |
| The job runs again | Nothing changes and nothing is logged | `EventRetentionIT` · `346 AC-1 a second run changes nothing and logs nothing` |
| The log | One line with totals and a correlation id, no account, event or text | `EventRetentionIT` · `346 AC-1 a run logs totals and a correlation id only` |
| A failure half way | Nothing is deleted; the next run does it all | `EventRetentionIT` · `346 AC-1 a run that fails deletes nothing` |
| Reports in every status, with history and a check | All deleted | `EventRetentionIT` · `346 AC-2 reports are deleted with their history and checks` |
| Report messages in the outbox | The published ones go, the one still to send stays until it is sent | `EventRetentionIT` · `346 AC-2 a confirmation still to be sent stays until it is published` |
| A request and a report made after the end date | Each keeps its own 30 days | `EventRetentionIT` · `346 AC-3 what was sent after the event ended keeps its own 30 days` |
| Another event, and an event with no known end date | Untouched | `EventRetentionIT` · `346 AC-3 an event inside the 30 days, or with no known end date, is untouched` |
| The end date moves later, or earlier | The limit moves with it | `EventRetentionIT` · `346 AC-3 a changed end date moves the limit` |
| `EventChanged` with a date, with a newer one, a stale one, none, an invalid one; with `Closed` | Stored; replaced; ignored; kept; dead-lettered; the closure's time stored | `LocalCopiesIT` · `346 AC-3 EventChanged keeps the event's end date and its closure` |
| Check-ins: day 30 and day 31, again, both outbox states, orphaned messages | Kept; deleted; nothing more | `CheckInRetentionIT` · `346 AC-4 check-ins stay through day 30 after the end date and go once on day 31` |
| A long run while a help request is sent | The outbox has its own thread | `EventRetentionIT` · `346 AC-1 a long run does not hold the outbox or the expiry job` |
| Check-ins: published, suspended and closed; a recent end date; a recent check-in | The end date decides, and the check-in's own age | `CheckInRetentionIT` · `346 AC-4 an event that was never closed follows its end date` |
| Check-ins of an event closed before its end date | 30 days after the closure | `CheckInRetentionIT` · `346 AC-4 an event closed before its end date counts from the closure, as the terms say` |
| The end date moved to yesterday in Lisbon while it is still that day in UTC, to a year before, and earlier in an event that is over; to today; unchanged; to a later day that has passed | `400`, nothing stored or published; accepted | `EventServiceTest` · `346 AC-5 an end date is not moved back to a day that has passed` |
| The documentation | The changed documents say it and the tests named here exist | `DocumentationIT` · `346 AC-1 the assessment, the NFRs and the changelog have the rule, and every test its spec names exists` |

## 6. Handoff

- **G1, G2 (29 December 2026):** `mvn verify` green. Reports: 319 unit and 469 integration tests, JaCoCo 99.0 % lines and 97.6 % branches, PIT 521 of 521. Events: 511 and 1011, 99.7 % and 99.0 %, PIT 461 of 474. The scheduler threads and their test came after the full run in Reports; `EventRetentionIT` and `DocumentationIT` were run again with them, and the pull request's CI runs everything.
- **No local baseline and not strictly test first.** A load test was running on the machine, so code and tests were written together before any build, and `main`'s own green CI is the baseline. To show that the tests catch a wrong rule, each of these was broken on purpose and put back: the day limit (`<=`), a record's own age (D4) and the earlier closure (D13). Each made its test fail.
- **G3, G4:** no endpoint changes. `EventChanged` keeps the producer's schema; only what Reports reads of it grew.
- **G5:** the smoke was not run locally; the *Build and check the stack* job of the pull request is the evidence.
- **G6:** guard against `cf5d6c6`: no blocking finding; census 2602 → 2618 test declarations. `CheckInRetentionIT` was rewritten because its rule changed: a published or suspended event used to be left alone and now follows its end date.
- **G8, independent review:** two findings, both fixed: check-ins of an event closed early (D13) and the single scheduler thread (D12).
- **Review of the pull request (31 December 2026):** Reports now counts from an earlier closure too (D13), and the scheduler has a thread for each of its four jobs (D12). An end date moved back to the past is refused (D14).

### Open points for the team

- **Existing volumes** need the one-off update of [local delivery](../Technical/local-delivery.md) for events that will not change again (D6).
- **A mistyped end date can no longer delete data at once** (D14). What is left: a wrong date still in the future, or one given when the event is created, counts as any other, so there are 30 days to correct it, and D4 keeps what is under 30 days old.
- **An event nobody closed keeps taking help requests** after its end date. D4 keeps them safe, and on 31 December 2026 the team kept it so ([meeting record of 31 December 2026](../Meetings/2026-12-31-approval-of-proposed-decisions.md) §4, question 4): only the closure ends them.
