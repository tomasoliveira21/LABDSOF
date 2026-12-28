# US-38 · Mark a shuttle delayed or cancelled

> **Issue:** [#99](https://github.com/tomasoliveira21/LABDSOF/issues/99) · **Type:** user story (F9, transport information and external integration) · **Services:** Transports · **Owner:** Tiago Teixeira · **Spec rules:** [README](README.md)
> **Sources:** issue #99; [`features.md`](../Product/features.md) US-38 and US-39 (which shows the change with its time), §4.2 (permissions); the [Sprint C planning record](../Meetings/2026-12-15-sprint-c-planning.md) §1; [API outline](../Technical/api-outline.md) §5 (`/delay` and `/cancel`, and *shuttles are internal data: they are shown even when the source is down*, scenario D2); the [domain model](../Technical/domain-model.md) (`TransportOption`, `TransportDeparture.expectedAt`); the Transports specs [#193](193-transports-service.md), [US-41](US-41-see-next-buses-home.md) (D3, D15: the access and the log line) and [US-37](US-37-shuttles-and-stops.md) (D4 to D10: the writes this story joins).
> **Base:** `feature/98-shuttles-and-stops` (PR #303, US-37), stacked as the specs README says; rebased onto `main` once it is merged.
> **Decided by the owner on 20 December 2026:** the status is stored on the option, with the time and who changed it, and the delay fills each departure's `expectedAt` (D1); `delayMinutes: 0` clears a **cancellation** too, so a mis-click has a way back (D4); these two writes carry no `version` (D5).

## 1. Source

**Story:** as an **EventAdmin** (or a member with `Transport.Edit`, P3 · Sofia), I want to mark a shuttle as delayed or cancelled, so that participants do not wait for nothing.

**This PR:** the two operations the API outline §5 gives this story — `POST …/transport-options/{optionId}/delay` and `…/cancel` — storing the change with the time it was made and who made it, and filling each departure's `expectedAt` from the delay so US-39 can show it without recomputing. Shuttles are internal data, so this works whatever the bus source is doing (scenario D2).

| # | Acceptance criterion | Tests |
|---|---|---|
| AC-1 | Given I mark a shuttle as delayed or cancelled, then the change is stored with the time it was made *(issue)* | `ShuttleStatusTest`, `ShuttleStatusIT`, `TransportOptionDataIT` |
| AC-2 | A delay of 0 clears it, and the shuttle is scheduled again *(API outline §5: "`0` clears it")* | `ShuttleStatusTest`, `ShuttleStatusIT` |
| AC-3 | Another event's user cannot change the event's transport data: a user who is not a member, an unknown event and a suspended event get the same `404` *(DoD, authorisation)* | `ShuttleStatusIT` |
| AC-4 | Each change is logged with the correlation id *(DoD, structured logs)* | `ShuttleStatusIT` |

## 2. Quality gates

The gates of the [specs README](README.md) apply to `backend/transports`, as in #193, US-40, US-41 and US-37: JaCoCo 90 % of lines and branches, PIT 80 % on `domain` and `application`, Testcontainers PostgreSQL and RabbitMQ with the production migrations, and the security checks on both new operations.

## 3. Decisions

| # | Decision | Why |
|---|---|---|
| D1 | **The status lives on the option.** A Flyway `V4` adds `status` (`Scheduled`, `Delayed`, `Cancelled`), `delay_minutes`, `status_note`, `status_changed_at` and `status_changed_by` to `transport_option`, and a delay writes each departure's `expected_at` as `scheduled_at + delay`. An option with no status change yet reads as `Scheduled` (the `V4` default), so no row has to be touched by the migration | AC-1 asks for the change *and its time*. Storing `expectedAt` is what the domain model and the contract already declare for a departure, and it keeps US-39 from having to add the minutes itself in two places (its page and its API). **Changed by [#331](331-delay-per-departure.md) D1, D2 and D5:** a delay names the departures it is for and writes only their `expected_at`; `delay_minutes` is the longest of them, and the status follows from the departures |
| D2 | **Shuttles only.** `/delay` and `/cancel` on an `ExternalBus` option answer `400`, as the `PATCH` of US-37 D6 answers a bus route that carries departures | The source gives live positions, not a timetable we could delay (O6, API outline §5). A `400` is the same answer US-37 gives for a field that belongs to the other mode |
| D3 | **The delay:** `delayMinutes` 0 to 1440 (the contract's bounds; anything else is `400`), an optional `note` of 1 to 200 characters as sent, then trimmed, blank or control characters `400`, as every other text of this service. The answer is `200` with the option, its status, its delay and the departures with their `expectedAt` | A day is the longest delay that still means anything for a festival shuttle; beyond it the team cancels. The note is what the backoffice shows the team ("waiting for the driver"), never the participant: US-39 shows the delay and the time, not the note, until a story asks for it |
| D4 | **`delayMinutes: 0` clears a cancellation too**, not only a delay: the shuttle goes back to `Scheduled`, with the time of that change. Cancelling an already cancelled shuttle is `200` and changes nothing but the time it was last decided; delaying a cancelled one is therefore how it is brought back, after a `0` | **Decided by the owner on 20 December 2026.** The API outline says "`0` clears it", and a team that cancelled by mistake must have a way back: the alternative — removing the shuttle and adding it again (US-37) — loses its stops and departures, and nothing else in the backlog brings a cancellation back. The option considered and rejected was a third operation (`/reactivate`), which the API outline does not declare and which would mean a contract change nobody asked for |
| D4a | **The cancellation is guarded in the write itself**, not only in the domain: the `UPDATE` carries `AND NOT (status = 'Cancelled' AND :delays)`, and no rows means a `409`. A **cancellation keeps the team's note**, since `/cancel` carries no body to replace it | Added in the review of #304. The domain checked `isCancelled()` on the read taken **before** the `event_copy FOR UPDATE` lock, so a cancellation committed in between was overwritten with a `200` and the `409` of D4 never happened. Dropping the note lost a line such as "driver stuck", set with the delay that came first, and `0` could not bring it back |
| D5 | **No `version` on these two writes**, and they leave the option's `version` alone, since they change none of the fields the `PATCH` of US-37 replaces (the name, the stops, the departures' destinations and times). Unlike that `PATCH`, `/delay` and `/cancel` state an intent about one field, and the last one wins, with the time and the member recorded | A member who cancels a shuttle means it whatever they read a second ago; refusing their click because a colleague wrote a note meanwhile would be noise. The record of who decided what and when is what the team needs afterwards (AC-1), and US-37's `PATCH`, which can overwrite the stops and the departures, keeps its version. A `PATCH` of US-37 reinserts the departures, so the **expected times are worked out again from the stored delay** under the same lock, and both writes answer with the row **read again after the write**. **Changed by [#331](331-delay-per-departure.md) D7:** a `PATCH` keeps the delay of each departure whose destination and time it leaves as they were, and one with a new time or destination starts on time; nothing is worked out again from `delay_minutes` |
| D6 | **Who may write, and in which order the answers come:** exactly US-41 D3 and US-37 D8 — an active EventAdmin, or an active member of a team that is not deleted with `Transport.Edit`; `403` without it; `404` for a non-member, a removed member, an unknown event, a suspended event and an option of another event; `409` for a closed event, its status read again under the lock. Order: `401`, `400`, `404`, `403`, `409` | The same data and the same answers as the three writes of US-37: a rule invented here would be a second rule to maintain |
| D7 | **Logs:** one `INFO` line per change, with the correlation id, `eventId`, `optionId`, the new `status`, `delayMinutes` (**left out**, not `"null"`, on a clear or a cancel) and the caller's `userId` — never the note, which a member writes freely | AC-4, and the line US-37 D10 and US-41 D15 write. Free text is kept out of the logs as M-10 asks |

## 4. Features (build order)

| # | Feature | Tests |
|---|---|---|
| F1 | Domain: the status, the delay and its bounds, the expected times it writes, and the two transitions (D1 to D4) | `ShuttleStatusTest` |
| F2 | Persistence: `V4`, the status write under the event's lock, the departures' `expected_at` (D1, D6) | `TransportOptionDataIT`, `MigrationIT` |
| F3 | The two operations: use case, controller, contract, log line (D2 to D7) | `TransportOptionServiceTest`, `ShuttleStatusIT`, `ContractIT` |
| F4 | Smoke and documents (CHANGELOG, API outline §5, `local-delivery.md`, the domain model's `TransportOption`) | `transports_smoke.py` |

## 5. Edge-case matrix

| Case | Expected | Test |
|---|---|---|
| A shuttle with two departures delayed by 15 min | `200`, status `Delayed`, both `expectedAt` 15 min later, the time stored | `ShuttleStatusIT`, `TransportOptionDataIT` |
| `delayMinutes` 0 after a delay; 1440; 1441; −1; absent | Cleared and `Scheduled` / `200` / `400` / `400` / `400` | `ShuttleStatusTest`, `ShuttleStatusIT` |
| A note of 200 characters; of 201; blank; with a control character | `200` / `400` / `400` / `400` | `ShuttleStatusTest`, `ShuttleStatusIT` |
| Cancelling, then cancelling again | `200` both times; one `Cancelled`, the second time recorded | `ShuttleStatusIT` |
| Delaying a cancelled shuttle; clearing it with 0 | `409` / `200` and `Scheduled` again | `ShuttleStatusTest`, `ShuttleStatusIT` |
| A delay cleared on a shuttle with no departures | `200`, nothing to update | `ShuttleStatusIT` |
| `/delay` and `/cancel` on a bus route | `400` each | `ShuttleStatusIT` |
| An option of another event, an unknown one, one already removed | The same `404` | `ShuttleStatusIT` |
| Not a member; unknown event; suspended event | The same `404` | `ShuttleStatusIT` |
| Closed event; an event closed between the access check and the lock | `409` each | `ShuttleStatusIT`, `TransportOptionDataIT` |
| A member without `Transport.Edit`; a member of a deleted team that had it | `403` each | `ShuttleStatusIT` |
| No token, expired token, wrong signature, issuer or audience; a malformed option id | `401`; `400` | `ShuttleStatusIT`, `SecurityIT` |
| A change is logged once, and the note is never in the logs | One `INFO` line with the correlation id | `ShuttleStatusIT` |

## 6. Out of scope

- Showing the delay or the cancellation to the participant or the team (US-39, #100), and the backoffice buttons, which the web app builds (what they need is on #99).
- Telling participants that a shuttle changed (no notification exists in the product; US-44 announcements are their own story).
- A delay on an external bus route, and anything predicted from the bus source (O6).
- The reason for the delay shown to participants: the note is for the team (D3).

## 7. Handoff and changelog

- **20 December 2026 · Spec.** Written before the code, from the issue and the API outline §5, on top of the writes of US-37. The decisions the issue left open are D1 (where the status lives), D4 (how a cancellation is undone) and D5 (no version on these writes).

- **20 December 2026 · Backend (F1 to F4).** The status, the two operations, the smoke and the documents. Three calls made while building:
  - **A cancellation leaves the expected times as they were** (the domain and the write agree): nobody waits for a cancelled shuttle, and clearing them would lose what the delay said if the cancellation is undone with a `0`.
  - **The delay parameter is cast in SQL** (`CAST(:delayMinutes AS integer)`): PostgreSQL cannot infer the type of a `NULL` parameter, and clearing a delay sends one — a `500` the first run of `ShuttleStatusIT` caught.
  - **A delay outside its bounds answers the contract's own `Invalid request content.`**, as the missing `version` of US-37 does: the `minimum`/`maximum` of the contract are checked before the domain's own message. The domain check stays as the guard for any caller that is not the generated controller.
  - Clean `mvn verify`: JaCoCo above 90 % of lines and branches, PIT 267 of 275 mutations killed (97 %). After the review round: 315 unit and 415 integration tests, PIT 284 of 297 (96 %).

- **22 December 2026 · Review round (#304).** Merged #98 after its own review round, then took the five findings of António Guerra and Bruno de Abreu Lopes. Three of them were races or losses of data that the tests of 20 December did not reach:
  - **A `PATCH` wiped a delayed shuttle's expected times** (both High findings' first half). `change` deletes and reinserts the departures from the request, which carries no `expectedAt`, so the row still read `Delayed 15` while every departure read as on time — and US-39 D1 trusts `expected_at` instead of recomputing it. Both the write and the domain's `changed()` now apply the stored delay. The write's statement is the one `setStatus` already ran, so the two cannot drift apart.
  - **A delay could undo a cancellation it never saw** (D4a): the domain's check ran before the lock. Guarded in the `UPDATE`, with a new `Write.CANCELLED` mapped to the `409` of D4.
  - **The `200` described the object built before the lock** (D5): both writes now answer with `find()` after the write, so a concurrent `PATCH`'s departures are not reported as the old ones.
  - **A float or a string was read as an integer.** Jackson 3.1.7 truncates `0.5` to `0` and reads `"0"` as `0`, and D4 makes `0` clear a cancellation — so a cancelled shuttle went back to `Scheduled` with a `200` where the contract promises a `400`. The web mapper now refuses both coercion shapes for every integer, not only this field.
  - A cancellation keeps the team's note (D4a), and the log leaves `delayMinutes` out instead of writing the string `"null"` (D7).

- **23 December 2026 · Changed by [#331](331-delay-per-departure.md).** One delay for the whole shuttle also delayed the departures that had already left, and made the buses on time look late. Each departure now holds its own delay (D1, D5). `0` with no departure named still clears everything, a cancellation included (D4), and the log line also says how many departures were named (D7).
