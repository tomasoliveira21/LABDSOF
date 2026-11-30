# US-27 (#74) · Help requests on the map

> **Issue:** [#74](https://github.com/tomasoliveira21/LABDSOF/issues/74) · **Type:** user story (F7, incident backoffice) · **Service:** Reports (owner area: Reports, the AI triage and observability, decision 13 of the [meeting of 15 November 2026](../Meetings/2026-11-15-sprint-a-review-and-sprint-b-planning.md)) · **Spec rules:** [README](README.md)
> **Sources:** [`features.md`](../Product/features.md) US-27 and §8 (cut line: US-27 is the first story dropped); [user workflows](../Product/user-workflows.md) (a new request appears on the list and the venue map of every member with `HelpRequests.Triage`); [ADR-007](../Technical/adr/0007-venue-map-representation.md) (normalised points; every `MapPosition` names its map version; older versions stay available, `GET …/map-versions/{version}`); [API outline](../Technical/api-outline.md) §4 (`GET …/help-requests`) and §7 (US-27: `GET …/map-versions/{version}`, `GET …/help-requests`); [`contracts/openapi.yaml`](../../backend/reports/contracts/openapi.yaml) (`listHelpRequests`, `Location`); [US-26 spec](US-26-live-help-request-list.md) (the live list, its permissions and polling); the comment on #74 of 22 November 2026 (the Events owner serves `GET …/map-versions/{version}` with US-21, #70).
> **Base:** `main` (`eea445b`). US-26 (#73), the only dependency, is merged (PR #216).

## 1. Source

**Story:** as a control-room member, I want to see the help requests on the venue map, so that I know where each one is. Persona P2.

**This PR:** the acceptance tests that the control room's live list (`GET …/help-requests`, US-26) gives the map what it draws: each request's point with the map version it was placed on, its category and its priority; and the contract without the `status` filter (D2). **Not in it:** `GET …/map-versions/{version}` (the Events service, served by its owner with US-21, #70); the map page of the web app (its owner, decision 13: what it needs is written on #74).

| # | Acceptance criterion (#74) | Tests (name starts with `US-27 AC-1`) |
|---|---|---|
| AC-1 | Given a request has a location, then it is shown at that point on the venue map, with its category and priority | `LiveListIT`, `ContractIT`, `DocumentationIT` |

## 2. Quality gates

The gates of [#194](194-reports-postgres-outbox.md) §2 for `backend/reports`, unchanged: `mvn verify` green, JaCoCo ≥ 90 % lines and branches, PIT `DEFAULTS` ≥ 80 % on `domain` and `application`, Testcontainers with the Compose images, the production migrations and the broker set-up, `ContractIT`, the `ci.yml` smoke on a fresh stack, `DocumentationIT` for this spec's tests, the diff guard, an independent review and green CI with SonarQube. No new endpoint: the list's security matrix is US-26's (§5).

## 3. Decisions

| # | Decision | Options weighed and why |
|---|---|---|
| D1 | **The map reads the control room's live list** (`GET …/help-requests`, US-26): same permission (`HelpRequests.Triage`), same first load and `updatedSince` polls, same 2 s polling (US-26 D7). Every item already carries `location` (`mapVersion`, `x`, `y`), `category` and `priority`; `null` category or priority until the AI suggestion is accepted or a member sets one, and the AI's suggestion in `triage` | API outline §7 names only `GET …/help-requests` for US-27 in Reports. *A map endpoint* (`GET …/help-requests/map`, points only): a second poll of the same rows every 2 s, with its own permissions and tests, for a smaller body the page does not need |
| D2 | **No `status` filter on the list** (owner decision, 29 November 2026): the parameter is removed from the contract, and a request sent with it gets the whole list | No criterion asks for it. With `updatedSince`, a filter would stop sending a request once its status leaves the filtered one, so the page would never drop it from the map. The page filters what it already holds. *Filter only the first load, `400` with `updatedSince`:* more code and one more contract case for a need no story has. Same reasoning as the US-31 PR ([#261](https://github.com/tomasoliveira21/LABDSOF/pull/261), D5) for `teamId` |
| D3 | **Each point is drawn on the map version it names**; points are never moved from one version to another | ADR-007 (every `MapPosition` names its version; older versions stay available for the requests that refer to them). The page gets an older version from the Events service (`GET …/map-versions/{version}`, #70) |

## 4. Features (build order)

| # | Feature | Tests |
|---|---|---|
| F1 | The list's items for the map: point, map version, category, priority (D1, D3) | `LiveListIT` |
| F2 | Contract: `status` removed from `listHelpRequests` (D2); API outline note | `ContractIT`, `LiveListIT` |
| F3 | Documentation: changelog, this spec | `DocumentationIT` |

## 5. Edge-case matrix

| Case | Expected | Test |
|---|---|---|
| A new request, not triaged yet | On the list with its point and map version; `category` and `priority` `null` | `LiveListIT` · `US-27 AC-1 each request on the list carries its map point, category and priority` |
| A member sets the category and the priority | Sent in the next poll with both | `LiveListIT` · `US-27 AC-1 each request on the list carries its map point, category and priority` |
| Requests placed on different map versions | Each keeps the version it was placed on, never the latest | `LiveListIT` · `US-27 AC-1 requests placed on different map versions keep their own version` |
| A point on the edge of the map (`x` = 0, `y` = 1) | Returned exactly | `LiveListIT` · `US-27 AC-1 requests placed on different map versions keep their own version` |
| `status` sent by a client | Ignored: the whole list | `LiveListIT` · `US-27 AC-1 a status parameter does not filter the list` |
| The contract | `listHelpRequests` declares no `status` parameter | `ContractIT` · `US-27 AC-1 the live list declares no status filter` |
| A closed request | Leaves the first load; sent once, `Closed`, in the next poll, so the page drops its point | `LiveListIT` · US-26 *a closed request comes back in the changes and leaves the first load* |
| Requests of another event | Never listed | `LiveListIT` · US-26 *requests of another event are never listed* |
| Member without `HelpRequests.Triage` | `403` | `LiveListIT` · US-26 *a member without HelpRequests.Triage is refused with 403* |
| Not a member, `Removed`, member of another event only | `404`, same body as an unknown event | `LiveListIT` · US-26 *a non-member, a removed member or a member of another event gets 404* |
| No token / expired / wrong signature / wrong issuer / wrong audience / not a JWT | `401` | `LiveListIT` · US-26 *every bad token gets 401* |
| Description with SQL or HTML | Listed as plain text | `LiveListIT` · US-26 *injection text is listed as plain text* |
| Changelog, API outline and this spec | The story is in both; every test named here exists | `DocumentationIT` · `US-27 AC-1 the changelog and the API outline have the story, and every test its spec names exists` |

## 6. Handoff and changelog

- **29 Nov 2026 · start.** Branch `feature/74-help-requests-on-map` from `main` (`eea445b`). D2 decided by the owner before work started.
- **29 Nov 2026 · baseline** on `eea445b` with JDK 21: 180 unit and 260 integration tests, JaCoCo 98.2 % lines (1159/1180) and 96.4 % branches (400/415), PIT 261/261 killed.
- **29 Nov 2026 · AC-1.** Tests first. `ContractIT` · *the live list declares no status filter* failed for the expected reason (`status` still in `listHelpRequests`) and passes once it is removed. The `LiveListIT` tests passed at once: the list of US-26 already carries the point, the map version, the category and the priority, so this story adds their acceptance tests, not code (D1). `mvn verify`: 180 unit and 265 integration tests, JaCoCo 98.2 % lines (1159/1180) and 96.4 % branches (400/415), PIT 261/261 killed (no production code changed). Diff guard: no blocking finding; one warning (an `@SuppressWarnings("unchecked")` in `ContractIT`) removed by reading the YAML with wildcard types; 1390 test declarations at the base, 1395 now.
- **29 Nov 2026 · independent review** (`/code-review high` on `eea445b...HEAD`, 6 findings). Fixed, test first: (1) the contract test compared a `$ref` string with `status`, so a shared `Status` parameter would pass: it now resolves each `$ref` to its component and compares names in lower case; (2) the PATCH case could pass through the 30 s window for new requests of `candidatesSince` even if the PATCH stopped moving `updated_at`: the request is now submitted a minute earlier, so only the PATCH lists it again; (3) the two map-version requests could tie on `submitted_at` on a coarse clock: the first is moved 5 s earlier. Kept, with reasons: (4) **conflict with #261:** both PRs edit the list's planned text in `openapi.yaml`, the §4 row of the API outline and `DocumentationIT`. Whichever merges second takes `main` (merge, never rebase): if #261 is first, this branch drops `teamId` and the routed-teams text with it; (5) **no meeting record for D2:** an owner decision inside Reports, recorded in this spec, the API outline and the changelog, as US-31 D3, D5 and D7 were; (6) **pre-existing:** Reports accepts any `mapVersion` ≥ 1, so a request may name a version the event does not have and the page cannot draw it. The `422` for an unknown map version is planned since US-23 and needs the event's map versions from Events (a `VenueMapVersionPublished` copy); left for that work, and the page is told on #74 to keep such a request on the list without a point.
- **30 Nov 2026 · smoke (G5)** on a fresh stack (`down --volumes`, images built, `up -d --wait`): 14 of the 15 check steps of the `ci` job pass. The logout step (US-02, #259) failed because the local gateway image is older than #259: the gateway image does not build on this machine (`CorrelationIdTest` waits for a plain-text log line and, inside `docker build` here, the log comes out as JSON; the same test passes on the host, 4/4, and in CI). The gateway is not touched by this branch; the CI smoke runs that step with the current image.
