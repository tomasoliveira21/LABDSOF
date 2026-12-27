# #331 · A delay belongs to a departure, not to the whole shuttle

> **Status:** approved by the owner on 23 December 2026 (D1 to D8, as built), and agreed by the two owners below.
> **Issue:** [#331](https://github.com/tomasoliveira21/LABDSOF/issues/331) · **Type:** task (bugfix) · **Services:** Transports and the web app · **Owner:** António Guerra · **Spec rules:** [README](README.md)
> **Sources:** issue #331; the specs [US-37](US-37-shuttles-and-stops.md) (D4, D6), [US-38](US-38-shuttle-delayed-or-cancelled.md) (D1, D3 to D7) and [US-39](US-39-see-event-shuttles.md) (D10 and §7, *Final review*); the review of PR #324; [ADR-003](../Technical/adr/0003-database-and-data-ownership.md) point 4 (*expand and contract*).
> **Decided by the owner on 23 December 2026:** a delay per departure (D1), because several buses run on one shuttle's timetable at the same time and usually only one of them is late.
> **Agreed by** ([record of 27 December 2026](../Meetings/2026-12-27-delay-per-departure-agreements.md))**:** **Tiago Teixeira**, since this replaces US-38 D1 and part of its D5, and **Tomás Oliveira**, for the participant's page (D6).

## 1. Source

**The problem.** US-38 stores one delay per shuttle and applies it to every departure. Two things go wrong:

1. **A departure that already left is delayed too** (#331). The 22:00 leaves on time; at 22:50 the team marks 60 minutes for the next one; the page shows `às 23:00 (em vez das 22:00)`, and someone waits for a shuttle that has gone.
2. **One late bus makes the others look late.** With several buses on one timetable, marking the 23:00 as late also moves the 23:20, which is on time, so someone may miss it. A second delay also replaces the first.

**The outcome.** The team says which departures are late. Every other departure keeps its time, and any delay it already had.

| # | Acceptance criterion | Tests (name starts with `#331 AC-<n>`) |
|---|---|---|
| AC-1 | Given a departure left on time, when the team delays a later one, then the first keeps its time | `ShuttleStatusTest`, `ShuttleStatusIT`, `shuttleView.test.mjs` |
| AC-2 | Given a departure is late and still to leave, when the team delays it after its scheduled time, then it gets the delay | `ShuttleStatusIT`, `shuttleView.test.mjs` |
| AC-3 | Given one departure is 30 min late, when the team marks another as 10 min late, then each keeps its own delay | `ShuttleStatusTest`, `ShuttleStatusIT` |

**Not goals:** knowing which bus makes which departure, detecting by itself that a shuttle left, and predicting a delay.

## 2. Quality gates

The gates of the [specs README](README.md), applied to `backend/transports` as in US-37 to US-43. The web app's pure functions get `node --test` tests, which the image build runs, and the page is checked in a browser on the local stack.

## 3. Approaches considered

| Approach | For | Against |
|---|---|---|
| **A. "Late from this departure on"**: one extra time on the shuttle | Smallest change; keeps one delay per shuttle | Fixes problem 1 only. With several buses, those on time still look late, and a second delay replaces the first |
| **B. A delay per departure** (chosen) | Fixes both problems | Changes the request, how a `PATCH` keeps a delay, and the page's status line |
| **C. Mark each departure as left** | A delay needs no extra choice | One tap per departure all night, and the bug is back when someone forgets. Does not fix problem 2 |

Comparing the scheduled time with the clock was ruled out by the issue: at 22:10 it cannot tell a 22:00 that left from one that is still waiting.

## 4. Decisions

| # | Decision | Why |
|---|---|---|
| D1 | **Each departure holds its own delay**, as the `expectedAt` it already has. A delay writes `expectedAt` only on the departures it names. **No migration:** `transport_departure.expected_at` exists since `V1` | Rows delayed under the old rule stay valid, and the previous image still reads the database (ADR-003) |
| D2 | **The request names the departures:** `POST …/delay` takes `{ delayMinutes, departures: [{ destination, scheduledAt }], note }`. With `delayMinutes` 1 to 1440, at least one departure is required, otherwise `400`. A repeated one is `400` | Destination and time are what makes a departure unique in a shuttle (US-37 D4). Its id is not in the API and changes with every `PATCH`. An optional list that meant *all of them* would bring the bug back when a caller forgets it. No screen calls `/delay` yet, only the tests and the smoke |
| D3 | **A named departure that the shuttle does not have is `409`, and nothing is written.** This is checked under the event's lock | A colleague changed the timetable meanwhile, so the caller must read it again, as for a stale `PATCH`. The review of #304 showed that a check before the lock is not enough |
| D4 | **`delayMinutes: 0`:** with departures, clears the delay of those; without any, clears every delay and a cancellation, as today (US-38 D4). On a cancelled shuttle, any request that names departures is `409` | One late bus that recovers must not clear the others. The way back from a wrong cancellation stays the same |
| D5 | **The shuttle's status follows its departures.** Unless it is cancelled, it is `Delayed` while at least one departure has a delay, and `Scheduled` otherwise. `delayMinutes` in the answer becomes the **longest** of those delays. Both are worked out under the lock, after a delay and after a `PATCH`. **Added while building:** a `PATCH` that leaves no late departure is itself the status change, so it is stored with its own time and author, and the note, which was about the delay that is gone, is cleared. One that leaves another departure late keeps all three | `V4` requires the minutes on a `Delayed` row, so the column stays filled and the previous image keeps working. The time, the author and the note stay one per shuttle, for the last status change (US-38 AC-1) |
| D6 | **The page:** the status line `Atrasado 15 min` becomes **`Com atrasos · atualizado às 22:50`**, shown only while one of the listed departures is late. When the late one has left, the card reads `Atualizado às …` again. The departure lines do not change: `Campanhã · às 23:30 (em vez das 23:00)` | One number no longer describes the shuttle, and each late departure already shows both times |
| D7 | **A `PATCH` keeps the delay of each departure whose destination and time are unchanged.** One with a new time or destination, or a new one, starts on time. The delays are read under the lock, not from the request's earlier read | **This changes US-38 D5**, where a moved departure kept the shuttle's delay. Without an id, a moved departure and a new one look the same, and a time the team has just typed is the best one known |
| D8 | **The log line** of US-38 D7 also carries how many departures were named, never their destinations | US-37 D10 |

**The request**, for the 23:00 to Campanhã, 30 minutes late (22:00 UTC is 23:00 in Lisbon in May):

```json
{ "delayMinutes": 30, "note": "flat tyre",
  "departures": [ { "destination": "Campanhã", "scheduledAt": "2027-05-08T22:00:00Z" } ] }
```

**The page**, read at 22:50:

```text
Shuttle Campanhã
Com atrasos · atualizado às 22:50
Campanhã · às 23:20
Campanhã · às 23:30 (em vez das 23:00)
Campanhã · às 23:40
```

## 5. Features (build order)

| # | Feature | Tests |
|---|---|---|
| F1 | Domain: the departures a delay names, the clear, the status that follows them, the change that keeps them (D1, D2, D4, D5, D7) | `ShuttleStatusTest` |
| F2 | Persistence: the same rules under the event's lock (D3, D5, D7) | `TransportOptionDataIT` |
| F3 | The operation: contract, controller, `409`, log line (D2, D3, D8) | `TransportOptionServiceTest`, `ShuttleStatusIT`, `ContractIT` |
| F4 | The page and the US-39 mockup (D6) | `shuttleView.test.mjs`, the browser check |
| F5 | `transports_smoke.py` (its `/delay` call must name a departure) and the documents: US-38 D1 and D5, US-39 D10 and §7, the API outline §5, the domain model, `CHANGELOG.md`, and a meeting note with the agreement of the two owners | `transports_smoke.py` |

## 6. Edge-case matrix

| Case | Expected | Test |
|---|---|---|
| The 22:00 left; the 23:00 delayed by 60 at 22:50 | The 22:00 keeps its time and is not on the page | `ShuttleStatusIT`, `shuttleView.test.mjs` |
| The 22:00 still waiting; delayed by 30 at 22:10 | Shown `às 22:30 (em vez das 22:00)` | `ShuttleStatusIT`, `shuttleView.test.mjs` |
| The 23:00 delayed by 30, then the 23:20 by 10 | Both delays kept; `delayMinutes` 30 | `ShuttleStatusTest`, `ShuttleStatusIT` |
| The same departure delayed by 30, then by 45 | 45, counted from its scheduled time | `ShuttleStatusTest` |
| Two members delay different departures at the same time | Both kept | `TransportOptionDataIT` |
| `delayMinutes` 15 with no `departures`, or an empty list | `400` | `ShuttleStatusTest`, `ShuttleStatusIT` |
| A repeated departure; an empty one; 51 of them | `400` each | `ShuttleStatusTest`, `ShuttleStatusIT` |
| A delay on a shuttle that has no departures | Always refused: none named is `400`, one named is `409`. Today it is `200` | `ShuttleStatusIT` |
| One known and one unknown departure; one a `PATCH` moved before the lock | `409`, nothing written | `ShuttleStatusIT`, `TransportOptionDataIT` |
| `0` for one of two late departures; then for the other | Still `Delayed`; then `Scheduled` | `ShuttleStatusTest`, `ShuttleStatusIT` |
| `0` with no departures on a delayed shuttle; on a cancelled one | Every delay cleared; `Scheduled` again | `ShuttleStatusTest`, `ShuttleStatusIT` |
| `0` or `15` naming a departure of a cancelled shuttle | `409` | `ShuttleStatusTest`, `ShuttleStatusIT` |
| A `PATCH` that renames the shuttle; that moves the late departure; that removes the only late one | Delay kept; that departure on time; `Scheduled` | `ShuttleStatusTest`, `TransportOptionDataIT` |
| A delay committed between a `PATCH`'s read and its lock | The delay is kept | `TransportOptionDataIT` |
| The late departure has left and the next ones are on time | `Atualizado às …`, not `Com atrasos` | `shuttleView.test.mjs` |
| A shuttle delayed before this change | Reads as before, each departure with its delay | `TransportOptionDataIT` |

## 7. Out of scope

- **The backoffice form to mark a delay.** It does not exist, and no open issue covers it (#98 and #99 are closed). It needs its own issue, a mockup and an owner. It can offer *this and all later ones* as a shortcut that names them all, and should say that moving a late departure clears its delay (D7).
- **Cancelling one departure.** `/cancel` is still for the whole shuttle; the team can remove a departure with the `PATCH`.
- A note, a time or an author per departure (D5).

## 8. Handoff and changelog

- **23 December 2026 · Draft.** Written before the code, from the options weighed with the owner. Waiting for the owner's approval, then for the agreement of the owners of US-38 and of the web app.
- **23 December 2026 · Built.** F1 to F4, `transports_smoke.py` and the documents of F5. The meeting note of F5 is not written: the agreements of Tiago Teixeira and Tomás Oliveira are still needed. Calls made while building:
  - `TransportOptions.findForWriting` reads the option under the event's lock, so the rules of D3, D5 and D7 stay in the domain and work on the row that is replaced. `applyDelayToDepartures`, which gave the shuttle's delay to every departure, is gone.
  - A `PATCH` that leaves no late departure is itself the status change (D5).
  - A `PATCH` records its author as who changed the status only when the status moves.
- **23 December 2026 · Checks.** `mvn -f backend/transports/pom.xml clean verify` without PIT: 349 unit and 508 integration tests, none failing or skipped, JaCoCo 1542/1549 lines and 651/668 branches. PIT, run apart on a copy of the module: 333/346 mutations killed (96 %), none of the survivors in the domain classes. Against the old rule, 12 of the 25 tests of `ShuttleStatusTest` failed. The web app passes 112 `node --test` tests, the type check and the build. On the local stack `transports_smoke.py` passes. The other smokes were not run; `ci.yml` runs them on the pull request.
- **23 December 2026 · Browser check** on the local stack, signed in as Rita, with five shuttles entered and delayed through the API as Sofia, the EventAdmin:
  - The case of the issue, with the 13:06 already gone and the 13:21 marked 60 min late at 13:11: the 13:06 is not on the page, the 13:41 keeps its time, and the late one reads `às 14:21 (em vez das 13:21)`.
  - A 13:01 still waiting, delayed by 30 at 13:11: `às 13:31 (em vez das 13:01)`.
  - A late departure left at 13:15: with the next poll its line went and the card changed by itself from `Com atrasos` to `Atualizado às …`.
  - A shuttle on time and a cancelled one read as before. The team's note was neither on the page nor in the logs.
  - A delay naming no departure is `400`, and one naming a departure the shuttle does not have is `409`.
  - At 375 px the page does not scroll sideways. The console had only the `404` for the map of the event that has none.
- **23 December 2026 · Approved.** António Guerra approved D2 to D8 as built, the addition to D5 included; D1 was decided before the draft. Still needed before the merge: Tiago Teixeira's agreement to the changes of US-38 and Tomás Oliveira's to the page (D6).
- **27 December 2026 · Agreed.** Tomás Oliveira approved the pull request (#332) on 24 December 2026. Tiago Teixeira agreed to the changes of US-38, as António Guerra reported on 27 December 2026 ([record](../Meetings/2026-12-27-delay-per-departure-agreements.md)).
