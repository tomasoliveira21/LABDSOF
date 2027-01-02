# US-59 · Set the status of an entrance

> **Issue:** [#118](https://github.com/tomasoliveira21/LABDSOF/issues/118) · **Type:** user story (F17, Should) · **Service:** Events, and the team's pages of the web app · **Owner:** Tiago Teixeira · **Spec rules:** [README](README.md)
> **Sources:** issue #118; [`features.md`](../Product/features.md) US-59, §4.2 (`Entrances.Update`) and §6.1; [API outline](../Technical/api-outline.md) §3; specs [US-19](US-19-venue-map-upload.md) (D8), [US-20](US-20-points-of-interest.md) (D1, D6, D9); mockup [US-59](../Product/mockups/US-59-set-entrance-status.svg).
> **Base:** `main` at `7e93350`. Dependency US-20 (#69) is merged. US-60 (#119) shows the status to participants.
> **Not *Ready* before this:** the issue had no mockup and no states in the domain model. Both are proposed here (D1), for the review to confirm.

## 1. Source

**Story:** as a **team member** with `Entrances.Update` (P2 · Miguel, P5 · Inês), I want to set the status of each entrance, so that participants choose a better gate.

| # | Acceptance criterion | Tests |
|---|---|---|
| AC-1 | Given I set Gate 2 to "long queue", then the status is saved with the time of the update | `EntranceStatusIT`, `EntranceServiceTest`, `EntranceStatusTest`, `entranceView.test.mjs`, `desktop.spec.mjs` |

**Not in it:** what the participant sees (US-60); a prediction of the queue (features F17: manual only); a history of the statuses; notices when one changes.

## 2. Quality gates

Those of the [README](README.md) for `backend/events`, unchanged.

## 3. Decisions

| # | Decision | Why |
|---|---|---|
| D1 | **Four states:** `ShortQueue`, `MediumQueue`, `LongQueue` and `Closed`. An entrance starts with none, and only an entrance has one: for any other point the answer is the `404` of a point that does not exist | The three queues are those of the report *Queue at an entrance* (features §6.1). `Closed` is persona P3's case, *an entrance closed*, and a gate nobody can use has no queue. *Proposed* |
| D2 | **The last status set stands, with no version in the call.** It is not part of the point's version either | It says what is seen now, so the newest is the right one, and a member at the gate must not get a `409`. Kept apart, it does not make the rename of the same point fail |
| D3 | **Nothing is published** | No other service needs it. Transports only copies stops |
| D4 | **A new map version keeps the status and its time** | The drawing changed, not the queue. US-20 D9's lock makes an upload and a status wait for each other, so none is lost |
| D5 | **The member who set it is stored and logged, and is not in the answer** | Every participant reads the map; they need the time, not a name (M-10) |
| D6 | **The access rules are those of a point of US-20, with `Entrances.Update`:** the current map version, and `409` in a suspended or closed event | One rule for everything on the map. In a draft the team can try it before the event opens |
| D7 | **A status does not end by itself.** The page always shows its time, with the day when it is not today | A status that vanishes looks like a gate with no problem. US-60 decides how an old one looks to the participant |
| D8 | **The page is a section of the control room and of the field team's page.** Whoever lacks the permission sees the statuses, and a change is refused | These are the two teams that have it in the suggested teams (features §4.2). The app does not know the permissions of the user; every staff page works this way |

## 4. Edge-case matrix

| Case | Expected | Test |
|---|---|---|
| `Entrances.Update` sets *long queue* | `200`; every member reads it with the time; the other entrances do not change; one log line with no name of the gate | `EntranceStatusIT` · `US-59 AC-1 Gate 2 …` |
| Set twice; then the entrance is renamed | The last one stands; the rename works and keeps it | `EntranceStatusIT` · `US-59 D2 …` |
| A new map is uploaded | Same status and same time; the old version is `404` | `EntranceStatusIT` · `US-59 D4 …` |
| A stage, a removed entrance, an unknown one, another event's | `404` | `EntranceStatusIT` · `US-59 AC-1 only …`; `EntranceServiceTest` · `US-59 D1 …` |
| Removed while the status is being set | `404`, nothing written | `EntranceServiceTest` · `US-59 D1 an entrance removed …` |
| No token; a participant; each other permission; an EventAdmin of another event | `401`; `403`; `403`; `404` | `EntranceStatusIT`, `EntranceServiceTest`, `SecurityIT` |
| No state, an unknown one, or a time sent by the caller | `400` | `EntranceStatusIT` · `US-59 AC-1 a body …` |
| Suspended or closed event | `409` | `EntranceStatusIT`, `EntranceServiceTest` · `US-59 D6 …` |
| A row with a state and no time, or on a point that is not an entrance | Refused by the database | `EntranceStatusIT` · `US-59 AC-1 V10 …` |
| No map yet; a refused read (`401`, `403`) | *Este evento ainda não tem mapa*, and it appears by itself within about 10 s of the upload; the reason of the refusal, with *Tentar novamente* *(2 January 2027, review of #355)* | `desktop.spec.mjs` |
| A status of the day before | The page says the day | `entranceView.test.mjs` |

## 5. Handoff

- **31 December 2026:** `mvn clean verify` green: 536 unit and 1066 integration tests, JaCoCo 2217 of 2224 lines and 620 of 627 branches, PIT 483 of 496 (run again with #351 merged). The type check and the 150 tests of the web app pass.
- The page was looked at in Chrome at 390 px, with a simulated API.
- The new test of `desktop.spec.mjs` was not run locally; the *Build and check the stack* job of the pull request runs it.
