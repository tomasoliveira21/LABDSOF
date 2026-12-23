# US-42 · Out-of-date transport warning (D2)

> **Issue:** [#101](https://github.com/tomasoliveira21/LABDSOF/issues/101) · **Type:** user story (F9, transport information and external integration; scenario D2) · **Services:** Transports and the web app · **Owner:** António Guerra · **Spec rules:** [README](README.md)
> **Sources:** issue #101; [`features.md`](../Product/features.md) US-42, §3.1 (scenario D2) and §8.5 (never cut); [`architecture.md`](../Technical/architecture.md) §9.1 (the J1 values), §9.2 (how D2 is detected, seen and tested) and §9.3 (the demo script); the [meeting with the professor of 22 October 2026](../Meetings/2026-10-22-professor-meeting.md) (P4, warning after *y*); [ADR-008](../Technical/adr/0008-transport-data-source.md); the contract [`backend/transports/contracts/openapi.yaml`](../../backend/transports/contracts/openapi.yaml) (`BusObservations`); the Transports specs [US-40](US-40-import-transport-source.md) (D8 `source_import`), [US-41](US-41-see-next-buses-home.md) (D5 who may read, D7 `stale`, D11 and D12 the section), [US-43](US-43-transport-source-down-warning.md) (D3 when the source is available) and [US-39](US-39-see-event-shuttles.md) (D9 the shuttles' own request); NFR-08 and NFR-24.
> **Base:** `feature/100-see-event-shuttles` at c7adb9ee (US-39, draft PR [#324](https://github.com/tomasoliveira21/LABDSOF/pull/324)), rebased onto `main` once that PR is merged. The other dependencies, US-41 (#85), US-43 (#102) and the J1 values (#43), are in `main`.
> **Decided by the owner on 22 December 2026:** the warning from the first failed import (D2) and the design of D1, D4 and D5. **Added while writing the spec and approved by the owner the same day:** the line of a route with no bus (D6).

## 1. Source

**Story:** as a **participant** (P1 · Rita), I want to know when the transport information may be out of date, so that I don't rely on it blindly (scenario D2).

**This PR:** `stale`, which `GET /api/v1/events/{eventId}/bus-observations` already answers, becomes `true` from the first import that fails, not only after 5 minutes. The buses' section of *Transportes* always shows the time of its data and, while `stale` is `true`, a warning with a link to the operator's site. The shuttles do not change. Nothing new is stored.

| # | Acceptance criterion | Tests (name starts with `US-42 AC-<n>`) |
|---|---|---|
| AC-1 | Given the transport source is unavailable or its data is older than the freshness limit, then I see the last valid information with "Data from HH:MM" and a warning, and event shuttles are still shown *(issue)* | `BusViewTest`, `BusObservationServiceTest`, `BusObservationsIT`, `SourceDownScenarioIT`, `busView.test.mjs` |
| AC-2 | Given the source comes back, then the warning disappears after the next valid import *(issue)* | `BusObservationsIT`, `SourceDownScenarioIT`, `busView.test.mjs` |

**The rest of the Definition of Done:** who may read the buses does not change (US-41 D5), and its tests stay (`US-41 AC-3` and `US-14 AC-1` in `BusObservationsIT`). An answered read still writes no line of its own and a refusal is audited (US-41 D15, US-14).

## 2. Quality gates

The gates of the [specs README](README.md) apply to `backend/transports`, as in US-37 to US-43: JaCoCo 90 % of lines and branches, PIT 80 % on `domain` and `application`, Testcontainers with the production migrations and WireMock with the recorded stubs. The web app has no coverage gate: its pure function (D4 to D6) gets `node --test` tests, which the image build runs with the type check, and the section is checked in a browser on the local stack before the PR is opened.

## 3. Decisions

| # | Decision | Why |
|---|---|---|
| D1 | **The story includes the participant's section**, in the same pull request, after the backend. Only files in `frontend/src/transport/` change. The pull request opens as a **draft** until **Tomás Oliveira** agrees; if he declines, F4 and F5 leave it and what the page needs is written on #101 | **Decided by the owner on 22 December 2026.** The pages belong to the web app's owner (specs README, *Workflow*); US-41, US-43 and US-39 are the precedents. Both criteria are about what the participant sees |
| D2 | **When the data counts as out of date:** `stale` is `true` when the source is not available as US-43 D3 defines it: **(a)** an `Invalid` or `Unavailable` run (`circuit open` included) ended after the last valid import; **(b)** there is no valid import yet; **(c)** the last valid import ended more than `farol.transport.source.freshness` (5 min) before the request. Exactly 5 min is still not stale. Today only (b) and (c) count (US-41 D7, which left the rule to this story). **What it costs:** one isolated failure shows the warning until the next valid import: 30 s after an invalid answer, up to about 90 s after a failed connection, because three failed attempts open the circuit for 60 s (§9.1) | **Decided by the owner on 22 December 2026.** The criterion says *unavailable **or** older than the limit*; architecture §9.2 gives the participant's warning for *last import failed, or data older than the limit*; §9.3 shows it within one import. P4 (warning after *y*) still holds: it is (c). Weighed and left: *only after 5 min* (today's rule), which has fewer brief warnings and lets the team know first, but leaves the demo waiting 5 min and does not meet the first half of the criterion |
| D3 | **How it is computed:** one rule in the domain, used by both answers, so the team's warning and the participant's can never disagree about the same moment. `BusObservationService` also asks `SourceImports.failedAfter` (US-43 D5), one more read per request, served by the index `source_import_latest`. The time of the data is read **before** the buses. No migration, no new field | The page cannot read the team's endpoint: a participant gets `403` (US-43 D2). With the time read first, an import that ends between the two reads gives newer buses under an older time for one poll, never old buses under a new time *(the builder's call, recorded)* |
| D4 | **The time of the data is always shown** when there is a valid import and the event has a bus route, with or without the warning: `Dados das 22:14`, from `dataAsOf`; on another Lisbon day, `Dados de 18/12 às 22:14`. It is outside the warning's `role="status"` | §9.3 step 1 shows it in normal operation, and NFR-24 asks every item for its last-update time. It is the time the team's warning gives (US-43 D4). Inside the live region, a screen reader would announce it at every import |
| D5 | **The warning**, under the section's title and above the time, with `role="status"` and the look of the app's `.notification`: **Informação em tempo real indisponível.** *As posições podem estar desatualizadas.* and the link *Consulta o site da STCP*. With no valid import yet: the same title, *Ainda não há dados dos autocarros.* (in place of today's message, not twice) and the link; no time, map or list. An event with no bus route shows no warning, only today's message. **The link** opens `https://stcp.pt/pt/` in a new tab, with `rel="noopener noreferrer"`, and says so to a screen reader. It is a constant of the web app | **Decided by the owner on 22 December 2026.** features.md §3.1: the last valid data, its time, a warning and *a link to the operator's website*. The import reads only routes named `stcp:route:…` (US-40 D7) and every recorded bus is STCP's, so there is one operator; the address answered `200` on 22 December 2026. The words say what is wrong, not only the colour (NFR-25). Farol sends STCP nothing: the site is opened only when the participant follows the link |
| D6 | **A route with no bus, while `stale`:** `Linha 502 · nenhum autocarro perto nos últimos dados`, in place of `Linha 502 · nenhum autocarro perto agora`. A bus keeps its line, which already says when it was there (`posição às 22:14`). **Not in the design the owner approved: added here, to confirm in the review of this spec** | *Agora* is false when the data stopped at 22:14, and this is the line that makes someone stop waiting for a bus |
| D7 | **Polling and failed requests do not change** (US-41 D12): every 10 s while the page is visible. When a poll fails, the last answer stays on screen with its time and, if it had one, its warning, under *Não foi possível carregar os autocarros.* The page never works out by itself that the data is old | The server decides with its own clock; a phone with the wrong time would warn, or not, by mistake. The error message and the time already tell the participant that the page stopped updating |
| D8 | **Contract and checks:** the descriptions of `getBusObservations` and `stale` in `openapi.yaml` give the rule of D2; no operation or field changes. `transports_smoke.py` does not change: it reaches only the access check (US-41 D14) | The integration tests cover the path past the `404` |
| D9 | **Documents:** the mockup `US-42-out-of-date-transport.svg`, with the states of the table below, and its row in the mockups README; `CHANGELOG.md`; architecture §9.2 (*so the team knows before participants do* no longer holds: both warnings follow the same import) and §9.3 step 2 (the page polls every 10 s, so the warning shows within about 40 s of an invalid answer); [`local-delivery.md`](../Technical/local-delivery.md) (the Transports API row and the D2 row of §8); NFR-08 in [`non-functional-requirements.md`](../Product/non-functional-requirements.md) §7 (*warnings not built*); a dated note in US-41 D7 and in US-43 D3. The pull request points **Tiago Teixeira**, who wrote §9 (#43), to the §9.2 change | The project's documents follow its state (CLAUDE.md) |

**What the section shows**, for each answer:

| Answer | Warning | Time | Map and list |
|---|---|---|---|
| No bus route | — | — | `A organização ainda não indicou linhas de autocarro para este evento.` |
| Valid data, `stale: false` | — | `Dados das 22:14` | Yes |
| Valid data, `stale: true` | Title, *As posições podem estar desatualizadas.*, link | `Dados das 22:14` | The last valid ones |
| No valid import yet | Title, *Ainda não há dados dos autocarros.*, link | — | — |

```
Autocarros perto do recinto
⚠ Informação em tempo real indisponível.
  As posições podem estar desatualizadas.
  Consulta o site da STCP ↗
Dados das 22:14
[map]
Linha 205 · autocarro 3412 · a 350 m · posição às 22:13
Linha 502 · nenhum autocarro perto nos últimos dados
```

## 4. Features (build order)

| # | Feature | Tests |
|---|---|---|
| F1 | Domain and use case: the rule of D2, shared with `SourceStatus`; the failed run and the order of the reads (D3) | `BusViewTest`, `SourceStatusTest`, `BusObservationServiceTest` |
| F2 | Scenario D2 end to end, as the participant: after each failure of `SourceDownScenarioIT`, the buses, their time, `stale` and the event's shuttle; then the recovery. The contract's descriptions (D8) | `SourceDownScenarioIT`, `BusObservationsIT`, `ContractIT` |
| F3 | Documents (D9) | — |
| F4 | Web app: the mockup and the texts, from a pure function of the answer and the time of the render (D4 to D6) | `busView.test.mjs` |
| F5 | Web app: the warning, the link and the time in `BusSection` (D5, D7) | The browser check on the local stack |

**Browser check (F5),** signed in as Rita, at 375 px, in an event with a shuttle and two bus routes: the time with no warning; an invalid answer from WireMock, then a dropped connection, each with the warning, the time standing still and the shuttle on screen; the recovery; an event with no bus route; the link by keyboard and in a new tab; the team's warning, as Sofia, for the same failure.

## 5. Edge-case matrix

| Case | Expected | Test |
|---|---|---|
| A valid import, then an invalid answer / `503` / a timeout / the circuit open | `stale: true`, `dataAsOf` and the buses of the valid import; the shuttle still listed | `SourceDownScenarioIT` |
| A failed run, then a valid import | `stale: false`, the new time and buses; no warning | `SourceDownScenarioIT`, `BusObservationsIT` (the buses), `busView.test.mjs` |
| A failed run older than the last valid import | Ignored: `stale: false` | `BusObservationsIT` |
| No failed run; the last valid import 4 min 59 s / 5 min / 5 min 1 s old | `false` / `false` / `true` | `BusViewTest` |
| No run for more than 5 min (the job stopped) | `stale: true` | `BusObservationsIT` |
| No run yet; only failed runs | `stale: true`, no `dataAsOf`; the warning says there is no data yet, with the link and no time | `BusViewTest`, `BusObservationsIT`, `busView.test.mjs` |
| An answer with only late buses | Rejected by the import (US-40), so `stale: true` | By US-40's rule and D2 |
| An event with no bus route while the source is down | No warning, no link; today's message | `busView.test.mjs`, the browser check |
| An event with shuttles and no bus route while the source is down | The shuttles, and no warning | The browser check |
| The team's status and the participant's answer for the same runs | `available` is always the opposite of `stale` | `SourceDownScenarioIT` |
| An import that ends between two reads of one request | The time is never newer than the buses | `BusObservationServiceTest` (the order of the reads) |
| `dataAsOf` at 23:30 UTC in summer, read at 00:40 Lisbon / the day before (Lisbon) | `Dados das 00:30` / `Dados de 18/12 às 22:14` | `busView.test.mjs` |
| The page left open across midnight with the source down | The day appears at the next poll | `busView.test.mjs` (the time of the render) |
| An unreadable `dataAsOf` | No time line; the rest is shown | `busView.test.mjs` |
| A route with no bus: `stale` / not `stale` | `…perto nos últimos dados` / `…perto agora` | `busView.test.mjs` |
| A poll fails after an answer with the warning, no valid import yet included / without it | The last answer stays, with its time and warning / with its time, under the error; no empty map | `busView.test.mjs` (`nextSection`), the browser check |
| Not a member; removed member; unknown, suspended or draft event; no token | As today (US-41 D5) | `BusObservationsIT`, `SecurityIT` |

## 6. Out of scope

- The team's warning (US-43), which does not change.
- Telling participants outside this section, for example with an announcement (US-44).
- Hiding buses after some time without valid data: scenario D2 keeps the last valid data, with its time.
- A link for each operator: the source has one (D5). When the import reads another, the operator goes in the contract.
- A timetable or arrival time: the source has none (API outline O6).

## 7. Handoff and changelog

- **22 December 2026 · Spec.** Written before the code, from the design the owner approved the same day. The owner approved it, D6 included, the same day. Still open: Tomás Oliveira's agreement to D1.
- **22 December 2026 · F1 to F5 built,** test first, on the local branch; nothing pushed.
  - *Backend:* `CurrentSource` reads the source's state for both services, and `BusView` takes a `SourceStatus`. The Transports suite passes: 340 unit and 490 integration tests, coverage 99.5 % of lines and 97.3 % of branches, 311 of 324 mutants killed (96 %), none of the survivors in the files of this story. With the rule of US-41 put back, the six new AC-1, AC-2 and D3 cases of `SourceDownScenarioIT` fail and its US-43 cases pass.
  - *Web app:* 94 tests, the type check and the build pass.
  - *Browser check,* on a Compose project of its own, as Rita at 375 px: the time with no warning; an invalid answer, with the warning after the first import, the time standing still and the shuttle on screen; the recovery at the next valid import; a dropped connection; the last valid data one day old (the times were moved in the test database), which reads `Dados de 21/12 às 17:59`; no valid import (its rows were deleted); an event with no bus route; the gateway stopped, with the error above the warning, the time and the list. As Sofia, the team's warning gave the same time for the same failure. The link takes the keyboard focus and asks for a new tab on `stcp.pt`; the browser used for the check blocks new tabs, so the site itself was not opened from it.
  - *Not checked:* a real screen reader.
  - *For the team:* the warning of US-43 still ends in "Avisem os participantes por outro meio.", written when participants had no warning of their own. This story does not change it (§6).
- **22 December 2026 · Final review.** A fresh reviewer read the whole branch. One finding was a bug: with no valid import yet, a failed poll took the warning and the link away, against D7, because US-41 kept only a list. Fixed with a test that failed first (`busView.test.mjs`): `nextSection` keeps the last answer unless the event has no bus route, and `listedView` keeps an empty map from being drawn. Also changed:
  - *Tests:* the circuit is opened with no other failure before it, so the `circuit open` run alone makes the data out of date; the buses after a recovery are checked (`BusObservationsIT`); the Lisbon day is checked with two times on one UTC day; a failed poll is checked after an answer without the warning too. A test of `BusViewTest` that only repeated the fresh case is gone.
  - *Page:* the warning's `role="status"` region is always in the section, empty when there is no warning, since a region that arrives with its text may not be announced. The team's warning (US-43) still arrives with its text.
  - *Documents:* the dated note in US-43 D3.
  - *Browser check, again:* a failed poll with no warning, and with the warning of no valid data (no map); an event with a shuttle and no bus route while the source is down.
  - *Result:* 339 unit and 491 integration tests of Transports, the same coverage and mutation figures; 96 tests of the web app, with the type check and the build.
- **23 December 2026 · Agreement to D1, and the rebase.** Tomás Oliveira approved the page in this story, as António Guerra reported on 23 December 2026, so the web app part stays in this pull request (#326). It is rebased onto `main` after US-39 (#324) was merged, with no conflict.
