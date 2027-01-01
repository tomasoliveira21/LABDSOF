# US-37 · Add shuttles and temporary stops

> **Issue:** [#98](https://github.com/tomasoliveira21/LABDSOF/issues/98) · **Type:** user story (F9, transport information and external integration) · **Services:** Transports · **Owner:** Tiago Teixeira · **Spec rules:** [README](README.md)
> **Sources:** issue #98; [`features.md`](../Product/features.md) US-37, §4.2 (permissions) and §8.5 (why US-37 is a Must of Sprint C); the [Sprint C planning record](../Meetings/2026-12-15-sprint-c-planning.md) §1 (US-37 and US-38 come before US-39 and US-42); [API outline](../Technical/api-outline.md) §3 (the `points-of-interest` operations and their note of 5 December 2026), §5 (Transports), §7.4 (`PointOfInterestChanged`) and D8 (who places a stop); the [domain model](../Technical/domain-model.md) (`TransportOption`, `TransportDeparture`, `PointOfInterest`); the Transports specs [#193](193-transports-service.md) (the local copies, D3) and [US-41](US-41-see-next-buses-home.md) (D2 to D4, D15: what `POST …/transport-options` already does and what it left to this story); the Events spec [US-20](US-20-points-of-interest.md) (the stops this story names, their soft delete and their version).
> **Base:** `main` (after PR #294). Dependency US-20 (#69) is merged.
> **Decided by the owner on 20 December 2026:** the story is the backend and its contract, not the backoffice form (D1); an unknown stop is a `409`, not a `400`, because Transports' copy can lag behind Events (D5); the stops placed before this consumer existed are recovered by changing the point in Events, not by a republish job (D3).

## 1. Source

**Story:** as an **EventAdmin** (or a member with `Transport.Edit`, P3 · Sofia), I want to add the event's shuttles and temporary stops with their schedule, so that participants know how to get home.

**This PR:** Transports starts keeping the event's **transport stops**, which until now it acknowledged and dropped (#193 D3), and serves the three write operations the API outline §5 gives this story: adding a **shuttle** with its stops and departures, **changing** an option (name, stops, departures) and **removing** one. The temporary stops themselves are points of interest of Events, which a member with `Transport.Edit` has been able to place since US-20 (#69, API outline D8): this story adds nothing there and names the stops those operations publish.

| # | Acceptance criterion | Tests |
|---|---|---|
| AC-1 | Given I add a shuttle with its stops and departure times, when I save, then it is stored for the event *(issue)* | `NewShuttleTest`, `ShuttleIT`, `TransportOptionDataIT` |
| AC-2 | Given a transport stop was placed, moved, renamed or removed in Events, then Transports keeps it and a shuttle can name it; a removed stop can no longer be named *(API outline §7.4, §5: "a shuttle's stops must be transport-stop points of the event")* | `TransportStopTest`, `LocalCopyServiceTest`, `LocalCopiesIT`, `ShuttleIT` |
| AC-3 | Given I change or remove an option, when I save, then the change is stored and a concurrent change does not overwrite it *(API outline §5: `PATCH` and `DELETE` belong to US-37)* | `TransportOptionServiceTest`, `ShuttleIT`, `TransportOptionDataIT` |
| AC-4 | Another event's user cannot read or change the event's transport data: a user who is not a member, an unknown event and a suspended event get the same `404` *(DoD, authorisation)* | `EventAccessTest`, `ShuttleIT` |
| AC-5 | Every write is logged with the correlation id *(DoD, structured logs)* | `ShuttleIT`, `LoggingIT` |

## 2. Quality gates

The gates of the [specs README](README.md) apply to `backend/transports`, as in #193, US-40 and US-41: JaCoCo 90 % of lines and branches, PIT 80 % on `domain` and `application`, Testcontainers PostgreSQL and RabbitMQ with the production migrations, and the security checks on every new operation (no token, expired, wrong signature, issuer or audience → `401`; wrong role → `403`; another event's user → `404`; bounds, malformed payloads, unknown and other-event ids, mass assignment).

## 3. Decisions

| # | Decision | Why |
|---|---|---|
| D1 | **Backend and contract only.** The backoffice form that calls these operations is built in the web app by its owner, and what it needs is written on #98 | The specs README (*Workflow*) and decision 13 of 15 November 2026 keep the pages with the web app's owner, as US-20 did for the map points. **#98 also has no mockup**, which the Definition of Ready has required for front-end pages since 15 November 2026: raised on the issue with this PR, not decided here |
| D2 | **Transports keeps the stops** (`PointOfInterestChanged`): a Flyway `V3` adds `transport_stop_copy` (`poi_id`, `event_id`, `map_version`, `name`, `position_x`, `position_y`, `deleted`, `version`), filled by the existing consumer. Only points of type `TransportStop` are stored; another type is acknowledged with a line and stored nowhere, as an unhandled type is today. **A strictly newer version wins**, and a removal keeps the row with `deleted = true`, as the membership copies do (#192 D3) | Until now the type was acknowledged and dropped (#193 D3), so no shuttle could name a stop. Storing only the type Transports decides with keeps the copy to what `team_copy` and `membership_copy` already do; keeping the deleted row is what stops a late older message from bringing a removed stop back |
| D3 | **The stops placed before this consumer existed are not in the copy**, and are recovered by **changing the point in Events** (`PATCH …/points-of-interest/{poiId}`, US-20), which republishes it with a newer version. The note goes on #98 and in [`local-delivery.md`](../Technical/local-delivery.md) | Those messages were acknowledged and are gone from RabbitMQ. The alternatives were worse: a republish job in Events is code in another member's service for one migration and would publish every point of every event at once; reading Events' REST API is forbidden (guide C4, API outline §8). Only #69's own points are affected, and the demo seeds its stops after this PR |
| D3a | **A venue map upload leaves its copied stops out too**, and the same recovery applies. When a new map version is uploaded, Events copies the live points onto it with **new ids** and version 1 (`MapVersionStore.copied`) but publishes only `VenueMapVersionPublished`, with no `PointOfInterestChanged` per copy, although US-19 D8 says each copy is announced by its own message. Transports does not consume `VenueMapVersionPublished`. So a shuttle naming a stop of the new map is `409` until that point is moved or renamed in Events, and the ids of the old map version stay live in the copy, since `liveStopIds` ignores `map_version` | Found in review of #303 by António Guerra. The fix belongs in **Events**, whose contract already promises the per-copy message: a consumer of `VenueMapVersionPublished` here would have to guess which new id replaced which old one, and reading Events' REST API is forbidden (guide C4). Filed as a follow-up on #98 rather than fixed in this PR, because it changes another member's service and no story names it yet. Recorded here, in [`local-delivery.md`](../Technical/local-delivery.md) and on the issue |
| D4 | **A shuttle** (`POST …/transport-options`, `mode: Shuttle`): `name` required, 1 to 100 characters as sent, then trimmed; `stopPoiIds` 0 to 20, each a stop of **this** event that is not deleted, no repeats; `departures` 0 to 50, each a `destination` (1 to 100 as sent, then trimmed) and a `scheduledAt`, with no two the same (`destination` and `scheduledAt`); `externalRoute` absent. A blank value, a control character, a repeat or a field that does not belong to the mode is `400` naming the field. At most **20 shuttles per event** (`409`), counted under the lock of the event's copy row, as the routes are (US-41 D4). Answer `201` with the option and a `Location` header | AC-1. The limits are the contract's and the schema's (`V1`); 20 shuttles is the bound US-41 D4 set for routes, and a festival runs a handful. PostgreSQL cannot store NUL, so a control character has to be a `400` and not a `500` (US-41 D2) |
| D5 | **An unknown or removed stop is a `409`**, not a `400`, with a detail that says the stop is not known in this event yet | Transports' copy is eventually consistent: a stop placed seconds ago may still be on its way, and D3 leaves the points of #69 out of the copy altogether. A `400` would tell the member their request is wrong when it is the copy that is behind; a `409` asks them to try again, which is what the other `409`s of this service mean. It leaks nothing: the caller is already an active member who may edit this event's transport |
| D6 | **Changing an option** (`PATCH …/transport-options/{optionId}`) sends the option's **new editable state**, not a set of changes: `name`, `stopPoiIds` and `departures`, where **what is absent is cleared**. A shuttle must keep a name (absent or blank is `400`); a bus route's name is cleared by leaving it out. `departures` belong to a shuttle only (`400` for a bus route); `mode` and `externalRoute` are not in the body at all (an unknown field is `400`). The body carries the **`version` it read**, and a mismatch is a `409` *This option changed meanwhile; read it again*, the convention of every write of the product since 21 November 2026. Answer `200` with the option and its new version | AC-3. The version is the only thing that keeps two members editing the same option from silently overwriting each other, the lesson of US-20 D2 and of my own US-20 review (#286 D9). **Absent means cleared** because the generated model cannot tell a missing list from an empty one (it reads both as empty, US-41 D2), so a "change only what you send" `PATCH` would clear the stops of a request that only renames: a full state is the only honest reading of this contract, and the form reads the option before it writes anyway, since it needs the version. The route is the bus route's identity, which US-41 D4's unique index is built on: it is removed and added again, never renamed |
| D7 | **Removing an option** (`DELETE …/transport-options/{optionId}`): `204`, with its departures (the `ON DELETE CASCADE` of `V1`). An option of another event or one already removed is the same `404`; a second `DELETE` is therefore `404`, not `204` | AC-3. A `404` is what the member sees for anything that is not there, and the form reads the list again (US-39) rather than counting on idempotence. The stops are **not** removed: they are Events' points, and other options may name them |
| D8 | **Who may write, and in which order the answers come**: exactly US-41 D3 — an active EventAdmin of the event, or an active member of a team that is not deleted whose permissions include `Transport.Edit`; a member without it is `403`; a non-member, a removed member, an unknown event and a suspended event are the same `404`; a **closed** event is `409`. The status is read again under the lock before the write, so an `EventChanged` applied in between still counts. Order: `401`, `400`, `404`, `403`, `409` | The three operations change the same data as US-41's `POST`, so they answer alike; a rule invented here would be a second rule to maintain. A closed event no longer changes (#242, #243) |
| D9 | **A bus route may now carry stops.** US-41 D2 answered `400` to `stopPoiIds` on an `ExternalBus` because nothing could check them; with D2 they are checked and stored, and the `PATCH` changes them. `GET …/bus-observations` ignores them | The API outline §5 gives `ExternalBus` a `stopPoiIds` from the start, and the reason to refuse it is gone. Showing them is US-39's and US-41's reading, not this story's |
| D10 | **Logs:** one `INFO` line per write that happened, with the correlation id already in the MDC (#193), `eventId`, `optionId`, `mode`, the action (`added`, `changed`, `removed`) and the caller's `userId`; never the stop names or the destinations. A refused attempt writes no more than its Problem Details answer and the access audit that already exists | AC-5, and the same line US-41 D15 writes for a route |
| D11 | **No `GET` in this story.** `POST` and `PATCH` answer the whole option, with its version, so the form can show what was stored; the list is US-39 (#100), António Guerra's | The API outline §5 gives `GET …/transport-options` to US-39, and the Sprint C order only requires that this story come first |

## 4. Features (build order)

| # | Feature | Tests |
|---|---|---|
| F1 | Domain: the stop copy and its version rule (D2), a new shuttle and its checks (D4), a change (D6) | `TransportStopTest`, `NewShuttleTest`, `OptionChangeTest` |
| F2 | Persistence: `V3` (D2), storing and reading the stops, inserting a shuttle with its departures, the change with its version, the removal (D4, D6, D7) | `TransportOptionDataIT`, `LocalCopiesIT`, `MigrationIT` |
| F3 | The consumer: `PointOfInterestChanged` into the copy, other types unchanged (D2) | `LocalCopyServiceTest`, `LocalCopiesIT`, `ConsumedContractIT` |
| F4 | `POST …/transport-options` for a shuttle: use case, controller, contract (`409`, `Location`), log line (D4, D5, D8, D10) | `TransportOptionServiceTest`, `ShuttleIT`, `ContractIT` |
| F5 | `PATCH` and `DELETE …/transport-options/{optionId}` (D6 to D10) | `TransportOptionServiceTest`, `ShuttleIT`, `ContractIT` |
| F6 | Smoke and documents (CHANGELOG, API outline §5, `local-delivery.md`, the note on #98) | `transports_smoke.py` |

## 5. Edge-case matrix

| Case | Expected | Test |
|---|---|---|
| A shuttle with a name, two stops and three departures | `201`, stored with both stops and the three departures | `ShuttleIT`, `TransportOptionDataIT` |
| A name with spaces around it, an empty or blank name, 101 characters, a control character | Stored trimmed / `400` / `400` / `400` | `NewShuttleTest`, `ShuttleIT` |
| A shuttle with no stops and no departures | `201` (the team adds them later with the `PATCH`) | `ShuttleIT` |
| `externalRoute` sent with `mode: Shuttle`; an unknown field; `stopPoiIds` with 21 ids; `departures` with 51 | `400` each | `ShuttleIT` |
| The same stop id twice; the same destination and time twice | `400` each | `NewShuttleTest`, `ShuttleIT` |
| A stop that is not in the copy; a stop of another event; a removed stop | The same `409` | `NewShuttleTest`, `ShuttleIT` |
| A 21st shuttle; two shuttles added at the same time with 19 already stored | `409`; one `201` and one `409` | `NewShuttleTest`, `TransportOptionDataIT` |
| `PATCH` with no version; with `mode` or `externalRoute`; with `departures` on a bus route; with the wrong version | `400`, `400`, `400`, `409` | `OptionChangeTest`, `ShuttleIT` |
| `PATCH` of a shuttle without a name; of a bus route without one | `400`; the name cleared, version + 1 | `OptionChangeTest`, `ShuttleIT` |
| `PATCH` with an empty or absent `stopPoiIds` and `departures` | Both cleared, version + 1 | `ShuttleIT`, `TransportOptionDataIT` |
| `PATCH` and `DELETE` of an option of another event, of an unknown id, of one already removed | The same `404` | `ShuttleIT` |
| Two `PATCH`es of the same option from the same read | One `200`, one `409`; one change stored | `TransportOptionDataIT` |
| `DELETE` of a shuttle with departures | `204`, its departures gone, the stops untouched | `TransportOptionDataIT`, `ShuttleIT` |
| A bus route: `POST` with stops, `PATCH` of its name and stops, `DELETE` | `201` / `200` / `204` | `ShuttleIT` |
| EventAdmin; team member with `Transport.Edit`; team member without it; member of a deleted team that had it; removed member | `201` / `201` / `403` / `403` / `404` | `EventAccessTest`, `ShuttleIT` |
| Not a member; unknown event; suspended event (all three operations) | The same `404` | `ShuttleIT` |
| Closed event: `POST`, `PATCH`, `DELETE` | `409` each | `ShuttleIT` |
| An event closed between the access check and the write | `409` | `TransportOptionDataIT` |
| No token, expired token, wrong signature, issuer or audience; a malformed event or option id | `401`; `400` | `ShuttleIT`, `SecurityIT` |
| `PointOfInterestChanged` for a `TransportStop`: placed, moved, renamed, removed | Stored, then updated, then `deleted = true` | `LocalCopiesIT` |
| The same message twice; an older version after a newer one; a type that is not a stop; a payload without `poiId`, `type` or `version` | Applied once / ignored / acknowledged and not stored / dead-lettered | `LocalCopyServiceTest`, `LocalCopiesIT` |
| A stop named with HTML (`<img onerror=…>`) | Stored and answered as text | `LocalCopiesIT` |
| A stop removed after a shuttle named it | The shuttle keeps it; a new `PATCH` that names it again is `409` | `ShuttleIT` |

## 6. Out of scope

- The participant's and the team's reading of the shuttles (`GET …/transport-options`, US-39, #100) and the backoffice form (D1, web app).
- Marking a shuttle delayed or cancelled (US-38, #99), which adds `expectedAt` and the status to the same option.
- Placing, moving or removing the stops themselves: Events, merged with US-20 (#69). The asymmetry US-20 left open (`Transport.Edit` may place a stop but not move or remove it) was settled on 31 December 2026: `Transport.Edit` does all three ([meeting record of 31 December 2026](../Meetings/2026-12-31-approval-of-proposed-decisions.md) §4, question 5).
- Showing a shuttle's stops on the venue map (US-21, US-22) and the buses (US-41, US-42).
- The points of interest of #69 that are missing from the copy: recovered by changing them in Events (D3), not by code here.

## 7. Handoff and changelog

- **20 December 2026 · Spec.** Written before the code, from the issue, the API outline §5 and the two Transports specs it continues. The decisions the issue left open are D1 (where the form lives, and the missing mockup), D3 (the stops of #69), D5 (an unknown stop is a `409`) and D6 (the version on the `PATCH`).

- **20 December 2026 · Backend (F1 to F6).** The stop copy, the shuttle, the change and the removal, with the smoke and the documents. Four calls made while building, each recorded here rather than left in the code:
  - **D6 changed while the contract was written**: a *change only what you send* `PATCH` is impossible on this contract, because the generated model reads a missing list as an empty one (US-41 D2). The body is therefore the option's **new editable state**, and the spec and the contract say so.
  - **The version is compared in the use case**, not only in the `UPDATE`: the service reads the option before it writes, so without that comparison a second change built from the same read would have won silently. The `WHERE version = …` of the `UPDATE` stays, for two requests at the same time.
  - **The `501` of a shuttle is gone**, and with it `ShuttleNotYetException`. The contract's `NotImplemented` response went with it: when this branch was written the plan was to move it to `GET …/transport-source-status`, but US-43 (#102) had already implemented that operation on `main`, so nothing answers `501` any more and the response component is dropped.
  - **A missing or zero `version` answers the generic `Invalid request content.`**: the contract's own `required` and `minimum` catch it before the domain does. The domain check stays as the guard for any caller that is not the generated controller.
  - `Departure` joined the `NON_NULL` mix-in, so `expectedAt` is absent until US-38 sets it, as the other optional fields are.
  - Clean `mvn verify`: 279 unit and 329 integration tests, JaCoCo above 90 % of lines and branches, PIT 236 of 244 mutations killed (97 %). After the review round: 297 and 359 tests, PIT 252 of 263 (96 %).

- **22 December 2026 · Review round (#303).** Merged `main` (US-43 had implemented `transport-source-status`, so the `501` plan of F5 no longer held) and took the eight findings of António Guerra and Bruno de Abreu Lopes. Two changed a decision rather than only the code:
  - **D5 now applies to the stops a `PATCH` adds, not to all of them.** Because the body carries the whole state (D6), resending a stop the option already holds used to re-check it, so a stop removed in Events after the option named it refused every later `PATCH` — with nothing the caller could send to get past it, since clearing the stop is itself a `PATCH`. A stop the option already holds is now kept whatever became of it in Events. `changeToRemovedStop`, which fixed the old behaviour, was replaced by three tests: adding an unknown stop is still `409`, keeping a removed one is `200` twice over, and replacing a removed one with a live one works.
  - **D3a was added** for the venue map upload, the same gap as D3 but recurring: the fix belongs in Events and is a follow-up, not this PR.
  - The rest were defects against decisions already written: the stop copy guarded on `event_id` (#214 D7), `[null]` departures and an out-of-range `scheduledAt` answering `400` instead of `500` (D4), and a stop's name checked by the producer's `trim()` rule instead of `isBlank()` (D2).
