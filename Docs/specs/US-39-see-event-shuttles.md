# US-39 · See the event's shuttles

> **Issue:** [#100](https://github.com/tomasoliveira21/LABDSOF/issues/100) · **Type:** user story (F9, transport information and external integration) · **Services:** Transports and the web app · **Owner:** António Guerra · **Spec rules:** [README](README.md)
> **Sources:** issue #100; [`features.md`](../Product/features.md) US-39, §3.1 (scenario D2: the shuttles are internal data and are not affected) and §8.5 (never cut); the [Sprint C planning record](../Meetings/2026-12-15-sprint-c-planning.md) §1; the [API outline](../Technical/api-outline.md) §5 (`GET …/transport-options`, *Member*); the contract [`backend/transports/contracts/openapi.yaml`](../../backend/transports/contracts/openapi.yaml); the Transports specs [US-37](US-37-shuttles-and-stops.md) (D3a the stops of a new map, D6 the `PATCH`, D7 and D11 the form reads this list), [US-38](US-38-shuttle-delayed-or-cancelled.md) (D1 the expected times, D3 the note) and [US-41](US-41-see-next-buses-home.md) (D5 who may read, D11 and D12 the page); NFR-24 (every item shows its last-update time).
> **Base:** `main` at 9f7b79c (PR #322). Dependencies US-37 (#98, #303) and US-38 (#99, #304) are merged.
> **Decided by the owner on 22 December 2026:** the design of D2 to D6 and the page in the same pull request (D1). **Added while writing the spec, for the owner's review:** the last-update time of each option (D7).

## 1. Source

**Story:** as a **participant** (P1 · Rita), I want to see the event's shuttles and temporary stops, so that I know how to get home.

**This PR:** Transports serves `GET /api/v1/events/{eventId}/transport-options`, the list US-37 and US-38 left to this story, and the participant's *Transportes* page shows the event's shuttles above the buses. Nothing new is stored.

| # | Acceptance criterion | Tests (name starts with `US-39 AC-<n>`) |
|---|---|---|
| AC-1 | Given the event has shuttles, when I open the transport screen, then I see each shuttle's stops and next departures *(issue)* | `TransportOptionListIT`, `shuttleView.test.mjs` |
| AC-2 | Given a shuttle was marked delayed or cancelled (US-38), then I see that with the time of the change *(issue)* | `TransportOptionListIT`, `shuttleView.test.mjs` |
| AC-3 | Another event's user cannot read the event's shuttles: a user who is not a member, a removed member, an unknown event and a suspended event get the same `404` *(DoD, authorisation)* | `TransportOptionListServiceTest`, `TransportOptionListIT` |
| AC-4 | The team's note never reaches a member who may not change the event's transport *(US-38 D3)* | `TransportOptionListServiceTest`, `TransportOptionListIT` |
| AC-5 | A refused read is logged with the correlation id (the US-14 audit); an answered read writes no line beyond the request line every call already gets *(DoD, structured logs)* | `TransportOptionListIT` |

## 2. Quality gates

The gates of the [specs README](README.md) apply to `backend/transports`, as in US-37 to US-43: JaCoCo 90 % of lines and branches, PIT 80 % on `domain` and `application`, Testcontainers with the production migrations, and the security checks on the new operation. The web app has no coverage gate: its pure function (D10) gets a `node --test` test, which the image build runs with the type check, and the page is checked in a browser on the local stack before the PR is opened.

## 3. Decisions

| # | Decision | Why |
|---|---|---|
| D1 | **The story includes the participant's page** (D9, D10), in the same pull request, after the backend. It is a component in `frontend/src/transport/`, with one line and one sentence changed in `frontend/src/session/EventPage.tsx`; nothing in `frontend/src/operations/` changes. The pull request opens as a **draft** until **Tomás Oliveira** agrees; if he declines, F5 and F6 leave it and what the page needs is written on #100 | **Decided by the owner on 22 December 2026.** The pages belong to the web app's owner (specs README, *Workflow*; decision 13 of 15 November 2026); US-41 D1 and US-43 D1 are the precedents. Without the page AC-1 is not met, and US-42 has nowhere to show its warning next to the shuttles |
| D2 | **One list, for the participant's page and for the team's form.** The answer is `{ items, stops }`: `items` are the event's options, shuttles and bus routes, as the `TransportOption` that `POST` and `PATCH` already answer, in the order they were added (`created_at`, then `option_id`); `stops` gives the names (D6). No pagination: an event holds at most 20 shuttles and 20 routes | **Decided by the owner on 22 December 2026.** The API outline §5 has one operation, for any member, and US-37 D7 and D11 count on it for the form. Weighed and left: *one endpoint for the team and one for the participant*, which contradicts the outline and duplicates the access rules; *an answer shaped for the participant only*, which leaves the form without the `version` its `PATCH` must send |
| D3 | **Who may read:** the rule of the buses (US-41 D5, `EventAccess.canRead`): an active EventAdmin of a draft, published or closed event; an active RegularUser of a published or closed one. Everyone else, a removed member, an unknown event and a suspended event get the same `404`. Order: `401`, `400` (malformed id), `404`. Refusals are audited as US-41 does. **Known limit:** a RegularUser with `Transport.Edit` may add a shuttle to a draft (US-37 D8) but gets `404` here, as Events answers them for the draft itself, so the web app opens no page of it to them | Both sections of one page answer alike. A closed event still sends people home |
| D4 | **The team's note** (`note`) is in the answer only when the caller may change the event's transport (`EventAccess.canEditTransport`). For everyone else the field is left out, not empty | US-38 D3: the note is for the team, never the participant. Hiding it on the page alone would still send it to every phone |
| D5 | **Every departure is in the answer, past ones too**, by scheduled time and then destination; **the page shows only the next ones** (D10) | US-37 D6: the `PATCH` replaces the whole list, so a form that never received the past departures would delete them on its next save |
| D6 | **The stops' names:** `stops` holds `{ poiId, name }` for each stop that at least one option names and that is not removed, by name and then `poiId`. An id in `stopPoiIds` with no entry in `stops` is a stop that was removed: the page leaves it out. No position. **Known limit** (US-37 D3a): after a new venue map is uploaded, the shuttles keep the old map's stops, with their old names, until the team changes them; the fix belongs in Events and is noted on #98 | The page needs names and `TransportOption` carries only ids. A side list keeps the schema of US-37's and US-38's answers and names a shared stop once. The temporary stops themselves are on the venue map (US-20, US-21); listing here every stop of the event would show them twice after a map upload |
| D7 | **`lastUpdatedAt` on each item:** the later of the option's last change (US-37) and its last status change (US-38). Optional in the contract, sent by this list and left out of the answers to the writes. **Not in the design the owner approved: added here, to confirm in the review of this spec** | NFR-24 and SC7 ask every information item for its last-update time, and #281 will test it. Both times are already stored, and `statusChangedAt` alone is missing for a shuttle whose status nobody touched |
| D8 | **Computed on each request, no migration.** The options and their departures are read in **one statement**, so a delay and the expected times it wrote always come from the same moment. After the account check every request gets, a participant's request costs at most four reads whatever the event holds: membership, event, options with departures, stops (none when no option names one); a member of teams adds one per team | The page polls during the read peak (scenario L2), and `find()` reads the departures option by option, which would be up to 40 more queries per poll. The indexes of `V1` and `V3` serve all of them |
| D9 | **Where and how the page shows them:** a section *Shuttles do evento* above *Autocarros perto do recinto*, in the participant's *Transportes* view. It has its own request, read through the app's `useApi` every **30 s**, only while the page is visible, with `waitForProjection` (a `404` is tried again for about 2.5 s while the copy of a member who has just joined arrives). A failed poll keeps the last list on screen under the message, with *Tentar novamente*. **A `404` after an answer** (the member was removed, or the event suspended) takes the list away, says `Este evento não está disponível.` and offers no retry, as the buses do (US-41 D12); before any answer a `404` still offers one, since the copy of a new member may take longer than that to arrive | Shuttles are not affected when the bus source is down (scenario D2), so they do not wait for the buses' request. A timetable changes far less often than a bus position: 30 s is the period of US-43 and a third of the load of the buses' 10 s |
| D10 | **What it says**, one card per shuttle, bus routes left out. **Status line**, always with a time: `Atualizado às 18:05` (scheduled, from `lastUpdatedAt`); `Atrasado 15 min · atualizado às 22:40` and `Cancelado · atualizado às 22:40` (from `statusChangedAt`). **Stops:** `Paragens: Paragem Norte, Trindade`, in the shuttle's order; with none, `Paragens por indicar.` **Departures:** every one whose time is not past, by that time: `Trindade · às 23:00`; delayed, `Trindade · às 23:15 (em vez das 23:00)`. The time that counts is `expectedAt`, or `scheduledAt` without one. No departure entered: `Horário por anunciar.`; all of them past: `Sem mais partidas.` **A cancelled shuttle shows no departures.** A time on another Lisbon day carries it: `Trindade · 09/05 às 01:30`, `Atualizado a 07/05 às 18:05`; the original time of a delayed departure carries its day when it is not the day of the new one: `Trindade · 09/05 às 00:05 (em vez de 08/05 às 23:50)`. **Section:** `A carregar os shuttles…`; `A organização ainda não indicou shuttles para este evento.`; `Não foi possível carregar os shuttles.` with *Tentar novamente*. Times in `Europe/Lisbon`. The texts come from a pure function, `shuttleCards(list, now)`. **Changed by [#331](331-delay-per-departure.md) D6:** the delayed status line is `Com atrasos · atualizado às 22:40`, only while one of the listed departures is late; then it is `Atualizado às …` again | The time in every status line is AC-2 and NFR-24. All the next departures are listed, not the first few, because the last one is the one that matters to get home. Times on a cancelled shuttle would read as departures that still run. The day matters because these departures cross midnight. The status is written in words, not only coloured (NFR-25) |
| D11 | **Logs:** an answered read writes no line of its own; a refusal goes through `AccessAudit` | AC-5, as US-41 D15 and US-43 D8 |
| D12 | **Contract and checks:** `listTransportOptions` in `openapi.yaml`, with the schemas `TransportOptionList` and `TransportStopName` and the optional `lastUpdatedAt`; `ContractIT` counts the operation and no longer expects `405` on it; `transports_smoke.py` checks that it reaches the access check (`404` for an event Rita is not a member of). The gateway already routes the path | The smoke writes nothing (US-41 D14); the integration tests cover the rest |
| D13 | **Documents:** the mockup [`US-39-event-shuttles.svg`](../Product/mockups/US-39-event-shuttles.svg), with every state of D10, and its row in the mockups README; `CHANGELOG.md`; the API outline §5; [`local-delivery.md`](../Technical/local-delivery.md) (the Transports API row and the smoke line) | The Definition of Ready asks a story with a page for its mockup; the documents follow the project's state (CLAUDE.md) |

**What the answer looks like**, for a participant (a caller who may change the transport also gets `note`):

```json
{ "items": [ { "optionId": "…", "mode": "Shuttle", "version": 1, "name": "Shuttle Campanhã",
               "status": "Delayed", "delayMinutes": 15, "statusChangedAt": "2027-05-08T21:40:00Z",
               "lastUpdatedAt": "2027-05-08T21:40:00Z", "stopPoiIds": ["a1…"],
               "departures": [ { "destination": "Campanhã", "scheduledAt": "2027-05-08T22:00:00Z",
                                 "expectedAt": "2027-05-08T22:15:00Z" } ] } ],
  "stops": [ { "poiId": "a1…", "name": "Paragem Norte" } ] }
```

## 4. Features (build order)

| # | Feature | Tests |
|---|---|---|
| F1 | Persistence: the event's options with their departures in one statement, with their last update (D2, D5, D7, D8); the names of the stops not removed (D6) | `TransportOptionDataIT`, `JdbcLocalCopiesIT` |
| F2 | Use case: the access of D3, shared with the buses; the note (D4); the stops of the options (D6) | `TransportOptionListServiceTest`, `BusObservationServiceTest` |
| F3 | `GET …/transport-options`: contract and controller (D12) | `TransportOptionListIT`, `ContractIT`, `SecurityIT` |
| F4 | Smoke and documents (D12, D13) | `transports_smoke.py` |
| F5 | Web app: the mockup and the texts (D10, D13) | `shuttleView.test.mjs` |
| F6 | Web app: the section, its polling and its place on the page (D9) | The browser check on the local stack |

## 5. Edge-case matrix

| Case | Expected | Test |
|---|---|---|
| An event with no option | `200`, both lists empty; the page says no shuttle was given yet | `TransportOptionListIT`, `shuttleView.test.mjs` |
| Only bus routes | They are in `items`; the page says no shuttle was given yet | `TransportOptionListIT`, `shuttleView.test.mjs` |
| Two shuttles and a route, added in that order | In that order | `TransportOptionDataIT` |
| A shuttle with no departures next to one with two | Both listed, the first with an empty list | `TransportOptionDataIT` |
| An option of another event | Not in the list, nor its stops | `TransportOptionDataIT`, `JdbcLocalCopiesIT` |
| A delayed shuttle; one cancelled after a delay; one cleared with 0 | `Delayed` with its minutes and the expected times; `Cancelled` with its time; `Scheduled`, no expected times | `TransportOptionListIT`, `shuttleView.test.mjs` |
| A participant; a member of a team without `Transport.Edit`; a member of a deleted team that had it | No `note` | `TransportOptionListServiceTest`, `TransportOptionListIT` |
| An EventAdmin; a member of a team with `Transport.Edit` | `note` present | `TransportOptionListServiceTest` (both), `TransportOptionListIT` (the EventAdmin) |
| A stop removed after a shuttle named it | Its id stays in `stopPoiIds`, no entry in `stops`; the page leaves it out | `TransportOptionListIT`, `shuttleView.test.mjs` |
| A stop two shuttles name | Once in `stops` | `TransportOptionListServiceTest` |
| A shuttle renamed; then delayed later | `lastUpdatedAt` is the time of the rename; then of the delay | `TransportOptionDataIT` |
| RegularUser of a draft / of a closed event; EventAdmin of a draft | `404` / `200` / `200` | `TransportOptionListIT` |
| Not a member; removed member; unknown event; suspended event | The same `404`; audited when the event exists | `TransportOptionListServiceTest`, `TransportOptionListIT` |
| No token, expired, wrong signature, issuer or audience; a malformed event id | `401`; `400` | `SecurityIT`, `ContractIT` |
| A departure at 23:00 delayed 15 min, read at 23:05 | Still shown, `às 23:15 (em vez das 23:00)` | `shuttleView.test.mjs` |
| A delay that makes a departure later than the next one of the list | Ordered by the time that counts | `shuttleView.test.mjs` |
| A departure at 01:30 read at 23:00; a time in summer | With its day; Lisbon time, not UTC | `shuttleView.test.mjs` |
| A delay that takes a departure past midnight, or one of 24 h | Both times say which day they are | `shuttleView.test.mjs` |
| A full event: 20 shuttles with 50 departures each and 20 routes | All 40 in order, each shuttle with its own 50 | `TransportOptionDataIT` |
| Every departure past; none entered | `Sem mais partidas.`; `Horário por anunciar.` | `shuttleView.test.mjs` |
| A shuttle, stop or destination named with HTML | Shown as text | `shuttleView.test.mjs`, by React's construction |
| The bus source is down | The shuttles are still shown | The browser check |
| A poll fails after an answer | The last list stays, with the message | The browser check |
| A `404` after an answer (removed member, suspended event) | The list goes, `Este evento não está disponível.`, no retry and no more requests (D9) | `shuttleView.test.mjs`, the browser check |
| A `404` before any answer (the copy of a new member still on its way) | The message with *Tentar novamente* | `shuttleView.test.mjs`, the browser check |

## 6. Out of scope

- The backoffice form and the delay and cancel buttons (#98, #99, the web app's owner); this list gives them what they read.
- *Data from HH:MM*, the warning of the bus source and the operator's link (US-42), which builds on this page.
- The stops of a shuttle on the venue map, and the link to Google Maps of `user-workflows.md`.
- Announcing the stops of a new map version (Events, noted on #98).
- Telling participants that a shuttle changed (US-44).

## 7. Handoff and changelog

- **22 December 2026 · Spec.** Written before the code, from the design the owner approved the same day. The owner confirmed D7 with the spec. Still open: Tomás Oliveira's agreement to D1.
- **22 December 2026 · Backend.** Built: `TransportOptions.list` (the options with their stops, departures and last update in one statement), `LocalCopies.liveStops`, `EventReadAccess` (taken out of `BusObservationService`, whose behaviour is unchanged), `TransportOptionListService` and `listTransportOptions` in `TransportOptionsController`. Calls made while building: `TransportEditAccess` decides from the membership already read, so one answer never mixes two states of it; `EventTransport`, `ListedOption` and `StopName` are domain records; the `405` row of `ContractIT` moved from `GET` to `DELETE` on the path, since `GET` is served now. `mvn -f backend/transports/pom.xml verify`: 335 unit and 482 integration tests, none failing or skipped, JaCoCo 1499/1506 lines and 623/640 branches, PIT 312/325 mutations killed (96 %), none of the survivors in the code of this story.
- **22 December 2026 · The page.** Built: the mockup, `shuttleCards` with `shuttleView.test.mjs` (13 tests), `otherLisbonDay` in `busView.ts` (moved from `sourceWarning.ts`, which uses it with the same result), `ShuttleSection` and its line in `EventPage.tsx`. The web image passes 83 `node --test` tests, the type check and the build. **Browser check** on the local stack, signed in as Rita, in an event with six shuttles and a bus route entered through the API as Sofia, its EventAdmin:
  - Scheduled, delayed, cancelled, with no departures and with no stop: each one shows the texts of D10, one departure of the next day with its day. The team's note was neither on the page nor in the answer to Rita; the answer to Sofia had it.
  - An event with no shuttle shows the empty text. Moving between the two events, in both directions and without a reload, never showed one event's shuttles under the other.
  - A departure at 17:03 left the page by itself at 17:03:30, with the next poll.
  - With `wiremock` stopped the shuttles went on being read. With Transports stopped, the last list stayed under the message; after it started, *Tentar novamente* cleared it.
  - At 375 px, a name and a destination of 100 characters with no space wrap, and the page does not scroll sideways.
  - The button *Tentar novamente* had no height or padding outside a card, in the buses' section too; `transport.css` now sizes both.
  - The console had only the failed requests of the services stopped on purpose, and a `404` for the map of the event that has none.
  - Seen, and not of this story: the gateway has no time limit on a call to a service, so with Transports stopped a request waited 65 s and the page said *A carregar os shuttles…* all that time.
  - Not simulated: a `404` after an answer (a member removed while on the page), which `useApi` handles as in US-43.
- **22 December 2026 · Final review.** A fresh reviewer read the whole branch: no critical finding and no defect against this spec. **One gap in the design, open for the owner:** a delay counts for every departure of the shuttle, those that already left included (US-38 D1), and the page keeps a departure until its new time (D10). So an hourly shuttle whose 22:00 left on time and that is marked 60 minutes late at 22:50 shows `Trindade · às 23:00 (em vez das 22:00)`, and someone may wait for a shuttle that has gone. It happens when the delay is longer than the time since the last departure that left on time. The stored data cannot tell that departure from the one that is really late, so the page follows D10 as approved; until this is decided, the team avoids it by removing the departures that left. The matrix row on the note now says which test covers which half. Left as they are: the page waits for a poll to drop a past departure, so on a slow network it can stay a little longer; and no web test gives a shuttle back on time an older `statusChangedAt`.
- **22 December 2026 · Final checks.** Run after merging `main` (#323; the only conflict was `CHANGELOG.md`, where both entries are kept). The merge changes nothing in Transports, so the *Backend* numbers stand. The web image passes 86 `node --test` tests (3 of them from #323), the type check and the build. On the local stack `transports_smoke.py` passes 20/20 and `events_smoke.py` 32/32. The other smokes of `ci.yml` run in CI on the pull request.
- **23 December 2026 · Review of the pull request** (Bruno de Abreu Lopes, #324). `main` is merged in again (the only conflict was `CHANGELOG.md`, where every entry is kept). The table of §1 no longer names `TransportOptionDataIT` for AC-1 nor `TransportOptionListServiceTest` for AC-5: neither has a test with that name, and the other tests of each row do. **Changed: a `404` after an answer** offered *Tentar novamente*, which could only be refused again; it now says the event is not available, with no retry (D9). Checked in the browser with the real section and simulated answers, not on the local stack: a `404` after an answer, one before any answer and then a retry that works, and a `500` that keeps the list. The delay that counts for departures that already left stays open, for a follow-up issue.
- **23 December 2026 · Agreement to D1.** Tomás Oliveira approved the page in this story, as António Guerra reported on 23 December 2026, and the pull request (#324) was merged the same day. The gap of the *Final review*, a delay that also counts for departures that already left, is now #331.
- **23 December 2026 · The gap of the *Final review* is closed by [#331](331-delay-per-departure.md).** A delay names the departures it is for, so one that left on time keeps its time and leaves the page when it passes. The status line of D10 changed with it.
