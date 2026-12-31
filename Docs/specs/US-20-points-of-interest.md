# US-20 · Place points of interest

> **Issue:** [#69](https://github.com/tomasoliveira21/LABDSOF/issues/69) · **Type:** user story (F5, Venue map) · **Service:** Events · **Spec rules:** [README](README.md)
> **Sources:** issue #69; [`features.md`](../Product/features.md) US-20 and §4.2 (`Map.Edit`, `Transport.Edit`); [API outline](../Technical/api-outline.md) §3 (the three `points-of-interest` operations and the note *`Map.Edit` (`Transport.Edit` for a transport stop, §5)*), §1.7 (Problem Details), §7.3 and §7.4 (`PointOfInterestChanged`, its one consumer and its payload), §10.1; [domain model](../Technical/domain-model.md) (`PointOfInterest`, `PoiType`); [ADR-003](../Technical/adr/0003-database-and-data-ownership.md), [ADR-004](../Technical/adr/0004-service-communication.md), [ADR-006](../Technical/adr/0006-identity-and-access.md), [ADR-007](../Technical/adr/0007-venue-map-representation.md) (normalised coordinates), [ADR-013](../Technical/adr/0013-api-gateway.md) M-10; specs [#192](192-events-service.md) (D5, D8), [US-19](US-19-venue-map-upload.md) (D6, D8, D10) and [US-06](US-06-create-event.md); decision 3 of the [meeting record of 21 November 2026](../Meetings/2026-11-21-report-type-codes-and-team-writes.md) (the version guard on every write).
> **Base: `main`.** It was stacked on [#257](https://github.com/tomasoliveira21/LABDSOF/pull/257), because both change `openapi.yaml` and `ContractIT`'s list of what is still a later story, and was **rebased onto `main` on 5 December 2026** once #257 had merged. #257 went in as a squash, so the rebase was `--onto main` from the fork point, not a merge: one conflict, `MapController`'s constructor, which had meanwhile gained the `MapReader` of the participant reads (#274). **Rebased again on 5 December 2026** once [#287](https://github.com/tomasoliveira21/LABDSOF/pull/287) (US-21's spec and tests) had merged: as that review predicted, the three conflicts were all documentation — `CHANGELOG.md`, `api-outline.md` §3 and `local-delivery.md`, where the two stories' notes simply sit next to each other — and no code conflicted.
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

The gates of [`README.md`](README.md), unchanged, on `backend/events`. Baseline this branch started from (#257's head): 319 unit and 647 integration tests, JaCoCo 1344/1349 lines and 324/328 branches, PIT 232 mutations killed with none uncovered.

**Reached on this branch (5 December 2026, `mvn -f backend/events/pom.xml verify`, green):** 362 unit and **715 integration** tests, JaCoCo **1514/1519 lines (99.7%)** and **369/374 branches (98.7%)**, PIT **287 mutations with 280 killed (98%)**, test strength 99%. The five uncovered lines and five branches are the ones the baseline already carried; nothing was excluded and no gate was lowered.

**After the review of #286 (5 December 2026, rebased onto `main`, `verify` green again):** **381 unit** and **736 integration** tests, JaCoCo **1514/1519 lines (99.7%)** and **366/370 branches (98.9%)**, PIT **283 mutations with 278 killed (98%)**. The branch count fell by four because the duplicated name check went (one rule, one place, see below); the uncovered five lines and four branches are still the baseline's own.

## 3. Decisions

| # | Decision | Options weighed and why |
|---|---|---|
| D1 | **Only the event's current map version takes writes.** A `{version}` that exists but is not the latest gets the same `404` as one that never existed, and so does a point of another event or another version | US-19 D8 freezes each version's points on purpose: a new upload copies the live ones onto the new version and *the version before it keeps its own*. Editing an old version would rewrite that history. The contract also leaves no room for anything else: these three operations declare `400`, `401`, `403` and `404` and **no** code for *wrong version*. *A `409` saying it is not the current version:* it would need the contract to say so and would confirm to the caller that an older version exists, which is `GET …/map-versions/{version}` (US-27) and a member's read. *Last write wins on any version:* a map's history stops being history |
| D2 | **Every write carries the version it read, so the contract gains a `409`** on the `PATCH` and the `DELETE`: *This point changed meanwhile; read it again.* The `POST` needs none — a new point brings its own id, so no row is contended | Decision 3 of 21 November 2026 is the rule for every write of this service, and US-11, US-16, US-17 and US-19 all declare the same `409`. Without it, two members moving one point from the same read both commit and publish **two `PointOfInterestChanged` carrying one version**, and Transports — which applies only a strictly newer version — would keep whichever arrived first. The same trap US-06 hit on its first EventAdmin, found there by a test |
| D3 | **`Map.Edit` places, moves and removes; `Transport.Edit` only *places* a `TransportStop`** — exactly as the API outline and the contract's own summaries have it. `Transport.Edit` on any other type is `403`, and a `Transport.Edit` member **cannot** move or remove the stop they placed | This is what the contract says, so it is what is built; but it is asymmetric enough to be worth the team's eye, and the question is raised on #69 rather than decided here: a member who may add a transport stop cannot fix a typo in its name. *Granting `Transport.Edit` the `PATCH` and `DELETE` of a `TransportStop`:* a change to §4.2's meaning and to the contract, which the README says goes to a meeting note. *Leaving the `Transport.Edit` branch to US-37 (#98):* a member the contract says may place a stop would get `403` today, which is worse than the asymmetry. **Changed on 31 December 2026** ([meeting record of 31 December 2026](../Meetings/2026-12-31-approval-of-proposed-decisions.md) §4, question 5): `Transport.Edit` now places, changes **and removes** a `TransportStop`; every other type still needs `Map.Edit` |
| D4 | **A removal is a soft delete, one version later**, not a `DELETE` of the row: `deleted_at` is set and `PointOfInterestChanged` carries `deleted: true` | The schema of §7.4 carries `deleted`, and Transports has to learn that a stop is gone — a row that simply vanished publishes nothing it can apply. The column and the domain's `deleted` flag were written for this in #192 D4 and US-19. A second `DELETE` of the same point is the `404` of D1, because a deleted point is not a live one |
| D5 | **`PointOfInterestChanged` is published here for the first time**, through the outbox in the business transaction (ADR-004), with `poiId`, `mapVersion`, `type`, `name`, `position` and `deleted` (API outline §7.4). `backend/events/contracts/events/point-of-interest.changed.schema.json` is added and `EventContractIT` validates a real message against it | #192 D1 and D7 set the pattern: the producer keeps the schema, and the first story to publish an event adds the factory and the contract test rather than leaving a payload helper in a test to drift. The binding already exists — `farol.events → transports.events-events` with `point-of-interest.changed` — so the message reaches its one consumer with no topology change |
| D6 | **The event must still accept changes**, as US-19 D6: a suspended or closed event takes no point (`409`), and the visibility of #192 D5 is checked first, so a `RegularUser` member of a draft gets `404` rather than `403` | One rule, one place: this reuses `EventReader.with(Permission)`, which US-19 extracted for exactly this reason. A closed event's map is still readable (US-21) but no longer editable |
| D7 | **No migration.** `V1__events.sql` already holds every column, the type check, the 1–100 name check, the `0..1` coordinate checks and the foreign key to the map version | #192 D3 and US-19 created the table with this story in mind. The bounds live in the domain too (`PointOfInterest`, `MapPosition`), as US-06 D8 argued for the event's |
| D8 | **The `PATCH` changes the name, the position, or both, and a body with neither is `400`** *Invalid point of interest.* The type is **not** changeable | The contract's `PointOfInterestChange` says *the fields to change; at least one* and omits `type`, which is right: a stage that becomes a WC is a different point, and `type` decides which permission placed it (D3), so letting it change would let a `Transport.Edit` member turn their stop into anything. An empty body is a request that asks for nothing and must not cost a version |
| D9 | **A point write reads the current version with the event row held `FOR KEY SHARE`**, the shared form of the lock an upload takes `FOR UPDATE` (US-19 D7). An upload and a point write of one event therefore queue; two point writes never do | Found in the review of [#286](https://github.com/tomasoliveira21/LABDSOF/pull/286), and it is the lost update D1 was meant to prevent. The read of `max(version)` was unlocked, so under `READ COMMITTED` a write starting while an upload was still open saw the **old** version as current — the upload holds no lock on point rows, so nothing blocked it. The upload had already read the live points it copies, so the placed point stayed on the frozen version, the move was lost and the removed point came back on the new one, **with a `201`, a `200` or a `204` answered to the member either way**. With the lock, either the upload waits and copies the write, or the write waits, reads the new version and is the `404` of D1 — which is correct, because by then the version the caller named really is history. *`FOR UPDATE` in this read too:* it would make two members editing different points of one map queue behind each other, which D1's own reasoning rejects; `FOR KEY SHARE` is compatible with itself and with a plain `UPDATE` of the event. *`SERIALIZABLE` for these transactions:* a real option, but it moves the failure to a retry the three operations have no place to put, and it changes an isolation level the whole service shares |

## 4. Features (build order)

| # | Feature | Tests |
|---|---|---|
| F1 | Domain: `PointOfInterest.placed`, `movedTo`/`renamed` (one version later) and `asDeleted`, with the bounds and the *at least one field* rule of D8 | `PointOfInterestTest` |
| F2 | Application: `PointService` with the three use cases, the `VenueMaps` port's `currentVersionOf`, `findLivePoint` and the three writes with the `Write` outcomes of D2, the `PointEvents.changed` factory (D5) and the `Transport.Edit` branch of D3 | `PointServiceTest`, `InMemoryPorts` |
| F3 | Adapters: `JdbcVenueMaps` with the guarded writes and the read-back, the controller methods replacing their three `501`, the `409` detail in `ProblemDetailsAdvice`, and `openapi.yaml`'s `409` and descriptions | `JdbcVenueMapsIT`, `PointsOfInterestIT` (the log lines included, as `UploadMapVersionIT` does for US-19), `ContractIT`. **`SecurityIT` needed no change:** it drives every operation of `contractOperations()` against nine kinds of bad token and already listed the point paths among its malformed ids, versions and bodies |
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
| `Transport.Edit` moving, renaming or removing a `TransportStop`; any other type | `200`, `204`; `403` (D3, as changed on 31 December 2026) | `PointServiceTest`, `PointsOfInterestIT` |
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
| A point write that starts **while an upload is still open** | it waits on the event row and then reads the version the upload stored, so it is the `404` of D1 and never writes on the frozen version (D9) | `JdbcVenueMapsIT` |
| Two point writes of one map at once | neither waits for the other: the lock of D9 is shared | `JdbcVenueMapsIT` |
| A `DELETE` of a point already deleted | `404` (D4) | `PointsOfInterestIT` |
| An upload after a point is placed | the new version starts with a **copy** of the live points, the old version keeps its own (US-19 D8) | `PointsOfInterestIT` |
| Each of the three writes | one `INFO` line with the correlation id, the pseudonymous `userId`, the event, the version, the point and the action — **never the point's name** (M-10) | `PointsOfInterestIT` |
| A wrong version and a point that is not live | the same `404` to the caller, but `NO_SUCH_MAP_VERSION` and `NO_SUCH_POINT` in the US-14 log: the answer hides which it was, the log must not | `PointServiceTest` |

## 6. Handoff and changelog

### State — F1 to F5 done

Every feature is in. On `main` rebased (5 December 2026), `backend/events` runs **362 unit tests**; almost everything F3 to F5 added is an integration test, because what was missing was never the use case's logic but the web layer, the statements and the message. The two exceptions are the `ProblemDetailsAdviceTest` cases for the `400` and the `409`, and the paragraph below says why they had to be unit tests.

| # | Feature | Where it landed |
|---|---|---|
| F1 | Domain | `PointOfInterest.placed`/`changed`/`asDeleted`, `InvalidPointException`; `PointOfInterestTest`, 43 tests |
| F2 | Application | `PointService`, `PointEvents`, the four new `VenueMaps` methods, `EventReader.withAny`; `PointServiceTest`, 17 tests, with `InMemoryPorts.pointWriteOutcome` for the two outcomes no sequential request reaches |
| F3 | Adapters | `JdbcVenueMaps`, the three `MapController` methods, the `400` and `409` of `ProblemDetailsAdvice`, `openapi.yaml`; `PointsOfInterestIT` (new), `JdbcVenueMapsIT` (eight cases added, the last two for the lock of D9) |
| F4 | The event | `contracts/events/point-of-interest.changed.schema.json` and the `EventContractIT` case through the real broker, plus 13 rejection cases |
| F5 | Documentation | this spec, `CHANGELOG.md`, `local-delivery.md` §0, the dated note in API outline §3, four smoke checks, the D3 question on #69 |

**The `PATCH` and the `DELETE` were broken in every case, and only an integration test could say so.** `replacePoint` wrote `deleted_at = CASE WHEN :deleted THEN :at ELSE NULL END`. Inside a `CASE` Postgres cannot infer a parameter's type from the column being assigned — it only does that for a direct assignment — so the driver sent the instant as `text` and the statement died on `column "deleted_at" is of type timestamp with time zone but expression is of type text`. **Every move, every rename and every removal was a `500`**, and the unit tests could not see it: `InMemoryPorts.replacePoint` is a list operation with no SQL in it. The fix drops the `CASE` and decides in Java — `.param("deletedAt", point.deleted() ? Timestamp.from(at) : null)` — which is also the clearer statement. This is the one defect of this story that reached a commit, and it is worth the team's eye: **a guard expressed in SQL is only as tested as the adapter's own `*IT`.**

**The review of #286 found a lost update between a point write and a map upload, and it is the best lesson of this story.** D1 says only the current version takes writes; the code read `max(version)` with no lock, and the upload of US-19 locks the *event* row, not the point rows. So under `READ COMMITTED` a point write starting while an upload was still open read the old version as current, and the upload — which had already read the live points it copies — committed the new version without it: **a placed point left on the frozen version, a move lost, a removed point back on the map, and a success answered to the member in all three cases.** Every test of this branch passed, because each one of them is one transaction at a time. The fix is three lines, the shared form of the lock the upload already takes (D9), and the two cases that pin it — the write queueing behind an open upload, and two point writes *not* queueing behind each other — only exist as `JdbcVenueMapsIT` cases that hold two transactions open at once. **What generalises: a guard that compares a value read in this transaction is only a guard if something stops that value from changing under it.** The version guard of D2 was written carefully for the point row and the version number it reads was left unprotected; every service of this product has reads of exactly that shape.

**The three smaller things that review asked for, all taken.** The contract's `info.description` claimed the two map reads still answer `501`; US-21's reads have been served since #274, so it — and the Events row of `local-delivery.md`, which said the same — now name the one operation that is left, `GET …/map-versions/{version}` of US-27. `PointOfInterest.checked` duplicated `trimmedName` (same rule, same message, only the exception type differed); `trimmedName` now throws `InvalidPointException` and `checked` is gone, which is why the branch count in §2 fell. And the two `404`s of this story are now told apart in the US-14 log — `NO_SUCH_MAP_VERSION` and `NO_SUCH_POINT` — where before a wrong version was not recorded at all and a missing point was recorded as *no such event*; the answer to the caller still hides which it was. The `GONE` of a point deleted between the read and the write is deliberately **not** a refusal: the point was there when that member read it, so there is nothing about their access to answer.

**What the review of this branch found, and is worth carrying forward.** F2 and F3 were committed without their integration tests, and `ContractIT` still listed the three operations as answering `501` — the exact trap this spec's own *Traps already known* section names first. It was not caught because the module's `*IT` need Docker and the branch was left while #257 was in review. **The lesson for the next stacked story: a feature is not done until `mvn verify` has run on it, not just `mvn test`** — had it run once, both the `ContractIT` breakage and the `CASE` above would have surfaced the same minute. The three places `ContractIT` breaks were two here, not three: the `STORIES` map and the *N operations belong to later stories* count. The `@CsvSource` 405 row never named a points path, so it needed nothing.

**`SecurityIT` needed no change at all**, which is worth recording: it drives every operation of `contractOperations()` against nine kinds of bad token, and already listed the point paths among its malformed ids, malformed versions and malformed bodies. A contract-driven security test pays for itself exactly here.

**The `409` is not reproducible over HTTP, even on purpose, and the first attempt to assert it was a flaky test.** `PointOfInterestChange` carries no version and there is no `If-Match`, so the version a write carries is the one the use case itself read inside its own transaction (D2). Two `PATCH`es sent at once therefore give one `200` and one `409` when they overlap, and **two `200`s when they serialise** — which is correct, because the second one really did read the first one's result. A test asserting `[200, 409]` passed locally and failed on CI with `[200, 200]`: it was asserting the scheduler.

The fix follows what `ProblemDetailsAdviceTest` already does for US-16's and US-11's conflicts, and says so in its javadoc: **the outcome is pinned where it is deterministic and the answer where it is a pure mapping.**

| Pinned | Where | Why it is deterministic |
|---|---|---|
| The statement's `CONFLICT` and `GONE` | `JdbcVenueMapsIT` | The test fixes the version the write carries instead of re-reading it, so the second `UPDATE` cannot match |
| The `409` and its detail | `ProblemDetailsAdviceTest` | A pure mapping from the exception, no concurrency at all |
| That no write is ever lost | `PointsOfInterestIT.twoChangesAtOnceNeverLoseAWrite` | Asserts the invariant — one version and one `PointOfInterestChanged` per change that succeeded — which holds in either timing and which a lost update breaks |

If the team ever wants a client-carried version, that is a contract change and a meeting note; it would also make the `409` directly testable.

### What F1 left for F2 to F5, as it was written

`PointOfInterest.placed`, `changed` and `asDeleted` are in, with `InvalidPointException`. `PointOfInterestTest`: **43 tests**, up from 25. Branch `feature/69-points-of-interest` on top of `feature/61-create-event` (#257), commits `cc88d73` (this spec) and `14ed0ee` (F1).

**Why `InvalidPointException extends IllegalArgumentException`:** the name bound is one rule and the canonical constructor enforces it for every point — the ones a request carries *and* the ones the JDBC mapper reads back — so narrowing it to a request-only type would have meant two checks of one rule. Extending keeps the 25 existing assertions true; being a type of its own is what lets the advice answer `400` while a plain `IllegalArgumentException` stays a `500`. `MapPosition`'s own guard is untouched, because its javadoc already said a coordinate out of bounds *read back from the database* is broken data, not a caller's mistake — so `placed` and `changed` check coordinates **before** building one, the shape US-06 D8 used for the date range.

### What F2 to F5 still need, in order

**F2 — application.** A `PointService` with three use cases, all reusing `EventReader.with(Permission)` and the `acceptsChanges()` check of D6 (copy `MapService.editor`, which is four lines). The `VenueMaps` port gains:

| Method | Why |
|---|---|
| `int currentVersionOf(UUID eventId)` | D1: only the highest version takes writes. No such read exists yet — `nextVersionOf` locks and increments, which is the *upload's* need, not this one. `0` for an event with no map. **It does need the event row `FOR KEY SHARE` (D9), which the first version of this branch missed.** |
| `Optional<PointOfInterest> findLivePoint(UUID eventId, int mapVersion, UUID poiId)` | D1 and D4: another event's, another version's and an already-deleted point are all the same `404`. |
| `Write addPoint(PointOfInterest, UUID actor, Instant at)` | No guard needed: a new point brings its own id (D2). |
| `Write replacePoint(PointOfInterest, UUID actor, Instant at)` | D2: `WHERE poi_id = :id AND version = :version - 1 AND deleted_at IS NULL`, so a lost race is a `409` and a deleted point is a `404`. Serves the `PATCH` **and** the `DELETE` — a soft delete is a write of a deleted point, not a different statement. |

`PointEvents.changed(point, actor, at)` next to `MapEvents`/`TeamEvents`, routing key `point-of-interest.changed`, payload `poiId`, `mapVersion`, `type`, `name`, `position`, `deleted` (§7.4). The `Transport.Edit` branch of D3 goes here: the `POST`, `PATCH` and `DELETE` of a `TransportStop` accept either permission, everything else needs `Map.Edit`.

**F3 — adapters.** `JdbcVenueMaps` for the four methods above; the three controller methods replacing their `501` in `MapController`; `InvalidPointException` → `400` and `PointChangedConcurrentlyException` → `409` in `ProblemDetailsAdvice`; `openapi.yaml` gains the `409` on `PATCH` and `DELETE` (D2) and loses the three `501` descriptions.

**F4 — the event.** `point-of-interest.changed.schema.json` in `backend/events/contracts/events/`, and the `EventContractIT` case through the real broker. The binding `farol.events → transports.events-events` with `point-of-interest.changed` **already exists**, so no topology change.

**F5 — documentation.** `CHANGELOG.md`, `local-delivery.md` §0, the dated note in API outline §3, the smoke, the front-end note and the D3 question on #69.

### Traps already known, from the stories before this one

- **`ContractIT` breaks in three places when an operation stops answering `501`:** its `STORIES` map, the *N operations belong to later stories* count, and — the one #192's spec never recorded — a `@CsvSource` row asserting a path is `405`. US-06 hit all three.
- **`ContractIT.everyGeneratedClassIsCovered`** fails for any new generated model with no case in `models()`. Nothing new is generated here unless the contract gains a schema.
- **The module's test schema is shared by every `*IT`:** never assert `count(*)` over a table or the size of a list; take a baseline or filter by own id.
- **PIT finds the branches only an IT can reach.** US-06's lost-race branch needed a forced-outcome knob on `InMemoryPorts`; D2's `409` and `GONE` outcomes here will need the same, as US-11 and US-19 both did.
- **A `@CsvSource` cannot carry an apostrophe** (it is the quote character), and **`OutgoingEvent.payload` is a `Map.copyOf`** whose iteration order changes per JVM, so `containsExactly` on it passes under Surefire and fails under PIT.

### Question for the team, answered on 31 December 2026

**D3's asymmetry:** the contract gives `Transport.Edit` the `POST` of a `TransportStop` but not its `PATCH` or `DELETE`, so a member who may place a transport stop cannot rename or remove it. Built as written; the question is on #69. Changing it is `features.md` §4.2's meaning and needs a meeting note (README §2). **Answer:** `Transport.Edit` also changes and removes the stops ([meeting record of 31 December 2026](../Meetings/2026-12-31-approval-of-proposed-decisions.md) §4, question 5).
