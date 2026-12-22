# US-23 AC-2 (part 1) · The phone's location: reference points and the location's source

> **Issue:** [#251](https://github.com/tomasoliveira21/LABDSOF/issues/251) · **Type:** user story (F6, Help request) · **Services:** Events (the reference points) and Reports (the help request's location). Built by the owner of Reports and reviewed by the owner of Events (decision 5 of the [Sprint C planning of 15 December 2026](../Meetings/2026-12-15-sprint-c-planning.md); decision 7 of the [record of 18 December 2026](../Meetings/2026-12-18-phone-location-decisions.md)) · **Spec rules:** [README](README.md)
> **Sources:** issue #251; [ADR-007](../Technical/adr/0007-venue-map-representation.md) decision 6; the [record of 18 December 2026](../Meetings/2026-12-18-phone-location-decisions.md) (decisions 1 to 8); [security and privacy assessment](../Technical/security-and-privacy-assessment.md) M-1, M-10; [domain model](../Technical/domain-model.md) (`ReferencePoint`, `locationSource`, `locationAccuracyMetres`); [API outline](../Technical/api-outline.md) §3 (venue map) and §4.1; specs [US-19](US-19-venue-map-upload.md) (D8: a new version), [US-20](US-20-points-of-interest.md) (D1: only the current version takes writes) and [US-23](US-23-ask-for-help.md).
> **Base:** `main` at `8b6723d`, with the commit that made #251 *Ready* (18 December 2026) rebased on it. **Partial:** this PR is part 1 of #251. Part 2 (the web app: the permission prompt, the conversion in the browser, the fallback to the map, the accuracy circle in the control room and the reference points page) closes #251.

## 1. Source

**Story:** as a **participant** (P1 · Rita), I want the app to use my phone's location when I ask for help, so that the team finds me without me having to find myself on the map.

**This PR (part 1):** what the pages of part 2 need from the back end. In Events, a member with `Map.Edit` sets the three reference points of the current map version, and every member reads them with the map version. In Reports, a help request's location also says where it came from (`Map` or `Gps`) and, for `Gps`, its accuracy in metres; the people who see the location see both. **Not in it:** any page, and the conversion itself, which runs in the browser (record, decision 1).

| # | Acceptance criterion (#251) | Part | Tests (name starts with `US-23 AC-2`) |
|---|---|---|---|
| AC-1 | Given I ask for help, the app asks for the phone's location; if I allow it the request carries it; otherwise I mark the place on the map | 1: the request can carry a `Gps` location with its accuracy, and a request without a source is a map point as today. 2: the prompt and the fallback | `HelpRequestLocationTest`, `PhoneLocationIT` |
| AC-2 | Given the request carries the phone's location, the control room sees it on the event's map version, with its accuracy, and only the members who may see the location see it | 1: the source and accuracy reach exactly the views that carry the location; the reference points reach the pages. 2: the circle | `PhoneLocationIT`, `ReferencePointsIT`, `MapReaderTest` |
| AC-3 | Given the position is outside the venue or too inaccurate, the app asks me to mark the place on the map | 1: Reports refuses a `Gps` location above 50 m (the app never sends one). 2: the checks in the browser | `HelpRequestLocationTest`, `PhoneLocationIT` |

## 2. Quality gates

The gates of [#194](194-reports-postgres-outbox.md) §2 for `backend/reports` and of [US-19](US-19-venue-map-upload.md) §2 for `backend/events`, unchanged: JaCoCo ≥ 90 % lines and branches, PIT ≥ 80 % on the domain (and the application for Reports), Testcontainers on the Compose images, `ContractIT` in both.

## 3. Decisions

*Proposed* marks what no document settles: it is built as written here and waits for the team's review.

| # | Decision | Options weighed and why |
|---|---|---|
| D1 | **`PUT /api/v1/events/{eventId}/map-versions/{version}/reference-points`**, body `{ "referencePoints": [ { "position": { "x", "y" }, "latitude", "longitude" } × 3 ] }`, answers the map version (`200`). It replaces the version's three points; exactly three are required. `Map.Edit` or the EventAdmin, on an event that still accepts changes; only the current version (US-20 D1): any other version is the `404` of a version that never existed | Record decisions 5 and 6. *A `POST` per point:* the transform needs all three at once, and a version with one or two points would be a state nobody can use. *Removing them:* not asked; setting them again corrects a mistake |
| D2 | **`referencePoints` in every `MapVersion`** (an empty array until they are set), so the phone pages read them with the version, as the image (record, consequences) | A separate `GET` would be one more call on a slow network (SC1) |
| D3 | **"Almost on one line"** (record decision 6) *(Proposed)*: twice the triangle's area divided by the square of its longest side is below **0.05**, in the image and in latitude and longitude (longitude scaled by the cosine of the latitude, so a degree means about the same distance both ways); answered `400` | The measure does not depend on the size of the venue: an equilateral triangle gives 0.87, three points on a line 0. A triangle it keeps has every angle above about 3°; below that, a small error in one point moves the whole map. Three equal points are refused by the same rule. **On the image it is taken in normalised coordinates** (independent review): on a very wide image a triangle thin in pixels can pass; the page of part 2 shows the three points, so a member sees a thin one |
| D4 | **Bounds of a point** *(Proposed)*: `x` and `y` between 0 and 1 (ADR-007 decision 1), latitude between −90 and 90, longitude between −180 and 180, all finite; `400` otherwise | Bounds the transform needs; no venue check, since the map has no geography until its points are set |
| D5 | **Storage in Events:** table `map_reference_point`, three rows per version (`position` 1 to 3), with the bounds of D4 as `CHECK` constraints and a foreign key to the version; a `PUT` upserts the three rows by position, so two writes of one version queue on the rows and the last wins. A new version has none (record decision 5): nothing is copied on upload | *A `jsonb` column:* the bounds could not be constraints. *Delete and insert:* two writes at once would collide on the key |
| D6 | **No message on the bus.** Only the pages read the reference points, through Events | Reports never converts a position (record decision 1) |
| D7 | **One audit line** per write, *reference points set*, with the member's `userId`, the event and the version, **never a coordinate** (M-10) | The upload and the points of interest log the same way (US-19 D11, US-20) |
| D8 | **The location of a help request** *(Proposed: the names and the integer)*: `location` gains `source` (`Map` or `Gps`; absent means `Map`, so today's app keeps working) and `accuracyMetres` (an integer, required for `Gps` and refused for `Map`). It is a schema of its own, `HelpRequestLocation`; a community report's `Location` does not change | Record decisions 1 to 3. *Top-level fields:* the source and accuracy describe the location, and travel with it to every view. *A decimal accuracy:* metres are precise enough; the app rounds up |
| D9 | **A `Gps` accuracy above 50 m is refused (`400`)**, and so is one below 1 m | Record decision 3: above 50 m the app falls back to the map, so a request with more is a client bug. A point outside the image cannot arrive: `x` and `y` are already between 0 and 1 |
| D10 | **Storage in Reports:** `help_request.location_source` (`NOT NULL`, default `Map`, so every existing request is a map point) and `location_accuracy_metres`, with `CHECK` constraints for D8 and D9 (Flyway `V12`). A retry with the same `clientRequestId` must carry the same location, source and accuracy included, or it is `409` (US-25) | A request from before this PR was marked on the map, which is what `Map` says |
| D11 | **Who sees it:** the source and accuracy go wherever the location goes: the control room's views and the field team's task (US-23 AC-3, US-31 D3). The participant's own view has no location at all (US-24), never in a message (the bus carries no location, M-5) and never in a log (M-10) | Record decision 2 |
| D12 | **Part 1 of 2** *(Proposed)*: the record of 18 December 2026 (decision 7) said one pull request; the plan of the story's owner splits it into the back end (this PR) and the pages (part 2, which closes #251), so the Events part is reviewed before the pages depend on it | Part 2 starts from a merged contract |

## 4. Features (build order)

| # | Feature | Tests |
|---|---|---|
| F1 | Events: `ReferencePoint` and the rules of D3 and D4 | `ReferencePointTest` |
| F2 | Events: `openapi.yaml` (the `PUT`, `referencePoints` in `MapVersion`), `V5` `map_reference_point`, the port and its adapter, `PointService.setReferencePoints` (the access rules of a point), the audit line, `MapReader` | `PointServiceTest`, `MapReaderTest`, `ReferencePointsIT` |
| F3 | Reports: `Location` with its source and accuracy (D8, D9) | `HelpRequestLocationTest` |
| F4 | Reports: `openapi.yaml` (`HelpRequestLocation`), `V12`, the adapter, the controller; an integer field refuses a fraction (`accept-float-as-int=false`) | `PhoneLocationIT` |
| F5 | Documentation: API outline §3 and §4.1, `CHANGELOG.md`, this spec | `DocumentationIT` (Reports) |

## 5. Edge-case matrix

| Case | Expected | Test |
|---|---|---|
| Three good points | `200` with the three points; every member reads them in `current` | `ReferencePointsIT` · `US-23 AC-2 a member with Map.Edit sets the three reference points and every member reads them` |
| Set again | The new three replace the old | `ReferencePointsIT` · `US-23 AC-2 a member with Map.Edit sets the three reference points and every member reads them` |
| A new map version | Starts with none; the old version keeps its own | `ReferencePointsIT` · `US-23 AC-2 a new map version starts without reference points` |
| Two, four, or no points; a point out of bounds; three on a line; three equal | `400`, nothing stored | `ReferencePointTest` · `US-23 AC-2 three points almost on one line are refused`; `ReferencePointTest` · `US-23 AC-2 a point outside its bounds is refused`; `ReferencePointsIT` · `US-23 AC-2 a wrong set of points is refused and nothing changes` |
| Not the current version; another event's; a participant; no token; a closed event | `404` for the first two, `403` for a participant, `401` without a token, `409` for an event that no longer accepts changes; nothing stored | `ReferencePointsIT` · `US-23 AC-2 only Map.Edit sets the points, on the current version of an open event` |
| The audit line | One line with the user, the event and the version, no coordinate | `PointServiceTest` · `US-23 AC-2 setting the points writes one audit line without coordinates` |
| `Gps` with 1 m and 50 m; `Map` with no accuracy; no source | Stored and answered as sent to the control room and the field team; no source is `Map`; the participant's view has no location | `HelpRequestLocationTest` · `US-23 AC-2 a phone location carries its accuracy, a map point none`; `PhoneLocationIT` · `US-23 AC-2 the control room and the field team see the source and the accuracy` |
| `Gps` without accuracy, with 0, 51 or 12.5 m; `Map` with an accuracy; an unknown source; a latitude sent; a community report with a source | `400`, nothing stored | `HelpRequestLocationTest` · `US-23 AC-2 a wrong accuracy or source is refused`; `PhoneLocationIT` · `US-23 AC-2 a wrong accuracy or source is refused with 400` |
| A retry with another source or accuracy | `409` | `PhoneLocationIT` · `US-23 AC-2 a retry with another source is a conflict` |
| A participant who did not ask | Does not see another's request at all (`404`, US-24) | covered by `HelpRequestIT` (unchanged) |
| The documentation | The changelog and the API outline have the change; every test named here exists | `DocumentationIT` · `US-23 AC-2 the changelog and the API outline have the phone's location, and every test its spec names exists` |

## 6. Handoff

- **For part 2:** the browser reports the accuracy as a decimal; the app rounds it **up** (`Math.ceil`) and decides the fallback (above 50 m) on that rounded value, so 0.4 m is sent as 1 and 50.2 m falls back to the map instead of sending 51 (independent review).
- **Test first:** `ReferencePointTest` and `HelpRequestLocationTest` did not compile before their code; `PhoneLocationIT` failed before the Reports adapter (the body refused `source`). The Events unit tests and `ReferencePointsIT` were written before their code but first ran after it.
- **G1, G2, `backend/events`**, 22 December 2026: 411 unit and 787 integration tests, none failed or skipped; JaCoCo 99.6 % lines, 98.9 % branches; PIT 347 of 356 (97 %). Baseline on `main` (`8b6723d`): 391 unit, 770 integration, 99.6 % / 98.8 %, PIT 293 of 301 (97 %). The one new survivor is the boundary of the ground check (`<` against `<=` at exactly 0.05), which two real coordinates cannot hit; the image's boundary is tested.
- **G1, G2, `backend/reports`:** 262 unit and 363 integration tests, none failed or skipped; JaCoCo 98.6 % lines, 96.7 % branches; PIT 372 of 372. Baseline: 255 unit, 359 integration, 98.6 % / 96.6 %, PIT 372 of 372.
- **Existing tests changed** because every location and map version now has more fields: `ContractIT`, `MigrationIT`, `ReadVenueMapIT` and `UploadMapVersionIT` (Events); `FieldTasksIT`, `AcceptFieldTaskIT` and `LiveListIT` (Reports). Each now checks the new fields too.
- **G5:** not run locally (the machine ran out of memory on the full stack today); the pull request's `ci` job runs it.
- **G8:** an independent review found no high-severity defect. Fixed: a list of `null` points answered `500` (now `400`, in `ReferencePointsIT`); no test proved the latitude scaling (one now fails without it); D3 now says the image measure is in normalised coordinates, and its angle is stated correctly. Kept: `source` is not marked required in answers, because the schema is shared with the request.
- **G6:** guard against `8b6723d`: no blocking finding; census 1811 → 1829 test declarations. Warnings: `backend/events` is outside the Reports owner's paths, and decision 5 of 15 December 2026 gives this part to the owner of Reports, reviewed by the owner of Events; one `@SuppressWarnings("unchecked")` in `ReferencePointsIT` has its reason on the line.
