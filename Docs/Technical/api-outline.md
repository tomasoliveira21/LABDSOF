# Farol — API Outline and Event Catalogue

> Sprint A deliverable 7 (assignment §7.1.2; guide C8). Issue #123.
> What each service exposes over REST and which domain events it publishes and consumes. This is an **outline**: the complete `openapi.yaml` of each service and the formal event schemas are written per story, contract-first (guide C7, [`spec-driven-development.md`](../Process/spec-driven-development.md)).
> Stories follow the numbering in [`features.md` §7](../Product/features.md#7-initial-backlog-user-stories) (US-01 to US-62). Entities follow [`domain-model.md`](domain-model.md). Roles and permissions follow [`features.md` §4](../Product/features.md#4-roles-teams-and-permissions-22-october-2026).
> Items marked **[WAITS: On]** follow the current proposal and wait for another owner's decision On. The outline's own decisions and those still waiting are in §10.
> Aligned on 26 October 2026 with [ADR-006](adr/0006-identity-and-access.md) (identity and access), [ADR-013](adr/0013-api-gateway.md) (gateway, rate limits) and the [Security and Privacy Assessment](security-and-privacy-assessment.md) (AC-9, M-5).
> 27 October 2026: account deletion (guide D7, #135) in §1.4, §2 and §7.4.
> 15 November 2026 ([meeting record](../Meetings/2026-11-15-sprint-a-review-and-sprint-b-planning.md), #188): the participant writes a description and no longer chooses a category; the AI suggests the category and the priority, not the team (§4, §4.1); priority scale (O7) and US-41 (O6) closed; one help-request status set and how local copies are rebuilt (#177, §7.2).

## 1. Scope and conventions

### 1.1 Scope

- **Must** and **Should** features (F1–F10, F12–F16). Of the **Could** features, F11 reuses the reads in §3, F17 is listed in §9 and F18 (US-61 and US-62) is outlined in §2.
- Per endpoint: method, path, purpose, the role or permission required, and the story. Request and response fields only for the core flow (help request, triage, field tasks).
- No service calls another service's REST API: services talk only through events (guide C4, [ADR-004](adr/0004-service-communication.md)).
- Not in this outline: Reports' diagnostic `GET /api/v1/status`, outside the product API. The synthetic `/api/v1/demo/help-requests` of the Sprint A walking skeleton (#166) was removed on 16 November 2026 (#194); Reports' [`openapi.yaml`](../../backend/reports/contracts/openapi.yaml) now holds the Sprint B endpoints of §4.

### 1.2 Paths

- Every path starts with `/api/v1` (guide C7).
- Paths are **per resource**, with no service prefix: `/api/v1/events/{eventId}/help-requests`. Each path belongs to exactly one service; the gateway routes by path, following the [route table of ADR-013](adr/0013-api-gateway.md#route-table) (guide C6). A new path must fit that table, or the table changes in the same PR.
- Anything that belongs to one event has `{eventId}` in its path, so every service can check membership and filter by event (guide D3, US-14).
- Resource names are plural and kebab-case, and match the entity names in [`domain-model.md`](domain-model.md).

### 1.3 Methods and state changes

- `GET` reads, `POST` creates, `PATCH` changes fields, `DELETE` removes.
- A change of state is an action: **`POST /{id}/<action>`** (e.g. `/publish`, `/close`, `/confirm`, `/accept`). Each action is one use case and, where another service needs it, one domain event.

### 1.4 Identity

- Login, logout and sign-up happen in Keycloak; Auth & Users has no `/login`, `/logout` or sign-up endpoint ([ADR-006](adr/0006-identity-and-access.md), guide E1).
- The account is created **just in time**, at the user's first authenticated `GET /me`; Auth & Users then publishes `UserProfileChanged` (§7.4). Never for a deleted `sub` (tombstone, §2): a token issued before the deletion gets `401`. A later `GET /me` whose token carries another name, issued after the stored one, updates `displayName` and publishes `UserProfileChanged` (US-04).
- The sign-up form is Keycloak's. Its Farol step puts the two terms claims in the access token (ADR-006, addendum of 17 December 2026); a malformed pair is ignored with a warning and the call goes on.
- `/me` stands for the account of the token's user. A user's `userId` is the token's `sub`.

### 1.5 Authorisation

- Checked **per event**: the user's role in that event (`EventAdmin` or `RegularUser`) and the permissions of their teams there. `FarolAdmin` is global and gives no access to any event's data.
- Each service decides from its own local copies: memberships and team assignments from Auth & Users (`MembershipChanged`), teams and their permissions from Events (`TeamChanged`). The token carries **only the identity** (`sub`, `email`, `name`, `aud = farol-api`); every service validates it and checks the permission in its use case ([ADR-006](adr/0006-identity-and-access.md), guide E2). A disabled or deleted account is refused at once (`UserStatusChanged`, `UserDeleted`).
- The tables use: **Authenticated** (any logged-in user), **Member** (any member of the event), **EventAdmin**, **FarolAdmin**, or a permission such as `HelpRequests.Triage`. An `EventAdmin` has every permission of their event.

### 1.6 Live lists and pagination

- Live lists are polled. Announcements use an event-specific position (§3). The other lists (backoffice, request status, reports on the map) use timestamps. They take **`updatedSince`** (ISO-8601 timestamp) and return only what changed, plus the `serverTime` to send next time.
- Other lists take `limit` (default 50, max 200) and `cursor`.

### 1.7 Errors

- **Problem Details** (RFC 9457), `application/problem+json`.
- **Rate limits** ([ADR-013](adr/0013-api-gateway.md#rate-limits)), per account, never per IP: 120 calls per minute on every path and **5 help requests per 10 minutes**, at the gateway; 5 reports per 10 minutes per event, in Reports (US-48). Login and sign-up are protected by Keycloak's brute-force detection.
- `400` invalid input, `401` not logged in, `403` no permission, `404` not found **or not a member of the event** (so as not to reveal that the event exists), `409` state conflict (e.g. a field task already accepted), `422` breaks a business rule (e.g. removing the last EventAdmin), `413` file too large (map upload over 20 MB), `429` too many requests, with `Retry-After`, `503` service unavailable, with `Retry-After`.
- **Problem types.** `type` is left out or `about:blank` unless the client has to tell one refusal from another of the same status. Those have a URI under `https://farol.test/problems/`, an identifier that serves no page: `last-event-admin`, `last-farol-admin`, `reauthentication-required` and `account-deletion-pending` (US-05, §2).

## 2. Auth & Users

Stories: US-01 to US-05, US-08, US-12, US-15, US-18, US-61.

Owns accounts, the `FarolAdmin` grant, memberships of events, team assignments, friend links and friendships. Keeps local copies of the events (status, name) and their teams (`EventChanged`, `TeamChanged`).

See [AccountStatus](domain-model.md#accountstatus) and [MembershipStatus](domain-model.md#membershipstatus) for the account and membership lifecycles. The MVP removes membership copies on `UserDeleted`. `MembershipChanged` retains its existing status field pending the contract decision in #198.

| Method | Path | Purpose | Requires | Story |
|---|---|---|---|---|
| — | _identity provider_ | Sign up, log in and log out happen in Keycloak; the web app sends its token on every call (§1.4). Sign-up asks for the terms on Keycloak's form. The name and the password change on Keycloak's own pages (US-04), opened by the web app as application-initiated actions | — | US-01, US-02, US-03, US-04 |
| `GET` | `/me` | My account: name, e-mail and global roles (`FarolAdmin`), so the web app knows what to show. The first call creates the account (§1.4); it also stores the version and time of the accepted terms from the token's `farol_terms_version` and `farol_terms_accepted_at` claims, at the first call that carries them, and never changes them after. The response does not show them. Since US-04 it follows the name in the token: a token issued after the stored name, with another name, changes `displayName` and publishes `UserProfileChanged` | Authenticated | US-01, US-03, US-04 |
| `GET` | `/me/memberships` | The events I am a member of, with my role and teams. Event name and status are omitted until the local projection is available | Authenticated | US-01 |
| `DELETE` | `/me` | Delete my account: `204` once it is gone, `202` while the deletion is pending (flow below), also when repeated. `422` if I am the last EventAdmin of an event (`last-event-admin`, with the `events` as `{ eventId, name }`) or the last `FarolAdmin` (`last-farol-admin`). `401` with the RFC 9470 challenge (`reauthentication-required`) if my login is more than 5 minutes old | Authenticated | US-05 |
| `GET` | `/accounts?email=` | Find the account to name as EventAdmin: exact match only, no partial search and no list; answers only the account id and display name; audited (assessment AC-9) | FarolAdmin | US-06, US-08 |
| `POST` | `/events/{eventId}/members` | Name a user EventAdmin of an event (`{ userId, role: EventAdmin }`), the first one or a new one; recorded with who and when | FarolAdmin | US-06, US-08 |
| `POST` | `/events/{eventId}/members/me` | Join the event as RegularUser (QR code or link); `404` if the event is not published in the local copy | Authenticated | US-12 |
| `GET` | `/events/{eventId}/members` | List the event's members with role and teams; filters `role`, `teamId` | EventAdmin | US-15, US-18 |
| `PATCH` | `/events/{eventId}/members/{userId}` | Make a member EventAdmin or RegularUser (`{ role }`); `422` for the last EventAdmin, `409` if the event is suspended or closed; recorded with who and when | EventAdmin | US-15 |
| `PUT` | `/events/{eventId}/members/{userId}/teams/{teamId}` | Add a member to a team; `404` if the user is not a member or the team is not in the local copy, `409` if the event is suspended or closed | EventAdmin | US-18 |
| `DELETE` | `/events/{eventId}/members/{userId}/teams/{teamId}` | Remove a member from a team; `409` if the event is suspended or closed | EventAdmin | US-18 |
| `GET` | `/me/friends` | My friend link's code (`linkCode`, once I created one), my `friends` and the requests `received` and `sent`, each entry `{ friendshipId, displayName }` | Authenticated | US-61 |
| `POST` | `/me/friend-link` | Create my friend link, or replace it, which stops the old code: `201` with `{ code }` | Authenticated | US-61 |
| `GET` | `/me/friend-links?code=` | Whose link this is: `{ displayName, relation }`, with `relation` one of `None`, `Own`, `RequestSent`, `RequestReceived`, `Friends`. `400` for a malformed code, `404` for one that opens nothing | Authenticated | US-61 |
| `POST` | `/me/friend-requests` | Ask the owner of the link (`{ code }`): `201` when it creates a request, `200` otherwise. A request that person had sent me is accepted by it. `404` for a link that opens nothing, `422` for my own link | Authenticated | US-61 |
| `POST` | `/me/friend-requests/{friendshipId}/accept` | Accept a request sent to me: `204`, also when repeated. `404` for anyone but the person asked | Authenticated | US-61 |
| `POST` | `/me/friend-requests/{friendshipId}/decline` | Decline a request sent to me, which deletes it: `204`. `404` for anyone but the person asked, and once it is answered | Authenticated | US-61 |
| `DELETE` | `/me/friends?friendshipId=` | Remove a friend, for both of us: `204`. `404` for a friendship that is not mine, a request still pending and a friendship already removed; `400` for a missing or malformed id | Authenticated | US-62 |

- The first EventAdmin of a new event (US-06) is named with the same `POST /events/{eventId}/members`, right after the event is created in Events (D3). The event reaches Auth & Users through `EventChanged`; until then the call returns `404` and the web app retries. If it never succeeds, the event shows no EventAdmin in the FarolAdmin's list (US-07), who names one there (US-08).
- E-mails are not verified (ADR-006), so before naming an account EventAdmin the FarolAdmin confirms with the organisation, outside Farol, that it is theirs (assessment AC-9).
- **Account deletion** (ADR-006, guide D7, #135). In the MVP: US-05 is Must and the GDPR gives the right to erasure.
  1. Refused with `422` while the user is the last EventAdmin of an event (`features.md` §4.1; they name another first, US-15, or the FarolAdmin does, US-08), or the last `FarolAdmin`. Checked in the same transaction that changes memberships, so an event is never left without an EventAdmin.
  2. Otherwise Auth & Users marks the account *pending deletion*, refuses it, and publishes `UserStatusChanged` (`Disabled`), so every service refuses it at once.
  3. Deletes the user in Keycloak (Admin API, client credentials), which also ends its sessions. If Keycloak is down, answers `202`, and a scheduled job retries.
  4. In one transaction: deletes the account, the `FarolAdmin` grant, memberships, team assignments, friendships (both sides) and consent records; keeps a **tombstone** (only the `sub` and `deletedAt`); writes `UserDeleted` to the outbox. The audit records only that a deletion happened, and when (assessment AC-10).
  5. Each consumer deletes or anonymises what it keeps (§7.4) and keeps its own tombstone.
- *21 December 2026 (#88, US-05 part D):* `DELETE /me` is built, with the flow above ([spec](../specs/US-05-delete-my-account.md) §8). An account whose deletion is pending gets `401` with the type `account-deletion-pending` from every other endpoint, a deleted one a plain `401` and a disabled one `403`. A scheduled job tries a pending deletion again, 2 s later at first and then less often, up to once a minute, until Keycloak answers. Friendships do not exist yet: the story that adds them adds their deletion.
- *22 December 2026 (#120, US-61):* friend links, requests and friendships have the six `/me` operations above ([spec](../specs/US-61-friend-requests.md) D1 to D17). A link's code goes in the query string or the body, never in the path, so the request logs do not hold it (D9). Nothing is published. Step 4 of the deletion takes the link and the friendships of both sides with the account (D12).
- *22 December 2026 (#121, US-62):* either of two friends removes the friendship, which is deleted ([spec](../specs/US-62-remove-a-friend.md) D1 to D6). The id goes in the query string: the request logs hold the path, where the accept already leaves it, and the two lines together would tell who was a friend of whom.
- **Tombstone:** Keycloak's `sub` is a UUID that is never reused and, once the account is gone, points to no one. It refuses a token issued before the deletion (still valid for up to 5 min) and makes late events about that `sub` (e.g. a retried `MembershipChanged`) be ignored, so no deleted copy comes back.
- *20 December 2026 (#90, US-08):* naming an EventAdmin is **recorded**: a Flyway `V8` adds `event_membership_change`, one append-only row per change of a membership's role that happened, with the member who decided it, **their display name copied at the time** and the time ([spec US-08](../specs/US-08-name-a-new-eventadmin.md) D2, D3). The membership row's `updated_by` and `updated_at` keep only the last change, which is not what the story's *recorded with my name and the time* asks for. A naming that changes nothing records nothing (D4), a refusal records nothing but its `WARN` line, and the name is never logged (D6, M-10). **No operation reads the record yet** (D5): the back office acts on `GET /events`, whose `eventAdmins` US-07 already serves. Deleting the account clears the copied name and keeps the row (D7, §7.4).
- *31 December 2026 (#94, US-15):* `PATCH /events/{eventId}/members/{userId}` is built ([spec](../specs/US-15-make-or-remove-an-eventadmin.md)). It answers `200` with the member, also when they already had the role. The `422` is the `last-event-admin` problem of `DELETE /me`, with the event in `events`. It only changes members: whoever has not joined the event is `404`. The change is recorded in `event_membership_change`, as US-08's.
- Publishes `MembershipChanged`, `GlobalRoleChanged`, `UserProfileChanged`, `UserStatusChanged` and `UserDeleted` (§7).

## 3. Events

Stories: US-06, US-07, US-09 to US-11, US-13, US-16, US-17, US-19 to US-22, US-44, US-45, US-58, US-59.

Owns events, teams with their permissions and help categories, map versions and points of interest, announcements and check-ins. Keeps local copies of the memberships and team assignments (`MembershipChanged`) and of the `FarolAdmin` grants (`GlobalRoleChanged`).

**Events**

See [EventStatus](domain-model.md#eventstatus) for transition guards and who can trigger them.

| Method | Path | Purpose | Requires | Story |
|---|---|---|---|---|
| `POST` | `/events` | Create an event as a draft (`{ name, organiserName, dates }`); the FarolAdmin then names its first EventAdmin in Auth & Users (§2) | FarolAdmin | US-06 |
| `GET` | `/events` | List every event with its name, dates, organisation, EventAdmins and status only | FarolAdmin | US-07 |
| `GET` | `/events/{eventId}` | The event's details, status, **version** and, once published, its join link (the QR code encodes it) | Member, EventAdmin | US-10, US-11, US-12 |
| `PATCH` | `/events/{eventId}` | Edit the name, dates or description of a draft or published event (`?version=` the version read; the dates are replaced as a pair) | EventAdmin | US-10 |
| `POST` | `/events/{eventId}/publish` | Publish a draft; generates the join link | EventAdmin | US-11 |
| `POST` | `/events/{eventId}/close` | Close a published event. It remains readable to members with access. New joins, help requests and reports are refused | EventAdmin | US-13 |
| `POST` | `/events/{eventId}/suspend` | Suspend a draft or published event, remembering its previous status. Participants lose access | FarolAdmin | US-09 |
| `POST` | `/events/{eventId}/reactivate` | Restore a suspended event to its recorded previous status (draft or published) | FarolAdmin | US-09 |
| `PUT` | `/events/{eventId}/organiser` | Correct the organiser's name (`{ organiserName }`), in any status; `204` | FarolAdmin | US-06 (#335) |

- *28 December 2026 (#93, US-13):* the `close` above is served ([spec US-13](../specs/US-13-close-an-event.md) D1 to D9). It answers the whole event, as the publish does, with **no join link**: a closed event keeps its join code — `event_join_code_once_published` names `Closed`, so clearing it would break the constraint — and never hands it out, which with Auth & Users joining only a published event is the *new joins are refused* of the row above, needing no code here (D5). It is the event's **EventAdmin's**, so it goes through the event's own visibility rules in the order of US-11 D3: a `RegularUser` of a published event is `403` and one of a draft or suspended event the `404` of US-14 (D3). Only a published event closes; a draft, a suspended one and an already closed one, a second close included, are `409` *Only a published event is closed.* (D2) — so a **suspended event has to be reactivated before it can be ended**, which is the state machine as the domain model has it and is raised for the team (spec §6). No `?version=`: the write names the status it expects, which makes the transition atomic without one (D4). No migration. **Reports now refuses help requests to an event that is not published** (§5 below), which is the other half of the story's criterion.
- *27 December 2026 (#92, US-10):* the `PATCH` above is served ([spec US-10](../specs/US-10-edit-event-details.md) D1 to D10). It is the one write of this resource that changes no status, so it is the first that has to be told which version its caller read: `?version=` is **required**, a missing one is `400` and a stale one `409`, and **`GET /events/{eventId}` now answers `version`** so the caller has one to send — the FarolAdmin's `GET /events` summary deliberately does not, because §4.1 allows that role five fields (D3). The fields sent replace what the event holds and those left out are unchanged; the dates are replaced as a pair or not at all, an empty description clears it, and a body with none of the three is `400` (D2, D6, D8). An edit that sets the values the event already has still costs a version and still publishes, as US-20's point does (D8). A suspended or closed event is `409` *This event is not open to changes.*, the same `acceptsChanges()` set as its teams and its map (D4). **`organiserName` is not editable** here or anywhere, which is [#335](https://github.com/tomasoliveira21/LABDSOF/issues/335) (D1), and shrinking the dates does not remove a check-in or a shuttle already on a dropped day, which is [#336](https://github.com/tomasoliveira21/LABDSOF/issues/336) (D5). No migration. Since #346, an end date moved back to a day that has passed is `400` ([spec 346](../specs/346-retention-after-the-event.md) D14).
- *24 December 2026 (#91, US-09):* the two status changes above are served ([spec US-09](../specs/US-09-suspend-and-reactivate-an-event.md) D1 to D9). Both answer the whole event, as the publish does. Only a draft or a published event suspends and only a suspended one reactivates; everything else, a second call of either included, is `409` (D2). They are the **FarolAdmin's**, who is a member of no event (US-06 D3), so a caller the role copy does not hold gets `403` and an event that is not there the same `404` as one hidden — read directly, not through the event's own visibility rules (D3). The join code is kept through the suspension and simply not answered while it lasts, so the links and QR codes already printed work again on the reactivation (D5). No migration: `V1` has held `previous_status` and its three checks since #192 (D1). `EventChanged` carries the new status and version, and never where the suspension came from (D6).

**Teams and permissions**

| Method | Path | Purpose | Requires | Story |
|---|---|---|---|---|
| `GET` | `/events/{eventId}/teams` | The event's teams with their permissions and help categories | EventAdmin, `HelpRequests.Triage`, `Reports.Review` | US-16, US-29, US-52 |
| `POST` | `/events/{eventId}/teams` | Create a team (`{ name }`), with no members and no permissions; `409` if the name is taken | EventAdmin | US-16 |
| `PATCH` | `/events/{eventId}/teams/{teamId}` | Rename a team or set the help categories it handles (`{ name, handledCategories }`) | EventAdmin | US-16, US-17 |
| `PUT` | `/events/{eventId}/teams/{teamId}/permissions` | Replace the team's permissions (`[{ permission, reportTypes }]`, from the fixed list in `features.md` §4.2); recorded with who and when | EventAdmin | US-17 |
| `DELETE` | `/events/{eventId}/teams/{teamId}` | Delete a team; Reports returns its routed requests to the control-room queue when it consumes `TeamChanged` | EventAdmin | US-16 |

**Venue map**

| Method | Path | Purpose | Requires | Story |
|---|---|---|---|---|
| `POST` | `/events/{eventId}/map-versions` | Upload a map (multipart, image or single-page PDF); a PDF is rendered to PNG ([ADR-007](adr/0007-venue-map-representation.md)); `400` for any other file and `413` above 20 MB (ADR-013 L-4), and the current map stays | `Map.Edit` | US-19 |
| `GET` | `/events/{eventId}/map-versions/current` | The current map version with every point of interest (type, name, position) | Member | US-21, US-22 |
| `GET` | `/events/{eventId}/map-versions/{version}` | An older version, for the requests and reports that refer to it | Member | US-27 |
| `GET` | `/events/{eventId}/map-versions/{version}/image` | The map's PNG | Member | US-21 |
| `POST` | `/events/{eventId}/map-versions/{version}/points-of-interest` | Place a point (`{ type, name, position }`) | `Map.Edit` (`Transport.Edit` for a transport stop, §5) | US-20, US-37 |
| `PATCH` | `/events/{eventId}/map-versions/{version}/points-of-interest/{poiId}` | Move or rename a point | `Map.Edit` (`Transport.Edit` for a transport stop, §5) | US-20, US-37 |
| `DELETE` | `/events/{eventId}/map-versions/{version}/points-of-interest/{poiId}` | Remove a point | `Map.Edit` (`Transport.Edit` for a transport stop, §5) | US-20, US-37 |
| `PUT` | `/events/{eventId}/map-versions/{version}/points-of-interest/{poiId}/entrance-status` | Set the status of an entrance (`{ state }`: `ShortQueue`, `MediumQueue`, `LongQueue` or `Closed`), with the time of the update; the current version only | `Entrances.Update` | US-59 |
| `PUT` | `/events/{eventId}/map-versions/{version}/reference-points` | Set the version's three reference points (`{ referencePoints: [{ position, latitude, longitude }] }`), in place of any it had; the current version only | `Map.Edit` | US-23 AC-2 (#251) |

- Filtering by type of place (US-22) happens in the app, over the points the current version already returns.
- A new map version starts with a copy of the previous version's points, which the team then moves.
- The files stay in a volume of the Events service and their references in its database (ADR-011, local deployment).
- **Entrance status, 31 December 2026 (#118, US-59):** an entrance of the current version carries `entranceStatus` (`state`, `updatedAt`) once a member sets it. The last one set stands, a new map version keeps it, and nothing is published on the bus ([spec](../specs/US-59-set-entrance-status.md)).
- **Reference points, 22 December 2026 (#251, US-23 AC-2):** every map version carries `referencePoints`, empty until a member with `Map.Edit` sets three; a new version starts with none ([ADR-007](adr/0007-venue-map-representation.md) decision 6). The phone pages read them with the version and convert the phone's position in the browser. Three points almost on one line are `400` ([spec](../specs/US-23-AC-2-phone-location.md) D3). Nothing is published on the bus.

**Announcements and check-in**

| Method | Path | Purpose | Requires | Story |
|---|---|---|---|---|
| `GET` | `/events/{eventId}/announcements?after=` | Active notices in publication order, newest first. Changes include `removedIds` (polling every 10 s, SC6 ≤ 15 s) | Member | US-44, US-45 |
| `POST` | `/events/{eventId}/announcements` | Publish an announcement (`{ message, expiresAt }`) | `Announcements.Publish` | US-44 |
| `PATCH` | `/events/{eventId}/announcements/{announcementId}?version=` | Edit the version read and show the edit time | `Announcements.Publish` | US-45 |
| `DELETE` | `/events/{eventId}/announcements/{announcementId}?version=` | Remove the version read | `Announcements.Publish` | US-45 |
| `GET` | `/events/{eventId}/check-ins/venue-code` | Get the code for display at the venue of a published event | EventAdmin | US-58 |
| `POST` | `/events/{eventId}/check-ins/me` | Submit `{ venueCode }`. A first check-in during the event and any valid repeat return 204. A first scan outside the running period returns 422. | Member | US-58 |

- [US-44](../specs/US-44-publish-an-announcement.md) serves GET and POST. The first read returns all active announcements, newest first. Further reads pass the preceding `cursor` unchanged as `after`. The cursor is an event-specific change position encoded as decimal digits. Each answer includes `items`, `cursor`, `serverTime` for expiry and the caller's current `canPublish`. POST requires a published event and checks permission again. It accepts a nonblank message of up to 500 characters and an optional future expiry.
- [US-45](../specs/US-45-edit-or-remove-an-announcement.md) implements PATCH and DELETE for active notices under the same grant. PATCH preserves publication time, adds `editedAt` and can replace or clear the expiry. DELETE returns 204. Both require the version read by the caller and return 409 on a stale version. Successful changes advance the cursor and preserve publication order. A delta returns active notices in `items` and the IDs of inactive changes in `removedIds`.
- [US-58](../specs/US-58-check-in-at-the-venue.md) uses a separate venue code in the event page fragment. The invitation and the normal event link never register attendance. Only a first check-in during the inclusive Europe/Lisbon dates publishes `CheckInRecorded`.
- Publishes `EventChanged`, `TeamChanged`, `VenueMapVersionPublished`, `PointOfInterestChanged` and `CheckInRecorded` (§7).
- *21 December 2026 (#88, US-05 part B):* Events applies `UserStatusChanged` and `UserDeleted` (§7.4). On every path that needs a token (all but `GET /status` and `GET /openapi.yaml`), a deleted account gets `401` (`WWW-Authenticate: Bearer error="invalid_token"`) and a disabled one `403`, with the problem texts of Auth & Users. A deleted EventAdmin leaves the `eventAdmins` of `GET /events` at once. [Spec US-05](../specs/US-05-delete-my-account.md) D5, D18.

- *5 December 2026 (#69, US-20):* the three `points-of-interest` operations are served, and `PointOfInterestChanged` is the **first event of this kind the product publishes** — Transports needs it before a shuttle can name its stops (US-37, US-39). Only the event's **current** map version takes writes: an older version that exists is the same `404` as one that never did, because US-19 freezes each version's points on purpose and the contract declares no code for *wrong version* (D1) — a write that starts while an upload of the same event is still open waits for it and then gets that same `404`, rather than landing on the version the upload has just frozen (D9). The `PATCH` and the `DELETE` therefore gained a **`409`** *This point changed meanwhile; read it again*, as every other write of this service since 21 November 2026; the `POST` needs none, since a new point brings its own id. A removal is a **soft delete** one version later, carrying `deleted: true`, because a row that simply vanished publishes nothing a consumer can apply (D4). The `PATCH` changes the name, the position or both, and a body with neither is `400`: the type never changes, since it is what decided which permission could place the point. **Open for the team** (`features.md` §4.2): the contract gives `Transport.Edit` the `POST` of a `TransportStop` but not its `PATCH` or `DELETE`, so a member who may place a transport stop cannot rename or remove it; built as written, question on #69 ([spec US-20](../specs/US-20-points-of-interest.md)).
- *5 December 2026 (#70, US-21):* `GET …/map-versions/current` and `GET …/map-versions/{version}/image` are served — and have been since **28 November 2026**, when they reached `main` in `bd82915` under [#274](https://github.com/tomasoliveira21/LABDSOF/pull/274) rather than under their own story, because the participant's help-request page needed a map to put a point on. Any **active member** may read both, with the status rule of #192 D5 deciding which: a `RegularUser` of a draft or suspended event gets the same `404` as a stranger, and a **closed** event's map stays readable, because the help requests and reports of a finished event still name it (US-27, US-47). A map with no points is `200` with an empty list; an event with no map at all is `404`. Both answer `Cache-Control: no-store`, so a new upload is never hidden behind a cache, and the image also `X-Content-Type-Options: nosniff`. The page reads `current` first and then the image of the number it answered, which is what lets US-27 read an older version's image with no new operation ([spec US-21](../specs/US-21-open-the-venue-map.md)).
- *26 November 2026 (#61 and #89, US-06 and US-07):* `POST /events` and `GET /events` are served. **`GET /events` was missing from `openapi.yaml`** — this outline specified it but the contract never declared it, because US-07 sat in Sprint C — and the contract now carries it with an `EventSummary` of exactly the five fields `features.md` §4.1 allows the FarolAdmin: `eventId`, `name`, `organiserName`, `dates`, `status`, `eventAdmins`. Deliberately not an `Event`: no description and no join link can reach that body. `eventAdmins` comes from the membership copy, active EventAdmins only, and is **empty** for an event whose first one has not been named yet, which is the state US-08 reads it for. The role itself is read from a local copy of `GlobalRoleChanged` (`global_role_copy`, Flyway `V2`), never from the token (ADR-006), and it still gives **no access to an event's data**: the FarolAdmin who lists an event gets the same `404` as a stranger on the event, its teams and its map (§4.1, confirmed 15 November 2026; US-07 AC-2; US-14). The new draft publishes the first `EventChanged` an event ever gets, which is what D3 of §2 needs before the name call there can succeed ([spec US-06](../specs/US-06-create-event.md)).

## 4. Reports

Stories: US-23 to US-36, US-47 to US-53.

Owns help requests, triage suggestions, community reports, field tasks and their audit history. Keeps local copies of the memberships and team assignments (`MembershipChanged`), the teams with their permissions, help categories and report types (`TeamChanged`), the event status, end date and closure (`EventChanged`) and the map versions (`VenueMapVersionPublished`). The AI triage runs inside Reports, through a queue (§7).

**Help requests**

See [RequestStatus](domain-model.md#requeststatus) and [#177](https://github.com/tomasoliveira21/LABDSOF/issues/177) for the request lifecycle.

| Method | Path | Purpose | Requires | Story |
|---|---|---|---|---|
| `POST` | `/events/{eventId}/help-requests` | Ask for help with a short description and a point on the map (§4.1); `422` if the event is closed or suspended. Sending the same `clientRequestId` again returns the request already saved, so the app can retry safely. After 5 in 10 minutes per account, in any event, Reports answers `429` with `Retry-After`; only saved requests count, so a retry is never limited (ADR-013 L-2, moved to Reports on 24 November 2026, [record](../Meetings/2026-11-24-help-request-rate-limit.md)) | Member | US-23, US-25 |
| `GET` | `/events/{eventId}/help-requests?updatedSince=` | Live list. Each caller sees only what they may: their own requests (`mine=true`) or all of the event's (`HelpRequests.Triage`); a field team gets its requests from `GET …/field-tasks` (US-31). | Member | US-24, US-26, US-27 |
| `GET` | `/events/{eventId}/help-requests/{requestId}` | One request. The participant sees only its description, status and the time of the last change; the control room also sees the category, priority, triage suggestion and the default team | Owner, `HelpRequests.Triage` | US-24, US-29, US-34 |
| `PATCH` | `/events/{eventId}/help-requests/{requestId}` | Set the category and the priority (`{ category, priority }`, either or both); recorded with who, when, old and new value | `HelpRequests.Triage` | US-28 |
| `POST` | `/events/{eventId}/help-requests/{requestId}/acknowledge` | Mark it *Seen* | `HelpRequests.Triage` | US-28 |
| `POST` | `/events/{eventId}/help-requests/{requestId}/route` | Route it to a team (`{ teamId }`); creates a field task; `422` if the team has no `HelpRequests.Respond` | `HelpRequests.Triage` | US-29 |
| `POST` | `/events/{eventId}/help-requests/{requestId}/accept-suggestion` | Take the AI's category and priority as the request's values; the default team follows from the category; recorded as the member's decision | `HelpRequests.Triage` | US-35 |
| `POST` | `/events/{eventId}/help-requests/{requestId}/close` | Close it: it leaves the active list | `HelpRequests.Triage` | US-30 |
| `GET` | `/events/{eventId}/help-requests/{requestId}/history` | Full change history (who, when, old and new values) | `HelpRequests.Triage` | US-28 |
| `GET` | `/events/{eventId}/triage-status` | Whether the AI triage is available, for the banner of scenario D1 | `HelpRequests.Triage` | US-36 |

**Community reports**

See [ReportStatus](domain-model.md#reportstatus) for transitions and map visibility.

| Method | Path | Purpose | Requires | Story |
|---|---|---|---|---|
| `POST` | `/events/{eventId}/reports` | Report a problem (`{ type, location, clientRequestId }`), saved as *Pending*; `429` with `Retry-After` when the participant reports too often | Member | US-47, US-48 |
| `GET` | `/events/{eventId}/reports?updatedSince=` | Live list. Participants see the confirmed, active reports without the reporter, and their own; reviewers see every report of the types they review | Member | US-47, US-49, US-50 |
| `POST` | `/events/{eventId}/reports/{reportId}/confirm` | Confirm a pending report. It appears on the map and counts for badges | `Reports.Review` for its type or EventAdmin | US-50 |
| `POST` | `/events/{eventId}/reports/{reportId}/reject` | Reject a pending report | `Reports.Review` for its type or EventAdmin | US-50 |
| `POST` | `/events/{eventId}/reports/{reportId}/unconfirm` | Withdraw a confirmed report, also after its expiry. It leaves the map and stops counting for badges. Record who changed it and when | `Reports.Review` for its type or EventAdmin | US-51 |
| `POST` | `/events/{eventId}/reports/{reportId}/dispatch` | Create a field task to verify a pending report or fix a confirmed report (`{ teamId, purpose: Verify \| Fix }`). Dispatch keeps the report status. Return `422` if the team has no `Reports.Respond` | `Reports.Review` for its type | US-52, US-53 |

- When the type has a deadline, Reports moves a pending or confirmed report to `Expired` automatically (US-49). A previously confirmed report keeps its badge credit after expiry or resolution.
- *28 December 2026 (#93, US-13):* `POST …/help-requests` now answers **422** *The event does not take help requests* unless the event is published — closed, suspended, still a draft, or a status Reports has not received, and nothing is saved ([spec US-13](../specs/US-13-close-an-event.md) D7, D8). Reports had gated **reports** on `Published` since US-47 D6, but `HelpRequestService` never read the event copy, so a closed event went on taking help requests and **so did a suspended one** — the same hole US-09 left; one check closes both. The status is read **after** the retry lookup and **before** the limit, so a retry of a request saved before the close is still answered (US-25) and a refused submission uses none of the account's five (L-2). Still planned with US-23: the `422` for a map version that does not exist.
- *15 December 2026 (#105, US-47):* `POST …/reports` and `GET …/reports` are served. The body is `{ type, location, clientRequestId }` and nothing else (no free text); the report is saved `Pending` with `expiresAt` from its type (`features.md` §6.1, decided on 15 December 2026, [record](../Meetings/2026-12-15-sprint-c-planning.md) decision 2; `null` for *Hazard* and *WrongInformation*); a retry returns it, other content with the same `clientRequestId` is `409`. Only a **published** event takes reports: Reports now keeps each event's status from `EventChanged`, and any other status, or none received, is `422`. Every poll of the list answers the whole list the caller may see now: a member with `Reports.Review` for a type, and the EventAdmin, get the pending reports of those types, and every member their own; with `updatedSince`, also the reviewed reports changed after it, so one that leaves `Pending` is sent once more. The page replaces its rows with each answer; any other member gets an empty list. No answer names the reporter (decision 6). Nothing is published until US-50 ([spec US-47](../specs/US-47-report-a-problem.md)).
- *17 December 2026 (#108, US-50):* `confirm` and `reject` are served, without a body, for who reviews the report's type and for the EventAdmin; `200` with the report, without the reporter. `403` for a member who reviews no type, `404` for a report of a type the caller does not review, as for an unknown one. `409` when the report has another status or is past its `expiresAt`; the same decision again is `200` and changes nothing. Each decision is recorded (who, when, old and new status). `confirm` publishes `ReportConfirmed` (§7.4, [schema](../../backend/reports/contracts/events/report.confirmed.schema.json)) with the report's `version`; `reject` publishes nothing. The 403/404 split, the repeat, a report of a closed event and a reviewer's own report are proposed, for the team's review ([spec US-50](../specs/US-50-confirm-or-reject-report.md) D2, D4, D10, D11). *19 December 2026:* a reviewer's own report is confirmed but `ReportConfirmed` is not published, so it earns no badge credit (D11, `features.md` §6.4).
- *18 December 2026 (#106, US-48):* `POST …/reports` answers `429` with `Retry-After` once the account has 5 saved reports in the event in the last 10 minutes (ADR-013 L-3; [record](../Meetings/2026-12-15-sprint-c-planning.md) decision 3); the detail says when the participant can report again. Only saved reports count, whatever their status now, and a retry of a saved report is still answered ([spec US-48](../specs/US-48-report-rate-limit.md)).
- *18 December 2026 (#109, US-51):* `unconfirm` is served, without a body, with the access, `403` and `404` of `confirm`; `200` with the report, now `Unconfirmed`. `409` when the report is `Pending`, has another status or is past its `expiresAt`; unconfirming it again is `200` and changes nothing; an `Unconfirmed` report cannot be confirmed again. It publishes `ReportUnconfirmed` (§7.4, [schema](../../backend/reports/contracts/events/report.unconfirmed.schema.json)) with the report's `version`, newer than its `ReportConfirmed` (one more; two more once the report has expired, US-49). Every decision on a report now records the member's name from the token too. The expiry limit and the repeat are proposed, for the team's review ([spec US-51](../specs/US-51-unconfirm-a-report.md) D3, D4). *19 December 2026:* a confirmed report can be unconfirmed also after its `expiresAt`, so a false report found late stops counting (D3; the domain model's `Expired → Unconfirmed` is proposed); an unconfirm of one's own report is published, as it only takes credit away (D9).
- *22 December 2026 (#107, US-49):* `GET …/reports` also answers, to every member, the event's `Confirmed` reports whose `expiresAt` has not passed, of any type, without the reporter; the page replaces its rows with each answer. Reports stores `Expired` for a `Pending` or `Confirmed` report once its time has passed (a job every 30 s, one change by the system, nothing published); a report confirmed before it expired can still be unconfirmed (*Proposed*, [spec US-49](../specs/US-49-confirmed-reports-on-the-map.md) D3, D4).
- *28 December 2026 (#110, US-52):* `dispatch` is served with `purpose: Verify` (`Fix` is `400` until US-53), with the access, `403` and `404` of `confirm`; `200` with the report, still `Pending`; `422` for a team that is unknown, deleted or without `Reports.Respond`; `409` when the report is not `Pending` or is past its `expiresAt`. A report has one live check: the same team again changes nothing, an `Open` check moves to another team, an `Accepted` one is `409`. The reviewers of the type get `check` on the report (`{ taskId, teamId, status, found, dispatchedAt, updatedAt }`, the last one sent) in the list and in the answers of its actions; for every other caller, the reporter included, the field is left out. `check` and the one-live-check rule are proposed, for the team's review ([spec US-52](../specs/US-52-check-a-report-on-site.md) D4, D8).
- *29 December 2026 (#111, US-53):* `dispatch` also takes `purpose: Fix`, with the same access, `422` and *sent again* rules, for a `Confirmed` report before its `expiresAt` (`409` otherwise); the report stays `Confirmed`. The reviewers of the type get `fix` on the report (`{ taskId, teamId, status, dispatchedAt, updatedAt }`), beside `check`; every other caller gets the report without it. A `Resolved` report is off the map, keeps its badge credit and can no longer be unconfirmed; nothing is published. A fix accepted before the report expired can still be resolved (`Expired → Resolved`); an `Open` one is cancelled at the expiry (D4). `fix` is proposed, for the team's review ([spec US-53](../specs/US-53-fix-a-report.md) D4, D5).

**Field tasks**

See [FieldTaskStatus](domain-model.md#fieldtaskstatus) for valid transitions by task purpose.

| Method | Path | Purpose | Requires | Story |
|---|---|---|---|---|
| `GET` | `/events/{eventId}/field-tasks` | Live list of the tasks of my teams, each with its request or report and its point on the map; the whole list on every poll | `HelpRequests.Respond`, `Reports.Respond` | US-31, US-52 |
| `POST` | `/events/{eventId}/field-tasks/{taskId}/accept` | Accept an open task. For Assist, the help request becomes *On the way*. Return `409` if another member already accepted it | Member of the task's team | US-32, US-52, US-53 |
| `POST` | `/events/{eventId}/field-tasks/{taskId}/answer` | Answer an accepted Verify task (`{ found: true \| false }`). The task becomes `Answered` and the reviewer receives the answer | Member who accepted it | US-52 |
| `POST` | `/events/{eventId}/field-tasks/{taskId}/resolve` | Resolve an accepted Assist or Fix task and its target | Member who accepted it | US-33, US-53 |

- Publishes `HelpRequestSubmitted` (for its own triage consumer), `ReportConfirmed` and `ReportUnconfirmed` (§7).

### 4.1 Core flow: request and response fields

**Ask for help:** `POST /events/{eventId}/help-requests`

```json
{
  "clientRequestId": "6f1c…",          // generated by the app; makes a retry safe (US-25)
  "location": { "mapVersion": 3, "x": 0.42, "y": 0.77 },  // normalised position on that map version
  "description": "Friend fainted near the bar"            // required, 1 to 500 characters (assessment M-2)
}
```

From 22 December 2026 (#251, US-23 AC-2) the location can also say where it came from: `"source": "Gps"` with `"accuracyMetres": 12` (whole metres, 1 to 50) when the app converted the phone's position to the map, or `"source": "Map"` (the default, with no accuracy) when the participant marked it. The phone's latitude and longitude are never sent. The control room's views and the field team's task carry both; the participant's own view has no location ([spec](../specs/US-23-AC-2-phone-location.md) D8 to D11).

**A help request, as the control room sees it:** `GET /events/{eventId}/help-requests/{requestId}`

```json
{
  "id": "hr-81…",
  "eventId": "ev-12…",
  "category": "Health",                // Health | Safety | LostPerson | Infrastructure | Other; null until the AI or a member sets it
  "location": { "mapVersion": 3, "x": 0.42, "y": 0.77 },
  "description": "Friend fainted near the bar",
  "priority": "High",                  // Low | Medium | High | Critical (scale: features §5, AI-3); null until set
  "status": "Submitted",               // Submitted | Seen | OnTheWay | Resolved | Closed
  "submittedAt": "2027-05-08T23:14:05Z",
  "updatedAt": "2027-05-08T23:14:05Z",
  "defaultTeamId": "tm-03…",           // the event's only team with HelpRequests.Respond for the category (a member's, else the suggested one; #81); null without category, with no such team or with several
  "routedTeamId": null,
  "triage": {
    "state": "Suggested",              // Pending | Suggested | NotTriaged | Accepted | Changed
    "suggestedCategory": "Health",
    "suggestedPriority": "High",
    "suggestedReason": "Fainting reported; needs first aid",  // short plain text from the AI, escaped when shown (ADR-005 decision 2; assessment T10)
    "notTriagedReason": null           // Timeout | ProviderError | InvalidOutput | Abstained | Unavailable (US-36; ADR-005)
  }
}
```

- The participant gets only `id`, `description`, `status` and `updatedAt`, which the app shows as *Sent*, *Seen*, *On the way*, *Resolved* or *Closed* (US-24). They never choose or see a category (meeting of 15 November 2026).
- `Unavailable`: the AI was not called because the circuit was open or the request could not start in time ([AI plan](plans/ai-provider-evaluation.md#runtime-and-resilience-contract), *Admission*). Added on 31 October 2026 (#162), with `NoEligibleTeam` (no team handles the participant's category, so inference is skipped). **15 November 2026:** `NoEligibleTeam` is removed: the category is unknown until the AI suggests it, so inference always runs; when no team of the event handles the suggested category, the suggestion stays valid, `defaultTeamId` is null and the control room routes by hand (US-29).
- The request is saved and shown at once, with `triage.state: Pending` and no category or priority. `NotTriaged` is not stored: a read returns it when the request is still `Pending` 30 s after `submittedAt` (scenario D1, US-36; #177), so a lost or dead-lettered `HelpRequestSubmitted` needs no sweeper job, and a suggestion that arrives later is discarded. The control room then sets the category and priority by hand. A suggestion never overwrites a value a member already set (NFR-22).
- *21 November 2026 (#82, US-35):* `accept-suggestion` and the category and priority of the `PATCH` are served. A member's value makes the triage `Changed` from any state, and each changed field is written as a history entry (`category`, `priority`, `triage`) with who and when, which `GET …/history` (US-28) will return. Until #81 AC-2, `defaultTeamId` stays null after an accept ([spec US-35](../specs/US-35-accept-or-change-suggestion.md)).
- *22 November 2026 (#75, US-28):* `acknowledge` (`Submitted → Seen`) and `GET …/history` are served. The `PATCH` keeps `{ category, priority }`: the status changes only through the actions of decision 6 (`acknowledge`, `close`). Each history entry carries `actorUserId` and `actorName`, the token's `name` copied when the change is recorded, the *copied display name* that `UserDeleted` removes (§7.4). Only member changes are entries; the AI's suggestion is not ([spec US-28](../specs/US-28-priority-status-history.md) D1, D5, D6).
- *24 November 2026 (#77, US-30):* `close` is served: `Submitted`, `Seen`, `OnTheWay` or `Resolved` → `Closed`, recorded as a `status` history entry with who and when; `409` when it is already `Closed`. The request leaves the first load of the live list and is sent once, `Closed`, in the next poll; the participant keeps it. A closed request is final: `acknowledge`, `accept-suggestion` and the `PATCH` answer `409`, and a late AI result is not written (proposed for the team's review, [spec US-30](../specs/US-30-close-help-request.md) D2).
- *24 November 2026 (#81, US-34 AC-2):* every control-room read and decision answers `defaultTeamId`: the only team of the event, not deleted, with `HelpRequests.Respond`, that handles the category (a member's, else the suggested one); none or several give `null` and the operator routes by hand. It is derived from Reports' current copy of the teams (`TeamChanged`) on each read, not stored ([spec](../specs/US-34-default-team.md)). Refusing another event's or an ineligible team when a member routes is US-29.
- *25 November 2026 (#76, US-29):* `route` is served: `{ teamId }`, a team of the event, not deleted, with `HelpRequests.Respond` (the default team or any other: routing by hand); an unknown, other event's, deleted or non-responding team is the same `422`. It sets `routedTeamId`, keeps the status, records a `routedTeamId` history entry and dispatches an `Assist` field task, `Open`; `409` once the task is accepted (`OnTheWay`), `Resolved` or `Closed`. Proposed, for the team's review ([spec US-29](../specs/US-29-route-help-request.md) D2, D7): routing again while the task is `Open` cancels it and dispatches a new one, and closing a request cancels its live task (built once US-30 was in `main`). A deleted team's requests go back to the queue and its tasks are cancelled, as §4.1 and US-16 say.
- *29 November 2026 (#74, US-27):* the venue map of the control room reads the live list: each item already has its point (`location`, on the map version it names), category and priority. The list has **no `status` filter**: with `updatedSince` a filtered poll would never send a request that left the status, so the page could not drop it; the page filters what it holds (owner decision, [US-27 spec](../specs/US-27-help-requests-on-map.md) D2).
- The status set is the one above for every document (#177, decided on 15 November 2026): `Submitted → Seen → OnTheWay → Resolved → Closed`; the triage has its own state, so there is no *Triaged* or *Dispatched* status. Routing (US-29) creates a field task and keeps the status.

**A field task:** `GET /events/{eventId}/field-tasks`

```json
{
  "items": [
    {
      "id": "ft-55…",
      "purpose": "Assist",             // Assist (help request) | Verify | Fix (report)
      "status": "Open",                // Open | Accepted | Answered (Verify) | Resolved | Cancelled
      "teamId": "tm-03…",
      "target": { "kind": "HelpRequest", "id": "hr-81…", "category": "Health",
                  "location": { "mapVersion": 3, "x": 0.42, "y": 0.77 },
                  "description": "My friend fainted near the main stage bar" },
      "acceptedBy": null,
      "dispatchedAt": "2027-05-08T23:15:10Z",
      "updatedAt": "2027-05-08T23:15:10Z"
    }
  ]
}
```

- *28 November 2026 (#78, US-31):* `GET …/field-tasks` is served for help requests: `HelpRequests.Respond` in the event (`403` without it); the `Open` and `Accepted` tasks of the caller's own teams that are not deleted and respond, oldest dispatch first, each with the request's category (a member's, else the AI's), point and description. Every answer is the whole list, with no `updatedSince` or `serverTime`: a task that ends, or a team the member leaves, is simply not in the next answer. The phone polls every 2 s while the screen is visible (≤ 5 s). The field team reads its requests only here: the help-requests list and the read of one request have no routed-team view. A team that loses `HelpRequests.Respond` is now treated as deleted: its requests go back to the queue and its tasks are cancelled ([spec US-31](../specs/US-31-field-team-tasks.md) D2, D3, D5, D7).
- *30 November 2026 (#79, US-32):* `POST …/field-tasks/{taskId}/accept` is served for help requests: `HelpRequests.Respond` in the event (`403` without it) and a task of one of the caller's own responding teams (any other task, or a non-member, `404` without revealing it). The `Open` task becomes `Accepted` with `acceptedBy` the caller's user ID, and its request `OnTheWay` (from `Seen`, or from `Submitted` when it was routed without an acknowledge: proposed, for the team's review), recorded as the member's `status` history entry, so the control room and the participant see it in their next poll. `409` when another member already accepted it or the task is no longer `Open`; the caller's own acceptance again answers `200` and changes nothing. The control room sees who is on the way in the request's history, not in its list (proposed, for the owner's review, [spec US-32](../specs/US-32-accept-field-task.md) D1 to D4).
- *30 November 2026 (#80, US-33):* `POST …/field-tasks/{taskId}/resolve` is served for help requests, with the access rule of the accept. The task the caller accepted becomes `Resolved` and its request `OnTheWay` → `Resolved`, recorded as the member's `status` history entry; the task leaves the team's list and the request stays in the control room's until it is closed (`Resolved → Closed`, US-30). `409` *Accept the task first* for an `Open` task, *Another member accepted this task* for another member's (proposed, for the owner's review), *The task is no longer open* for a cancelled one; the caller's own resolve again answers `200` and changes nothing while the request is `Resolved`, and `409` *The task is no longer open* once it is closed (review of PR #265). A member who left the team gets `404` (or `403` when no responding team is left), also on a retry of a resolve that succeeded, and the control room closes the request ([spec US-33](../specs/US-33-resolve-field-task.md) D1 to D6).
- *28 December 2026 (#110, US-52):* the list and the accept also serve *Verify* tasks, for the caller's teams with `Reports.Respond`; `403` only for a member with neither `Respond` permission. Their target is `{ "kind": "CommunityReport", "id", "type", "location" }`, without the reporter. `answer` is served (`{ found }`): the check becomes `Answered` and leaves the list, and the report stays `Pending`; the same answer again is `200`, another one `409`. A live check is `Cancelled` when its report is decided or expires, its team can no longer check, or the member who accepted it leaves (proposed, [spec US-52](../specs/US-52-check-a-report-on-site.md) D6, D7, D9).
- *29 December 2026 (#111, US-53):* the list and the accept also serve *Fix* tasks, with the target of a check. `resolve` serves them too: the task and its report become `Resolved`, recorded as the member's change, and the answer has no `location`. A member cannot accept the fix of a report they made (`409`, proposed). It now needs `HelpRequests.Respond` or `Reports.Respond`, as the accept, so a member with only `Reports.Respond` gets `404`, no longer `403`, for a help request's task. A *Verify* task resolved and a *Fix* task answered are `404` ([spec US-53](../specs/US-53-fix-a-report.md) D2, D6).
- *21 December 2026 (#88, US-05 part A):* Reports applies `UserStatusChanged` and `UserDeleted` (§7.4). A request or report of a deleted user is anonymised: `description` and `location` answer `null` in the control room's list and read of one request, in the reports list and in a field task's `target` (the other fields stay, as statistics). Each history entry gains `actorKind`: `Member`, `DeletedMember` (the actor's account is deleted; `actorName` is `null`) or `System` (`actorUserId` is empty: the close made when an account was deleted). A member without `HelpRequests.Triage` who reads an anonymised request gets `404`. On every path that needs a token (all but the status, OpenAPI, Swagger and `/error` paths), a deleted account gets `401` (`WWW-Authenticate: Bearer error="invalid_token"`) and a disabled one `403`. [Spec US-05](../specs/US-05-delete-my-account.md) D5, D13, D14, D17a.
- A field task targets exactly one help request or report. A team deletion cancels its open or accepted tasks and returns routed help requests to the control-room queue (US-16). Account deletion also cancels the requester’s open tasks (§7.4).

## 5. Transports

Stories: US-37 to US-43.

Owns the event's transport options (shuttles and external bus routes), their departures, and the bus observations imported from Porto Digital ([ADR-008](adr/0008-transport-data-source.md)). Keeps local copies of the memberships and team assignments (`MembershipChanged`), the teams' permissions (`TeamChanged`), the event status (`EventChanged`) and the transport stops (`PointOfInterestChanged`).

| Method | Path | Purpose | Requires | Story |
|---|---|---|---|---|
| `GET` | `/events/{eventId}/transport-options` | The event's shuttles with their stops, next departures and status (delayed or cancelled, with the time of the change), and the external bus routes | Member | US-39 |
| `POST` | `/events/{eventId}/transport-options` | Add a shuttle (`{ mode: Shuttle, name, stopPoiIds, departures }`) or an external bus route (`{ mode: ExternalBus, externalRoute, stopPoiIds }`) | `Transport.Edit` | US-37, US-41 |
| `PATCH` | `/events/{eventId}/transport-options/{optionId}` | Change its name, stops or departures | `Transport.Edit` | US-37 |
| `DELETE` | `/events/{eventId}/transport-options/{optionId}` | Remove it | `Transport.Edit` | US-37 |
| `POST` | `/events/{eventId}/transport-options/{optionId}/delay` | Mark departures of a shuttle delayed (`{ delayMinutes, departures: [{ destination, scheduledAt }], note }`); `0` clears them; stored with the time of the change | `Transport.Edit` | US-38 |
| `POST` | `/events/{eventId}/transport-options/{optionId}/cancel` | Mark a shuttle cancelled | `Transport.Edit` | US-38 |
| `GET` | `/events/{eventId}/bus-observations` | Latest bus positions on the event's external routes, with `dataAsOf` (time of the data) and `stale: true` when the source is down or the data is older than the freshness limit | Member | US-40, US-41, US-42 |
| `GET` | `/events/{eventId}/transport-source-status` | Whether the Porto Digital source is available, the time of the last valid import and how many bus routes the event has, for the backoffice warning | EventAdmin, `Transport.Edit` | US-40, US-43 |

- *20 December 2026 (#98, US-37):* `POST …/transport-options` now takes a **shuttle** (`name`, `stopPoiIds`, `departures`) as well as a bus route, and `PATCH` and `DELETE …/transport-options/{optionId}` are served. The `PATCH` carries the option's **new editable state** and the `version` the caller read: what it leaves out is cleared, because the generated model cannot tell a missing list from an empty one, and a version that is not the stored one is `409` ([spec US-37](../specs/US-37-shuttles-and-stops.md) D6). The mode and the external route never change: a route is removed and added again. Transports keeps a **copy of the transport stops** from `PointOfInterestChanged` (§7.4), so a stop it does not know, or one that was removed, is `409` and not `400`: the copy is eventually consistent, and the stops placed before this story are recovered by changing the point in Events (D2, D3). A bus route may now carry stops, which US-41 D2 refused for want of anything to check them against. At most 20 shuttles per event, as for the routes. The backoffice form is the web app's, and **#98 has no mockup**, which the Definition of Ready has asked for since 15 November 2026: raised on the issue.
- *20 December 2026 (#99, US-38):* `POST …/transport-options/{optionId}/delay` and `…/cancel` are served. The status lives on the option (`Scheduled`, `Delayed`, `Cancelled`), stored with the time it was decided and the member who decided it, and a delay writes each departure's `expectedAt` as its scheduled time plus the minutes ([spec US-38](../specs/US-38-shuttle-delayed-or-cancelled.md) D1). **`delayMinutes: 0` clears a cancellation too**, so a team that cancelled by mistake has a way back without a third operation (D4); delaying a cancelled shuttle is `409` until it is cleared, and cancelling an already cancelled one is `200` and records only that it was decided again. Shuttles only: a bus route is `400` (D2). These two writes carry **no `version`** and leave the option's own version alone, unlike the `PATCH` of US-37: they state an intent about one field and the last one wins, with the record of who and when (D5). The note is the team's and is never logged (D3, D7).
- *22 December 2026 (#100, US-39):* `GET …/transport-options` is served, to any member, under the access rule of the buses (an EventAdmin of a draft, published or closed event, a RegularUser of a published or closed one). It answers `{ items, stops }`: `items` are the event's options, shuttles and bus routes, in the order they were added, each with `lastUpdatedAt`, the later of its last change and its last status change; `stops` gives `{ poiId, name }` for each stop an option names, and an id in `stopPoiIds` with no entry there is a stop that was removed ([spec US-39](../specs/US-39-see-event-shuttles.md) D2, D6, D7). **Every departure is in the answer, past ones too**, because the `PATCH` replaces the whole list and a form that never received them would delete them; the participant's page shows only the next ones (D5). The team's `note` is sent only to a caller who may change the event's transport (D4). Not paginated: at most 20 shuttles and 20 routes.
- *23 December 2026 (#331):* **a delay belongs to a departure, not to the whole shuttle.** `POST …/delay` names the departures that are late, by destination and scheduled time, and writes only their `expectedAt`; the others keep their time and any delay they had, so a departure that already left is not delayed ([spec #331](../specs/331-delay-per-departure.md) D1, D2). Minutes with no departure named are `400`, never read as all of them; a departure the shuttle does not have is `409` and nothing is written (D3). `0` clears the departures it names and, with none named, every delay and a cancellation, as before (D4). The shuttle is `Delayed` while one of its departures is late, and its `delayMinutes` is the longest of those delays (D5). A `PATCH` keeps the delay of each departure whose destination and time it leaves as they were; one it moves starts on time (D7).
- The import from Porto Digital (US-40) is a scheduled job inside Transports, with a timeout and validation; it is never called inside a user's request, and there is no endpoint for it. An invalid import is rejected as a whole and the previous data stays.
- Shuttles are internal data: they are shown even when the source is down (scenario D2).
- Porto Digital gives bus positions, not timetables (domain model, `TransportDeparture`). US-41 shows the buses on the event's routes and how fresh their positions are, not timetables; departure times come from the shuttles entered by the team (O6, closed on 15 November 2026).
- Stops are points of interest of type *transport stop* in Events, so a member with `Transport.Edit` can place, change and remove them (US-37): Events accepts `Transport.Edit` for that type of point.
- Publishes nothing.
- *21 December 2026 (#88, US-05 part B):* Transports applies `UserStatusChanged` and `UserDeleted` (§7.4). On every path that needs a token (all but `GET /status` and `GET /openapi.yaml`), a deleted account gets `401` (`WWW-Authenticate: Bearer error="invalid_token"`) and a disabled one `403`, with the problem texts of Auth & Users. A transport option a deleted user edited keeps their opaque `sub` in `last_updated_by`, and in `status_changed_by` when they marked a shuttle delayed or cancelled. [Spec US-05](../specs/US-05-delete-my-account.md) D5, D10, D19.

## 6. Badges

Stories: US-54 to US-57.

Owns each account's badge progress and its badge preferences. Keeps what it needs from the confirmed reports (`ReportConfirmed`, `ReportUnconfirmed`), the check-ins (`CheckInRecorded`) and event identifiers. The browser obtains event names from the account’s memberships.

| Method | Path | Purpose | Requires | Story |
|---|---|---|---|---|
| `GET` | `/me/badges` | My badges: *Report history*, *Event attendance* and one *Event reporter* per event, each with its count and tier | Authenticated | US-54, US-55, US-57 |
| `GET` | `/me/badges/preferences` | Whether I earn badges and whether others can see them | Authenticated | US-56 |
| `PUT` | `/me/badges/preferences` | Change them (`{ earningEnabled, visibility }`); while earning is off, no new badges are earned | Authenticated | US-56 |

- The counts and tiers are computed from the events above; there is no endpoint to change them. Unconfirming a report lowers the count and recalculates the tier (US-54, US-55).
- [US-54](../specs/US-54-report-history-badge.md) implements *Report history*. With earning enabled, the authenticated account gets a single account-wide badge once it has at least one qualifying report. Withdrawing the last confirmation removes the badge.
- [US-55](../specs/US-55-event-reporter-badge.md) returns one *Event reporter* badge per qualifying event. Each carries its own `eventId`, count and tier. Withdrawing the last credit for an event removes that badge. Other events keep their progress.
- [US-56](../specs/US-56-badge-preferences.md) implements the Badges option of O5. GET returns `{ earningEnabled: false, visibility: "Private" }` until saved. PUT replaces both fields. `Private` is owner-only. `Hidden` additionally suppresses the owner's list without erasing progress or changing the earning choice. Only decisions from the current opt-in period can add credit. Withdrawals still correct prior credit.
- [US-57](../specs/US-57-event-attendance-badge.md) counts the first eligible check-in per account and event. `EventAttendance` has an account-wide total, a tier and a null `eventId`. Only check-ins in the current earning period can add credit. Pausing keeps the existing total.
- There is no endpoint for another user's badges: no Must or Should story shows them (D9). It comes with the story that needs it, e.g. friends (F18), and then respects `visibility`.
- *21 December 2026 (#88, US-05 part C):* Badges applies `UserStatusChanged` and `UserDeleted` (§7.4). A deletion takes every badge, report credit, attendance key and preference of the account (US-56), whether earning is enabled or not. On every path that needs a token (all but `GET /status`, `GET /openapi.yaml` and the health probes), a deleted account gets `401` (`WWW-Authenticate: Bearer error="invalid_token"`) and a disabled one `403`, with the problem texts of Auth & Users. A `PUT /me/badges/preferences` that was let in just before the deletion ended gets the same `401` and stores nothing. [Spec US-05](../specs/US-05-delete-my-account.md) D5, D20 to D22.
- Publishes nothing.

## 7. Event catalogue

### 7.1 Envelope

Every message carries:

| Field | Meaning |
|---|---|
| `messageId` | Unique id; consumers keep the processed ids to ignore duplicates ([`architecture.md`](architecture.md) §6) |
| `type` | Event name, e.g. `HelpRequestSubmitted` |
| `schemaVersion` | Version of the payload schema |
| `occurredAt` | When it happened (ISO-8601, UTC) |
| `producer` | The service that published it |
| `eventId` | The Farol event it belongs to, when there is one |
| `actorUserId` | The `sub` of the user whose action caused it, for audit (ADR-006); empty when the system caused it (a scheduled job, an expiry) |
| `payload` | The event's data (§7.3) |

### 7.2 Topology (RabbitMQ)

- **One topic exchange per producer:** `farol.<service>` (e.g. `farol.reports`).
- **Routing key:** `<aggregate>.<past-tense-verb>` (e.g. `help-request.submitted`).
- **Event name:** PascalCase, past tense (e.g. `HelpRequestSubmitted`).
- **One queue per consumer and producer:** `<consumer>.<producer>-events` (e.g. `badges.reports-events`), with its dead-letter queue.
- **Queues exist before any service starts** (#177, decided on 15 November 2026): the exchanges, queues and bindings of §7.5 are declared in a RabbitMQ definitions file loaded at broker start-up, and are durable on the broker's persistent volume. **Proposed on 16 November 2026 (#212), for the team's review:** the file (`infra/rabbitmq/topology.json`) is imported right after start-up, before any service can publish, by the one-shot `rabbitmq-setup` container, which also declares one least-privilege user per service; a file loaded at boot on a blank broker creates no user, and service passwords cannot be hashed into a committed file. A service that starts after events were published finds them waiting in its queue, so its local copies are complete without a snapshot or replay endpoint. A service whose database alone is reset is rebuilt by resetting the whole stack with its seed data; a republish command is added only if that proves insufficient.

### 7.3 Payload rule

- **Full state** (event-carried state transfer): the payload has the whole current state the consumers need, with a `version`.
- The consumer upserts its local copy and ignores any version older than the one it has.
- **One exception:** `HelpRequestSubmitted` carries only `requestId`. Its producer and consumer are both Reports, so the triage worker reads the request from Reports' own database, and no help-request text or location sits in RabbitMQ, a dead-letter queue or a message trace (assessment M-5, T11).

### 7.4 Events

Every payload except `HelpRequestSubmitted` also carries `version` (§7.3). `eventId` is in the envelope.

| Event · routing key | Producer | Consumers (why) | Payload |
|---|---|---|---|
| `MembershipChanged` · `membership.changed` | Auth & Users | **Events**, **Reports**, **Transports**: decide who may call each endpoint of an event (role and teams, §1.5) and refuse non-members (US-14); Events also lists each event's EventAdmins (US-07); Reports hands a member's accepted field tasks back to the control room's queue when they leave the task's team or the event (#278, 22 December 2026) | `userId`, `role` (`EventAdmin` \| `RegularUser`), `status` (`Active` \| `Removed`), `teamIds` |
| `GlobalRoleChanged` · `global-role.changed` | Auth & Users | **Events**: only the FarolAdmin creates, lists, suspends and reactivates events (US-06, US-07, US-09) | `userId`, `role` (`FarolAdmin`), `granted` |
| `UserProfileChanged` · `user-profile.changed` | Auth & Users | **Reports**: the name of who accepted a field task, in the backoffice; **Events**: the names of the EventAdmins (US-07). Without it, both show only the `userId`. Also published when the account is created (§1.4) | `userId`, `displayName` |
| `UserStatusChanged` · `user-status.changed` | Auth & Users | **Events**, **Reports**, **Transports**, **Badges**: refuse a disabled account at once, without waiting for its token to expire (ADR-006; assessment AC-6). Also published with `Disabled` when the user asks to delete the account (§2) | `userId`, `status` (`Active` \| `Disabled`) |
| `UserDeleted` · `user.deleted` | Auth & Users | Every consumer keeps a tombstone of the `userId`, refuses it and ignores later events about it (§2), then: **Reports**: closes the user's open help requests (system action, empty `actorUserId`) and cancels their open field tasks; removes the requester from their help requests and the reporter from their reports, and deletes their text and map point, so only category or type, priority, status, times and team stay, as statistics; in audit entries, `acceptedBy` and field tasks, keeps the opaque `userId` and deletes the copied display name (the backoffice shows *Deleted user*); deletes the membership copies. **Events**: deletes the user's check-ins and the copies of memberships, `FarolAdmin` grant and display name; audit entries keep the opaque `userId`. **Transports**: deletes the membership copies. **Badges**: deletes progress, preferences and the copies of reports and check-ins. Published by Auth & Users after Keycloak and its own data are deleted (§2; guide D7). | `userId`, `deletedAt` |
| `EventChanged` · `event.changed` | Events | **Auth & Users**: knows the event exists before its first EventAdmin is named (US-06) and accepts joins only to published events (US-12); **Reports**: refuses help requests and reports in a closed or suspended event (US-13, US-09), and deletes their content 30 days after `dates.end`, or after the closure (`occurredAt` of `Closed`) if that came first (#346); **Transports**: refuses a suspended event; **Badges**: the event's name on the *Event reporter* badge (US-55) | `name`, `organiserName`, `dates`, `status` (`Draft` \| `Published` \| `Closed` \| `Suspended`) |
| `TeamChanged` · `team.changed` | Events | **Auth & Users**: a member can only be put in a team of the event (US-18); **Reports**: who triages, reviews and responds, the default team for the category the AI or a member set (US-29, US-34), and the requests to return to the queue when a team is deleted (US-16); **Transports**: who has `Transport.Edit` (US-37) | `teamId`, `name`, `permissions` (`[{ permission, reportTypes }]`), `handledCategories`, `deleted` |
| `VenueMapVersionPublished` · `venue-map-version.published` | Events | **Reports**: a help request or report must point to an existing map version of the event (US-23, US-47) | `mapVersion`, `publishedAt` |
| `PointOfInterestChanged` · `point-of-interest.changed` | Events | **Transports**: a shuttle's stops must be transport-stop points of the event, shown with their names (US-37, US-39) | `poiId`, `mapVersion`, `type`, `name`, `position`, `deleted` |
| `CheckInRecorded` · `check-in.recorded` | Events | **Badges**: counts the event as attended, once (US-57) | `userId`, `checkedInAt` |
| `HelpRequestSubmitted` · `help-request.submitted` | Reports | **Reports** (its own triage consumer): reads the request from its own database, asks the AI for a suggestion and saves it (US-34, §4.1). Published through the outbox, so a saved request is never lost ([`architecture.md`](architecture.md) §6) | `requestId` only (§7.3) |
| `ReportConfirmed` · `report.confirmed` | Reports | **Badges**: adds the report to the reporter's counts and recalculates the tiers (US-54, US-55) | `reportId`, `reporterUserId`, `type`, `confirmed: true`, `confirmedAt` |
| `ReportUnconfirmed` · `report.unconfirmed` | Reports | **Badges**: removes it from the counts and recalculates the tiers, which can go down (US-54, US-55) | `reportId`, `reporterUserId`, `type`, `confirmed: false`, `revokedAt` |

- Transports and Badges publish nothing. The status of a help request reaches the participant by polling (§1.6), not by an event.
- `ReportConfirmed` and `ReportUnconfirmed` carry the same full state. Badges upserts one row per report, so repeat confirmation events count once. An `Unconfirmed` report cannot be confirmed again: no transition leaves `Unconfirmed` ([spec US-51](../specs/US-51-unconfirm-a-report.md) D5; #198 closed without adding one). After its reporter deletes the account, a report is published with an empty `reporterUserId`, and Badges ignores it. Built in Reports on 21 December 2026 (US-05 part A): `ReportConfirmed` and `ReportUnconfirmed` carry `""` for an anonymised report.
- Auth & Users publishes `UserStatusChanged` and `UserDeleted` since 21 December 2026 (US-05 part D, D9 and D24 to D26). Step 4 removes every outbox row about the user before it writes `UserDeleted`, so when the whole deletion ends before the outbox publisher runs, the consumers see only `UserDeleted`.
- `UserStatusChanged` and `UserDeleted` are built in Reports on 21 December 2026 (US-05 part A, [spec](../specs/US-05-delete-my-account.md) D14), and in Events, Transports (part B, D18 and D19) and Badges (part C, D20 to D22) the same day. A `ReportConfirmed` or `ReportUnconfirmed` that waited in `badges.reports-events` from before the deletion is dropped. In Events, `UserDeleted` deletes the membership and `FarolAdmin` copies. Events V8 also removes check-ins through the membership foreign key.

### 7.5 Queues

| Queue | Bound to (routing keys) |
|---|---|
| `auth-users.events-events` | `farol.events`: `event.changed`, `team.changed` |
| `events.auth-users-events` | `farol.auth-users`: `membership.changed`, `global-role.changed`, `user-profile.changed`, `user-status.changed`, `user.deleted` |
| `reports.auth-users-events` | `farol.auth-users`: `membership.changed`, `user-profile.changed`, `user-status.changed`, `user.deleted` |
| `reports.events-events` | `farol.events`: `event.changed`, `team.changed`, `venue-map-version.published` |
| `reports.reports-events` | `farol.reports`: `help-request.submitted` (triage consumer) |
| `transports.auth-users-events` | `farol.auth-users`: `membership.changed`, `user-status.changed`, `user.deleted` |
| `transports.events-events` | `farol.events`: `event.changed`, `team.changed`, `point-of-interest.changed` |
| `badges.auth-users-events` | `farol.auth-users`: `user-status.changed`, `user.deleted` |
| `badges.events-events` | `farol.events`: `event.changed`, `check-in.recorded` |
| `badges.reports-events` | `farol.reports`: `report.confirmed`, `report.unconfirmed` |

Each queue has its dead-letter queue (`<queue>.dlq`); retries and backoff follow [`architecture.md`](architecture.md) §6.

## 8. Coverage

Each story from US-01 to US-58 and US-61 has at least one endpoint or event. `…/` stands for `/api/v1/events/{eventId}/`; the other paths start with `/api/v1`.

| Story | Endpoints | Events |
|---|---|---|
| US-01 | Keycloak (§1.4), `GET /me`, `GET /me/memberships` | — |
| US-02 | Keycloak (§1.4) | — |
| US-03 | Keycloak sign-up (§1.4), `GET /me` | `UserProfileChanged` |
| US-04 | Keycloak's profile and password pages (§1.4), `GET /me` | `UserProfileChanged` |
| US-05 | `DELETE /me` | `UserDeleted` |
| US-06 | `GET /accounts`, `POST …/members`, `POST /events` | `GlobalRoleChanged`, `EventChanged` |
| US-07 | `GET /events` | `MembershipChanged`, `GlobalRoleChanged`, `UserProfileChanged` |
| US-08 | `GET /accounts`, `POST …/members` | — |
| US-09 | `POST …/suspend`, `POST …/reactivate` | `GlobalRoleChanged`, `EventChanged` |
| US-10 | `GET /events/{eventId}`, `PATCH /events/{eventId}` | — |
| US-11 | `GET /events/{eventId}`, `POST …/publish` | — |
| US-12 | `POST …/members/me`, `GET /events/{eventId}` | `EventChanged` |
| US-13 | `POST …/close` | `EventChanged` |
| US-14 | — | `MembershipChanged` |
| US-15 | `GET …/members`, `PATCH …/members/{userId}` | — |
| US-16 | `GET …/teams`, `POST …/teams`, `PATCH …/teams/{teamId}`, `DELETE …/teams/{teamId}` | `TeamChanged` |
| US-17 | `PATCH …/teams/{teamId}`, `PUT …/teams/{teamId}/permissions` | — |
| US-18 | `GET …/members`, `PUT …/members/{userId}/teams/{teamId}`, `DELETE …/members/{userId}/teams/{teamId}` | `TeamChanged` |
| US-19 | `POST …/map-versions` | — |
| US-20 | `POST …/map-versions/{version}/points-of-interest`, `PATCH …/map-versions/{version}/points-of-interest/{poiId}`, `DELETE …/map-versions/{version}/points-of-interest/{poiId}` | — |
| US-21 | `GET …/map-versions/current`, `GET …/map-versions/{version}/image` | — |
| US-22 | `GET …/map-versions/current` | — |
| US-23 | `POST …/help-requests` | `VenueMapVersionPublished` |
| US-24 | `GET …/help-requests`, `GET …/help-requests/{requestId}` | — |
| US-25 | `POST …/help-requests` | — |
| US-26 | `GET …/help-requests` | — |
| US-27 | `GET …/map-versions/{version}`, `GET …/help-requests` | — |
| US-28 | `PATCH …/help-requests/{requestId}`, `POST …/help-requests/{requestId}/acknowledge`, `GET …/help-requests/{requestId}/history` | — |
| US-29 | `GET …/teams`, `GET …/help-requests/{requestId}`, `POST …/help-requests/{requestId}/route` | `TeamChanged` |
| US-30 | `POST …/help-requests/{requestId}/close` | — |
| US-31 | `GET …/field-tasks` | — |
| US-32 | `POST …/field-tasks/{taskId}/accept` | — |
| US-33 | `POST …/field-tasks/{taskId}/resolve` | — |
| US-34 | `GET …/help-requests/{requestId}` | `TeamChanged`, `HelpRequestSubmitted` |
| US-35 | `POST …/help-requests/{requestId}/accept-suggestion` | — |
| US-36 | `GET …/triage-status` | — |
| US-37 | `POST …/map-versions/{version}/points-of-interest`, `POST …/transport-options`, `PATCH …/transport-options/{optionId}`, `DELETE …/transport-options/{optionId}` | `TeamChanged`, `PointOfInterestChanged` |
| US-38 | `POST …/transport-options/{optionId}/delay`, `POST …/transport-options/{optionId}/cancel` | — |
| US-39 | `GET …/transport-options` | `PointOfInterestChanged` |
| US-40 | `GET …/bus-observations`, `GET …/transport-source-status` | — |
| US-41 | `POST …/transport-options`, `GET …/bus-observations` | — |
| US-42 | `GET …/bus-observations` | — |
| US-43 | `GET …/transport-source-status` | — |
| US-44 | `GET …/announcements`, `POST …/announcements` | — |
| US-45 | `GET …/announcements`, `PATCH …/announcements/{announcementId}`, `DELETE …/announcements/{announcementId}` | — |
| US-46 | `GET …/map-versions/current`, `GET …/map-versions/{version}/image`, `GET …/announcements` | — |
| US-47 | `POST …/reports`, `GET …/reports` | `VenueMapVersionPublished` |
| US-48 | `POST …/reports` | — |
| US-49 | `GET …/reports` | — |
| US-50 | `GET …/reports`, `POST …/reports/{reportId}/confirm`, `POST …/reports/{reportId}/reject` | — |
| US-51 | `POST …/reports/{reportId}/unconfirm` | — |
| US-52 | `GET …/teams`, `POST …/reports/{reportId}/dispatch`, `GET …/field-tasks`, `POST …/field-tasks/{taskId}/answer` | — |
| US-53 | `POST …/reports/{reportId}/dispatch`, `POST …/field-tasks/{taskId}/resolve` | — |
| US-54 | `GET /me/badges` | `ReportConfirmed`, `ReportUnconfirmed` |
| US-55 | `GET /me/badges` | `EventChanged`, `ReportConfirmed`, `ReportUnconfirmed` |
| US-56 | `GET /me/badges/preferences`, `PUT /me/badges/preferences` | — |
| US-57 | `GET /me/badges` | `CheckInRecorded` |
| US-58 | `GET …/check-ins/venue-code`, `POST …/check-ins/me` | `CheckInRecorded` |
| US-61 | `GET /me/friends`, `POST /me/friend-link`, `GET /me/friend-links`, `POST /me/friend-requests`, `POST /me/friend-requests/{friendshipId}/accept`, `POST /me/friend-requests/{friendshipId}/decline` | — |
| US-62 | `DELETE /me/friends` | — |

- **US-14** (isolation) is also covered by the conventions: `{eventId}` in every event path (§1.2), the per-event check from local copies (§1.5) and `404` for non-members (§1.7). The integration test per service is in guide D3.
- **US-25** (request not sent) is mostly in the app; the API only makes the resend safe with `clientRequestId`.
- **US-40** (import) is a scheduled job inside Transports with no endpoint of its own; its result is what the two endpoints return.

**No service calls another's REST API** (guide C4): every row in §7.4 is a message on RabbitMQ, every consumer in §7.5 reads from its own queue, and each "Requires" column is checked against a local copy. The outbound HTTP calls go only to external or infrastructure systems, never to another Farol service: Transports → Porto Digital, from a scheduled job (§5); Reports → the AI provider, from the triage worker; Auth & Users → the Keycloak Admin API, on account deletion (§2); and every service → Keycloak's keys (JWKS), when they change ([`architecture.md` §9.1](architecture.md#91-resilience-patterns-and-values-j1)).

## 9. Could features

- F11 · [Weak-network mode](../specs/US-46-weak-network-mode.md) (US-46) reuses the member reads of US-21 and US-44. The web app keeps a read-only copy of the last participant page in the same tab. No new endpoint or message.
- F17 · Entrance status (US-59, US-60): `PUT …/points-of-interest/{poiId}/entrance-status` and the current map version (§3). No new message.

## 10. Decisions to take

### 10.1 Outline decisions

Decided on 23 October 2026. The outline above already follows them.

| # | Question | Options | Recommended | Where | Answer |
|---|---|---|---|---|---|
| D1 | How are the lists that are not live paginated? | **A.** `limit` (default 50, max 200) and an opaque `cursor` · **B.** `page` and `size` | A: stable when rows are added while paging | §1.6 | **A** |
| D2 | What does a user who is not a member of the event get? | **A.** `404`, as if the event did not exist · **B.** `403` | A: does not reveal that the event exists (US-14) | §1.7 | **A** |
| D3 | How is the first EventAdmin of a new event created? | **A.** Auth & Users creates the membership when it consumes `EventChanged` with `firstEventAdminUserId` (one call by the FarolAdmin) · **B.** The FarolAdmin creates the event, then calls `POST /events/{eventId}/members` | A: the event is never left without an EventAdmin if the second call fails | §2, §7.4 | **B**: one flow for the first and later EventAdmins; an event left without one is fixed through US-08 |
| D4 | Do Reports and Events show people's names, or only their `userId`? | **A.** Names, through `UserProfileChanged` · **B.** Only the `userId` | A: the control room needs to see who is on the way, and the FarolAdmin who the EventAdmins are (US-07) | §7.4 | **A** |
| D5 | What points does a new map version start with? | **A.** A copy of the previous version's points · **B.** None | A: a corrected map rarely moves every point | §3 | **A** |
| D6 | Where are the map files kept? | **A.** A volume of the Events service, with the references in its database · **B.** Inside its database | A: keeps the database small; one volume in the local deployment (ADR-011) | §3 | **A** |
| D7 | What does the venue QR code for check-in carry? | **A.** A venue code, different from the join link · **B.** The join link | A: nobody checks in from home (US-58, `features.md` §6.3) | §3 | **A** |
| D8 | Who places the temporary transport stops? | **A.** Events, which accepts `Transport.Edit` for transport-stop points · **B.** Transports, which keeps its own stops outside the map | A: stops stay on the venue map with the other points (domain model) | §3, §5 | **A** |
| D9 | Is there an endpoint for another user's badges? | **A.** No: remove `GET /users/{userId}/badges` until a story needs it · **B.** Yes, `404` while hidden | A: no Must or Should story shows another user's badges, so hiding them (US-56) needs nothing | §6 | **A** |
| D10 | How does a help request become *Seen*? | **A.** A member with `HelpRequests.Triage` calls `/acknowledge` · **B.** Automatically, when one of them opens it | A: a `GET` changes nothing, and *Seen* is recorded with who saw it | §4 | **A** |
| D11 | How does a field team answer a report it was sent to check? | **A.** A field task with purpose `Verify` and `/answer` (`found: true \| false`) · **B.** A separate resource for report checks | A: one list and one flow for every field task | §4 | **A** |
| D12 | Can the app resend a help request or a report safely? | **A.** Yes, with a `clientRequestId` that returns what was already saved · **B.** No idempotency key | A: a resend after a lost answer never creates a duplicate (US-25) | §4 | **A** |

### 10.2 Decisions of other owners

The outline follows the current proposal and marks it **[WAITS: On]**. When it is decided, the outline is updated in the documentation review. O1 to O4, O6 and O7 are closed.

| # | Decision | What the outline assumes | Where |
|---|---|---|---|
| O1 | Gateway routing (guide C6) | ✅ **Closed** (22 October 2026): the route table of [ADR-013](adr/0013-api-gateway.md#route-table) follows the outline's paths | §1.2 |
| O2 | Sign-up and login (guide E1) | ✅ **Closed** (22 October 2026, [ADR-006](adr/0006-identity-and-access.md)): sign-up, login and logout in Keycloak; `POST /accounts` removed, the account is created at the first `GET /me` | §1.4, §2 |
| O3 | What the token carries (guide E2) | ✅ **Closed** (22 October 2026, ADR-006): only the identity; roles and teams come from local copies (`MembershipChanged`, `TeamChanged`) | §1.5 |
| O4 | Account lookup by e-mail (privacy) | ✅ **Closed** (26 October 2026): `GET /accounts?email=` for the FarolAdmin, with the rules of the assessment's AC-9 | §2 |
| O5 | Where the badge preferences live (domain model) | US-56 implements the proposed Badges owner (`/me/badges/preferences`) | §6 |
| O6 | US-41 and the Porto Digital data (backlog) | ✅ **Closed** (15 November 2026, [record](../Meetings/2026-11-15-sprint-a-review-and-sprint-b-planning.md) decision 9): US-41 shows the buses on the event's routes and how fresh their positions are, not timetables, and no longer names STCP | §5 |
| O7 | Priority scale (`features.md` §5, AI-3) | ✅ **Closed** (15 November 2026, [record](../Meetings/2026-11-15-sprint-a-review-and-sprint-b-planning.md) decision 2): `Low`, `Medium`, `High`, `Critical`, with the meanings and examples of the record | §4.1 |
