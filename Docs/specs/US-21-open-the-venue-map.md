# US-21 · Open the venue map

> **Issue:** [#70](https://github.com/tomasoliveira21/LABDSOF/issues/70) · **Type:** user story (F5, Venue map) · **Service:** Events · **Spec rules:** [README](README.md)
> **Sources:** issue #70; [`features.md`](../Product/features.md) US-21 and §8.5 (US-21 is one step up in size, *first use of the map*); [API outline](../Technical/api-outline.md) §3 (`GET …/map-versions/current` and `GET …/map-versions/{version}/image`, both *Member*), §1.7 (Problem Details); [domain model](../Technical/domain-model.md) (`VenueMapVersion`, `PointOfInterest`, `PoiType`); [ADR-007](../Technical/adr/0007-venue-map-representation.md) (the image with an SVG marker layer, normalised coordinates, the accessibility of NFR-25 and decision 4's phone spike), [ADR-003](../Technical/adr/0003-database-and-data-ownership.md), [ADR-006](../Technical/adr/0006-identity-and-access.md), [ADR-013](../Technical/adr/0013-api-gateway.md) M-10; specs [#192](192-events-service.md) (D5, D8), [US-19](US-19-venue-map-upload.md) (D8, D9) and [US-20](US-20-points-of-interest.md) (D1, D4).
> **Base: `main`.** This story needs nothing from an open pull request.
> **Entity states:** the proposal of 15 November 2026 §4 is used (#198 open), as every Events pull request so far.

## 1. Source

**Story:** as a **participant** — persona P1 · Rita — I want to open the venue map with its points of interest, so that I know where things are.

**This spec is unusual, and §3 D1 says why: the behaviour this story asks for is already on `main`, and it did not arrive through a pull request of this issue.** The read side of the venue map — `MapReader`, `GET …/map-versions/current` and `GET …/map-versions/{version}/image` — landed in commit `bd82915`, *"Feature: Connect participant help requests in the browser"* ([#274](https://github.com/tomasoliveira21/LABDSOF/pull/274)), because the participant's help-request page needed a map to put a point on. The page itself, `frontend/src/operations/VenueMap.tsx`, landed in [#277](https://github.com/tomasoliveira21/LABDSOF/pull/277).

So **US-21 has no spec and not a single test named `US-21 AC-n`** — rule R5 of the [specs README](README.md) and the story-level Definition of Done both ask for those, and neither was met. The nearest test is `UploadMapVersionIT.participantReadsTheMap`, named *"268 a participant reads the latest map and its PNG, and an outsider cannot"*: it covers a good part of AC-1 and AC-2 but is named after the browser task, not after this story, so nothing ties the story's criteria to a test.

**This PR therefore adds the spec and the tests, and changes no production code.** What it delivers is the evidence the DoD asks for, and the record of what the implementation actually decided — which until now lived only in the code.

| # | Acceptance criterion | Tests (name starts with `US-21 AC-<n>`) |
|---|---|---|
| AC-1 | Given the event has a map, when I open it, then I see the current version with every point, its icon and its name | `ReadVenueMapIT`, `MapReaderTest` — the API answers the `type`, from which the page picks the icon (D2) |
| AC-2 | Given the team uploaded a new map version, when I open the map again, then I see the new version | `ReadVenueMapIT`, `MapReaderTest` |

**Not in it:** reading an **older** version back, which is `GET …/map-versions/{version}` and still answers `501` naming US-27; filtering by type, which is US-22 (#95) and which the page already does (D5); marking the participant's own location, which `features.md` §8.5 puts in Sprint C; the phone spike of ADR-007 decision 4, which is still open and is **not** this story's to close (D6).

## 2. Quality gates

The gates of [`README.md`](README.md), unchanged, on `backend/events`. Since this PR adds only tests, the gates can only go up; the baseline it starts from is #286's head (US-20): 360 unit and 715 integration tests, JaCoCo 1514/1519 lines and 369/374 branches, PIT 287 mutations with 280 killed.

## 3. Decisions

| # | Decision | Options weighed and why |
|---|---|---|
| D1 | **Document and test what is on `main`; do not rewrite it.** The implementation is correct and in use by two pages, so this PR adds `Docs/specs/US-21-open-the-venue-map.md` and an `ReadVenueMapIT` with `US-21 AC-n` names, and touches no production file | The story's value is delivered; what is missing is the evidence. *Reimplementing it under this issue:* it would churn code two merged pull requests depend on, for no behavioural gain, and would make #274 and #277 look wrong when what they did was deliver early. *Closing #70 as done without a spec or tests:* it leaves the DoD unmet and the story's criteria untied to any test — the state this spec exists to end. **The process point is raised on #70, not decided here:** decision 13 of 15 November 2026 gives the Events backend to this owner and the pages to the web app's, and this read crossed that line. It did no harm; it did cost the story its spec |
| D2 | **The *icon* of AC-1 is the web app's, not the API's.** The contract answers `type` from the seven codes of `PoiType`, and `frontend/src/operations/VenueMap.tsx` maps each to an icon (`poiIcons`). So the backend tests assert the `type`, the `name` and the `position`, and AC-1's *icon* is satisfied by that mapping | A code is the stable thing to put on the wire; an icon name is a presentation choice that must be free to change without a contract change, and ADR-007 already puts the marker layer in the page. The alternative — an `icon` field in `MapVersion` — would make every icon change a contract change and a redeploy of the service |
| D3 | **Any active member may read it, and the status rule of #192 D5 decides which** — so a `RegularUser` of a **draft** event gets the same `404` as a non-member, and a **closed** event's map is still readable | `MapReader` calls `EventReader.of`, which is the one place this rule lives. A closed event's map must stay readable, because the help requests and reports of a finished event still point at it (US-27, US-47); it is only no longer *editable* (US-20 D6). The asymmetry is deliberate and now written down |
| D4 | **An event with a map but no points is `200` with an empty `pointsOfInterest`; an event with no map at all is `404`.** A map version with no points is a perfectly good map | The two cases are different questions and the page shows them differently — *Sem pontos de referência para este filtro* against the map, versus no map to show at all. Answering `404` for a pointless map would make a freshly uploaded map look missing until the first point was placed |
| D5 | **The page reads `current` first and then the image of the number it answered**, rather than the API offering a *current image* path | It is what the contract has, and it is what makes US-27 possible with no new operation: an older version's image is the same path with another number. It also means the page always knows which version it is drawing, which is what the caption shows and what a help request has to record (US-23) |
| D6 | **Both reads answer `Cache-Control: no-store`, and the image also `X-Content-Type-Options: nosniff`** | AC-2 is a caching question before it is anything else: a new upload reuses no URL for the metadata, so a cached `current` would show the old version after an upload and the criterion would fail intermittently. `nosniff` on the image is T9 of ADR-007 — the bytes are a member's upload, re-encoded to PNG, and must never be interpreted as anything else |
| D7 | **The points come from `livePointsOf`, so a removed point is not in the answer** and each version carries its own | US-19 D8 freezes each version's points and US-20 D4 removes them with a soft delete. The participant must not see a WC that was taken down, and must still see the version's own points after a newer upload exists |

## 4. Features (build order)

| # | Feature | Tests |
|---|---|---|
| F1 | `ReadVenueMapIT`: AC-1 and AC-2 over HTTP against the real database and the real volume, with the edge cases of §5 | `ReadVenueMapIT` |
| F2 | `MapReaderTest`: the use case's own rules — the status rule of D3, the empty-points case of D4, the live-points rule of D7 and the missing-map `404` — on `InMemoryPorts` | `MapReaderTest` |
| F3 | Documentation: this spec, `CHANGELOG.md`, the dated note in the API outline §3 recording that the reads are served and **by which pull request**, and the process point on #70 | — |

## 5. Edge-case matrix

| Case | Expected | Test |
|---|---|---|
| No token on either read | `401` with `WWW-Authenticate: Bearer` | `SecurityIT` (already, over `contractOperations()`) |
| Expired token, wrong signature, wrong issuer, wrong audience | `401` | `SecurityIT` (already) |
| A member opens the map of an event with one version and three points | `200`, the version, `uploadedAt`, and the three points with `type`, `name` and `position` | `ReadVenueMapIT` |
| A member opens a map with no points | `200` with an empty `pointsOfInterest` (D4) | `ReadVenueMapIT`, `MapReaderTest` |
| An event with no map version at all | `404` on the metadata and on the image (D4) | `ReadVenueMapIT`, `MapReaderTest` |
| A second upload, then the map is opened again | the **new** version and **copies** of the live points, with new `poiId`s (AC-2, US-19 D8) | `ReadVenueMapIT` |
| A point removed before the read | not in `pointsOfInterest` (D7) | `ReadVenueMapIT`, `MapReaderTest` |
| A `RegularUser` member of a **draft** event | `404`, not `403`: a draft is not visible to participants (D3) | `ReadVenueMapIT`, `MapReaderTest` |
| An `EventAdmin` of that same draft | `200`: they may see it in any status (D3) | `ReadVenueMapIT`, `MapReaderTest` |
| A member of a **closed** event | `200`: a finished event's map stays readable (D3) | `ReadVenueMapIT`, `MapReaderTest` |
| A non-member, a member of another event, a `FarolAdmin` who is not a member, a removed member, an unknown event | the same `404`, each recorded as a refusal (US-14) | `ReadVenueMapIT`, `MapReaderTest` |
| Another event's version number on this event's path | `404` — the image is looked up by event **and** version | `ReadVenueMapIT` |
| A version number that does not exist, on the image | `404` | `ReadVenueMapIT` |
| A malformed event id; a malformed or non-positive version | `400` before the use case | `SecurityIT` (already) |
| The image of the current version | `200`, `Content-Type: image/png`, `X-Content-Type-Options: nosniff`, `Cache-Control: no-store` (D6) | `ReadVenueMapIT` |
| The metadata | `Cache-Control: no-store`, so an upload is never hidden by a cache (D6, AC-2) | `ReadVenueMapIT` |
| A row whose image file is missing from the volume | `404`, not a `500`: the row and the file can only disagree if the volume was reset (US-19 D9) | `ReadVenueMapIT`, `MapReaderTest` |
| Either read | the refusal recorded with the correlation id and the pseudonymous `userId`, and **never the point names or the file name** (M-10) | `ReadVenueMapIT` |

## 6. Handoff and changelog

### What this PR is, in one line

The spec and the tests US-21 never got, over an implementation that merged under two other issues. No production code changes.

### What the web app already does, and what it means for US-22

`frontend/src/operations/VenueMap.tsx` (#277) draws the image, lays the markers over it with the normalised coordinates, offers zoom in, zoom out and reset, a focusable marker per point, a list of the points beside the map and a sheet with the selected point's name and type — which is NFR-25 and the accessibility half of ADR-007's review, done. **It also already filters by type** (`Tudo`, `Entradas`, `Palcos`, `WC`, `Apoio`, `Paragens`), which is **US-22 (#95), a Sprint C story**. That is worth the team's attention: US-22's value is delivered, so the issue should either be closed as done against this page or kept open only for whatever it asks beyond the filter. Noted on #70 and #95 rather than decided here. *31 December 2026:* #95 was still needed. *Apoio* mixed first aid with information, so [US-22](US-22-filter-the-map.md) gives each type its own filter.

### Still open, and not this story's to close

- **The phone spike of [ADR-007](../Technical/adr/0007-venue-map-representation.md) decision 4** — pinch, pan and tap on a real iPhone (Safari) and a real Android (Chrome) — was to run *before* US-21 and US-22 were implemented. It did not, and both now are. The map runs on the laptop's browser at phone width, which decision 10 of 15 November 2026 says is what the demo uses, so nothing is blocked; but ADR-007's own condition is unmet and the owner of that spike is still unset. Raised on #70.
- `GET …/map-versions/{version}` for an older version is US-27's, and still answers `501`.
