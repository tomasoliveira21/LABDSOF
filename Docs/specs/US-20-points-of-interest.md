# US-20 · Place points of interest

> **Issue:** [#69](https://github.com/tomasoliveira21/LABDSOF/issues/69) · **Type:** user story (F5, Venue map) · **Service:** Events · **Spec rules:** [README](README.md)
> **Sources:** issue #69; [`features.md`](../Product/features.md) US-20 and §4.2 (`Map.Edit`, `Transport.Edit`); [API outline](../Technical/api-outline.md) §3 (the three `points-of-interest` operations and the note *`Map.Edit` (`Transport.Edit` for a transport stop, §5)*), §1.7 (Problem Details), §7.3 and §7.4 (`PointOfInterestChanged`, its one consumer and its payload), §10.1; [domain model](../Technical/domain-model.md) (`PointOfInterest`, `PoiType`); [ADR-003](../Technical/adr/0003-database-and-data-ownership.md), [ADR-004](../Technical/adr/0004-service-communication.md), [ADR-006](../Technical/adr/0006-identity-and-access.md), [ADR-007](../Technical/adr/0007-venue-map-representation.md) (normalised coordinates), [ADR-013](../Technical/adr/0013-api-gateway.md) M-10; specs [#192](192-events-service.md) (D5, D8), [US-19](US-19-venue-map-upload.md) (D6, D8, D10) and [US-06](US-06-create-event.md); decision 3 of the [meeting record of 21 November 2026](../Meetings/2026-11-21-report-type-codes-and-team-writes.md) (the version guard on every write).
> **Base: `feature/61-create-event`** — **stacked on [#257](https://github.com/tomasoliveira21/LABDSOF/pull/257)**, because both change `openapi.yaml` and `ContractIT`'s list of what is still a later story. Rebased onto `main` once #257 merges.
> **Entity states:** the proposal of 15 November 2026 §4 is used (#198 open), as every Events pull request so far.

## 1. Source

**Story:** as an **EventAdmin** (or a member with `Map.Edit`) — persona P3 · Sofia — I want to place, edit and remove points of interest on the map, so that people find entrances, stages, WC, first aid and transport stops.

**This PR:** the three operations that answer `501` today — `POST`, `PATCH` and `DELETE` on `/api/v1/events/{eventId}/map-versions/{version}/points-of-interest[/{poiId}]` — and the **first `PointOfInterestChanged` the product publishes**, which Transports needs before a shuttle can name its stops (US-37, US-39).

Most of what this story needs already exists, from US-19 (#68): the `point_of_interest` table with its type, name, coordinate and soft-delete columns, the `PointOfInterest` domain record, `VenueMaps.livePointsOf`/`addPoints`, and the copy of the live points onto each new version. What is missing is the web layer, the three use cases and the event.

**Not in it:** reading the map and its points back (US-21, #70, and US-27 for an older version — the next issue of this day); filtering by type in the app (US-22, #95, Sprint C); the transport options that point at a stop (US-37, #98); the map component of the back office, which is the web app's (decision 13: what it needs goes on #69).

| # | Acceptance criterion | Tests (name starts with `US-20 AC-<n>`) |
|---|---|---|
| AC-1 | Given I place a point of type *first aid* with a name, when I save, then it is stored at that position on the map | `PointOfInterestTest`, `PointServiceTest`, `PointsOfInterestIT`, `JdbcVenueMapsIT`, `EventContractIT` |
| AC-2 | Given I move or remove a point, when I save, then the change is stored | `PointOfInterestTest`, `PointServiceTest`, `PointsOfInterestIT`, `JdbcVenueMapsIT` — the move and the rename through the `PATCH`, the removal through the `DELETE`, each one version later and each publishing its `PointOfInterestChanged` |

## 2. Quality gates

The gates of [`README.md`](README.md), unchanged, on `backend/events`. Baseline this branch starts from (#257's head): 319 unit and 647 integration tests, JaCoCo 1344/1349 lines and 324/328 branches, PIT 232 mutations killed with none uncovered.

## 3. Decisions

| # | Decision | Options weighed and why |
|---|---|---|
| D1 | **Only the event's current map version takes writes.** A `{version}` that exists but is not the latest gets the same `404` as one that never existed, and so does a point of another event or another version | US-19 D8 freezes each version's points on purpose: a new upload copies the live ones onto the new version and *the version before it keeps its own*. Editing an old version would rewrite that history. The contract also leaves no room for anything else: these three operations declare `400`, `401`, `403` and `404` and **no** code for *wrong version*. *A `409` saying it is not the current version:* it would need the contract to say so and would confirm to the caller that an older version exists, which is `GET …/map-versions/{version}` (US-27) and a member's read. *Last write wins on any version:* a map's history stops being history |
| D2 | **Every write carries the version it read, so the contract gains a `409`** on the `PATCH` and the `DELETE`: *This point changed meanwhile; read it again.* The `POST` needs none — a new point brings its own id, so no row is contended | Decision 3 of 21 November 2026 is the rule for every write of this service, and US-11, US-16, US-17 and US-19 all declare the same `409`. Without it, two members moving one point from the same read both commit and publish **two `PointOfInterestChanged` carrying one version**, and Transports — which applies only a strictly newer version — would keep whichever arrived first. The same trap US-06 hit on its first EventAdmin, found there by a test |
| D3 | **`Map.Edit` places, moves and removes; `Transport.Edit` only *places* a `TransportStop`** — exactly as the API outline and the contract's own summaries have it. `Transport.Edit` on any other type is `403`, and a `Transport.Edit` member **cannot** move or remove the stop they placed | This is what the contract says, so it is what is built; but it is asymmetric enough to be worth the team's eye, and the question is raised on #69 rather than decided here: a member who may add a transport stop cannot fix a typo in its name. *Granting `Transport.Edit` the `PATCH` and `DELETE` of a `TransportStop`:* a change to §4.2's meaning and to the contract, which the README says goes to a meeting note. *Leaving the `Transport.Edit` branch to US-37 (#98):* a member the contract says may place a stop would get `403` today, which is worse than the asymmetry |
| D4 | **A removal is a soft delete, one version later**, not a `DELETE` of the row: `deleted_at` is set and `PointOfInterestChanged` carries `deleted: true` | The schema of §7.4 carries `deleted`, and Transports has to learn that a stop is gone — a row that simply vanished publishes nothing it can apply. The column and the domain's `deleted` flag were written for this in #192 D4 and US-19. A second `DELETE` of the same point is the `404` of D1, because a deleted point is not a live one |
| D5 | **`PointOfInterestChanged` is published here for the first time**, through the outbox in the business transaction (ADR-004), with `poiId`, `mapVersion`, `type`, `name`, `position` and `deleted` (API outline §7.4). `backend/events/contracts/events/point-of-interest.changed.schema.json` is added and `EventContractIT` validates a real message against it | #192 D1 and D7 set the pattern: the producer keeps the schema, and the first story to publish an event adds the factory and the contract test rather than leaving a payload helper in a test to drift. The binding already exists — `farol.events → transports.events-events` with `point-of-interest.changed` — so the message reaches its one consumer with no topology change |
| D6 | **The event must still accept changes**, as US-19 D6: a suspended or closed event takes no point (`409`), and the visibility of #192 D5 is checked first, so a `RegularUser` member of a draft gets `404` rather than `403` | One rule, one place: this reuses `EventReader.with(Permission)`, which US-19 extracted for exactly this reason. A closed event's map is still readable (US-21) but no longer editable |
| D7 | **No migration.** `V1__events.sql` already holds every column, the type check, the 1–100 name check, the `0..1` coordinate checks and the foreign key to the map version | #192 D3 and US-19 created the table with this story in mind. The bounds live in the domain too (`PointOfInterest`, `MapPosition`), as US-06 D8 argued for the event's |
| D8 | **The `PATCH` changes the name, the position, or both, and a body with neither is `400`** *Invalid point of interest.* The type is **not** changeable | The contract's `PointOfInterestChange` says *the fields to change; at least one* and omits `type`, which is right: a stage that becomes a WC is a different point, and `type` decides which permission placed it (D3), so letting it change would let a `Transport.Edit` member turn their stop into anything. An empty body is a request that asks for nothing and must not cost a version |

## 4. Features (build order)

| # | Feature | Tests |
|---|---|---|
| F1 | Domain: `PointOfInterest.placed`, `movedTo`/`renamed` (one version later) and `asDeleted`, with the bounds and the *at least one field* rule of D8 | `PointOfInterestTest` |
| F2 | Application: `PointService` with the three use cases, the `VenueMaps` port's `currentVersionOf`, `findLivePoint` and the three writes with the `Write` outcomes of D2, the `PointEvents.changed` factory (D5) and the `Transport.Edit` branch of D3 | `PointServiceTest`, `InMemoryPorts` |
| F3 | Adapters: `JdbcVenueMaps` with the guarded writes and the read-back, the controller methods replacing their three `501`, the `409` detail in `ProblemDetailsAdvice`, and `openapi.yaml`'s `409` and descriptions | `JdbcVenueMapsIT`, `PointsOfInterestIT`, `ContractIT`, `SecurityIT`, `LoggingIT` |
| F4 | `PointOfInterestChanged` through the real broker, from the factory, to the queue bound to `point-of-interest.changed`, and the consumed-schema file of D5 | `EventContractIT` |
| F5 | Documentation: this spec, `CHANGELOG.md`, `local-delivery.md` §0, the dated note in the API outline §3, the new checks in `infra/tests/events_smoke.py`, the front-end note and the D3 question on #69 | — |

## 5. Edge-case matrix

| Case | Expected | Test |
|---|---|---|
| No token on any of the three operations | `401` with `WWW-Authenticate: Bearer` | `SecurityIT`, the smoke |
| Expired token, wrong signature, wrong issuer, wrong audience | `401` | `SecurityIT` |
| A member without `Map.Edit` | `403` | `PointsOfInterestIT` |
| A `RegularUser` member of a **draft** event | `404`, not `403`: a draft is not visible to participants (D6) | `PointsOfInterestIT` |
| A non-member, a member of another event, a `FarolAdmin` who is not a member, an unknown event | the same `404`, each recorded as a refusal (US-14) | `PointsOfInterestIT` |
| A suspended or closed event | `409` *This event is not open.* (D6) | `PointsOfInterestIT` |
| `Transport.Edit` placing a `TransportStop`; placing any other type | `201`; `403` (D3) | `PointServiceTest`, `PointsOfInterestIT` |
| `Transport.Edit` moving or removing a `TransportStop` | `403` — the asymmetry of D3, raised on #69 | `PointsOfInterestIT` |
| A `{version}` that is not the current one, or does not exist | the same `404` (D1) | `PointsOfInterestIT` |
| A `poiId` of another event, of another version, or already deleted | the same `404` (D1, D4) | `PointsOfInterestIT`, `JdbcVenueMapsIT` |
| An event with no map version at all | `404` on all three | `PointsOfInterestIT` |
| `name` blank, or 101 characters; of exactly 1 and 100 | `400`; `201` | `PointOfInterestTest`, `PointsOfInterestIT` |
| `x` or `y` outside `0..1`; exactly `0` and exactly `1` | `400`; `201` | `PointOfInterestTest`, `PointsOfInterestIT` |
| `type` absent, or not in the contract's enum | `400` | `PointsOfInterestIT` |
| A `PATCH` with neither `name` nor `position` | `400`, no version change, nothing published (D8) | `PointServiceTest`, `PointsOfInterestIT` |
| A `PATCH` carrying `type`, `poiId` or `version` | `400` — `additionalProperties: false` | `PointsOfInterestIT` |
| A `PATCH` that sets the name it already has | `200`, one version later and one event: the write happened | `PointsOfInterestIT` |
| Two moves of one point from the same read | one `409`, one version, **one** `PointOfInterestChanged` (D2) | `JdbcVenueMapsIT` |
| Two points placed at once, same event and version | both `201`: each brings its own id, so nothing is contended | `JdbcVenueMapsIT` |
| A `DELETE` of a point already deleted | `404` (D4) | `PointsOfInterestIT` |
| An upload after a point is placed | the new version starts with a **copy** of the live points, the old version keeps its own (US-19 D8) | `PointsOfInterestIT` |
| Each of the three writes | one `INFO` line with the correlation id, the pseudonymous `userId`, the event, the version and the point — **never the point's name** (M-10) | `LoggingIT` |

## 6. Handoff and changelog

*(appended as the work goes)*
