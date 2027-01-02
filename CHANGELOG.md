# Changelog

All notable changes to the repository documentation. Format based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

## [Unreleased] · 2027-01-02 · Keyboard check of the main pages (#284), answers of the questionnaires (#207, Tiago Teixeira)

**Why:** NFR-25 asks for a manual check besides axe, and the questionnaires for the event team had no count of answers. Evidence: [`284-usability-and-accessibility.md`](Docs/Technical/evidence/284-usability-and-accessibility.md).

### Fixed
- Web app, venue map, *Pedir ajuda* and control room: ten defects of the keyboard focus and of what a screen reader is told.

### Added
- `frontend/e2e/keyboard.spec.mjs`: the three pages used with the keyboard only, in CI.
- Scripts for the screen-reader check and for the usability test with students. Neither was run yet.

### Changed
- `product-vision.md` §8 and `assumptions-and-dependencies.md` (A4): one answer from security staff and none from nurses by 2 January 2027, so nothing is concluded.

## [Unreleased] · 2027-01-02 · Entrance status, notes of the review (US-59, US-60, Tiago Teixeira)

**Why:** the reviews of #355 and #356 left five notes that did not block the merge.

### Changed
- Web app, *Mapa*: a closed entrance keeps its colour after 30 minutes, and the map is read again when the participant comes back to it from another tab (US-60 D2, D4): one request, and after the full image when that is still downloading.

### Fixed
- Web app, *Estado das entradas*: a refused read no longer says that the event has no map, and a map uploaded later appears by itself. *Localização do telemóvel* has the same correction for a refused read.
- Specs: `entrance_state_by` is in the columns that keep the id of a deleted account (US-05 D10), and US-59 §5 has the test counts of the merged version.

## [Unreleased] · 2026-12-31 · See the status of the entrances (US-60, #119, Tiago Teixeira)

**Why:** participants need the status the team sets (US-59) to choose a gate with a shorter queue. Spec: [`Docs/specs/US-60-see-entrance-status.md`](Docs/specs/US-60-see-entrance-status.md).

### Added
- Web app, *Mapa*: each entrance shows its status and the time of the update, on the map, in the list and in its details. After 30 minutes it also says that it may have changed.

## [Unreleased] · 2026-12-31 · Set the status of an entrance (US-59, #118, Tiago Teixeira)

**Why:** waiting to get in is the most common problem in the student survey (80 %), and the team had no way to say which entrance is faster. Spec: [`Docs/specs/US-59-set-entrance-status.md`](Docs/specs/US-59-set-entrance-status.md).

### Added
- Events: `PUT …/points-of-interest/{poiId}/entrance-status`, for `Entrances.Update`, sets an entrance to short, medium or long queue, or closed. The current map answers it with the time of the update. Flyway `V10`.
- Web app: *Estado das entradas*, in the control room and in the field team's page.

## [Unreleased] · 2026-12-31 · Make or remove an EventAdmin (US-15, #94, Tiago Teixeira)

**Why:** only the FarolAdmin could name an EventAdmin, and nobody could take the role back. Spec: [`Docs/specs/US-15-make-or-remove-an-eventadmin.md`](Docs/specs/US-15-make-or-remove-an-eventadmin.md).

### Added
- Auth & Users: `PATCH /api/v1/events/{eventId}/members/{userId}` with `{ role }`, for the EventAdmins of the event. The member keeps their teams, and the change is recorded with who made it, their name and the time. The last EventAdmin gets `422`, also when two EventAdmins remove each other at the same time. A suspended or closed event takes no change (`409`), as for its teams. No migration. The page is still to be built (note on #94).
- `permission_change_smoke.py`: a sixth change for NFR-15, an EventAdmin made RegularUser again.

## [Unreleased] · 2026-12-31 · Filter the map by type of place (US-22, #95, Tiago Teixeira)

**Why:** the map had filters since #277, but *Apoio* showed first aid together with information, and the message for a type with no points was below the map. Spec: [`Docs/specs/US-22-filter-the-map.md`](Docs/specs/US-22-filter-the-map.md).

### Changed
- Web app, *Mapa*: one filter for each type of place, with *Primeiros socorros* and *Informações* in the place of *Apoio*. When the map has no point of that type, a message above the map says so and names the type.

## [Unreleased] · 2026-12-31 · CI: browsers from an image (#338, Bruno de Abreu Lopes)

**Why:** on 29 December the stack job of #348 was cancelled at its 20-minute limit, because the Ubuntu mirror took about 12 minutes to send the system packages of the browsers. Spec: [`Docs/specs/338-ci-browser-install.md`](Docs/specs/338-ci-browser-install.md).

### Changed
- `ci.yml`, *Build and check the stack*: the browser tests run in the official Playwright image, pinned by digest, and nothing is installed with `apt`. The download is a step of its own, with two attempts of at most 3 minutes, and says so when it fails. The tests and their thresholds are the same.

## [Unreleased] · 2026-12-31 · CI: mutation tests only where a pull request changes code (#338, Bruno de Abreu Lopes)

**Why:** the question #338 left open, answered on 31 December 2026 ([record](Docs/Meetings/2026-12-31-approval-of-proposed-decisions.md) §4).

### Changed
- `ci.yml`: in a pull request, the mutation tests run only for the modules it changes; on `main`, tags and manual runs they still run for all. The threshold is the same. The SonarQube job no longer repeats the ones of Reports.

## [Unreleased] · 2026-12-29 · Load tests L1 to L5, part 2 of #282 (#282, Bruno de Abreu Lopes)

**Why:** nothing had measured how the system behaves at the end of a concert (NFR-05), or the help-request NFRs under that load. Report: [`Docs/Technical/evidence/282-k6-runs.md`](Docs/Technical/evidence/282-k6-runs.md).

### Added
- `infra/load`: the five k6 scenarios of `architecture.md` §10.1, the script that runs one of them against a fresh stack, and the JSON of each run. L2 passes at 200 requests a second with Prometheus and Grafana running too.

### Changed
- `non-functional-requirements.md` §7: NFR-02, NFR-04, NFR-05, NFR-06, NFR-12 and NFR-17 have a result under load. The laptop holds 200 requests a second with every criterion met, not 1,300. No confirmed help request was lost.
- **The target of NFR-05 is lowered from about 1,300 to 200 requests a second** (approved by the team on 31 December 2026, [record](Docs/Meetings/2026-12-31-approval-of-proposed-decisions.md) §3). 1,300 stays in `architecture.md` §10.1 as the estimated peak, not demonstrated.

### Notes
- 200 requests a second is about 1,800 open apps, not the 12,000 estimated for the busiest night.

## [Unreleased] · 2026-12-31 · Gateway: map size limit and coverage gate (#68, Bruno de Abreu Lopes)

**Why:** two open questions about the gateway, answered on 31 December 2026 ([record](Docs/Meetings/2026-12-31-approval-of-proposed-decisions.md) §4).

### Added
- Gateway: a map upload above 20 MB is `413` before it reaches Events ([ADR-013](Docs/Technical/adr/0013-api-gateway.md) L-4).
- Gateway: the build fails below 90 % of lines or branches covered, as in the services.

### Changed
- Gateway: its own `404` and `413` answers are Problem Details, as in the services.

## [Unreleased] · 2026-12-29 · Fix a report (US-53, #111, Bruno de Abreu Lopes)

**Why:** a confirmed problem that a team fixed stayed on everyone's map until its time was up, or for ever for a *Hazard* (F13, `features.md` §6.2 item 7). Spec: [`Docs/specs/US-53-fix-a-report.md`](Docs/specs/US-53-fix-a-report.md).

### Added
- Reports: `purpose: Fix` in `POST …/reports/{reportId}/dispatch` sends a confirmed report to a team with `Reports.Respond`, with the rules of a check. Its members get it in `GET …/field-tasks`, and the one who accepted it marks it resolved with `POST …/field-tasks/{taskId}/resolve`: the report becomes `Resolved`, leaves the map and keeps its badge credit.
- The reviewers read the state of the fix as `fix` on the report, beside `check` (*Proposed*, D5).
- `Docs/specs/US-53-fix-a-report.md`; no migration (`V14` already allows it).

### Changed
- `POST …/field-tasks/{taskId}/resolve` needs `HelpRequests.Respond` or `Reports.Respond`, as the accept. A member with only the second gets `404`, no longer `403`, for a help request's task.
- A member cannot fix a report they made, as they cannot check it (*Proposed*, D7).
- A fix is cancelled when its report is unconfirmed, and in the cases that cancel a check. When the report expires, only a fix nobody accepted is cancelled: an accepted one stays on the team's phones and can still be resolved (`Expired → Resolved`, new in the domain model, D4).

### Fixed
- Reports refuses a number where its contract has a code: `"type": 0` or `"purpose": 1` is `400`. It was read as the code in that position.
- Gateway and services: under load they reached the container's limit of 128 threads and stopped answering until a restart. The gateway checks a session on virtual threads, and Compose limits Tomcat to 40 threads (#282, [US-02](Docs/specs/US-02-logout.md#first-k6-trials-282-29-december-2026)).
- `POST …/field-tasks/{taskId}/answer` no longer returns the report's map point: the team reads it only while its check is live.
- Events: 10 database connections, the most a service may have, no longer 5. The read peak waited for them (#282).

### Notes
- Not in it: the pages, which the web app builds (what they need is on #111).

## [Unreleased] · 2026-12-31 · Transport stops, team members and the organiser's name (#335, #67, #69, Bruno de Abreu Lopes)

**Why:** answers to questions the specs had left open ([record](Docs/Meetings/2026-12-31-approval-of-proposed-decisions.md) §4, for the team to confirm in the review).

### Added
- Events: `PUT …/events/{eventId}/organiser`, for the FarolAdmin and in any status, corrects the organiser's name. The web app has it in *Eventos da plataforma*. On a closed event it does not move the time the retention counts from.

### Changed
- Events: a member with `Transport.Edit` can also change and remove transport stops, not only place them.
- Auth & Users: adding a member to a team, or removing them, is `409` in a suspended or closed event.

## [Unreleased] · 2026-12-29 · Retention after the event (#346, Bruno de Abreu Lopes)

**Why:** the sign-up terms promise that help requests and reports go 30 days after the event ends, and nothing deleted them; check-ins waited for a closure that is optional. Spec: [`Docs/specs/346-retention-after-the-event.md`](Docs/specs/346-retention-after-the-event.md). **The team approved the start of the 30 days on 31 December 2026** ([record](Docs/Meetings/2026-12-31-approval-of-proposed-decisions.md), which also approves every decision still marked *Proposed*).

### Added
- Reports: a job every 10 minutes that, 30 days after the event's end date, or after its closure if that came first, leaves only anonymous statistics of the help requests and deletes the community reports, their history and tasks, and the outbox rows that name who asked. It cannot be undone.
- Flyway `V15`: Reports keeps the event's end date and closure, from `EventChanged`. An event copied before has neither until its next change, and its data is not deleted ([local delivery](Docs/Technical/local-delivery.md)).

### Changed
- Events: the check-in job counts the 30 days from the event's end date, or from its closure if that came first, so an event never closed no longer keeps its check-ins for ever.
- A request, report or check-in made after the end date keeps its own 30 days.
- Events: an edit that moves the end date back to a day that has passed is `400`, so a mistyped date cannot delete an event's data (D14).

## [Unreleased] · 2026-12-29 · Browser checks (#281, Tomás Oliveira)

### Added
- [Browser NFR checks](Docs/specs/281-browser-nfrs.md) on the Compose stack with Chromium, WebKit and axe. The suite measures QR, help request and announcement timings, checks timestamps and exercises both degraded modes.
- The control queue shows the last update for each request and the time of the automatic triage check.

### Changed
- Events generates a phone preview alongside large map uploads. A venue QR starts the authorised map read while the profile loads and can show the same tab's saved map during session checks. Zoom loads the full image.
- Map controls and queue views have accessible group names. The sign-out button uses the same visible and accessible text.

## [Unreleased] · 2026-12-28 · The phone's location, part 2: the pages (US-23 AC-2, #251, Bruno de Abreu Lopes)

**Why:** someone who needs help should not have to find themselves on the map first. Part 1 (#318) prepared Events and Reports; this part is the web app and closes #251. Spec: [`Docs/specs/US-23-AC-2-phone-location-pages.md`](Docs/specs/US-23-AC-2-phone-location-pages.md).

### Added
- Web app, *Pedir ajuda*: asks for the phone's location and converts it to a point of the map in the browser, so latitude and longitude never leave the phone. Refused, unavailable, above 50 m or outside the map image, the participant marks the place on the map, as before.
- Web app, control room and field team: where the location came from (*Telemóvel · ± 12 m* or *Marcado no mapa*) and, on the current map version, a circle with its accuracy.
- Web app, *Configuração*: the three reference points of the current map version. Without them the phone's location is not used, and each new map version needs its own.

### Changed
- The sign-up terms say that a help request can take its point from the phone, and are now version `2026-12-29`. An existing realm needs that version set by hand ([local delivery](Docs/Technical/local-delivery.md)).

## [Unreleased] · 2026-12-28 · Check a report on site (US-52, #110, Bruno de Abreu Lopes)

**Why:** a reviewer cannot check every report from the control room, and one they cannot check got no answer (F13, `features.md` §6.2 item 2). Spec: [`Docs/specs/US-52-check-a-report-on-site.md`](Docs/specs/US-52-check-a-report-on-site.md).

### Added
- Reports: `POST …/reports/{reportId}/dispatch` (`{ teamId, purpose: Verify }`), for who reviews the report's type and the EventAdmin, sends a pending report to a team with `Reports.Respond` (`422` for any other). The report stays `Pending` and has one live check: sent again to the same team it changes nothing, an open check moves to another team, an accepted one is `409`.
- Reports: `POST …/field-tasks/{taskId}/answer` (`{ found }`), for the member who accepted the check. The reviewers get the answer as `check` on the report, in their next poll of `GET …/reports`; no other caller, the reporter included, gets that field.
- Flyway `V14`: `field_task` may target a community report (`report_id`), with the answer (`found`) and who sent it (`dispatched_by`).
- `Docs/specs/US-52-check-a-report-on-site.md`; four checks in `infra/tests/reports_smoke.py`.

### Changed
- `GET …/field-tasks` and `POST …/field-tasks/{taskId}/accept` also serve the reports to check, as *Verify* tasks with the report's type and point and never its reporter. Both are open to members with `HelpRequests.Respond` or `Reports.Respond`; before, only the first.
- A check is cancelled when its report is decided, expires or is anonymised, when its team is deleted or loses `Reports.Respond`, and when the member who accepted it leaves the team or their account is disabled or deleted (*Proposed*, D9). A member cannot check a report they made (*Proposed*, D13).
- The web app's field-team page keeps listing only the help requests, until it can answer a check (D14).
- `openapi.yaml`, the API outline §4, the domain model's `FieldTaskStatus` and the security and privacy assessment §6.

### Notes
- Two existing tests (`AcceptFieldTaskIT`, `ResolveFieldTaskIT`) inserted a *Verify* task of a help request, which `V14` refuses: they now insert one of a report, with the same assertions.
- Not in it: `purpose: Fix` and the resolve of a report (US-53), and the pages, which the web app builds (what they need is on #110).

### CI
- `ci.yml`: each module is built and tested in its own job, at the same time as the job that builds the stack and runs the smoke checks; the check `CI` sums them up (ADR-010 point 11). In one job they took 16 to 20 minutes and slow runners reached the 20-minute limit. No check, test or threshold changed.

## [Unreleased] · 2026-12-29 · Weak-network mode (US-46, #117, Tomás Oliveira)

### Added
- [Weak-network mode](Docs/specs/US-46-weak-network-mode.md) keeps the last complete venue map, points and active notices available to participants when the connection drops. Each shows when it was last read.
- The Chrome check for SC10 cuts the connection, reloads the event and checks recovery on phone and laptop layouts.

## [Unreleased] · 2026-12-28 · Close an event (US-13, #93, Tiago Teixeira)

**Why:** an event that is over must stop taking help requests and reports, while everything it already holds stays readable to the people who worked it. Spec: [`Docs/specs/US-13-close-an-event.md`](Docs/specs/US-13-close-an-event.md).

### Added
- Events: `POST /api/v1/events/{eventId}/close`, the event's **EventAdmin's** and the last status change of this resource. Only a published event closes — a draft, a suspended and an already closed one are `409` *Only a published event is closed.* It publishes one `EventChanged` in the same transaction and writes the same `INFO` line every status change has written since US-09.
- **Reports now refuses a help request to an event that is not published** (`422` *The event does not take help requests*), which is the other half of this story's acceptance criterion. Reports had gated **reports** on `Published` since US-47, but `HelpRequestService` never read the event copy at all — so a closed event went on taking help requests, and **so did a suspended one**, the identical hole US-09 left. One check closes both. A retry of a request saved before the close is still answered (US-25), and a refused submission uses none of the account's five (L-2).
- `Docs/specs/US-13-close-an-event.md`; the acceptance-criteria tests of US-13 (the close itself, participants still reading the closed event and its map, every refusal, two closes from one read, a close racing a suspend, the control room still working on the requests it has); two refusal checks in `infra/tests/events_smoke.py`.

### Changed
- A closed event **keeps its join code and never answers it**. That is not a choice: `event_join_code_once_published` is an equivalence that names `Closed`, so clearing the code would break the constraint and turn the close into a `500`. Nothing is handed out, because `EventView` carries the join link only while the event is published and Auth & Users joins nothing else — which is the *new joins are refused* of the API outline, needing no code of this story.
- `EventNotOpenException` (Reports) names what it refused, so help requests and reports do not share one message.
- The API outline (§3 and §5, dated notes).

### Known gaps
- **A suspended event cannot be closed.** The domain model has the one `Published → Closed` edge, so an abandoned event suspended by the FarolAdmin has to be reactivated before its EventAdmin can end it — two roles and two steps. Adding `Suspended → Closed` changes a document the team agreed, so it is raised for the Sprint C review rather than decided in a spec.
- **This close is what switches on the check-in retention job.** NFR-19 (#283, merged the same day) deletes check-ins where `status = 'Closed' AND updated_at <= cutoff`, and its own comment rests on *"only the transition into Closed sets `updated_at` for a closed event"* — the transition this story adds. Until now nothing could reach `Closed`, so that job could never have deleted anything. It holds, because no other write touches a closed event's row: the edit, the suspend, the reactivate and the publish all refuse one.
- **An event that is over but never closed keeps its check-ins for ever.** Retention is counted from the close, not from the event's end date, so the 30 days the terms promise only start when an EventAdmin presses the button. Raised for the team below.
- Help requests and reports still have no retention job at all, and the retention their terms promise is enforced by nothing. Filed as [#346](https://github.com/tomasoliveira21/LABDSOF/issues/346) with the question of when the clock starts.
## [Unreleased] · 2026-12-28 · Event attendance badge (US-57, #115, Tomás Oliveira)

### Added
- [Event attendance](Docs/specs/US-57-event-attendance-badge.md) counts each eligible event once across years. Participants see their private total and tier under **Distintivos**.
- Badges V7 prevents duplicate credits. The listener respects opt-in, pause and account deletion, including delayed messages. Sign-up terms `2026-12-28` explain the duplicate check and its retention.

## [Unreleased] · 2026-12-28 · Check-in retention (NFR-19, #283, Tomás Oliveira)

### Added
- Events removes check-ins and their pending and published outbox copies 30 days after event closure. The scheduled job logs only totals and a correlation ID. See [retention checks](Docs/specs/283-remaining-nfr-checks.md#8-venue-check-in-retention-nfr-19).

## [Unreleased] · 2026-12-27 · Edit event details (US-10, #92, Tiago Teixeira)

**Why:** participants must see the right name, dates and description, and until now nothing could change them once the event existed. Spec: [`Docs/specs/US-10-edit-event-details.md`](Docs/specs/US-10-edit-event-details.md).

### Added
- Events: `PATCH /api/v1/events/{eventId}?version=`, the event's **EventAdmin's**, answering the whole event as the publish does. The fields sent replace what the event holds and those left out are unchanged; the dates are replaced as a pair or not at all, an empty description clears it, and a body with none of the three is `400`. It publishes one `EventChanged` in the same transaction and writes one `INFO` line naming **which fields changed, never their values**.
- **`version` on `GET /api/v1/events/{eventId}`.** The edit is guarded on the version its caller read, and the read did not answer one — so the guard would have been a parameter nobody could supply. The FarolAdmin's `GET /api/v1/events` summary deliberately does not carry it (`features.md` §4.1 allows that role five fields, and it does not edit).
- `Docs/specs/US-10-edit-event-details.md`; the acceptance-criteria tests of US-10 (each field alone and all three together on a draft and on a published event, the participant reading the new details, every refusal, the two concurrent edits, an edit racing a suspend); three refusal checks in `infra/tests/events_smoke.py`.

### Fixed
- **A name that was blank only to Unicode could stop Auth & Users ever seeing the event again, suspension included.** `Event` checked names with `trim()`, which removes nothing above U+0020, and the table's `btrim` strips ordinary spaces only — so a name of one ideographic space (U+3000) was accepted. Auth & Users reads the name with `isBlank()`, refused the `EventChanged` and dead-lettered it; because the copy is a full-state upsert, **every later message for that event carried the same name and was refused too**, so a suspension never arrived and `POST /events/{id}/members/me` went on accepting joins — US-09 AC-1 defeated by a name, and uncorrectable, because edits of a suspended event are `409`. Names are now checked with `isBlank()` and `strip()`, and a NUL is refused in the name and the description (PostgreSQL cannot store one in `text`, so it was a `500` where the caller earned a `400`). This is how `Announcement` has always checked its message. Found in the review of #337 by António Guerra.

### Changed
- `Event.edited(name, dates, description)` is a method of the domain, as `published()` and `reactivated()` are: a null argument leaves that field alone and all three null is refused, so an edit that asks for nothing never costs a version.
- `JdbcEvents.missed` takes the **set** of statuses a write would have accepted. Every write before this one moved the event between two named statuses; the edit accepts two and changes neither, so with a single expected status a suspended event would have been reported as a lost race and a stale read as a status that takes no change — both the wrong way round.
- The API outline (§3, a dated note).

### Notes
- **No migration.** `V1__events.sql` has held `version`, `updated_at`, `updated_by` and the `event_dates` check (`end_date >= start_date`) since #192.
- **`organiserName` is not editable**, here or anywhere in the product: the issue and the API outline both name three fields and omit it, and it is the FarolAdmin's, not the EventAdmin's. A permanent typo in it is a real gap and is now tracked as **#335** rather than fixed by widening this story.
- **Shrinking the dates orphans nothing automatically**: a check-in (US-58) recorded on a dropped day stays, and so does a shuttle (US-37) scheduled on one. The guard was weighed and cannot be a write-time refusal — shuttles live in Transports' database and the only channel is `EventChanged` (ADR-003), and the check-in half would be a validation against another table decided before the guarded write, which is exactly the lost update of US-20 D9. Tracked as **#336**.
- An edit that sets the values the event already has is still a version and still an `EventChanged`, as US-20's point is: the write happened, and deciding otherwise would make the answer depend on state the caller cannot see.
- Gates: `mvn -f backend/events/pom.xml clean verify` green — 488 unit and 951 integration tests, JaCoCo 1998/2005 lines (99.7 %) and 551/557 branches (98.9 %), PIT 437 of 448 mutations killed (98 %). No threshold lowered and no test disabled. No migration, so no `down -v` is needed.
- **Four existing tests had to change, and they are the reason the contract gap was safe to close:** `CreateEventIT`, `EventsIT` and `PublishEventIT` pin the exact key set of the event body, so adding `version` failed them until each was updated. `ListEventsIT` pins the FarolAdmin's summary and passed untouched, which is the proof that the summary did not inherit the field.

## [Unreleased] · 2026-12-24 · Suspend and reactivate an event (US-09, #91, Tiago Teixeira)

**Why:** an abandoned or misused event must stop being usable without being destroyed, and the story asks that reactivating it *return it to the status it had before*. Spec: [`Docs/specs/US-09-suspend-and-reactivate-an-event.md`](Docs/specs/US-09-suspend-and-reactivate-an-event.md).

### Added
- Events: `POST /api/v1/events/{eventId}/suspend` and `POST /api/v1/events/{eventId}/reactivate`, both the **FarolAdmin's**, each answering the whole event as the publish does. The suspend remembers the status the event came from; the reactivate restores it and forgets it. Each publishes one `EventChanged` in the same transaction and writes one `INFO` line with who acted and when.
- `Docs/specs/US-09-suspend-and-reactivate-an-event.md`; the acceptance-criteria tests of US-09 (the two transitions from and to each status, the round trip, every refusal, the two lost races and the invariant of the remembered status); two refusal checks in `infra/tests/events_smoke.py`.

### Changed
- `Event` carries the status a suspended event returns to, with the invariant of the table's `event_previous_status_only_suspended` in its constructor, so `reactivated()` is a method of the domain as `published()` is. An eight-field constructor keeps every call site of the other statuses as it was.
- `Events.Write.NOT_DRAFT` is now `WRONG_STATUS`: three writes share the outcome since this story, and each turns it into the refusal its own operation names. The references in the US-11 spec are its record of that pull request and stay as they were.
- The API outline (§3, a dated note).

### Notes
- **No migration.** `V1__events.sql` has held `previous_status`, its value check, `event_previous_status_only_suspended` and the `previous_status` arm of `event_join_code_once_published` since #192 — all written for this story.
- **AC-1's visibility needed no code at all.** `EventStatus.visibleToParticipants()` and `Membership.canSee` have said since #192 that a suspended event is not one participants may see; nothing could reach `Suspended` before this story, so a participant losing it and an EventAdmin still reading it both followed from rules already in place. The consumers honour the status on their own copies too (Transports reads it directly, Auth & Users requires a published event to join).
- The join code is kept through the suspension and simply not answered while it lasts, so the links and QR codes already printed work again once the event is back. Clearing it would have broken them for a suspension meant to be temporary — and `event_join_code_once_published` would then have refused the reactivation.
- Neither operation is idempotent: a second suspend and a second reactivate are both `409`, as a second publish is.
- Gates: `mvn -f backend/events/pom.xml clean verify` green — 461 unit and 897 integration tests, JaCoCo and PIT above their thresholds (423 mutations, 98 % killed). No migration, so no `down -v` is needed.

## [Unreleased] · 2026-12-23 · A delay per departure (#331, António Guerra)

**Why:** a delay counted for every departure of the shuttle. One that had left on time was shown again with a later time, so someone could wait for a shuttle that had gone, and with several buses on one timetable the ones on time looked late too. Spec: [`Docs/specs/331-delay-per-departure.md`](Docs/specs/331-delay-per-departure.md).

### Changed
- Transports: `POST …/transport-options/{optionId}/delay` names the departures that are late (`departures`, by destination and time), and only those get the delay. **Minutes with no departure named are now `400`**, and a departure the shuttle does not have is `409`. `0` clears the departures it names, or everything, a cancellation included, when it names none. No migration.
- Transports: a shuttle is `Delayed` while one of its departures is late, and its `delayMinutes` is the longest of those delays. Changing a shuttle keeps the delay of the departures it leaves as they were; one that is moved starts on time.
- Web app: a delayed shuttle reads *Com atrasos* instead of *Atrasado 15 min*, only while one of the departures on the page is late.
- Specs US-38 (D1, D5) and US-39 (D10, §7), the API outline, the domain model, the local delivery guide and the US-39 mockup.

### Added
- `Docs/Meetings/2026-12-27-delay-per-departure-agreements.md`: Tiago Teixeira agreed to the changes of US-38, and Tomás Oliveira to the participant's page.

## [Unreleased] · 2026-12-23 · Check in at the venue (US-58, #116, Tomás Oliveira)

### Added
- [Venue check-in](Docs/specs/US-58-check-in-at-the-venue.md) for event members. An EventAdmin can display or download the separate venue QR under **Configuração**.
- Events V8 records one attendance per member and event during the local event dates. The first scan publishes `CheckInRecorded` for US-57. Account deletion removes the attendance records and their pending and published outbox messages.
- A scan survives view changes and temporary membership delays. A new login or profile edit cannot replay it. A valid repeat confirms an existing attendance even after the event ends.
- Sign-up terms `2026-12-24` cover the check-in data, badge purpose, visibility and retention.
- Events V9 indexes check-in messages by account for deletion. Logs distinguish a new attendance from a repeat during or outside the event window. Suspended events follow the visibility rules of US-09.

## [Unreleased] · 2026-12-23 · Name a new EventAdmin (US-08, #90, Tiago Teixeira)

**Why:** an event must never be left without someone in charge, and the story asks that the naming be *recorded with my name and the time*. The role change itself has worked since US-06 (#61); what was missing is the record. Spec: [`Docs/specs/US-08-name-a-new-eventadmin.md`](Docs/specs/US-08-name-a-new-eventadmin.md).

### Added
- Auth & Users: Flyway `V8` `event_membership_change`, one **append-only** row per change of a membership's role that happened — the event, the user, the new role, the member who decided it, **their display name copied at the time** and the time. Written in the same transaction as the membership and the `MembershipChanged`.
- `Docs/specs/US-08-name-a-new-eventadmin.md`; the acceptance-criteria tests of US-08 on `POST /api/v1/events/{eventId}/members` (naming on an event that already has members, the record itself, nothing recorded for a repeat or a refusal, one record for two calls at once); one check in `infra/tests/auth_users_smoke.py`.

### Fixed
- **Naming an EventAdmin could answer `201` having promoted nobody.** When the insert of the first membership lost its race, the write it lost to was assumed to be another naming — but a **join** (US-12) inserts a `RegularUser` through the same key, and that row was answered as it stood: no promotion, no record, no `MembershipChanged`, and a `201`. The loser now takes the row's lock and promotes it. This is AC-1 of this story, so it is fixed here rather than left to a follow-up; found in the review of #257 and unfixed on its merge (2026-11-27).

### Changed
- The API outline (§2, a dated note) and `local-delivery.md`.

### Notes
- **Nothing reads the record through the API**: the back office acts on `GET /events`, whose `eventAdmins` US-07 already serves, and showing the history is US-15's (#94). The record exists because the criterion asks for it.
- The name lives in the row, never in the logs (assessment M-7 and M-10, as Reports did in US-50).
- Deleting an account now clears the name it copied into the record and keeps the row (D7, revised in review): US-05 (#322) merged first and touched neither this table nor anything that cascades to it, so the name would have outlived the account. The migration is `V8` because US-05 took `V6` and the friends stories `V7` on 22 December.
- Gates: `mvn -f backend/auth-users/pom.xml clean verify` green — 282 unit and 341 integration tests, JaCoCo and PIT above their thresholds (184 mutations, 98 % killed). No `down -v` needed; `V8` runs at start-up.

## [Unreleased] · 2026-12-23 · Edit or remove an announcement (US-45, #104, Tomás Oliveira)

### Added
- [Edit and remove active notices](Docs/specs/US-45-edit-or-remove-an-announcement.md) in **Avisos** with the existing publication permission. Events exposes PATCH and DELETE and Flyway V7 records edit and removal times.
- The participant list and map banners preserve publication order and drop removed notices on the next poll. Editors keep their draft if the notice disappears, and stale changes are rejected.

## [Unreleased] · 2026-12-22 · Remove a friend (US-62, #121, António Guerra)

**Why:** a participant can now take someone out of their friends, which completes F18. Spec: [`Docs/specs/US-62-remove-a-friend.md`](Docs/specs/US-62-remove-a-friend.md).

### Added
- Auth & Users: `DELETE /api/v1/me/friends?friendshipId=`. Either of the two friends removes the friendship, which is deleted for both. No migration, and nothing is published.
- Web app: *Remover* on each friend of the page **Amigos**, which asks first.
- `infra/tests/friends_smoke.py` also removes a friend.

### Changed
- The id of a friendship goes in the query string and not in the path, as US-61 §6 had planned, so that the request logs do not join the two people.
- The API outline, the domain model, the security and privacy assessment, `features.md`, the mockups README and spec US-61.

## [Unreleased] · 2026-12-22 · Friend requests (US-61, #120, António Guerra)

**Why:** a participant can now find the people they know who use Farol and become friends with them (F18, US-61). Spec: [`Docs/specs/US-61-friend-requests.md`](Docs/specs/US-61-friend-requests.md).

### Added
- Auth & Users: a personal friend link, friend requests, accepting and declining, in six operations under `/api/v1/me/`. Flyway `V7__friends.sql`. Nothing is published.
- Web app: the page **Amigos**, with the link and its QR code, and the page a friend's link opens. A visitor with no session logs in or signs up and comes back to it.
- `infra/tests/friends_smoke.py` and its CI step.

### Changed
- Deleting an account also deletes its friend link, requests and friendships, and *Eliminar conta* says so.
- The sign-up terms say who sees the name among friends and how friendships are kept; their version is `2026-12-22`. An existing stack records the old version until `down -v` ([local delivery](Docs/Technical/local-delivery.md)).
- Web app: *Saltar para o conteúdo* moves the focus without changing the address.
- The API outline, the domain model, `architecture.md`, the security and privacy assessment, `features.md`, the mockups README, specs US-03 and US-05.

## [Unreleased] · 2026-12-22 · Out-of-date transport warning (US-42, #101, António Guerra)

**Why:** when the bus source failed, the team was warned (US-43) but a participant went on seeing old positions as if they were current: the answer only said so after 5 minutes, and the page never did. Spec: [`Docs/specs/US-42-out-of-date-transport-warning.md`](Docs/specs/US-42-out-of-date-transport-warning.md).

### Added
- Web app: *Autocarros perto do recinto* always shows the time of its data ("Dados das 22:14", with the day when it is not today's). While the data may be out of date, it shows a warning with a link to STCP's site and keeps the last valid buses; the shuttles above do not change. Without any valid import, the warning says that there is no data yet. An event with no bus route shows no warning.
- `CurrentSource` in Transports: the one rule behind the team's warning and the participant's.
- Tests of scenario D2 as a participant in `SourceDownScenarioIT`, and of the texts in `busView.test.mjs`.
- `Docs/specs/US-42-out-of-date-transport-warning.md` and the mockup `Docs/Product/mockups/US-42-out-of-date-transport.svg`.

### Changed
- `GET /api/v1/events/{eventId}/bus-observations`: `stale` is `true` from the first import that fails after the last valid one, not only without a valid import or after 5 minutes. No field, migration or setting changes; `openapi.yaml` describes the rule.
- Web app: while the data may be out of date, a route with no bus reads "nenhum autocarro perto nos últimos dados" instead of "agora".
- `architecture.md` §9.2 and §9.3 (both warnings follow the same import, so the team no longer knows first), `local-delivery.md`, NFR-08 in the NFRs §7, a dated note in the US-41 spec and the mockups README.

## [Unreleased] · 2026-12-22 · See the event's shuttles (US-39, #100, António Guerra)

**Why:** the team could add shuttles, delay them and cancel them (US-37, US-38), but no participant could see them. Now every member reads them, with each status and the time it was updated (NFR-24). Spec: [`Docs/specs/US-39-see-event-shuttles.md`](Docs/specs/US-39-see-event-shuttles.md).

### Added
- Transports: `GET /api/v1/events/{eventId}/transport-options`. A member gets the event's shuttles and bus routes in the order they were added, with every departure, any delay or cancellation, `lastUpdatedAt`, and the names of their stops; a stop removed in Events has no name in the answer. The team's note is sent only to who may change the event's transport. An EventAdmin reads a draft, published or closed event, a RegularUser a published or closed one; anyone else, an unknown event and a suspended event get the same `404`.
- `TransportOptionListService`, `EventReadAccess` (the access check of a read, now shared with the buses, whose behaviour is unchanged), `TransportOptions.list` and `LocalCopies.liveStops`.
- Web app: *Shuttles do evento* in the event's *Transportes* view, above the buses. Each shuttle shows its stops, its next departures and a status line that always has a time ("Atrasado 15 min · atualizado às 22:40"); a delayed departure shows both times, and a cancelled shuttle shows none. It is read every 30 s in a request of its own, so it stays when the bus source is down, and a failed poll keeps the last list under *Não foi possível carregar os shuttles.* with *Tentar novamente*. A member removed while on the page reads *Este evento não está disponível.*, with no retry. Checked in the browser on the local stack (details in the spec's §7).
- `TransportOptionListIT`, `shuttleView.test.mjs`, and a check in `infra/tests/transports_smoke.py`: the list with Rita's token answers `404` for an event she is not a member of.
- `Docs/specs/US-39-see-event-shuttles.md` and the mockup `Docs/Product/mockups/US-39-event-shuttles.svg`.

### Changed
- `openapi.yaml`: the new operation, `TransportOptionList`, `TransportStopName` and the optional `lastUpdatedAt` of `TransportOption`, which only the list sends.
- The API outline (§5, a dated note), `local-delivery.md` (the Transports API row and the Transports' checks line) and the mockups README.
- Web app: the instruction of *Transportes* names the shuttles too, and the *Tentar novamente* button of the buses has the size of the others in the app.
- No migration and no realm change: everything the list reads was already stored.

## [Unreleased] · 2026-12-22 · The phone's location, part 1 (US-23 AC-2, #251, Bruno de Abreu Lopes)

**Why:** the pages that use the phone's location (part 2 of #251) need the map version's reference points from Events and a help-request location that says where it came from. Spec: [`Docs/specs/US-23-AC-2-phone-location.md`](Docs/specs/US-23-AC-2-phone-location.md).

### Added
- Events: `PUT /api/v1/events/{eventId}/map-versions/{version}/reference-points` (`Map.Edit`, the current version only) sets the version's three reference points; every `MapVersion` carries `referencePoints`. Three points almost on one line, mirrored (two swapped) or too close together are `400` (D3, *Proposed*). Flyway `V6` adds `map_reference_point`.
- Reports: a help request's `location` takes `source` (`Map` or `Gps`; none is `Map`) and, for `Gps`, `accuracyMetres` from 1 to 50 (D8, D9, *Proposed*). The control room and the field team see both. Flyway `V13` adds the two columns; every existing request is `Map`.

### Changed
- Reports refuses a fraction where the contract has an integer (`12.5` was read as `12`).
- API outline §3 and §4.1.

### Notes
- Part 2 (the permission prompt, the conversion in the browser, the fallback, the accuracy circle and the reference points page) closes #251.
- The migrations are Events `V6` and Reports `V13`: US-05 (#322) took `V5` and `V12` first. A deleted account's help request keeps neither the source nor the accuracy (D13).

## [Unreleased] · 2026-12-18 · The phone's location is Ready (US-23 AC-2, #251, Bruno de Abreu Lopes)

**Why:** #251 was not *Ready*: decision 5 of 15 December 2026 chose three reference points and an affine transform, but the rest of the design, the mockups, ADR-007 and assessment M-1 were still open.

### Added
- `Docs/Meetings/2026-12-18-phone-location-decisions.md`: eight decisions by the story's owner, for the team's review in the pull request of #251: the conversion runs in the browser and only the point, the accuracy and the source are sent; accuracy above 50 m or a point outside the map image falls back to the map point; new map versions start without reference points; `Map.Edit` sets them; one story and one pull request; the control room sees an accuracy circle.
- `Docs/Product/mockups/US-23-AC-2-phone-location.svg`: every state of the participant's flow, the control room's view and the backoffice reference points.

### Changed
- [ADR-007](Docs/Technical/adr/0007-venue-map-representation.md): decision 6 (the phone's location on a map version); the open point is closed.
- Security and privacy assessment M-1, the domain model (`ReferencePoint`, `locationSource`, `locationAccuracyMetres`), the mockups README and the documentation index.

## [Unreleased] · 2026-12-22 · Hand back a field task when its member leaves the team (#278, Bruno de Abreu Lopes)

**Why:** a help request whose member left the team while the task was `Accepted` stayed `OnTheWay`: teammates got `409` and a route was refused, so the only way out was a close (review of PR #265). Spec: [`Docs/specs/278-hand-back-field-task.md`](Docs/specs/278-hand-back-field-task.md).

### Changed
- Reports: when a `MembershipChanged` takes a member out of a team, or out of the event, each task they accepted in that team is `Cancelled` and its request goes back from `OnTheWay` to `Seen`, with no team, in the control room's queue, as for a deleted team (option (a), decision 4 of the [meeting of 15 December 2026](Docs/Meetings/2026-12-15-sprint-c-planning.md)). No endpoint or contract changes.
- The API outline §7.4 (`MembershipChanged`).

## [Unreleased] · 2026-12-22 · Confirmed reports on the map (US-49, #107, Bruno de Abreu Lopes)

**Why:** a confirmed report must reach every participant's map, so they avoid queues and broken services, and leave it when the time of its type is up (F12, `features.md` §6.1, §6.2 items 3 and 5). Spec: [`Docs/specs/US-49-confirmed-reports-on-the-map.md`](Docs/specs/US-49-confirmed-reports-on-the-map.md).

### Added
- Reports: the live list `GET …/reports` gives every member the event's `Confirmed` reports whose `expiresAt` has not passed, of any type, without the reporter (D1). No new endpoint.
- Reports: an expiry job (`farol.reports.expiry-interval`, 30 s) stores `Expired` for every `Pending` or `Confirmed` report whose time has passed, with one change by the system and nothing published: an expired confirmed report keeps its badge credit (D3).
- A report confirmed before it expired can still be unconfirmed once `Expired` (the domain model's `Expired → Unconfirmed`, *Proposed*, D4).

### Changed
- `openapi.yaml` (`listReports`), the API outline §4 and the domain model's `ReportStatus`.

### Notes
- The map page is the web app's: what it needs is on #107.

## [Unreleased] · 2026-12-22 · Help-request SLIs, part 1 of #282 (#282, Bruno de Abreu Lopes)

**Why:** NFR-06 (a help request saved within 2 s, p95) and NFR-12 (successful creates) had no metric, so the k6 runs of #282 could not measure them. Spec: [`Docs/specs/282-help-request-slis.md`](Docs/specs/282-help-request-slis.md).

### Added
- Reports publishes the buckets of its HTTP timer at 250 ms, 500 ms, 1 s, 2 s and 5 s, so Prometheus has the create time of `POST …/help-requests` (NFR-06) and its outcomes by status (NFR-12). No new meter (D1, *Proposed*).
- Grafana: a row *Help-request SLIs* with *creates saved within 2 s* (15 min) and *successful creates* (`201` against `5xx`, since Reports started). Red below the target; *Insufficient sample* below 20 and 200 creates.

### Changed
- `non-functional-requirements.md` §7: the rows of NFR-06 and NFR-12.

### Notes
- Part 2 of #282, the k6 runs L1–L5 with their evidence, comes later on the demo laptop.

## [Unreleased] · 2026-12-22 · Event reporter badge (US-55, #113, Tomás Oliveira)

### Added
- Badges now awards a [separate badge per event](Docs/specs/US-55-event-reporter-badge.md) alongside report history. Flyway V6 builds the initial badges from existing confirmed credits.
- **Distintivos** shows the tier and confirmed report count for each event and links to events the participant can open.

## [Unreleased] · 2026-12-22 · Delete my account: review of the web app (US-05, #88, António Guerra)

**Why:** Tomás Oliveira's review of #322 found a deleted member's name still on screen, a user who could not change account while a deletion was pending, and events that could not be told apart. Spec: [`Docs/specs/US-05-delete-my-account.md`](Docs/specs/US-05-delete-my-account.md) D30 and §10.

### Changed
- Web app: the control room reads the history of the open request again every 10 s, so the name of a member who deleted the account leaves the screen without closing the panel.
- Web app: while an account's deletion is pending, the welcome page offers *Terminar sessão* in place of *Iniciar sessão* and *Criar conta*, so another account can log in on the same browser.
- Web app: the refusal for the last EventAdmin adds the start of the event's id when the event has no name yet or shares its name with another one in the list.

## [Unreleased] · 2026-12-21 · Delete my account: badge preferences (US-05, part of #88, António Guerra)

**Why:** the badge preferences of US-56 (#309) reached `main` while US-05 was on its own branches, so a deletion left them behind. This closes that gap on the integration branch `feature/88-delete-my-account`. Spec: [`Docs/specs/US-05-delete-my-account.md`](Docs/specs/US-05-delete-my-account.md) §10.

### Changed
- Badges: `UserDeleted` also deletes the account's `badge_preferences` row, in the same transaction, and its log line gains the count `preferences`.
- `PUT /api/v1/me/badges/preferences` answers `401` when the account was deleted while the request waited, and stores nothing.
- `api-outline.md` §6, the security and privacy assessment §7, specs US-54 and US-56.

## [Unreleased] · 2026-12-21 · Delete my account, part D: Auth & Users and the web app (US-05, part of #88, António Guerra)

**Why:** a user can now delete their account, and their login and personal data leave Farol (US-05). This is part D of #88, the last one, on the integration branch `feature/88-delete-my-account`. Spec: [`Docs/specs/US-05-delete-my-account.md`](Docs/specs/US-05-delete-my-account.md) §8.

### Added
- Auth & Users: `DELETE /api/v1/me`. It refuses the last EventAdmin of an event and the last `FarolAdmin` (`422`), marks the account `DeletionPending`, deletes the user in Keycloak through the Admin API, and replaces the account and all that hangs from it with a tombstone. Publishes `UserStatusChanged` and `UserDeleted`. Flyway `V6__account_deletion.sql`.
- A login more than 5 minutes old gets `401` with the RFC 9470 challenge, so the web app asks for the password first.
- `AccountDeletionRetry`: when Keycloak does not answer, `DELETE /me` answers `202` and a scheduled job finishes the deletion, under the correlation id of the request. The request records its own attempt before it calls Keycloak, and no attempt is due again within 15 s, so the job never repeats a call that is still running.
- `AccountStatusFilter` on Auth & Users: a disabled, pending or deleted account is refused on every operation. Members, teams, the naming of EventAdmins and the account lookup did not check it before.
- Web app: *Eliminar conta* in the home page's account card, with a confirmation that says what is lost.
- `infra/tests/delete_account_smoke.py` and its CI step; `identity_smoke.py` checks `auth_time` in the access token.

### Changed
- `infra/compose.yaml`: Auth & Users takes `FAROL_KEYCLOAK_URI` and `FAROL_AUTH_USERS_CLIENT_SECRET`. `infra/.env` needs no new variable.
- Joining an event, naming an EventAdmin and adding a member to a team hold a shared lock on the account, and the writes of `GET /me` change only an `Active` one, so none of them writes to an account that is being deleted.
- Web app: the control room and the field team's page show *Conteúdo eliminado* and no map point for a request whose author deleted the account, and the history shows *Sistema* or *Utilizador eliminado*.
- `api-outline.md` §1.7 (problem types), §2 and §7.4, `domain-model.md`, the security and privacy assessment §7 and §12, `features.md` US-05, `non-functional-requirements.md` NFR-19, ADR-006 and `local-delivery.md`.

## [Unreleased] · 2026-12-21 · Delete my account, part C: Badges (US-05, part of #88, António Guerra)

**Why:** a deleted account must leave no badge or report credit in Badges, and a report decision that was still waiting must not bring one back (US-05). This is part C of #88, on the integration branch `feature/88-delete-my-account`; Auth & Users and the web app are part D. Spec: [`Docs/specs/US-05-delete-my-account.md`](Docs/specs/US-05-delete-my-account.md) §7.

### Added
- Badges: Flyway `V5__account_deletion.sql` with `account_status_copy`, the status copy and the tombstone of a deleted account, with the rules of Reports, Events and Transports.
- `AccountListener` consumes `UserStatusChanged` and `UserDeleted` from `badges.auth-users-events` (schemas in `backend/badges/contracts/events/`, checked by `ConsumedContractIT`). `UserDeleted` deletes the account's badges and report credits, whether earning is enabled or not, under the account lock of the report decisions, with one `INFO` line of counts. An invalid message is dead-lettered as `Invalid account event`.
- `AccountStatusFilter` on the `api` chain: a deleted account gets `401` and a disabled one `403`, with Auth & Users' problem texts; the status, the contract and the health probes are not filtered. The Badges contract lists the `403`.

### Changed
- `ReportHistory` drops a `ReportConfirmed` or `ReportUnconfirmed` whose reporter deleted the account.
- `api-outline.md` §6 and §7.4, spec US-54 (rule R8) and the descriptions of the producer schemas.

### Notes
- The migration is `V5` because the open #309 (US-56) takes `V4`; a local Badges database that applied this `V5` is recreated once #309 is merged.
- #309 adds `badge_preferences`, which a deletion must also take. Whichever of the two lands second adds it (spec §10, part C, note 2).

## [Unreleased] · 2026-12-21 · Delete my account, part B: Events and Transports (US-05, part of #88, António Guerra)

**Why:** a deleted account must leave no copy in Events and Transports, and a disabled or deleted account must be refused there at once (US-05). This is part B of #88, on the integration branch `feature/88-delete-my-account`; Badges and Auth & Users are parts C and D. Spec: [`Docs/specs/US-05-delete-my-account.md`](Docs/specs/US-05-delete-my-account.md) §6.

### Added
- Events and Transports: Flyway `V5__account_deletion.sql` with `account_status_copy`, the status copy and the tombstone of a deleted account, with Reports' rules (upserted by a newer version, `Deleted` never goes back).
- Both consume `UserStatusChanged` and `UserDeleted` (consumed schemas in each `contracts/events/consumed/`); an invalid message, or one from another producer, is dead-lettered. `UserDeleted` deletes the user's membership copies in every event and, in Events, the copy of the `FarolAdmin` grant, with one `INFO` line of counts. A late `MembershipChanged`, `GlobalRoleChanged` (Events) or `UserStatusChanged` for a deleted user is dropped with one `INFO` line. `events.auth-users-events` and `transports.auth-users-events` have one consumer each (`concurrency = "1"`), which a `LocalCopyListenerTest` in each service checks.
- `AccountStatusFilter` on each `api` chain: a deleted account gets `401` and a disabled one `403`, with Auth & Users' problem texts; `GET /api/v1/status` and `GET /openapi.yaml` are not filtered.

### Changed
- `otherTypesAreAcknowledged` in both `LocalCopiesIT` no longer lists the two types; specs #192, #193 and US-41 say they are handled (rule R8). The descriptions of the producer schemas name the Events and Transports queues.
- `api-outline.md` §3, §5 and §7.4.

### Notes
- Transports' migration is `V5` because #303 and #304 take `V3` and `V4`. Both merged into `main` first, on 22 December 2026 (D19), and `main` was then merged into the integration branch. A local Transports database that applied this `V5` without them is recreated.
- A transport option keeps the opaque `sub` of a deleted user in `last_updated_by`, and a shuttle in `status_changed_by` too, since US-38 (D10).
- The order between `UserDeleted` and the late messages holds with one instance per service, as Farol is deployed. The spec's D4 says what a second instance needs first.

## [Unreleased] · 2026-12-21 · Delete my account, part A: Reports (US-05, part of #88, António Guerra)

**Why:** a user who deletes the account must leave no personal data in Reports, only the statistics of their requests and reports (US-05). This is part A of #88, for Reports; Events, Transports, Badges and Auth & Users are parts B, C and D, on the integration branch `feature/88-delete-my-account`. Spec: [`Docs/specs/US-05-delete-my-account.md`](Docs/specs/US-05-delete-my-account.md).

### Added
- Reports: Flyway `V12__account_deletion.sql` with `account_status_copy` (the status copy and the tombstone of a deleted account); the description, point and requester of a help request, and the point and reporter of a report, become nullable with `requester_deleted_at` and `reporter_deleted_at` and a check that a row is whole or anonymised.
- Reports consumes `UserStatusChanged` and `UserDeleted` (schemas in `backend/auth-users/contracts/events/`, copied to `backend/reports/contracts/events/consumed/`); an invalid message is dead-lettered. A late `MembershipChanged` or `UserStatusChanged` for a deleted user is dropped with one `INFO` line, and an applied `UserStatusChanged` writes one too. `reports.auth-users-events` has one consumer (`concurrency = "1"`), so `UserDeleted` keeps its order against them.
- `AccountDeletionService`: in one transaction, the user's open help requests are closed by the system, their accepted field tasks are cancelled and their requests go back to `Seen`, their requests and reports are anonymised, their `Pending` and `Confirmed` reports are stored as `Expired`, their name leaves both history tables, their membership copies are deleted and unpublished outbox rows lose `reporterUserId`. One `INFO` line gives the counts of each step. The user's membership copies are locked first, and every write of a member reads its copy locked, so a write that overlaps the deletion is anonymised with the rest or refused with `404`.
- `AccountStatusFilter` on the `api` chain: a deleted account gets `401` and a disabled one `403`, with Auth & Users' problem texts; the status, OpenAPI, Swagger and `/error` paths are not filtered.

### Changed
- The control room's list and read, the reports list and a field task's target answer `null` for the description and the location of an anonymised row; a member without triage who reads an anonymised request gets `404`.
- Each entry of a request's history gains `actorKind` (`Member`, `DeletedMember`, `System`). `ReportConfirmed` and `ReportUnconfirmed` carry an empty `reporterUserId` for an anonymised report; their schemas no longer say *not built yet*.
- `api-outline.md` §4 and §7.4.

### Notes
- D16 (an anonymised report stored as `Expired`) was agreed in Bruno de Abreu Lopes's review; a `Confirmed` one leaves the confirmed-report statistics. The overlap with #278 (D15) is still open for him.
- The comments in the applied migrations `V5` and `V11` that say removal *is not built* stay: Flyway checksums them.
- The account-wide statements of the deletion are the one exception to ADR-003's per-event filter, run only by the `UserDeleted` handler. The known limits (a deadlock with a concurrent team deletion, which the retry heals, and no index on the per-account columns) are in the spec's §10.

## [Unreleased] · 2026-12-20 · Mark a shuttle delayed or cancelled (US-38, #99, Tiago Teixeira)

**Why:** a shuttle that is late or will not come must be known to the team as such, with the time it was decided, before the participant can be told (US-39). Sprint C planning of 15 December 2026 puts US-37 and US-38 first. Spec: [`Docs/specs/US-38-shuttle-delayed-or-cancelled.md`](Docs/specs/US-38-shuttle-delayed-or-cancelled.md).

### Added
- Transports: `POST /api/v1/events/{eventId}/transport-options/{optionId}/delay` and `…/cancel`, for an EventAdmin or a member with `Transport.Edit`. A delay of 1 to 1440 minutes marks the shuttle `Delayed` and writes each departure's `expectedAt` as its scheduled time plus the delay; **`delayMinutes: 0` clears the delay and a cancellation**, so a shuttle cancelled by mistake comes back without a third operation. Delaying a cancelled shuttle is `409` until it is cleared; cancelling an already cancelled one is `200` and records only that it was decided again. The optional note is the team's and is never logged.
- Flyway `V4`: `status`, `delay_minutes`, `status_note`, `status_changed_at` and `status_changed_by` on `transport_option`, with the checks that only a delayed shuttle carries minutes, only a shuttle carries a status at all, and a status other than the default was decided by someone at a time. Every option stored before it reads as `Scheduled` without being touched.
- `status`, `delayMinutes`, `note` and `statusChangedAt` on `TransportOption` in the contract, and the `ShuttleStatus` and `ShuttleDelay` schemas.
- `Docs/specs/US-38-shuttle-delayed-or-cancelled.md`; three checks in `infra/tests/transports_smoke.py`.

### Changed
- The API outline (§5, a dated note), the domain model (`TransportOption`'s status), `local-delivery.md` and `openapi.yaml`.
- From the review of #304, by António Guerra and Bruno de Abreu Lopes:
  - **A `PATCH` of US-37 no longer wipes a delayed shuttle's expected times.** It deletes and reinserts the departures, which carry no `expectedAt`, so the shuttle read `Delayed` with every departure on time — and US-39 reads `expectedAt` instead of recomputing it. The stored delay is applied again under the same lock.
  - **A delay can no longer undo a cancellation committed while it was in flight.** The check ran on the read taken before the `event_copy` lock; it is now in the `UPDATE` itself, and no rows means the `409` the contract promises.
  - **The `200` of `/delay`, `/cancel` and the `PATCH` is the stored row**, read again after the write, not the object built before the lock.
  - **`{"delayMinutes": 0.5}` and `{"delayMinutes": "0"}` are `400`.** Jackson truncated the float and read the string, and a `0` clears a cancellation — so either one un-cancelled a shuttle with a `200`. The web mapper now refuses both coercion shapes for every integer in a body.
  - **Cancelling keeps the team's note** (`/cancel` carries no body to replace it), and the log leaves `delayMinutes` out on a clear or a cancel instead of writing the string `"null"`.

### Notes
- These two writes carry **no `version`** and leave the option's own version alone, unlike the `PATCH` of US-37: they state an intent about one field and the last one wins, with the record of who decided it and when. A bus route is neither delayed nor cancelled (`400`).
- Not in it: showing the change to the participant or the team (US-39, #100) and the backoffice buttons, which the web app builds (what they need is on #99). No notification exists in the product.
- Gates: `mvn -f backend/transports/pom.xml clean verify` green — 315 unit and 415 integration tests, JaCoCo and PIT above their thresholds (297 mutations, 96 % killed).

## [Unreleased] · 2026-12-20 · Add shuttles and temporary stops (US-37, #98, Tiago Teixeira)

**Why:** the event team must be able to enter the shuttles that take participants home, with their stops and departure times, before the participant can see them (US-39) and before a shuttle can be marked delayed (US-38). Sprint C planning of 15 December 2026 puts US-37 and US-38 before US-39 and US-42. Spec: [`Docs/specs/US-37-shuttles-and-stops.md`](Docs/specs/US-37-shuttles-and-stops.md).

### Added
- Transports: `POST /api/v1/events/{eventId}/transport-options` now accepts a **shuttle** (`mode: Shuttle`, a name, its stops and its departures) and no longer answers `501`; at most 20 shuttles per event, counted under the event's lock, as the bus routes are.
- `PATCH` and `DELETE /api/v1/events/{eventId}/transport-options/{optionId}`: the `PATCH` carries the option's **new editable state** and the `version` the caller read — what it leaves out is cleared, and another version is `409 This option changed meanwhile; read it again`. The `DELETE` takes the option and its departures and leaves the stops, which belong to Events. An option of another event, an unknown one and one already removed are the same `404`; a closed event is `409`; the access of US-41 D3 is unchanged (EventAdmin or `Transport.Edit`, `404` for anyone else).
- Flyway `V3`: `transport_stop_copy`, filled from **`PointOfInterestChanged`**, which Transports acknowledged and dropped until now. Only points of type `TransportStop` are kept, only a strictly newer version is applied, and a removal keeps the row with `deleted = true`. A stop a shuttle names that the copy does not hold, or holds as removed, is **`409`** and not `400`, because the copy can lag behind Events.
- A bus route may now carry stops too (US-41 D2 refused them for want of anything to check them against).
- `Docs/specs/US-37-shuttles-and-stops.md`; `backend/transports/contracts/events/consumed/point-of-interest.changed.schema.json`; four checks in `infra/tests/transports_smoke.py`.

### Changed
- The API outline (§5, a dated note), `local-delivery.md` and `openapi.yaml` (`TransportOptionUpdate`, `version` on `TransportOption`, the two new operations). **No operation answers `501` any more**: the `501` of the `POST` was to move to `transport-source-status`, but US-43 (#102) implemented that one on `main` meanwhile, so the response component is gone instead.
- From the review of #303, by António Guerra and Bruno de Abreu Lopes:
  - A `PATCH` now checks only the stops it **adds**. The body carries the option's whole state (D6), so a stop removed in Events after the option named it used to refuse every later `PATCH` of that option, with nothing the caller could send to get past it.
  - A stop copy **never moves to another event**, as a team copy does not (#214 D7): the upsert is guarded on `event_id` and the attempt is a warning, not a silent reassignment.
  - `"departures":[null]` is a `400 A departure is empty.` and no longer a `500`: the controller leaves a null element for the domain to refuse, since `@Valid` lets it through.
  - A departure's `scheduledAt` must fall between 2000 and 9999; an expanded ISO year such as `+300000-01-01T00:00:00Z` was a `500` from PostgreSQL, whose `timestamptz` ends at 294276 AD.
  - A stop's name is checked by **the producer's rule** (`trim()`, as Events uses), not `isBlank()`: a name of Unicode whitespace that Events stores and publishes was dead-lettered here, and every shuttle naming that stop was `409` for good.

### Notes
- **The transport stops placed before this change are not in the copy**: those messages were acknowledged and are gone from the broker. They come back when the point is moved or renamed in Events (`PATCH …/points-of-interest/{poiId}`, US-20), which republishes it with a newer version. No `down -v` is needed; Flyway's `V3` runs at start-up.
- **A venue map upload has the same gap** (D3a, found in review): Events copies the live points onto the new map version with new ids but announces only `VenueMapVersionPublished`, with no `PointOfInterestChanged` per copy, although US-19 D8 promises one. So a shuttle naming a stop of a newly uploaded map is `409` until that point is moved or renamed. The fix belongs in Events and is filed as a follow-up on #98.
- Not in it: the backoffice form (the web app's, and **#98 has no mockup**, raised on the issue), the participant's and the team's reading of the shuttles (US-39) and marking one delayed or cancelled (US-38).
- Gates: `mvn -f backend/transports/pom.xml clean verify` green — 297 unit and 359 integration tests, JaCoCo and PIT above their thresholds (263 mutations, 96 % killed).

## [Unreleased] · 2026-12-21 · Individual badge preferences (US-56, #114)

### Added
- Participants can start or pause earning and hide or show their private list in **Distintivos**. The authenticated preferences endpoints now read and save these choices. [Behaviour and checks](Docs/specs/US-56-badge-preferences.md).

### Changed
- Flyway V4 adds account preferences. The US-54 demo flag is retired. New credits require individual opt-in. Existing badges remain private and withdrawals still correct them during a pause.

## [Unreleased] · 2026-12-21 · Live event announcements (US-44, #103)

### Added
- EventAdmins and team members with `Announcements.Publish` can publish a timed notice in **Avisos**. Members see it on the open event page and can read all active notices with their publication times.
- Events serves the authenticated feed and publication endpoints. Flyway V3 adds announcement storage and V4 assigns a publication order independent of the database clock. [Spec and checks](Docs/specs/US-44-publish-an-announcement.md).

## [Unreleased] · 2026-12-21 · Secrets, Keycloak keys and role changes checked (#306, part of #283, António Guerra)

**Why:** three NFR checks had no test: the secret scan (NFR-18), the Keycloak key-fetch timeouts (NFR-11) and a role or permission change applying in ≤ 5 s (NFR-15). They are the identity and security part of #283, tracked in its sub-issue #306. Spec: [`Docs/specs/283-remaining-nfr-checks.md`](Docs/specs/283-remaining-nfr-checks.md).

### Added
- CI: a `Secrets` job runs gitleaks (the official image, pinned by digest, values redacted) over a PR's commits, a push's commits, or the whole history on a tag or a manual run (NFR-18, ADR-010 point 9). `.gitleaksignore` holds the three false positives of the history, by fingerprint, each with its reason.
- Every service (Auth & Users, Events, Reports, Transports, Badges and the gateway): `KeycloakKeys` fetches the Keycloak keys with a 2 s connect timeout, a 3 s response timeout and no retry (NFR-11, J1), where Spring Security waited 30 s for each. Boot's decoder and Spring Security's 5-minute cache of the keys are unchanged. `KeycloakKeysTest` checks it in each service against a local stand-in for Keycloak: a late answer, a `503`, a dropped connection and the cache.
- `infra/tests/permission_change_smoke.py`, a CI step: on an event of its own, five role and permission changes (a permission given and taken away, the member taken out of the team and put back, the member named EventAdmin), each seen by another service within 5 s (NFR-15). It signs up two users and deletes them at the end. Measured on the local stack: 0.1 to 0.6 s.

### Changed
- `non-functional-requirements.md` §7 (NFR-11, NFR-15, NFR-18) and §8 (a secret-scan row), `architecture.md` §9.1 and the guide's J1 row (the Keycloak keys: the JDK's one resend inside the 3 s, and the cached keys kept only for their 5 minutes), ADR-010 (gitleaks runs) and `local-delivery.md` (the new smoke and job).
- `infra/tests/events_smoke.py` counts the events and points of interest before and after its run, instead of expecting none, since the NFR-15 smoke creates an event of its own.

### Notes
- No migration and no realm change: `docker compose -f infra/compose.yaml up --build` is enough.
- Not in it: NFR-21, NFR-19, NFR-29, NFR-34 and the frontend `node --test` step, which stay on #283 for their owners. Open points for the owner are in the spec's §6 (the JDK's resend, expired keys while Keycloak is down, a fetch of the keys for every unknown key id).

## [Unreleased] · 2026-12-21 · Report history badge (US-54, #112)

### Added
- Badges consumes confirmed and withdrawn reports across events. Flyway V3 stores the latest decision per report and deduplicates messages. The private Report history badge moves up or down through six tiers and disappears at zero. [Spec and tests](Docs/specs/US-54-report-history-badge.md).
- Integration tests exercise the production RabbitMQ bindings, PostgreSQL transactions, ordering, delayed broker setup, manual replay and account isolation through the authenticated endpoint.

### Changed
- The *Distintivos* page refreshes while visible and explains which reports count. Earning defaults to off until US-56 adds individual preferences. Set `FAROL_BADGES_EARNING_ENABLED=true` only for synthetic test accounts.

## [Unreleased] · 2026-12-19 · Transport source down warning (US-43, #102, António Guerra)

**Why:** when the Porto Digital source is down, the event's team must know before the participants do and tell them another way (US-43). Transports already records every import run, so it answers from that. Spec: [`Docs/specs/US-43-transport-source-down-warning.md`](Docs/specs/US-43-transport-source-down-warning.md).

### Added
- Transports: `GET /api/v1/events/{eventId}/transport-source-status` no longer answers `501`. An EventAdmin or a member with `Transport.Edit` gets `available`, `lastValidImportAt` (absent before the first valid import) and `busRouteCount`; `available` is `true` only when the last run succeeded and ended no more than 5 minutes ago. A member without the permission gets `403`; a non-member, an unknown event and a suspended event get the same `404`. Nothing is stored and an answered read writes no log line; refusals go through `AccessAudit`.
- `SourceStatusService`, the domain record `SourceStatus`, `SourceImports.failedAfter` (served by the existing `source_import_latest` index) and `TransportEditAccess`, the access check now shared with adding a route (its behaviour is unchanged).
- Web app: in an event's four team views (*Sala de controlo*, *Equipa no terreno*, *Equipas e membros*, *Configuração*), an EventAdmin or a member with `Transport.Edit` sees "Fonte de transportes indisponível." with the time of the last valid import ("Avisem os participantes por outro meio.") when the event has at least one bus route; it polls every 30 s and goes after the next valid import. Nothing shows on a refusal. Checked in the browser on the local stack (details in the spec's §7).
- `SourceDownScenarioIT`: the D2 scenario end to end with WireMock (invalid body, `503`, timeout, circuit open, recovery), and `TransportSourceStatusIT`.
- A check in `infra/tests/transports_smoke.py`: the source status with Rita's token answers `404` for an event she is not a member of.
- `Docs/specs/US-43-transport-source-down-warning.md`.

### Changed
- `openapi.yaml`: `busRouteCount` is a required field of the status, and its descriptions state the rule; `NotYetImplementedException` is deleted, as no operation answers `501` any more (only a shuttle body does, until US-37).
- The API outline (§5, the status row) and `local-delivery.md` (the Transports API row, the Transports' checks line and the D2 row of §8).

### Notes
- No migration and no realm change, so no `down -v`: `docker compose -f infra/compose.yaml up --build` is enough.
- Not in it: why the source is down (the last run's reason stays in the logs and on the dashboard), and the participant's warning (US-42).

## [Unreleased] · 2026-12-19 · Help request not sent (US-25, #97)

### Changed
- The participant sees *Pedido não enviado* on an offline first attempt. If a reply is lost, the form keeps the warning even when the gateway refuses a retry. *Reenviar* keeps the same request ID for unchanged content unless Reports rejects an ID conflict (409). Only a valid confirmation opens *Os meus pedidos*.
- The help form shows first-aid pins and names from the loaded map on failure, or explains that no posts are marked. The zoom controls sit beside the map so they leave the pins visible. [Spec and tests](Docs/specs/US-25-help-request-not-sent.md).

## [Unreleased] · 2026-12-18 · Unconfirm a report (US-51, #109, Bruno de Abreu Lopes)

**Why:** a report confirmed by mistake, or found to be false, must stop being shown and rewarded (F13, `features.md` §6.2 item 4), and Badges needs the unconfirmations to lower the count (US-54, US-55). Spec: [`Docs/specs/US-51-unconfirm-a-report.md`](Docs/specs/US-51-unconfirm-a-report.md).

### Added
- Reports: `POST /api/v1/events/{eventId}/reports/{reportId}/unconfirm`, with the access of `confirm` (who reviews the report's type, and the EventAdmin). Only a confirmed report can be unconfirmed, also after its expiry (`409` otherwise); unconfirming it again is `200` and changes nothing, and an unconfirmed report cannot be confirmed again. No answer or log line names the reporter or the reviewer.
- `ReportUnconfirmed` (`report.unconfirmed`, `contracts/events/report.unconfirmed.schema.json`), published through the outbox with the same fields as `ReportConfirmed` and a newer version, without the map point. The outbox row drops the reporter once the message is sent. The messages wait in `badges.reports-events` until Badges reads them.
- Flyway `V11`: `actor_name` in `community_report_change`. Every decision on a report (confirm, reject, unconfirm) now records the member's name from the token, next to their `sub` and the time.
- `Docs/specs/US-51-unconfirm-a-report.md`; two checks in `infra/tests/reports_smoke.py`.

### Changed
- The API outline (§4: a dated note, the access of `unconfirm`, no reconfirmation; §7.4), the domain model (`Expired → Unconfirmed` proposed, no reconfirmation), the security and privacy assessment (§3, audit entries and Badges' copy; §6, M-7 amended for the names in the report decisions; §7, the queued `ReportUnconfirmed`), `local-delivery.md` and `openapi.yaml`.

### Not in it
- The map of confirmed reports and the expiry (US-49), Badges' count and tiers (US-54, US-55), a page that shows the record, and the button on the backoffice page *Reports*, which the web app builds (what it needs is on #109).

## [Unreleased] · 2026-12-18 · Edit name and password (US-04, #87, António Guerra)

**Why:** a user edits their name and password (US-04). Keycloak already has the pages, so the web app opens them and Auth & Users follows the name in the token, instead of the `PATCH /me` the API outline planned. The owner decided this on 18 December 2026 ([record](Docs/Meetings/2026-12-18-where-the-name-is-edited.md)). Spec: [`Docs/specs/US-04-edit-name-and-password.md`](Docs/specs/US-04-edit-name-and-password.md).

### Added
- The web app's *Editar perfil* and *Alterar palavra-passe* buttons, in the rail's foot and in the home page's account card. Each opens Keycloak's page as an application-initiated action (`UPDATE_PROFILE`, `UPDATE_PASSWORD`), and the user returns to where they were, with one line: *O teu nome foi atualizado.*, *A palavra-passe foi alterada.*, or an error. Cancelling shows nothing.
- Auth & Users: `V4__display_name_at.sql` (`display_name_at`, the issue time of the token the stored name came from) and `V5__display_name_at_default.sql` (its default, the insert time, so an Auth & Users from before US-04 can still create accounts on the new schema). `GET /me` follows the name in the token: a token issued after the stored name, with another name, changes `displayName`, adds 1 to the version and publishes `UserProfileChanged`; an older token, or one without `iat`, changes nothing. One `INFO` line, `Followed the name in the token (US-04)`, with the `userId` and the version and never the name.
- The Farol theme's Portuguese wording for Keycloak's profile page, password page and log-in-again page (five texts).
- `infra/tests/account_smoke.py` (15 checks, run in CI after `signup_smoke.py`) drives both pages over HTTP: a new name in the token and in `GET /me`, cancelling, a blank name, an accented name, a new password with the old one refused, a short or mismatched password, the *Terminar sessão nos outros dispositivos* box, and a crafted `kc_action=UPDATE_EMAIL`. `identity_smoke.py` gained three realm checks (`US-04 D3`).
- `Docs/Meetings/2026-12-18-where-the-name-is-edited.md`: the owner's decisions D1, D9 and D10.

### Changed
- `PATCH /me` is dropped from the API outline; `GET /me` and the story table say that the name follows the token. The event's description, spec #191 D5, the domain model (`displayNameAt`), the assessment (§8.4, the right of correction is built), ADR-006's Keycloak setup table, `Docs/README.md` and [`local-delivery.md`](Docs/Technical/local-delivery.md).
- `farol.css`: one rule keeps Keycloak's *Reiniciar o login* tooltip inside the card at 375 px, where it made the log-in-again page 496 px wide.

### Notes
- **No realm change, so no `down -v`.** `docker compose -f infra/compose.yaml up --build` is enough, and Flyway's `V4` and `V5` run at start-up. A builder whose local Keycloak database predates US-03 still needs the US-03 reset first; US-04 itself adds no realm change.
- Not in it: changing the e-mail (it is the username and cannot be verified without SMTP), and a Farol log or stored event for a password change (D10).

## [Unreleased] · 2026-12-17 · Confirm or reject a report (US-50, #108, Bruno de Abreu Lopes)

**Why:** only a report the responsible team confirms is shown and rewarded (F13), and Badges needs the confirmations before it can count them (US-54). Spec: [`Docs/specs/US-50-confirm-or-reject-report.md`](Docs/specs/US-50-confirm-or-reject-report.md).

### Added
- Reports: `POST /api/v1/events/{eventId}/reports/{reportId}/confirm` and `…/reject`, for who reviews the report's type and for the EventAdmin. Only a pending report that has not expired can be decided (`409` otherwise); of two reviewers at once the first decision is kept, and the same decision again is `200` and changes nothing. No answer or log line names the reporter or the reviewer.
- `ReportConfirmed` (`report.confirmed`, `contracts/events/report.confirmed.schema.json`), published through the outbox with the reporter's account, the type, the time and the report's version, without the map point; not for a reviewer's own report, which earns no badge credit. The outbox row drops the reporter once the message is sent. A rejection publishes nothing. The messages wait in `badges.reports-events` until Badges reads them.
- Flyway `V10`: the report's `version` and `community_report_change`, which records each decision (who, when, old and new status).
- `Docs/specs/US-50-confirm-or-reject-report.md`; four checks in `infra/tests/reports_smoke.py`.

### Changed
- The API outline (§4, a dated note), the security and privacy assessment (§3: audit entries, Badges' copy with the reviewer's `sub`; §7: the messages waiting in `badges.reports-events`, and Badges dropping one for an account already deleted), `local-delivery.md` and `openapi.yaml`.

### Not in it
- The confirmed reports on the map and the expiry (US-49), unconfirm (US-51), Badges' count (US-54), and the buttons on the backoffice page *Reports*, which the web app builds (what they need is on #108).

## [Unreleased] · 2026-12-18 · Report rate limit (US-48, #106, Bruno de Abreu Lopes)

**Why:** more than 5 reports in 10 minutes looks like spam or badge farming (`features.md` §7, *Why these numbers*), and a participant who reaches the limit must know when they can report again. Spec: [`Docs/specs/US-48-report-rate-limit.md`](Docs/specs/US-48-report-rate-limit.md).

### Added
- Reports enforces ADR-013 L-3 on `POST /api/v1/events/{eventId}/reports`: once the account has 5 saved reports in the event in the last 10 minutes, the next one is `429` with `Retry-After` and the message *Too many reports: you can report again in N seconds*, and nothing is saved. Only saved reports count (decision 3 of 15 December 2026): a retry with the same `clientRequestId` is still answered and uses nothing up. Two reports at once cannot both pass the limit (a lock per account and event).
- The settings `farol.reports.limit` (5) and `farol.reports.limit-window` (10 min).
- `Docs/specs/US-48-report-rate-limit.md`.

### Changed
- ADR-013 (a dated note under *Rate limits*), the API outline (§4, a dated note), the security and privacy assessment (T15 test) and `openapi.yaml` (`429` on `submitReport`).

### Not in it
- The message on the report page, which the web app builds (what it needs is on #106), and a Compose variable for the limit, added when a k6 profile of #282 needs one.

## [Unreleased] · 2026-12-17 · Sign up with the terms (US-03, #86, António Guerra)

**Why:** a new user creates an account and accepts the terms before joining events (US-03), and the assessment (§8.4, §8.6) asks for a record of which terms were accepted and when. Keycloak's own terms step records nothing, so a small Farol extension does. Spec: [`Docs/specs/US-03-sign-up.md`](Docs/specs/US-03-sign-up.md).

### Added
- **Sign-up** in Keycloak, in Portuguese: the web app's *Criar conta* button (and the link on Keycloak's login page) opens a form with the e-mail, the name, the password and the terms, and the user returns signed in, to `/join/<event id>` if they came from a join link. No account is created without the ticked box or with an e-mail already used.
- `infra/keycloak/extension/`: the Keycloak extension `farol-registration-terms`, built in a Maven stage of the Keycloak image and checked by `mvn verify` in CI. It refuses the form without the terms (and, with no version configured, every registration) and writes the user attributes `farol_terms_version` and `farol_terms_accepted_at`.
- `farol-realm.json`: sign-up on, the `farol registration` flow, the terms version `2026-12-16` set once, two access-token mappers for the attributes, and login events (`LOGIN`, `LOGIN_ERROR`) stored for 30 days with the e-mail and the IP address, as the terms say (Keycloak stores none by default). The terms text and its scrolling box are in the Farol theme. The terms give 1190409@isep.ipp.pt as the contact for personal data, and the Farol team forwards a question about an event's data to that event's organisation.
- Auth & Users: `V3__terms_acceptance.sql` (`terms_version`, `terms_accepted_at`, both nullable); `GET /me` stores the terms from the two claims when it creates the account, or at the first call that carries them, and never overwrites them. One `INFO` line, `Recorded the accepted terms (US-03)`, with no e-mail or name; a malformed claim is ignored with a `WARN` that never shows its value. The response of `GET /me` and the events do not change.
- `infra/tests/signup_smoke.py` (13 checks, run in CI after the Auth & Users smoke) drives the real form: the terms, their contact and version shown, no box, a short password, an e-mail already used, a sign-up with an accented name, a forged field ignored, and the account's terms stored.
- [ADR-006](Docs/Technical/adr/0006-identity-and-access.md): addendum of 17 December 2026, *proposed*, to be accepted in this PR's review.

### Changed
- `identity_smoke.py`: the check that sign-up is off is replaced by nine checks of the US-03 realm settings, two of them that only login events are stored, for 30 days.
- `infra/compose.yaml`: Keycloak's error events (failed sign-ups and logins) are logged at debug, so the container log holds no e-mail, name or IP address of a failed attempt (M-10).
- ADR-006 (Keycloak setup table), the security and privacy assessment (§8.4 record built, §8.6 item 2 for the terms), the domain model, the API outline (`GET /me`), NFR-19's status and [`local-delivery.md`](Docs/Technical/local-delivery.md).

### Notes
- **A stack whose `keycloak` database predates this change keeps sign-up off**, because Keycloak imports the realm only when it does not exist. Rebuild the Keycloak image and reset with `docker compose -f infra/compose.yaml down -v` (deletes all local data). The demo laptop needs it before the demo.

## [Unreleased] · 2026-12-15 · Report a problem on the map (US-47, #105, Bruno de Abreu Lopes)

**Why:** the first story of the community reports (F12), with the Sprint C planning meeting of 15 December 2026, whose record this pull request carries: the split of Sprint C, and the decisions the report stories needed.

### Added
- `Docs/Meetings/2026-12-15-sprint-c-planning.md`: the Sprint C split (decision 1) and decisions 2 to 7, agreed by the four members online. Applied here: decision 2 (expiry times), decision 3 (the US-48 limit in `features.md` §7) and decisions 6 and 7 (spec US-47). Decisions 4 (#278) and 5 (ADR-007, #251) are applied with their issues. Decision 3 is recorded with its sources: the number was confirmed on 24 October 2026 (#137) and is still marked *[PROPOSED]* only in issue #106, not in `features.md`.
- Reports: `POST /api/v1/events/{eventId}/reports` (`{ type, location, clientRequestId }`, saved as `Pending` with `expiresAt` from its type; a retry returns it, other content is `409`) and `GET /api/v1/events/{eventId}/reports?updatedSince=` (the reviewers' pending reports of the types they review, until they expire, the EventAdmin's of every type, each member's own; polled every 10 s by the backoffice page). No answer or log line names the reporter (decision 6). Flyway `V9` (`community_report`, `event_copy`).
- Reports keeps each event's status from `EventChanged` (`consumed/event.changed.schema.json`): only a published event takes reports (`422` otherwise).
- `Docs/specs/US-47-report-a-problem.md`; three checks in `infra/tests/reports_smoke.py`.

### Changed
- `features.md`: §6.1 and §8.4, the expiry times are decided (decision 2) and no longer block US-47; §7, the US-48 limit is per account and event, counting saved reports only (decision 3). `Docs/README.md`: the record in *Meetings*. The security and privacy assessment (AC-3 and finding 15): no one is shown the reporter, EventAdmins included, which replaces its proposal (decision 6). The API outline (§4, a dated note), `local-delivery.md` (one `down -v` for a stack kept from before) and `openapi.yaml`.

### Fixed
- The gateway's `CorrelationIdTest` failed when `RouteTableTest` ran before it, because Spring Boot keeps the first console log format of the JVM. Both now use the JSON format, so the order of the classes no longer matters. Test only.

### Not in it
- The limit (US-48), confirm and reject (US-50), unconfirm (US-51), expiry and the confirmed reports on the map (US-49); the participant's *Report a problem* action and the backoffice *Reports* page, which the web app builds (what they need is on #105).

## [Unreleased] · 2026-12-15 · Sprint B decks follow the professor's T/PL split (#290, Tiago Teixeira)

**Why:** the professor's message of 15 December 2026 sets out what each class covers ([record](Docs/Meetings/2026-12-15-sprint-2-presentation-format.md)). The split of 14 December had the two parts the other way round, and neither deck recapped the vision or had a demo.

### Changed
- `Docs/Presentation/Farol_Sprint_B_TTP_Presentation.pptx`: 11 slides. Cover, product vision (new), functional demo (new), Sprint B (burndown, how we worked, retrospective; source slides 2–4 and 13), Sprint C (backlog, scope, actions from the retrospective; source slides 14–16 and 21).
- `Docs/Presentation/Farol_Sprint_B_PL_Presentation.pptx`: 15 slides. Cover, one Sprint B story per member with its validation and Definition of Done (source slides 2 and 5–12), one Sprint C story per member with its acceptance criteria and Definition of Ready (source slides 14 and 17–20).
- Slide numbers, the topic lists of the dividers and the speaker notes of the cover and the dividers updated. The other slides and their notes are copied unchanged. `Farol_Sprint_B_Presentation.pptx` is unchanged.
- `Docs/README.md`: links in the T/TP, PL order, with the record.

### Added
- `Docs/Meetings/2026-12-15-sprint-2-presentation-format.md`: the format and its open points.
- T/TP slide 3 lists the scenes of the demo video and shows a still image of it. The video (113 MB) is over GitHub's 100 MB limit and is not in the repository.

## [Unreleased] · 2026-12-14 · Sprint B deck split into PL and T/TP (#290, Tiago Teixeira)

**Why:** Sprint B is presented in both classes, so one deck per class, as for Sprint A (#173). The cut follows the two parts the deck already had and is **a proposal for the team to confirm**.

### Added
- `Docs/Presentation/Farol_Sprint_B_PL_Presentation.pptx`: 14 slides, source slides 1–13 and 21 (cover, burndown, how we worked, one technical story per member with its Definition of Done, retrospective and its actions).
- `Docs/Presentation/Farol_Sprint_B_TTP_Presentation.pptx`: 8 slides, source slides 1 and 14–20 (cover, Sprint C backlog, sprint scope, one Sprint C story per member with its acceptance criteria and Definition of Ready).
- Links in `Docs/README.md`.

### Not changed
- `Farol_Sprint_B_Presentation.pptx` stays as it was. Slides and speaker notes are copied unchanged, except for the slide numbers, the topic lists of the two dividers (the retrospective's actions moved from the Sprint C part to the Sprint B part) and the speaker notes of the cover and the dividers.

## [Unreleased] · 2026-12-06 · Sprint B presentation (#288, Bruno de Abreu Lopes)

**Why:** the Sprint Work deliverable of Sprint B needs one deck with the burndown, how the team worked, one technical story per member with its Definition of Done, the retrospective, the Sprint C backlog and one Sprint C story per member with its acceptance criteria and Definition of Ready.

### Added
- `Docs/Presentation/Farol_Sprint_B_Presentation.pptx`, 18 slides in the style of the Sprint A deck, speaker notes in Portuguese:
  - the burndown of the *Sprint B* milestone from the GitHub issues (58 issues, 54 closed on 6 December 2026, 23 added after 2 November) and the 58 pull requests merged;
  - how the team worked: issue, spec, test first, pull request, review, squash merge, and the quality gates of the specs;
  - one technical story per member, design and Definition of Done, with the numbers of its spec or evidence: US-32 (#79, PR #264), US-20 (#69, PR #286), the browser help requests (#268, PR #274) and US-41 (#85, PR #258). The automated-tests item of #268 is marked *partly*: the browser flow was checked by a dated rehearsal, not by a test;
  - the Sprint C milestone by area (40 issues, 35 stories and 5 tasks) and one Sprint C story per member: US-23 AC-2 (#251), US-37 (#98), US-25 (#97) and US-42 (#101). Their Definition of Ready is shown as it stands: #251 waits for the ADR-007 placement decision, #101 for US-39 (#100), and #97 and #98 only need their dependency box ticked;
  - the retrospective and its actions for Sprint C, **a draft written from the sprint's evidence for the team to confirm or change**.
- The slides of the other three members were drafted from their specs and pull requests, for each of them to review.
- Link in `Docs/README.md`.

## [Unreleased] · 2026-12-05 · Place points of interest (US-20, #69, Tiago Teixeira)

**Why:** the team places entrances, stages, WC, first aid and transport stops on the map it uploaded (US-19), so people find them (US-20). Spec: [`Docs/specs/US-20-points-of-interest.md`](Docs/specs/US-20-points-of-interest.md).

### Added
- `POST`, `PATCH` and `DELETE` on `/api/v1/events/{eventId}/map-versions/{version}/points-of-interest[/{poiId}]` (`Map.Edit`), the three operations of the Events contract that answered `501`: an EventAdmin or a member of a team with `Map.Edit` places a point of a type, a name and a normalised position, moves it, renames it and removes it. Only the event's **current** map version takes writes — an older one, a point of another event or version, and one already removed are all the same `404` as an unknown event — and a suspended or closed event is `409`. A removal is a **soft delete** one version later, so the point leaves the map while its row stays.
- The **first `PointOfInterestChanged` the product publishes**, through the outbox in the business transaction, with the whole point and its version: `poiId`, `mapVersion`, `type`, `name`, `position`, `deleted` and `version`. Transports needs it before a shuttle can name its stops (US-37, US-39) and is the one queue bound to it; the binding already existed, so no topology changed. Its schema is `backend/events/contracts/events/point-of-interest.changed.schema.json`.
- `PointOfInterest` in the domain with the bounds of the name and the coordinates and the *at least one field* rule of the `PATCH`; `PointService` with the three use cases; `currentVersionOf`, `findLivePoint`, `addPoint` and `replacePoint` on the `VenueMaps` port. No migration: `V1__events.sql` already held every column and check.
- `PointOfInterestTest` (43 cases), `PointServiceTest` (18), `PointsOfInterestIT` over HTTP with the edge-case matrix of the spec §5, and in `JdbcVenueMapsIT` the new port methods, both races between two point writes and the two cases of the lock of D9, each holding two transactions open at once; the `PointOfInterestChanged` through the real broker in `EventContractIT`, and four smoke checks through the gateway.
- Each write is logged at `INFO` with the correlation id, the pseudonymous `userId`, the event, the version, the point and the action — and **never the point's name**, which a member writes freely and may well be a person or a business (M-10).

### Fixed
- **The `PATCH` and the `DELETE` answered `500` in every case.** `JdbcVenueMaps.replacePoint` set `deleted_at` through a `CASE WHEN :deleted THEN :at ELSE NULL END`; inside a `CASE` Postgres cannot infer a parameter's type from the column it assigns, so the instant was sent as `text` and the `UPDATE` failed on every move, rename and removal. The statement now assigns `deleted_at` directly and the decision is made in Java. Found by the integration tests this story's own spec asked for, which the earlier commits of the branch had not written; the unit tests could not see it, because the in-memory port has no SQL.
- `ContractIT` still listed the three operations as answering `501`, which the spec's own list of known traps names first.
- **A point write racing a map upload was lost from the current map** (found in the review of #286, spec D9). The read of the current version took no lock, while an upload locks the event row and copies the live points of the version before the new one. A write that started while an upload was still open therefore saw the old version as current and committed on it: a placed point stayed on the frozen version, a move was lost and a removed point came back on the new version — with a success answered to the member either way. The read now holds the event row `FOR KEY SHARE`, the shared form of the lock the upload takes, so an upload and a point write of one event queue while two members editing different points still never wait for each other. Two `JdbcVenueMapsIT` cases hold two transactions open at once to pin both directions.

### Changed
- `contracts/openapi.yaml`: the three operations implemented, with the `409` of the `PATCH` and the `DELETE`; the point type codes are no longer *proposed* but confirmed by this story; the description no longer claims US-06 and US-20 answer `501`, and now says what is true after #287: one operation is left, `GET …/map-versions/{version}` of US-27. Dated note in the API outline §3 and the Events row of `local-delivery.md` §0.
- `EventReader` gained `withAny`, for the one operation the contract lets two permissions reach.
- The US-14 log tells this story's two `404`s apart: `NO_SUCH_MAP_VERSION` for a version that is not the current one and `NO_SUCH_POINT` for a point that is not live on it. The answer to the caller still hides which it was; before, a wrong version was not recorded at all and a missing point was recorded as *no such event*.

### Known limits
- *Open for the team* (`features.md` §4.2, spec D3): the contract gives `Transport.Edit` the `POST` of a `TransportStop` but not its `PATCH` or `DELETE`, so a member who may place a transport stop cannot rename or remove it. Built as the contract says; the question is on #69, and changing it needs a meeting record.
- Reading the map and its points back is US-21 (#70); an older version is US-27; filtering by type in the app is US-22 (#95).

## [Unreleased] · 2026-12-05 · Open the venue map: the spec and tests US-21 never got (US-21, #70, Tiago Teixeira)

**Why:** the participant opens the venue map with its points of interest (US-21). The behaviour was already on `main` — but it arrived under two other issues, so the story had **no spec and not one test named `US-21 AC-n`**, which rule R5 of the specs README and the story-level Definition of Done both require. Spec: [`Docs/specs/US-21-open-the-venue-map.md`](Docs/specs/US-21-open-the-venue-map.md).

### Added
- [`Docs/specs/US-21-open-the-venue-map.md`](Docs/specs/US-21-open-the-venue-map.md), recording what the implementation already decided and where it came from: `MapReader`, `GET …/map-versions/current` and `GET …/map-versions/{version}/image` landed in `bd82915` (#274, *"Connect participant help requests in the browser"*), and the page `frontend/src/operations/VenueMap.tsx` in #277.
- `ReadVenueMapIT` (19 cases) and `MapReaderTest` (18): the current version with every point's type, name and position; an empty point list against a missing map; a removed point left off the map; a second upload answering the new version with copies of the live points; the status rule — a `RegularUser` of a draft or suspended event gets the same `404` as a stranger, an EventAdmin reads it in every status, and a **closed** event's map stays readable; the five refusals that must be indistinguishable; another event's version number on this event's image; a version whose file is gone from the volume answering `404` and not `500`; `image/png` with `nosniff` and `no-store`, and `no-store` on the metadata too; and that neither a point's name nor the image's file name reaches the log.
- `InMemoryPorts.current`, `imageName` and `find` are implemented instead of throwing `UnsupportedOperationException` — the three reads `MapReader` is built on had never been faked, which is the clearest sign it had no unit test.

### Known limits, raised on the issue and not decided here
- **The implementation crossed the line decision 13 of 15 November 2026 draws** (Events backend to one owner, the pages to the web app's). It did no harm and delivered value early; it did cost the story its spec and its tests until now.
- **`VenueMap.tsx` already filters the points by type, which is US-22 (#95), a Sprint C story.** US-22's value is delivered, so that issue should be closed against this page or kept open only for what it asks beyond the filter.
- **The phone spike of [ADR-007](Docs/Technical/adr/0007-venue-map-representation.md) decision 4** was to run *before* US-21 and US-22 were implemented. Both now are; the spike has not run and has no owner. Nothing is blocked, because the demo runs on the laptop (decision 10 of 15 November 2026), but ADR-007's own condition is unmet.

### Not changed
No production code. `GET …/map-versions/{version}` for an older version is still US-27's `501`.

## [Unreleased] · 2026-12-03 · Measurable NFRs and their tests (#176)

**Why:** the Sprint A review (#175) asked that every NFR can be measured with the planned tools and has a sprint and a test.

### Added

- [NFRs §7](Docs/Product/non-functional-requirements.md#7-sprint-and-test-per-nfr-3-december-2026-176): a sprint, a test, evidence or issue, and a status for each of the 34 NFRs; the missing tests are grouped in #281 (Playwright), #282 (k6 and the help-request SLIs), #283 (remaining checks) and #284 (usability and accessibility), all in Sprint C. The rule that puts an NFR in Sprint B only when its test or evidence is already in the repository is *proposed, to be confirmed by the team*.
- [NFRs §8](Docs/Product/non-functional-requirements.md#8-test-strategy-3-december-2026-176): a short test strategy; Playwright is proposed as the end-to-end and UI tool, to be confirmed by the team. Linked from `architecture.md` §10.

### Changed

- NFR-13 defines RTO (from the decision to the passing smoke checks) and RPO (the state of the last dump); still not measured, #271 has no evidence committed.
- *Proposed, to be confirmed in the Sprint B review:* NFR-03 holds for one request every 30 s, measured with the real model in a one-hour cohort with at least 20 eligible requests; NFR-12 is measured per demo or k6 run with at least 200 creates, because metrics are kept 1 day. Dated notes in ADR-005, the observability plan and `local-delivery.md`.

## [Unreleased] · 2026-12-03 · Sprint B decisions recorded from reviews (#279)

**Why:** after the record of 24 November 2026, no Sprint B meeting was recorded. Several reviewers asked for a line in the next meeting record (US-29 D2 and D7, US-30 D2, US-31 D7, US-32 D3, US-33 D1 and D6), and the Sprint B presentation needs the decisions with their dates.

### Added
- Six records in `Docs/Meetings/`, reconstructed on 3 December 2026 from the comments of the issues and pull requests they cite. They are not minutes: each decision was agreed in a review comment, and each row gives the date of that agreement. Five records group those decisions by the week of a meeting whose date and kind Bruno de Abreu Lopes gave from memory (the stand-ups of [15](Docs/Meetings/2026-11-15-stand-up.md), [22](Docs/Meetings/2026-11-22-stand-up.md) and [29 November](Docs/Meetings/2026-11-29-stand-up.md), the planning of [19](Docs/Meetings/2026-11-19-planning.md) and [26 November](Docs/Meetings/2026-11-26-planning.md)); the sixth is the [decisions in reviews of 2 December 2026 with the open points for the Sprint B review](Docs/Meetings/2026-12-02-review-decisions-and-open-points.md).
- Index of the meeting records in `Docs/README.md`.

### Changed
- These items, which older entries of this changelog mark *proposed for the team's review*, are now recorded as agreed in review, with the date of the agreement: US-35 D6 (21 November 2026); #234 D1 (22 November 2026); US-30 D2 (25 November 2026); US-29 D2 and D7 (26 November 2026); US-31 D7 (30 November 2026); US-33 D1 and D6 (2 December 2026). None of them was agreed at a meeting. The old entries are not rewritten.
- The agreement to the ADR-006 addendum that PR #211 reports as given *outside this thread* is recorded with the date of that comment: on or before 16 November 2026.

### Not decided
- Thirty points are left for the Sprint B review. They include decision C4, which still changes decision 6 of 15 November 2026 and is still *proposed* in ADR-004 and `architecture.md`; US-32 D1 and D3; #278; the US-34 D2 tie-break; and the US-12 join code. The Sprint A retrospective actions still have no source.

## [Unreleased] · 2026-12-02 · Integrated web app (#276)

**Why:** the Sprint B showcase needs participants, operators and field teams to complete their workflows in the Farol interface.

### Added

- Authenticated event invitations, venue map and individual request details, platform administration, event setup,
  team and membership management, control room, field assignments, badges and a system status screen.
- The original dark Farol interface opens at `/` and uses the authenticated API and the map uploaded for each event. The Keycloak sign-in page uses the Farol header and colours, with Portuguese labels.
- Field team members can mark requests they accepted as resolved (US-33, #265).
- Automated tests cover sign-in returns, invitations, event views and retries while service data catches up.
- The [browser API coverage inventory](Docs/Technical/evidence/276-browser-api.md) lists the available operations.

### Fixed

- Sign-in preserves the invitation query so the code reaches the invitation page.
- Internal links keep the current session when switching pages, and browser Back and Forward restore the selected page and event view.

## [Unreleased] · 2026-12-02 · Privacy review before real data (#147, António Guerra)

**Why:** decision 5 of ADR-005 keeps the AI on synthetic data until the security and privacy assessment reviews the data flow, and the tracker #147 asks for that review before real incident data and for phones over HTTPS before demos on real phones. Nobody had written it.

### Added
- Security and privacy assessment §8.6: real data is **not cleared**, and Farol stays on test accounts and synthetic data for the course. It records what was checked in the code (the AI gets only the description and runs on the laptop; the triage message carries only `requestId`) and what must be true before real data: a DPIA with the rest of §12, the consent records (US-03, US-12), the redaction of M-4, the retention clean-up jobs, and §8.5 if a hosted AI is resumed. Phones over HTTPS are not needed while the demo runs only on the laptop.

### Changed
- Dated notes in ADR-005 and the AI provider plan link to §8.6. The status of ADR-005 is not changed.

## [Unreleased] · 2026-11-30 · Mark a request resolved (US-33, #80, Bruno de Abreu Lopes)

**Why:** once a member is on the way (US-32), they must say when the help is given, so the control room and the participant know it is over (US-33). Spec: [`Docs/specs/US-33-resolve-field-task.md`](Docs/specs/US-33-resolve-field-task.md).

### Added
- `POST /api/v1/events/{eventId}/field-tasks/{taskId}/resolve` (`HelpRequests.Respond`, a task of one of the caller's own responding teams, accepted by the caller): the task becomes `Resolved` and its help request goes `OnTheWay` → `Resolved`, recorded as the member's `status` history entry; the control room's and the participant's next poll show it, and the task leaves the team's list. `409` when the task is not accepted yet, was accepted by another member, or was cancelled; a retry of one's own resolve answers `200` and writes nothing. A resolve racing a close or the team's deletion comes out in one order, under the request's lock.
- `ResolveFieldTaskIT`, and two smoke checks of the resolve through the gateway.
- Review of PR #265: once the control room closes the request, a retry of the resolve is `409` *The task is no longer open* instead of `200` with the request's description and map point (spec D2).

### Changed
- `contracts/openapi.yaml`: `resolveFieldTask` implemented, with its `400`. Dated note in the API outline §4.1; the write column of the help request in the security and privacy assessment names the resolve.
- *Proposed, for the owner's review* (spec D1, D6): another member's task is `409`, not `403`; a member who left the team can no longer resolve the task they accepted (`404`, or `403` when no responding team is left), and the control room closes the request instead.

## [Unreleased] · 2026-11-30 · Accept a request (US-32, #79, Bruno de Abreu Lopes)

**Why:** once a request reaches a field team's phones (US-31), one member must take it, so the control room and the participant know someone is on the way (US-32). Spec: [`Docs/specs/US-32-accept-field-task.md`](Docs/specs/US-32-accept-field-task.md).

### Added
- `POST /api/v1/events/{eventId}/field-tasks/{taskId}/accept` (`HelpRequests.Respond`, a task of one of the caller's own responding teams): the `Open` task becomes `Accepted` by the caller and its help request `OnTheWay`, recorded as the member's `status` history entry; the control room's and the participant's next poll show it. `409` when another member already accepted it, which the team's list shows, or when the task is no longer `Open`; a retry of one's own acceptance answers `200` and writes nothing. Two members accepting at once: one wins, under the request's lock.
- `AcceptFieldTaskIT`, `FieldTaskTest`, and two smoke checks of the accept through the gateway.

### Changed
- `contracts/openapi.yaml`: `acceptFieldTask` implemented, with its `400`; `FieldTask.acceptedBy` described. Dated note in the API outline §4.1; the write column of the help request in the security and privacy assessment names the accept.
- *Proposed, for the owner's review* (spec D1, D3): another team's task is `404`, not `403`, and an EventAdmin outside the task's team cannot accept it; the control room sees who accepted in the request's history, with no `acceptedBy` in its list. *Proposed, for the team's review* (D3): a request routed without an acknowledge goes from `Submitted` straight to `OnTheWay`, which decision 6 of 15 November 2026 does not list (it records `Seen → OnTheWay`).

## [Unreleased] · 2026-11-29 · Help requests on the map (US-27, #74, Bruno de Abreu Lopes)

**Why:** the control room must see where each help request is (US-27). Spec: [`Docs/specs/US-27-help-requests-on-map.md`](Docs/specs/US-27-help-requests-on-map.md).

### Added
- Acceptance tests that the control room's live list (`GET /api/v1/events/{eventId}/help-requests`, US-26) gives the venue map what it draws: each request's point with the map version it was placed on, its category and its priority (`null` until set). No new endpoint: the map polls the same list (spec D1).

### Changed
- The `status` filter of the live list is removed from `openapi.yaml` and the API outline: with `updatedSince`, a filtered poll would never send a request that left the status, so the map could not drop it; the page filters what it holds (spec D2). A `status` sent anyway is ignored.

### Known limits
- The map page is the web app's (what it needs is on #74). An older map version is read from the Events service (`GET …/map-versions/{version}`, US-21, #70).

## [Unreleased] · 2026-11-27 · Immediate access-token refusal after logout (US-02, #60)

- The gateway checks session activity in Keycloak for protected API calls. A token from an ended session gets `401`.
- Introspection failures record their type, identity-provider status when available, and the request correlation ID.
- Compose smoke coverage checks the same access token before and after RP-initiated logout. See the [US-02 spec](Docs/specs/US-02-logout.md) for realm setup.

## [Unreleased] · 2026-11-28 · Close the AI provider and evaluation work (#149, Bruno de Abreu Lopes)

**Why:** #149 AC-2 needs the independent label review applied. Tiago Teixeira reviewed all 217 labels in the review of PR #235 (22 November 2026) and asked for three changes. With routing done (#81, #76) and SC3/SC5 measured (#234), every acceptance criterion of #149 now has its evidence. Spec: [`Docs/specs/149-close-ai-evaluation.md`](Docs/specs/149-close-ai-evaluation.md).

### Changed
- Reviewed labels in the evaluation package: H007 minimum priority `Medium` → `High` (tag `plain` → `urgent`), H037 `Medium` → `Low`, and the development case T015 `High` → `Medium` (tag `urgent` → `plain`). `label-review/labels.md` and both keyword baselines were regenerated. On the holdout, the baseline still misses 26 urgent cases, now of 30, and has 1 ceiling failure instead of 2.
- The runs of 19 to 21 November keep their files. Their `--verify` now fails by design, because the cases files changed, and passes at `6bb71f7`.
- Dated notes in the evaluation README (new *Label review* log), the label-review guide, `responsible-ai.md`, ADR-005 *Acceptance evidence* (status unchanged), the local AI decisions and guide K2.

### Added
- `runs/2026-11-28-label-review/`: the committed predictions re-scored with the reviewed labels, without running the model again, plus a manifest with the figures before and after. The #224 test run is unchanged. The holdout runs (v4 once, v8 three times) now miss **3 of 30** urgent cases (H007, which both prompts rated `Medium`, plus H046 and H060), and every run still fails. `label_review.py --verify-rescore` recomputes every re-scored report. The scorer's `dataset_labels` now says the labels are reviewed by one teammate.

### Known limits
- v8 was tuned on T015's old label. A diagnostic run of v8 on the development split was stopped by the session for lack of memory after 29 of 48 cases and is not committed. In it, v8 rated T015 `Critical`, a ceiling failure under the reviewed floor, so v8 most likely no longer passes its development gate. No prompt was tuned again, and a complete development run is follow-up work.
- Not part of #149's acceptance criteria, and still open: the human review of the reasons, the one-hour SC3 cohort, a way to meet SC3 on the laptop, and the privacy review before any real data.

## [Unreleased] · 2026-11-28 · Field team sees routed requests (US-31, #78, Bruno de Abreu Lopes)

**Why:** a request routed to a team (US-29) must reach the phones of that team's members (US-31, ≤ 5 s). Spec: [`Docs/specs/US-31-field-team-tasks.md`](Docs/specs/US-31-field-team-tasks.md).

### Added
- `GET /api/v1/events/{eventId}/field-tasks` (`HelpRequests.Respond`): the `Open` and `Accepted` tasks of the caller's own responding teams, oldest dispatch first, each with its request's category (a member's, else the AI's), point on the map and description. Every answer is the whole list, so a task routed elsewhere, closed or of a deleted team, and the tasks of a team the member left, are gone from the next poll; no `updatedSince`. An EventAdmin in no responding team gets an empty list.
- `FieldTasksIT`, and two smoke checks of the list through the gateway.

### Changed
- `contracts/openapi.yaml`: `listFieldTasks` implemented, without `updatedSince` and `serverTime`; the task's target gains the `description`. The two other entries marked *planned US-31* are covered by it and not built (spec D5, decided by the story's owner): the help-requests list says the field team uses `listFieldTasks`, and its ignored `teamId` filter is removed. Dated note in the API outline §4.1.
- A team that loses `HelpRequests.Respond` (`TeamChanged`, not deleted) is now treated as deleted: its routed requests go back to the control room's queue and its live tasks are cancelled, since no phone would list them (spec D7, which changes US-29 D6). The routed team's access row of the security and privacy assessment (AC-3) now names the description and the live task.

## [Unreleased] · 2026-11-26 · Create an event, name its first EventAdmin, and list events (US-06 and US-07, #61 and #89, Tiago Teixeira)

**Why:** until this story no event could be created through the API at all, which is what every other Events and Auth & Users story has been noting as its one known limit since #192. US-07 comes with it because US-06 alone ships unusable: the FarolAdmin is not made a member of what they create, so the list is the only way they ever see it again. Specs: [`Docs/specs/US-06-create-event.md`](Docs/specs/US-06-create-event.md). The first story that spans **two services**, and the one that takes both of them to **zero `501`** for Sprint B except the map reads of US-20 (#69) and US-21 (#70).

### Added
- `POST /api/v1/events` (Events): the FarolAdmin creates an event as a **draft** — `name`, `organiserName`, `dates`, optional `description` — and gets it back with `201`. No join code and therefore no join link: only the publish of US-11 generates one.
- `GET /api/v1/events` (Events), **new in the contract**, from [API outline](Docs/Technical/api-outline.md) §3, which specified it while `openapi.yaml` never declared it because US-07 sat in Sprint C. It answers an `EventSummary` array with the five fields `features.md` §4.1 allows the role — name, dates, organisation, EventAdmins, status — newest first, and **nothing else**: no description, no join link, no team, no map, no participant.
- `GET /api/v1/accounts?email=` (Auth & Users): the account to name, found by an **exact** (case-insensitive) address. It answers the `userId` and the display name only, never the address back.
- `POST /api/v1/events/{eventId}/members` (Auth & Users): names a user **EventAdmin** of the event, the first one or an existing member promoted, and publishes the `MembershipChanged` that makes them visible to Events, Reports and Transports.
- A **local copy of the FarolAdmin role** in Events (`global_role_copy`, Flyway `V2`), because the role is never read from the token (ADR-006). The message already arrived — the binding `farol.auth-users → events.auth-users-events` with `global-role.changed` exists since #212 and `LocalCopyListener` acknowledged the type as *not handled yet* — so `GlobalRoleChanged` becomes its **second handled type**, applied by version exactly as the membership copy is.
- The new draft publishes the **first `EventChanged` any event ever gets**, in the same transaction, which is what lets the name call stop answering `404`.
- `CreateEventIT`, `ListEventsIT`, `JdbcGlobalRolesIT`, `AccountLookupIT` and `NameEventAdminIT`, the last of which drives the whole acceptance criterion: the event copy, the name call, and the named user then reading the event as theirs through `GET /me/memberships`. Both smokes gained the refusals of the four new operations.

### Changed
- **The FarolAdmin still gets no access to any event's data**, which is what `features.md` §4.1 — confirmed by the team on 15 November 2026 (#178) — and US-07 AC-2 require: opening an event, its teams or its map is the same `404` as for a stranger, and the two tests that assert it are untouched. Creating an event does **not** make the creator a member.
- An event with no EventAdmin yet is listed with an **empty** `eventAdmins` rather than hidden: the normal state between the create and the name call, and what US-08 (#90) exists to fix.
- Naming the same user EventAdmin again changes nothing, publishes nothing and still answers `201`, because the contract declares one success code and a retried call must not read as an error.
- A caller who is not the FarolAdmin gets `403` *Only the FarolAdmin may do this.* on all four operations, through an exception of its own in each service: the existing `403` speaks of a permission *in an event*, and there is no event to speak of here.
- The e-mail lookup is **audited with a SHA-256 hash of the address, never the address** (M-10), hit, miss or refusal, so an enumeration attempt is visible in the trail without the log pipeline of #148 holding anyone's e-mail.
- Auth & Users now serves **every** operation of its contract: its `ContractIT` says so instead of listing later stories.

### Fixed
- **Two name calls arriving together published two `MembershipChanged` carrying one version.** `lockForUpdate` cannot serialise what has no row to lock yet, so the *first* EventAdmin of an event escaped the version guard of decision 3 of 21 November 2026, and a consumer applying only a strictly newer version would have silently kept one of the two. The create path now goes through `insertIfAbsent`, so the key serialises them as it does for the join of US-12, and the loser answers the winner's row without writing or publishing anything.
- **A date range ending before it starts was a `500`.** The rule is cross-field, so the generated DTO cannot express it and `DateRange` refused it with an `IllegalArgumentException`; it is now the caller's `400`.

### Known limits
- **The e-mail lookup is not rate-limited.** It is FarolAdmin-only, exact and audited, but a `404` for a miss and a `200` for a hit still make it an existence oracle for one address at a time. Bounding how fast it can be asked is the gateway's (ADR-013, #202) and the gateway has no such filter today; the point is on #61.
- **US-08 (#90) and US-15 (#94) share `POST …/members`** with this story. What is served is naming an EventAdmin; the `422` that protects the *last* EventAdmin of an event belongs to US-15 and is deliberately not implemented here.
- The back-office pages are the web app's (decision 13); what they need is on #61 and #89.

## [Unreleased] · 2026-11-26 · The next buses home (US-41, #85, António Guerra)

**Why:** a participant leaving the venue wants to see the city buses on the routes that serve it, so that they don't walk home or drive (`features.md` US-41). The source gives live positions, not timetables (O6), so the story shows where the buses are now and how far they are from the venue. Spec: [`Docs/specs/US-41-see-next-buses-home.md`](Docs/specs/US-41-see-next-buses-home.md). Built on US-40 (#84).

### Added
- `POST /api/v1/events/{eventId}/transport-options` in Transports, for an external bus route: an EventAdmin or a member of a team with `Transport.Edit` adds the source's route number (trimmed, at most 20 characters) with an optional name. The same route twice and a 21st route get `409`, also for requests at the same time (Flyway `V2`, a unique index; the event's copy is locked); a closed event `409`; stops (US-37) and departures `400`; a shuttle `501` naming US-37. Each route added is logged with the correlation id.
- `GET /api/v1/events/{eventId}/bus-observations` in Transports: the buses in use on the event's routes, nearest first, each with its distance to the venue and the time of its position; the event's routes with how many of their buses are shown; the venue, to centre a map; `dataAsOf` and `stale` (no valid import in the last 5 min; the warning on the page is US-42). An EventAdmin reads a draft, published or closed event, a RegularUser a published or closed one.
- Anyone who is not a member, a removed member, an unknown event and a suspended event get the same `404` on both operations.
- The web app's first event page: each event of "Os meus eventos" the user may open links to `/events/{eventId}`, whose section *Autocarros perto do recinto* shows the buses on a street map centred on the venue (Leaflet 1.9.4, OpenStreetMap tiles with their attribution, one marker per bus labelled with its route) and in a list below it, nearest first, with the distance and the Lisbon time of each position; it polls every 10 s while visible and stops when the event is no longer there for the user. The participant's own location is not used.

### Changed
- `contracts/openapi.yaml`: the `POST` declares `409`, `501` and `Location`; the read adds `venue`, `routes` (`BusRouteSummary`), `fleetVehicleId` and `distanceMetres`. Optional fields are left out of the JSON, never `null`.
- `transports_smoke.py`: both operations now reach the access check (`404` for an event Rita is not a member of, no longer `501`); no event can be created through the gateway before US-06, so the full path is in the integration tests.
- The [security and privacy assessment](Docs/Technical/security-and-privacy-assessment.md) gets TB9 (the browser asks the OpenStreetMap tile server for the map tiles around the venue), `img-src` for that server in the proposed CSP and `Referrer-Policy: strict-origin-when-cross-origin` in action 11, so only the origin reaches it; [`assumptions-and-dependencies.md`](Docs/Deliverables/assumptions-and-dependencies.md) gets X7, the tile server; [`local-delivery.md`](Docs/Technical/local-delivery.md) describes both operations.

### Notes
- **The page is built in this story, by agreement with the web app's owner** (Tomás Oliveira, 26 November 2026), as an exception to decision 13 of 15 November 2026 and the specs README (*Workflow*).
- After the review of PR #258: the event's status is read again under the lock, the routes are ordered by a new `created_at` (in `V2`), a `404` before the page's first answer waits up to six polls, and a `429`/`503` gets a calmer message.
- Routes are added only through the API until a team form exists; a note proposes that US-37's form (#98) lists them too. Changing or removing a route is US-37.

## [Unreleased] · 2026-11-27 · Event access isolation and refusal audits (US-14, #64)

- Reports and Transports record authorization refusals via audit ports, with the event, account, time, refusal and request correlation ID. Unit tests verify audit decisions and integration tests cover cross-event reads and writes.
- The [US-14 spec](Docs/specs/US-14-event-data-isolation.md) records coverage across services, including Badges account isolation.

## [Unreleased] · 2026-11-26 · Join an event by QR code or link (US-12, #63, Tiago Teixeira)

**Why:** a participant's first contact with Farol is the QR code on a poster or the link a friend sends; until this story there was no way to become a member of an event at all (`features.md` US-12). Spec: [`Docs/specs/US-12-join-event.md`](Docs/specs/US-12-join-event.md). Built on US-18 (#67), whose `MembershipChanged` and audit port it reuses.

### Added
- `POST /api/v1/events/{eventId}/members/me`: the logged-in caller becomes a **RegularUser** of the event and gets the membership back — `201` the first time, `200` when they were already in it, with no body sent either way, so a second scan of the same QR code is safe.
- The event's name and status come back with the membership, read from this service's copy of `EventChanged` (#241), so the web app can go straight to the event's page.
- `JoinEventServiceTest`, `JoinEventIT`, the two-scans-at-once case in `JdbcEventMembershipsIT`, and `EventContractIT`/`LoggingIT` cases for the event and the log line of a join.

### Changed
- **Only a `Published` event can be joined** (AC-3). A draft, suspended or closed event, an event whose copy has not arrived yet and an unknown event all answer the **same `404`**: saying *not published yet* would tell an outsider that the event exists.
- An existing member **keeps their role**: an EventAdmin who opens their own event's link stays an EventAdmin, and nothing is published.
- The join publishes `MembershipChanged` with the joiner as the actor, which is what makes the new member visible to Events, Reports and Transports (US-14).
- One operation of the contract no longer answers `501` (two before): `openapi.yaml` and `local-delivery.md` §0 say what is served now.

### Known limits
- **The join code of US-11 is still checked by nobody.** The contract's join takes no body, so the event id alone is enough: anyone logged in who knows a published event's id can join it, and the secrecy of the link protects nothing. Making the code a credential needs it inside Auth & Users, and `EventChanged` deliberately does not carry it, so it is a **contract decision for the team** — recorded on #63 and in the spec (D1). US-11 keeps the code unguessable (160 bits) so the gap can be closed without touching Events.
- **US-06 (#61) is still open**, so no event is published through the API yet: the story is complete and tested on event copies seeded in the database or delivered by a real `EventChanged`.

## [Unreleased] · 2026-11-26 · Add and remove team members (US-18, #67, Tiago Teixeira)

**Why:** a team is only worth creating once the right people are in it — the permissions of US-16 and US-17 reach a person through their team (`features.md` US-18, API outline §2). Spec: [`Docs/specs/US-18-team-members.md`](Docs/specs/US-18-team-members.md). Built on US-01 (#59), whose local copies of the events and their teams this story reads.

### Added
- `PUT` and `DELETE` on `/api/v1/events/{eventId}/members/{userId}/teams/{teamId}`: the EventAdmin of the event puts one of its members in one of its teams, and takes them out again. Both answer `204`, both are **idempotent**, and the member may be a RegularUser or an EventAdmin.
- `GET /api/v1/events/{eventId}/members`: the event's members with their display name, role and teams, ordered by name, with the contract's optional `role` and `teamId` filters — the picker the back office adds members from.
- The first **`MembershipChanged`** the product publishes, through the outbox in the same transaction (ADR-004), with the new `membership.changed.schema.json`. It carries the **full state** of the membership — role, status, every team and the new version — because that is what Events, Reports and Transports upsert their copies from, and it is how a member gains or loses a team's permissions everywhere (AC-1, AC-3, AC-4).
- The record of who changed what and when: `team_assignment.assigned_by`/`assigned_at`, `event_membership.updated_by`/`updated_at`, and one log line per change and per refusal with the correlation id and pseudonymous ids only — never a display name.
- `EventMembershipTest`, `TeamMemberServiceTest`, `MemberQueryServiceTest`, `JdbcEventMembershipsIT` (with the two-at-once cases of the lock), `TeamMembersIT`, `MemberListIT` and an `EventContractIT` case through the real broker.

### Changed
- A user who is not a member of the event cannot be put in a team (AC-2), and neither can a team of another event, a team Events has deleted or an unknown team: all four are the **same `404`** as an unknown event. A member of the event who is not an EventAdmin gets `403`, and `openapi.yaml` now declares that `403` for the member list too.
- **A team Events deletes leaves its members' teams at once** (review of #255): a membership's teams — what `MembershipChanged` carries, what the member list and `GET /me/memberships` show, and what the `teamId` filter matches — are the assignments whose team is still live in the local copy, not every row ever written. Deleting a team therefore cannot make this service publish a team that no longer exists. The row the deletion leaves behind is cleared by a `DELETE` of that assignment, with no version change and nothing published.
- The membership's row is **locked before its version is raised**, so two assignments of one member queue instead of both writing the same version — which would make a consumer drop one of the two `MembershipChanged` as a replay.
- Three operations of the contract no longer answer `501` (five before): `openapi.yaml` and `local-delivery.md` §0 say what is served now.

### Known limits
- **US-06 (#61) and US-12 (#63) are still open**, so no membership is created through the API yet: the story is complete and tested on memberships seeded in the database, and the end-to-end demo waits for them and for the back-office screen (#67's front-end note).
- **US-15 (#64) still owns the role change** (`PATCH …/members/{userId}`), which stays at `501`: this story changes teams, never roles.

## [Unreleased] · 2026-11-26 · Login and event memberships (US-01, #59)

- The signed-in web app shows the caller’s event memberships, role and teams. Event name and status can appear once Auth & Users receives the event snapshot.
- Auth & Users reads versioned Events snapshots from RabbitMQ and dead-letters invalid messages with a reason. See [US-01 login and memberships](Docs/specs/US-01-login-and-memberships.md).

## [Unreleased] · 2026-11-25 · Upload the venue map (US-19, #68, Tiago Teixeira)

**Why:** the venue map is the shared spatial reference of the product — points of interest, help requests and reports are all placed on it — and it starts with an EventAdmin uploading an image or a PDF (`features.md` US-19, ADR-007). Spec: [`Docs/specs/US-19-venue-map-upload.md`](Docs/specs/US-19-venue-map-upload.md). Built on US-11 (#62).

### Added
- `POST /api/v1/events/{eventId}/map-versions`: an EventAdmin, or a member of a team with `Map.Edit`, uploads the map as `multipart/form-data` (part `file`) and it becomes the event's current version, answered as a `MapVersion` with its number, its time and its points.
- The upload hardening ADR-007 decision 2 and the [security assessment](Docs/Technical/security-and-privacy-assessment.md) (T9, finding 10, M-11) ask for: the type read from the **content** and never from the name or the `Content-Type` (PNG, JPEG or single-page PDF, **never SVG**); an image refused above **25 megapixels**, read from its header before it is decoded, which is the pixel limit the ADR left to this story; a PDF rendered by PDFBox 3 at 150 dpi, single page, not encrypted, inside a 20-second timeout; and **every upload re-encoded to a PNG** of at most 4096 px on its long side, so no EXIF, no PDF metadata and no active content survives.
- The new version **starts with a copy of the live points** of the one before it (API outline D5), with new ids and the uploader as their author; the version before it keeps its own.
- The first **`VenueMapVersionPublished`** the product publishes, through the outbox in the same transaction (ADR-004), with the new `venue-map-version.published.schema.json`. Reports needs it before a help request or a report can point at a map version (US-23, US-47).
- The record of who uploaded and when: `venue_map_version.uploaded_by`/`uploaded_at` and one `INFO` log line with the correlation id, the pseudonymous `userId`, the version, the source type and its size — never the file name or the file itself.
- The map files live on the new `events-maps` volume of the Events container (`FAROL_MAP_DIRECTORY`), with only their names in the database (API outline D6); the container's root file system stays read-only. The directory is created in the image and belongs to the service's user, which is the ownership Docker copies into a new volume — without it no upload could be written in the stack (review of #253), and `events_smoke.py` now probes that it is writable.
- `PngMapImagesTest`, `VolumeMapFilesTest`, `JdbcVenueMapsIT`, `UploadMapVersionIT` and an `EventContractIT` case through the real broker; `events_smoke.py` checks the `401`, the `404` and the missing file part of the new path.

### Changed
- A file that is not a map is `400` *The map must be a PNG, JPEG or single-page PDF.* and a file above 20 MB is `413` *The map file must be at most 20 MB.* (ADR-013 L-4) — the detail names the limit, and in both cases **the current map stays**.
- Versions are numbered per event and the event row is **locked for the transaction** before the next number is read, so two uploads of one event queue instead of racing (a unique violation could not be retried, as the review of #249 showed). Uploads of different events never wait for each other.
- A suspended or closed event takes no map (`409`, as its teams since US-16), a `RegularUser` member of a draft gets the same `404` as a non-member, and a member without `Map.Edit` gets `403`. The permission check of #192 D5 is now one `EventReader.with(Permission)`, instead of being copied into a third service.
- Seven operations of the contract still answer `501` (eight before): `openapi.yaml` and `local-delivery.md` §0 say what is served now, and the upload declares its `409` as the publish and the team operations do.
- A PDF is rendered with **subsampling on**, so an image carried inside a page is decoded at the size it is drawn at: the page box alone does not bound the memory of a render, and a one-page PDF could still be a decompression bomb (review of #253).
- The upload is **decoded before the transaction starts** (the write moved to `MapVersionStore`), so a render of up to 20 seconds no longer holds one of the service's five database connections; the permission and status check is made again under the event's lock, so an event suspended while the file renders takes no map.

### Known limits
- **US-06 (#61) is still open**, so no event can be created through the API: the upload is complete and tested on an event seeded in the database, and the end-to-end demo waits for US-06 and for the map component of the web app (ADR-007 decision 4, #44).
- **ADR-013 L-4 also asks the gateway to cap the upload at 20 MB** and the gateway has no `RequestSize` filter: the service refuses the file itself, so the limit holds, but the body still reaches it. The gateway is #202's, and the point is on #68.
## [Unreleased] · 2026-11-25 · Route a request to a team (US-29, #76, Bruno de Abreu Lopes)

**Why:** the control room sends each request to the team that deals with it (US-29), and #149 AC-3 asks that only an eligible team of the event can take it. Spec: [`Docs/specs/US-29-route-help-request.md`](Docs/specs/US-29-route-help-request.md).

### Added
- `POST /api/v1/events/{eventId}/help-requests/{requestId}/route` with `{ teamId }` (`HelpRequests.Triage`): sets `routedTeamId`, keeps the status, records a `routedTeamId` history entry with the member and their name, and dispatches an `Assist` field task, `Open`, to the team. Any responding team of the event can take it, the default team or not (routing by hand). An unknown team, another event's, a deleted one or one without `HelpRequests.Respond` get the same `422`; a request a member accepted, resolved or closed gets `409`.
- Routing again to another team while the task is still `Open` cancels it and dispatches a new one; the same team again writes nothing (proposed, for the team's review: spec D2).
- A deleted team (`TeamChanged`) sends the requests routed to it back to the control room's queue (`routedTeamId` null, `OnTheWay` back to `Seen`) and cancels their tasks, as US-16 and the domain model say. The route and the deletion lock the team's copy in the same order, so a route never leaves a task with a deleted team.
- Flyway `V7`: `field_task`, one live task per request.
- `RouteRequestIT`, and two smoke checks of the route through the gateway.

### Changed
- `contracts/openapi.yaml`: `routeHelpRequest` implemented, with its `409`; `routedTeamId` and the history describe the route. Dated note in the API outline §4.1. Closing a request (US-30) now cancels its live task too (proposed, for the team's review: spec D7); `closeHelpRequest` says so.

## [Unreleased] · 2026-11-24 · Close a request (US-30, #77, Bruno de Abreu Lopes)

**Why:** finished cases must leave the control room's active queue (US-30). Spec: [`Docs/specs/US-30-close-help-request.md`](Docs/specs/US-30-close-help-request.md).

### Added
- `POST /api/v1/events/{eventId}/help-requests/{requestId}/close` (`HelpRequests.Triage`): `Submitted`, `Seen`, `OnTheWay` or `Resolved` becomes `Closed`, recorded as a `status` history entry with the member's ID and name; `409` when it is already `Closed`. The request leaves the first load of the live list (US-26) and the participant reads it `Closed` (US-24).
- `CloseRequestIT`: the close over HTTP on the real database, two closes at the same time, and the security matrix of the endpoint. Two smoke checks through the gateway (`close` without a token → 401, for a non-member → 404).

### Changed
- A closed request is final for the control room: `PATCH …/help-requests/{requestId}`, `accept-suggestion` and `acknowledge` answer `409` (spec D2, proposed for the team's review). It takes no AI result either: the triage worker skips it, and a result that arrives after the close is not written nor counted, so a closed request is not sent to the live list again. `contracts/openapi.yaml`: `closeHelpRequest` implemented, `409` on the `PATCH`. Dated note in the API outline §4.1.

## [Unreleased] · 2026-11-24 · Publish an event (US-11, #62, Tiago Teixeira)

**Why:** an event is a draft nobody can find until its EventAdmin publishes it, and the join link and QR code of US-12 only exist once it is published (`features.md` US-11, domain model `EventStatus`). Spec: [`Docs/specs/US-11-publish-event.md`](Docs/specs/US-11-publish-event.md).

### Added
- `POST /api/v1/events/{eventId}/publish`: an EventAdmin turns a draft into a published event and gets the whole event with its `joinLink`, the same body `GET /events/{eventId}` answers. A participant who got `404` on the draft reads it right after.
- The join code the link and the QR code carry: 160 bits from `SecureRandom`, Base64 URL-safe without padding (27 characters, no percent-encoding), unique in the table, **never logged** and never carried in `EventChanged`. A collision (2⁻¹⁶⁰ per publish) rolls the transaction back and stores nothing, instead of being retried inside it, which Postgres does not allow.
- The **first `EventChanged` this service publishes**, through the outbox in the same transaction (ADR-004), from the new `EventEvents.changed` factory that replaces the payload helper `EventContractIT` had carried since #192. Auth & Users needs it before it can accept a join (US-12), and Reports, Transports and Badges read it too.
- The record of who published and when: `event.updated_by`/`updated_at`, the published event, and one `INFO` log line with the correlation id and the pseudonymous `userId` (no name, no e-mail, no join code), through a new `EventAudit` port.
- `JdbcEventsIT`, `PublishEventIT` and an `EventContractIT` case through the real broker; `events_smoke.py` checks the `401` and the `404` of the new path.

### Changed
- Only a draft publishes: every other status, a second publish of the same event included, is `409` *This event is not a draft.* — the join code is issued once, so no printed link or QR code is ever invalidated. A publish that lost a race with another one is `409` *This event is not a draft.* too, and a draft that moved to another version meanwhile is `409` *This event changed meanwhile; read it again.*: as every write of this service since decision 3 of 21 November 2026, the `UPDATE` carries the status and the version it read, so no event can get two join codes or publish two `EventChanged` with one version.
- A `RegularUser` member of a draft gets the same `404` as a non-member, not `403`: a draft is not visible to participants, and the role is only checked after that.
- The visibility check of #192 D5 (event exists → active membership → status the member may see, each refusal recorded for US-14) is now one `EventReader` shared by `EventQueryService`, `TeamService` and the new `EventService`, instead of a copy in each.
- No migration: `V1__events.sql` already held the join code, its unique index and `event_join_code_once_published`, written for this story.
- Eight operations of the contract still answer `501` (nine before): `openapi.yaml`, `event.changed.schema.json` and `local-delivery.md` §0 say what is served now.

### Known limits
- **US-06 (#61) is still open**, so no event can be created through the API: the publish is complete and tested on an event seeded in the database, and the end-to-end demo and the Compose smoke wait for US-06.
- **Open point left to US-12 (#63):** the join code is in the link and the QR code, but nothing checks it — Auth & Users joins a published event by its `eventId` alone (API outline §2). The code is unguessable so either reading stays open; the choice is on #63.

## [Unreleased] · 2026-11-24 · Propose the event's team for the AI category (US-34 AC-2, #81, Bruno de Abreu Lopes)

**Why:** the last acceptance criterion of US-34 (#81) and #149 AC-3: when the AI suggests a category, the control room sees the event's team that handles it as the default team; the AI never chooses the team (meeting of 15 November 2026, decision 1). Spec: [`Docs/specs/US-34-default-team.md`](Docs/specs/US-34-default-team.md).

### Added
- `defaultTeamId` in every control-room read and decision (`GET …/help-requests`, `GET …/help-requests/{requestId}`, `POST …/accept-suggestion`, `POST …/acknowledge`, `PATCH …/help-requests/{requestId}`): the only team of the event, not deleted, with `HelpRequests.Respond`, that handles the category a member set, else the suggested one. None or several give `null` and the operator routes by hand (the tie-break is an open product decision; spec D2 proposed for the team's review).
- Derived on each read from Reports' current copy of the teams (`TeamChanged`), not stored, so a team change after the suggestion shows on the next read; no call to Events and nothing read from the participant's text.
- Flyway `V6`: `team_copy.changed_at`. A poll of the live list after a team change answers every open request again, so the default team on screen follows the change.
- `DefaultTeamIT`: two events, no team, two teams, a team losing `Respond`, a new team and a deleted team after the suggestion, accept and change of the category, a description naming a team.

### Changed
- `contracts/openapi.yaml`: `defaultTeamId` described, and `acceptTriageSuggestion` no longer says it is planned. Dated notes in the API outline §4.1, ADR-005 and the local AI decisions (routing scenarios).

## [Unreleased] · 2026-11-23 · Follow my help request (US-24, #72, Bruno de Abreu Lopes)

**Why:** a participant who asked for help needs to know whether help is coming (US-24). Spec: [`Docs/specs/US-24-follow-help-request.md`](Docs/specs/US-24-follow-help-request.md).

### Added
- `GET /api/v1/events/{eventId}/help-requests?mine=true&updatedSince=`: any active member gets their own requests of the event in the participant view (description, status, time of the last change), `Closed` ones included; later polls return only what changed, with the same 5 s overlap as the control room's list. A member with `HelpRequests.Triage` asking `mine` also gets only their own. Recommended polling: every 3 s while the request screen is open, so a status change shows within 5 s.
- Acceptance tests for the participant view of one request (`GET …/help-requests/{requestId}`, already served since #194).

### Changed
- [`openapi.yaml`](backend/reports/contracts/openapi.yaml) of Reports: `mine` is implemented; the list answers the control-room shape without it and the participant shape with it. The participant view says what `updatedAt` means (any change, spec D3) and which page labels map to the statuses.
## [Unreleased] · 2026-11-24 · Ask for help on the map (US-23, #71, Bruno de Abreu Lopes)

**Why:** US-23 (#71): a participant asks for help with a short description and a point on the map, and cannot flood the control room (ADR-013 L-2). Spec: [`Docs/specs/US-23-ask-for-help.md`](Docs/specs/US-23-ask-for-help.md). The submission itself was built in #194; this adds the limit and the acceptance tests.

### Added
- L-2 in Reports: after 5 help requests of an account in 10 minutes, in any event, `POST …/help-requests` answers `429` `application/problem+json` with `Retry-After` (whole seconds until one more can be sent). Only saved requests count: a retry with the same `clientRequestId` is answered at the limit, and refused requests use nothing up. A lock per account keeps two submissions at once from both passing.
- Settings `farol.help-requests.limit` (5) and `farol.help-requests.limit-window` (10 min), as ADR-013 asks. `infra/compose.yaml` passes `FAROL_HELPREQUESTS_LIMIT` (default 5); a measurement run of the AI end to end (#234), which sends exactly 5 per account in 10 minutes, raises it.
- `AskForHelpIT`: the confirmation, the refused descriptions and points, who sees the location (control room and EventAdmin only), the 6th request, other events, another account, a retry at the limit, two submissions at once.

### Changed
- Decided on 24 November 2026 with the gateway's owner: L-2 moves from the gateway to Reports ([record](Docs/Meetings/2026-11-24-help-request-rate-limit.md)). Dated note in ADR-013; `openapi.yaml` (`429` of `submitHelpRequest`), the API outline §4 and the assessment's T15 follow it.

## [Unreleased] · 2026-11-22 · Import of the external transport source (US-40, #84, António Guerra)

**Why:** participants need the buses near the venue from the Porto Digital source, imported regularly and validated (assignment §6.5, ADR-008). Spec: [`Docs/specs/US-40-import-transport-source.md`](Docs/specs/US-40-import-transport-source.md). Built on #193.

### Added
- The import stores the buses within 2 km of the venue and each one's latest position; a valid import replaces the buses in use, and positions older than 5 minutes are left out.
- Validation: one broken bus (no id or a duplicate one, no provider, no position or one out of range or at 0,0, no route, no or a future observation time) rejects the whole import, recorded `Invalid` with the bus and the reason; the previous buses stay in use. So does an answer whose buses are all late, so the data in use shows its real age (decided by the owner on 22 November 2026).
- Retry (3 attempts, 1 s and 2 s apart) and circuit breaker (last 6 calls, opens at 50 % failed, 60 s) of J1 with Resilience4j 2.4.0's Spring Boot 4 starter, as architecture §9.1 agreed, set under `resilience4j.*` in `application.yaml`; a failure is retried only while the circuit lets calls through; while open, runs record `circuit open` and call nothing. The circuit breaker is in the health check and never makes Transports unhealthy.
- Metrics: `farol.transport.import{result}` (each result from 0), `farol.transport.data.age` (kept in memory, so a scrape never waits for the database and the age keeps growing while it is down), and Resilience4j's `transport-source` circuit breaker and retry.
- The CI smoke checks that the last import's buses are stored.

### Changed
- The query asks for up to 1000 buses (`limit=1000`); the real API sends 20 without it.
- `GET …/transport-source-status` answers `501` naming US-43, which will build it (US-40 D9).
- The *Transport data age* panel of #148 now has data: [`local-observability.md`](Docs/Technical/plans/local-observability.md) and the #148 entry below say so.

## [Unreleased] · 2026-11-21 · Transports service (#193, António Guerra)

**Why:** Transports was a skeleton; its Sprint B stories (US-40 #84, US-41 #85) need its own database, token validation, the copies it decides with, its contract and a first read of the bus source (ADR-008). Spec: [`Docs/specs/193-transports-service.md`](Docs/specs/193-transports-service.md).

### Added
- `backend/transports`: Flyway `V1` with TransportOption, TransportDeparture, BusVehicle, BusObservation, one `source_import` row per read of the source, and copies of memberships, event statuses and teams; Keycloak JWT validation (`401` Problem Details, a `sub` that is not a UUID refused), Problem Details, correlation id on requests, messages and import runs.
- Consumers of `transports.auth-users-events` and `transports.events-events` as the `transports` broker user: `MembershipChanged`, `EventChanged` and `TeamChanged` upserted by version and applied once per `messageId`; invalid messages to their dead-letter queue with the reason; `PointOfInterestChanged`, `UserStatusChanged` and `UserDeleted` acknowledged and logged until their stories. The schemas it reads are in `backend/transports/contracts/events/`.
- [`contracts/openapi.yaml`](backend/transports/contracts/openapi.yaml), contract-first with `openapi-generator`: the Sprint B operations of API outline §5 (bus observations, source status, adding a transport option), each answering `501` with its story (US-40, US-41).
- A scheduled job that reads the bus source every 30 s with the 2 km geo-query and the J1 timeouts and records `Succeeded` (with the number of buses), `Unavailable` or `Invalid`. Storing the buses, validation, freshness, retry and the circuit breaker stay in US-40.
- `wiremock` in `infra/compose.yaml` (`wiremock/wiremock:3.13.2`, pinned, unprivileged, admin API on `127.0.0.1:8090`) with the recorded Porto Digital stubs; Transports reads it through `TRANSPORT_SOURCE_URL`.
- Health and metrics on the private management port of #148 (`/actuator/health` and `/actuator/prometheus` without a token, never published), as for the other services; the calls to the bus source are measured (`http.client.requests`).
- [`infra/tests/transports_smoke.py`](infra/tests/transports_smoke.py) and its CI step: tokens through the gateway, `501` naming US-41, Flyway, a successful read through WireMock, both queues consumed.
- Quality gates of the [specs README](Docs/specs/README.md) adopted for `backend/transports`: JaCoCo 90 % lines and branches, generated code included; PIT 80 % on domain and application; Testcontainers with the Compose images.

### Changed
- No outbox, although the issue listed one: Transports publishes nothing (API outline §5, §7.4) and its broker user may write only dead letters (spec D2).
- `local-delivery.md` §0 and `infra/wiremock/README.md` describe Transports and WireMock in the stack; `Docs/README.md` lists the Transports spec.

## [Unreleased] · 2026-11-21 · A team's permissions (US-17, #66, Tiago Teixeira)

**Why:** US-16 (#65) gives an event its teams; until each team has permissions, no member can do anything beyond the participant features (`features.md` §4.2). This completes the *Teams* tag of the Events contract: every one of its five operations is now served. Spec, decisions and edge-case matrix: [`Docs/specs/US-17-team-permissions.md`](Docs/specs/US-17-team-permissions.md). **Stacked on #65 (PR #242).**

### Added
- `PUT /api/v1/events/{eventId}/teams/{teamId}/permissions` in Events: the EventAdmin of a `Draft` or `Published` event replaces the team's whole permission set from the fixed list of `features.md` §4.2. An empty array takes every permission away, which is how a permission is removed; the answer and `GET …/teams` show the new set at once.
- `Reports.Review` carries the report types the team reviews, and only it: another permission with report types, a repeated permission, a repeated or null report type, an unknown code and more than eight permissions are all `400`. A `Reports.Review` with no type is accepted and reviews nothing (`features.md` §4.2 chooses the types per team; API outline §4 gives `Reports.Review` *for its type*).
- The change is recorded with who made it and when: the team's `updated_by` and `updated_at`, one `TeamChanged` with the new set and a higher version, and one `INFO` log line with the correlation id, the pseudonymous `userId`, the team and the permissions — never a name or an e-mail (M-10).
- Domain: `Team.withPermissions`, `Team.permissionsOf` and `TeamPermission.reportTypesOf` keep the rules where the tests can see them, and a deleted team still grants nothing.

### Changed
- `backend/events/contracts/openapi.yaml`: the `PUT` declares `409` (a suspended or closed event does not change its teams, as every other team write) and says what the body refuses; US-17 is no longer listed among the stories still to come, and the report type codes are stored, published and **described as confirmed** — `ReportType` and `team.changed.schema.json` no longer call them a proposal, which the header of the contract already stated.
- **The permission write matches the version it read** (`… AND version = :version - 1`), as the three team writes of #65 now do: two `PUT`s that start from the same read cannot both store a version, so the second is `409` and publishes nothing. Without it both committed and published **two `TeamChanged` carrying one version**, and a consumer that applies only a strictly newer version kept the first — a permission taken away stayed in force in Reports' copy, which is AC-4 failing in the consumer. Found in the review of this PR on 22 November 2026.

### Notes
- **Several teams may handle the same help category, and several may review the same report type: this PR does not refuse it** (**confirmed on 21 November 2026**). *Which team is the default when two teams handle the same category* stays an open product decision (domain model), where it belongs: Reports picks the default team from `TeamChanged` and answers `defaultTeamId: null` when no team handles the category.
- **The seven report type codes are confirmed** (`QueueAtEntrance`, `CrowdedArea`, `WcProblem`, `NoWater`, `Hazard`, `TransportProblem`, `WrongInformation`) and written into [`features.md` §6.1](Docs/Product/features.md#61-what-can-be-reported), which had labels only; they were Events' proposal since #192 D6. `openapi.yaml` and `team.changed.schema.json` no longer call them a proposal, and the report stories (US-47 onwards) use the same list. Decided on 21 November 2026 and recorded in [the meeting record of 21 November 2026](Docs/Meetings/2026-11-21-report-type-codes-and-team-writes.md), agreed by the owner of the Reports stories, who consumes them.
- AC-3 (*the team becomes the default for the categories it handles*) is met in Events by storing and publishing the categories; the routing itself is US-29 (#76) in Reports.
- Sending the same set twice is recorded twice, each with a new version: every call is an EventAdmin's decision and AC-4 asks for it to be recorded (confirmed on 21 November 2026, over skipping a no-op).

## [Unreleased] · 2026-11-21 · Teams of an event (US-16, #65, Tiago Teixeira)

**Why:** #192 created the `team` and `team_permission` tables, the `TeamChanged` contract and the four team paths, but every one of them answered `501`. US-16 is the first story an EventAdmin needs before giving a team its permissions (US-17, #66, stacked on this branch) or putting members in it (US-18). Spec, decisions and edge-case matrix: [`Docs/specs/US-16-teams.md`](Docs/specs/US-16-teams.md).

### Added
- `GET`, `POST`, `PATCH` and `DELETE` on `/api/v1/events/{eventId}/teams[/{teamId}]` in Events: an EventAdmin creates a team (`201`, no members, no permissions, no categories), renames it and sets the help categories it handles, and deletes it (`204`, soft delete). A name repeated in the event, ignoring case and blanks, is `409`; the name of a deleted team is free again.
- Reading the list is open to an EventAdmin or a member of a team with `HelpRequests.Triage` or `Reports.Review` (API outline §3); a member without one gets `403`, and a non-member, a removed member, a member of another event and a team of another event get the same `404` as an unknown event, recorded with the user, the event and the time (US-14).
- `TeamChanged` through the outbox on every change, with the team's full state and a higher version, as `contracts/events/team.changed.schema.json` requires: the consumers only apply a copy whose version is strictly newer. A deleted team is published with `deleted: true` and the permissions it had, which is what lets Reports return its routed help requests to the control-room queue and cancel its field tasks (AC-3).
- Domain: `Team`, `TeamPermission`, `Permission` (the fixed list of `features.md` §4.2), `HelpCategory` and `ReportType`, with the name bounds of the `team_name` check, the handled categories as a set in a stable order, and a deleted team granting nothing.

### Changed
- **Every team write matches the version it read** (`… AND version = :version - 1`), so two requests that start from the same read cannot both store a version: the second is `409` (*This team changed meanwhile; read it again.*), or `404` if the team was deleted in between, and it publishes nothing. Without it, a rename and a delete arriving together both committed and published **two `TeamChanged` carrying one version**; a consumer that applies only a strictly newer version kept the first and dropped the second for good, so a lost `DELETE` left the team active in Reports' copy for ever and AC-3 failed in the consumer. Found in the review of this PR on 22 November 2026.
- `backend/events/contracts/openapi.yaml`: `DELETE …/teams/{teamId}` declares `409` (a suspended or closed event does not change its teams, spec D2), the `Conflict` response says so — now including a team another request changed between a read and a write — `TeamChange.handledCategories` documents that a repeated category is `400`, and the description no longer lists US-16 among the stories still to come.
- `EventContractIT` now builds `TeamChanged` with the service's own factory instead of its hand-written payload, which is what #192 asked of this story.

### Notes
- **No product document said whether a suspended or closed event may still have its teams changed.** This PR refuses it with `409`, reading US-09 (*cannot be used*) and US-10 (edits on *a draft or published event*); reading the teams is unchanged. **Confirmed on 21 November 2026** by the owner of the story; to be noted in the next meeting record.
- `uniqueItems: true` on `handledCategories` was tried and dropped: openapi-generator 7.27 then reads the array into a `Set` and deduplicates a repeated category silently instead of refusing it (spec D7).
- The CI smoke test is not extended: nothing can create an event until US-06 (#61), so no team can be created through the gateway yet.

## [Unreleased] · 2026-11-22 · Set priority and status, with history (US-28, #75, Bruno de Abreu Lopes)

**Why:** US-28 (#75): every change the control room makes to a request is recorded with who, when, the old and the new value (SC9, NFR-16), and the control room can read that history and mark a request as seen. Spec: [`Docs/specs/US-28-priority-status-history.md`](Docs/specs/US-28-priority-status-history.md).

### Added
- `POST /api/v1/events/{eventId}/help-requests/{requestId}/acknowledge` (`HelpRequests.Triage`): `Submitted → Seen` (decision 6 of 15 November 2026), recorded as a `status` history entry; `409` when the request is no longer `Submitted`.
- `GET /api/v1/events/{eventId}/help-requests/{requestId}/history` (`HelpRequests.Triage`): every recorded change, oldest first, with `actorUserId`, `actorName` and `changedAt`.
- Flyway `V5`: column `help_request_change.actor_name`, the token's `name` claim copied when the change is recorded (also for the `PATCH` and `accept-suggestion` of US-35).
- `ChangeHistoryIT`: both endpoints with the security matrix, two acknowledges at once, and the full history after an accept, a change and an acknowledge; `infra/tests/reports_smoke.py`: both endpoints through the gateway.

### Changed
- `contracts/openapi.yaml`: `acknowledgeHelpRequest` and `getHelpRequestHistory` are implemented; the history entry has `actorName`. The `PATCH` keeps the category and the priority only: the status changes through `acknowledge` and `close` (spec D1), which corrects *US-28 adds the status* written by US-35.
- The 409 of a triage or status conflict is one `RequestConflictException`. Decisions D5 (the copied name) and D6 (only member changes are history entries) are accepted with the approval of this PR (22 November 2026) and recorded in [`Docs/Meetings/2026-11-22-help-request-history-names.md`](Docs/Meetings/2026-11-22-help-request-history-names.md).
- After the review of #245: the [security and privacy assessment](Docs/Technical/security-and-privacy-assessment.md) says where Reports keeps the name (§3, M-7) and that account deletion does not remove it yet (§7, §12); `GET …/history` answers with its own view record; the contract no longer promises system entries and says a `409` on acknowledge is benign for a retry.

## [Unreleased] · 2026-11-21 · Badges service foundation (#201)

- Badges starts in Compose with its own PostgreSQL database, Flyway migrations, Keycloak JWT validation,
  health checks and the existing least-privilege RabbitMQ user.
- The OpenAPI contract defines the badge list and preference routes. The list reads the authenticated
  account's progress and returns an empty array for new accounts. Preference behavior follows in US-56.
- CI exercises the request through the gateway with a real Keycloak token.

## [Unreleased] · 2026-11-21 · Domain entity lifecycles (#198)

- Documented state transitions, triggers and story references for the account, membership, event, help request,
  community report and field task. Aligned the API outline and recorded status coverage for the mockups.
- Marked the lifecycle proposals and the membership contract and report reconfirmation decisions for team review.

## [Unreleased] · 2026-11-21 · API gateway security and rate limits (#190)

- The gateway validates Keycloak JWTs and keeps the existing routing and diagnostic endpoints. The web container
  and Vite development origins are allowed by default; Compose can override the origin list.
- The gateway limits API traffic to 120 requests per minute per account by default and returns a Problem Details
  response with `Retry-After` when the quota is exhausted.

## [Unreleased] · 2026-11-21 · Measure the AI triage end to end (#234, Bruno de Abreu Lopes)

**Why:** #149 AC-5 asks for SC3 and SC5 measured on the running system, not by direct model calls, and its AC-2 needs an independent label review. Spec: [`Docs/specs/234-ai-triage-end-to-end.md`](Docs/specs/234-ai-triage-end-to-end.md). Part of #149. Stacked on PR #233.

### Added
- `Docs/Research/architecture-investigation/evaluation/e2e_triage.py`: submits the 72 holdout texts through the gateway as participants, one every 30 s (an arrival profile proposed for the team's review), polls the control room's list as an operator every 2 s, and reads Reports' database once every deadline has passed; `--verify` and `--self-test`.
- `runs/2026-11-21-e2e/`: the manifest, with the profile and the pass rules committed before the first measured submission, plus per-request rows (no text), summaries and triage-status changes. **SC3 failed:** 61 of 66 non-abstention cases valid within 30 s (0.924 against 0.95). Stored suggestions took 14.0 s at p50, 18.3 s at p95 and 20.1 s at most. 4 model calls were cut at 20 s, and 1 request was refused while the circuit was open. The rest of the system added 0.3 s. **SC5 passed:** with the model stopped, 72 of 72 requests were shown in order and read `NotTriaged` within 4.1 s. How to read it (review of PR #235): this profile measures the serial path, with at most one model call in flight, so 0.924 is an optimistic bound, not a worst case. Under concurrent arrivals the runtime (OLLAMA_NUM_PARALLEL=1, OLLAMA_MAX_QUEUE=1, admission only with 23 s left) queues a second request behind a 14 s call or refuses it, turning latency misses into Unavailable ones: the gap to 0.95 is not three points, and 0.924 is not the number to close.
- `label_review.py` and `label-review/labels.md`: one line per case of the three case files (217), urgent and abstention cases first, without model output; `label-review/README.md` is the reviewer's guide (rubric, how to comment per line, the sentence that makes a review count).

### Changed
- Dated notes in `product-vision.md` (SC3, SC5), ADR-005 (status unchanged), `responsible-ai.md`, the local AI decisions (release gate step 7), the evaluation README, guide K2 and `Docs/README.md`.

## [Unreleased] · 2026-11-21 · Accept or change the AI suggestion (US-35, #82, Bruno de Abreu Lopes)

**Why:** US-35 (#82): the control room must stay in control of the AI triage: accept the suggestion as its own decision, or set its own values, which a later suggestion never overwrites (NFR-22). Spec: [`Docs/specs/US-35-accept-or-change-suggestion.md`](Docs/specs/US-35-accept-or-change-suggestion.md). Stacked on PR #232.

### Added
- `POST /api/v1/events/{eventId}/help-requests/{requestId}/accept-suggestion` (`HelpRequests.Triage`): the suggested category and priority become the request's values and the triage becomes `Accepted`; `409` when the triage is not `Suggested`.
- `PATCH /api/v1/events/{eventId}/help-requests/{requestId}` for the category and the priority (the operation planned for US-28; US-28 adds the status): the member's values make the triage `Changed`, from any triage state; the suggestion and the `NotTriaged` reason stay visible.
- Flyway `V3`: table `help_request_change`, one row per changed field with who, when, the old and the new value, in the fields of the planned history entry (`GET …/history`, US-28 #75). The member's write locks the request, so the triage worker's save waits and then writes nothing.
- Counter `farol.triage.decision{decision}` (`Accepted`, `Changed`): the first member decision on each stored suggestion.
- `TriageDecisionIT`: both endpoints with the security matrix, the history rows, two accepts at once, and the worker's save refused after a member's values; `infra/tests/reports_smoke.py`: both endpoints through the gateway (401 without a token, 404 for a non-member).

### Changed
- `contracts/openapi.yaml`: `setHelpRequestCategoryAndPriority` and `acceptTriageSuggestion` are implemented; the default team after an accept stays planned (#81 AC-2).
- Dated notes in the domain model (proposed transitions `Pending → Changed` and `Accepted → Changed`), the API outline §4.1, ADR-005 and `responsible-ai.md`. Decisions D2, D3 and D6 of the spec are proposed for the team's review.
- Spec US-35 D6 (review of PR #233): `farol.triage.decision` counts only decisions on a `Suggested` request, so it measures the AI suggestions, not manual triage; most requests of a burst never get a suggestion (US-36 capacity limit).

## [Unreleased] · 2026-11-21 · Requests without AI (US-36, #83, Bruno de Abreu Lopes)

**Why:** US-36 (#83, scenario D1): help requests must keep reaching the control room when the AI is down, slow or wrong, the back office must know when triage is unavailable, and each fallback must be logged and counted. Part of #149 (AC-5, SC5). Spec: [`Docs/specs/US-36-requests-without-ai.md`](Docs/specs/US-36-requests-without-ai.md). Stacked on PR #230.

### Added
- Circuit breaker in front of the AI with Resilience4j 2.4 (`resilience4j-spring-boot4`), instance `ai-provider`, with the J1 values of `architecture.md` §9.1 (last 10 calls, at least 4, 50 % failed or slow over 16 s, open 30 s, one probe). Timeouts, provider errors and invalid outputs count as failures; while it is open a request is `Unavailable` without a call.
- `GET /api/v1/events/{eventId}/triage-status` (`HelpRequests.Triage`; 403 without it, 404 outside the event): `available` only when an AI is configured and the circuit is closed, otherwise the reason (`Unavailable` or the last failure). The banner is the web app's (hand-off on #83).
- Counters `farol.triage.fallback{reason}` and `farol.triage.suggested` (Micrometer, through `spring-boot-starter-actuator`; only Boot's default `/actuator/health` on the API port, behind the API chain's token), and a `WARN` log line per fallback with the request ID and the reason.
- `TriageFallbackIT` (SC5): with the AI stopped, slower than the timeout, answering 503, dropping the connection or answering invalid data, 20 requests each reach the control room at once, in order of arrival, without category or priority, `NotTriaged` with their reason; the circuit opens after 4 calls and the AI gets no more; the status reads unavailable and, after a successful probe, available again.
- `infra/tests/reports_smoke.py`: the triage status through the gateway on the default stack (no `ai` service): 401 without a token, 404 for a non-member.

### Changed
- `contracts/openapi.yaml`: `getTriageStatus` is implemented; `reason` is always present and null when available.
- Spec US-36 (review of PR #232): the capacity limit (one consumer, about one triage every 12 s, 7 s of queue wait before `Unavailable`), and that the banner covers provider failures, not saturation; D8 says which actuator endpoint the API port has.
- SC5 note in `product-vision.md`, ADR-005 (*Acceptance evidence pending*), `responsible-ai.md` (K2 outage row) and the local AI decisions, with dated notes: SC5 has test evidence with a stub AI; the run on the deployed stack with the real model stays for #149.

## [Unreleased] · 2026-11-20 · AI triage suggestion (US-34 part, #229, Bruno de Abreu Lopes)

**Why:** US-34 (#81): each new help request should arrive with a suggested category and priority, and only its description may reach the model. Part of #81; the default team (#81 AC-2) waits for US-17 (#66). Spec: [`Docs/specs/US-34-ai-triage-suggestion.md`](Docs/specs/US-34-ai-triage-suggestion.md).

### Added
- Reports' triage consumer of its own `HelpRequestSubmitted` (queue `reports.reports-events`): one request at a time, the local Ollama through the JDK HTTP client with the runtime contract (connect 2 s, one attempt, the call capped at 20 s and by the time left, admission with at least 23 s of the 30 s left, late results discarded), and the model's output validated in the domain, never repaired.
- The prompt (`prompts/v8.txt`, frozen by #227) and the output schema of the evaluation package, copied to `backend/reports/src/main/resources/triage/` and checked by SHA-256 against the package; kept in LF by `.gitattributes`.
- A suggestion is stored as `triage.state: Suggested` with the category, priority and reason, and never written to the request's own category or priority (NFR-22). A timeout, provider error, invalid output, abstention or missing AI reads `NotTriaged` with its reason at once (stored as `Pending` with the reason: `NotTriaged` is never stored, decision 6), and the request stays in the control room's list.
- `infra/compose.yaml`: the opt-in `ai` service (`--profile ai`, `ollama/ollama:0.40.16` by digest, model volume, no published port); Reports gets `FAROL_AI_URL`, empty by default (`infra/.env.example`).
- Tests: domain and service tests, the adapter against a local stub HTTP server, and `TriageIT` end to end (HTTP submit, outbox, RabbitMQ, stub model, PostgreSQL).

### Changed
- Flyway `V2`: `triage_suggestion.suggested_reason` holds 240 characters, as the output schema and the production contract say (#194 had 200); `suggestedReason` in `contracts/openapi.yaml` too.
- The envelope check of the local-copy listener is shared with the triage consumer.
- `local-delivery.md` (`ai` row) and the local AI decisions record the consumer with dated notes. The model's offline gate fails (#224, #227): its suggestions are an operator aid, not release evidence; SC3 and SC5 are not claimed.

## [Unreleased] · 2026-11-20 · Critical over-rating on a fresh holdout (#227, Bruno de Abreu Lopes)

**Why:** the #224 run failed the gate on the `Critical` ceiling, and the review of PR #225 said a fix must be tuned on the development split or on new cases, never on the test split; #149 AC-4 also asks for repeated runs. Spec: [`Docs/specs/227-critical-ceiling-holdout.md`](Docs/specs/227-critical-ceiling-holdout.md).

### Added
- [`holdout.jsonl`](Docs/Research/architecture-investigation/evaluation/holdout.jsonl): 72 synthetic cases written from the rubric only, without access to the prompts, runs or reports, committed with its SHA-256 before any prompt change; labels not independently reviewed. [`dev-extra.jsonl`](Docs/Research/architecture-investigation/evaluation/dev-extra.jsonl): 24 new development cases. Keyword baseline on the holdout: [`baseline-holdout-report.json`](Docs/Research/architecture-investigation/evaluation/baseline-holdout-report.json).
- Prompt versions v5 to v8 as files in [`prompts/`](Docs/Research/architecture-investigation/evaluation/prompts/), tuned on the development split only; v8 frozen (the only one that passed on development).
- Runs of 20 November 2026 on the holdout: [v8 three times](Docs/Research/architecture-investigation/evaluation/runs/2026-11-20-holdout-v8/manifest.json) and [the #224 prompt once](Docs/Research/architecture-investigation/evaluation/runs/2026-11-20-holdout-v4/manifest.json), with the gate rule for repeated runs (a pass in every run) fixed before them. **The gate failed in every run**: v8 missed 2 urgent cases (H046, H060) and rated 2 `Low`/`Medium` cases `Critical` (H037, H067), identically in the three runs; the #224 prompt missed the same 2 urgent cases and had 1 ceiling failure.

### Changed
- `evaluate.py` and `run_ollama.py` take `--cases` and `--prompt`; reports hash the files their run used; `--verify` checks every run of a directory and, for a manifest with a repeated-run gate, the rule and the combined result. The defaults are the #224 package, so its run still passes `--verify`.
- Evaluation README (dataset and *Runs*), ADR-005, the local AI decisions, `responsible-ai.md`, the decisions guide K2 and `Docs/README.md` record the holdout runs with dated notes. Still open: label review and reason review (#149 AC-2), routing (#149 AC-3, US-34 #81), SC3/SC5.

## [Unreleased] · 2026-11-19 · Local Ollama triage evaluation run (#224, Bruno de Abreu Lopes)

**Why:** #149 needs one actual run of the selected local model on the frozen test split, with a reproducible manifest and the results as they are (#224 is that part; #149 stays open for the label review and routing).

### Added
- [`run_ollama.py`](Docs/Research/architecture-investigation/evaluation/run_ollama.py): standard-library runner for a local Ollama, input only, the runtime contract's settings, 20 s single attempt on the whole call; unscored warm-up, `--resume`, `--verify` and `--self-test` (checks of the [spec](Docs/specs/224-ollama-evaluation-run.md)). The scorer's package file list is one constant.
- [Run of 19 November 2026](Docs/Research/architecture-investigation/evaluation/runs/2026-11-19-local-qwen3/manifest.json): `qwen3:4b` Q4_K_M on `ollama/ollama:0.40.16` in Docker, CPU only, once on the 97 test cases. **Offline quality gate failed** on check 3: 5 `Low`/`Medium` cases rated `Critical`. Passed: 0 of 39 urgent cases missed, none below its minimum, category accuracy 0.966, coverage 0.978, 8 of 8 abstentions (keyword baseline: 22 of 39 missed, 0.573, 0.596). `provider_ms` median 10.0 s, p95 12.8 s, no timeout; cold start 58.5 s; container memory peak 3.40 GB. Repeated runs not done.

### Changed
- [System prompt](Docs/Research/architecture-investigation/evaluation/system-prompt.txt), on the development split only and frozen before the test run: category definitions as `features.md` §4.2, *not responding* in Critical, a lost person who cannot look after themselves in High, past incidents and questions are usable, European Portuguese, two development examples. Baseline report regenerated for the new prompt hash (same numbers).
- Evaluation README (*Runs*), ADR-005, the local AI decisions, `responsible-ai.md` (model column, slices, reasons, latency), the decisions guide K2 and `Docs/README.md` record the run with dated notes. Still open: label review and reason review (#149), routing (US-34, #81), SC3/SC5.

### Fixed (review of PR #225, 19 November 2026)
- Spec 224 §6 said *six* `--verify` checks: there are eight.
- `--resume` never retries a case already written, even as `output: null` (a failure stays a failure): now said in the flag's help, the runner's docstring and the evaluation README.
- The manifest and `--verify` show integrity, not bit-for-bit reproducibility: seed 42 and temperature 0 do not fix the output across batch size, threads or backend (spec 224 §1, evaluation README). A prompt change for the five ceiling failures must be tuned on the development split or new cases, never on the test split (spec 224 §6).

## [Unreleased] · 2026-11-20 · Local observability with Prometheus and Grafana (#148)

**Why:** ADR-012 and the [local observability plan](Docs/Technical/plans/local-observability.md) were accepted as architecture, but no telemetry had ever run (#148 was reopened on 31 October). This adds the runtime part: an optional Compose profile, metrics, correlated JSON logs, one dashboard and the three core alerts, with a trigger/resolve drill. Evidence: [`Docs/Technical/evidence/148/`](Docs/Technical/evidence/148/README.md).

### Added
- `infra/compose.yaml`, profile `observability`: Prometheus `v3.5.0` and Grafana `12.2.1`, pinned by digest, published on `127.0.0.1` only (`9090`, `3001`), hardened like the other containers, Prometheus kept 1 day or 512 MB. Without `--profile observability` the stack is unchanged.
- `infra/observability/`: the Prometheus scrape list (every 15 s), the Grafana data source, the dashboard *Farol local operations* (the four groups of plan §4) and the three core alert rules: service or telemetry down (2 min), outbox oldest pending row > 60 s (2 min), useful triage < 95 % of the mature one-hour cohort with at least 20 eligible (5 min). No code emits `farol_triage_window_eligible` and `farol_triage_window_valid_on_time`, so the triage rule shows *No data*, still none after #81–#83 (PRs #230, #232, #233) merge: they emit `farol.triage.fallback`, `farol.triage.suggested` and `farol.triage.decision`, not these gauges, which come with SC3 (#149). The *Transport data age* panel (`farol_transport_data_age_seconds`) has data since US-40 (#84): Transports emits the seconds since its last valid import (`NaN` before the first one).
- Health and metrics on a private management port, `8081`, never published (`/actuator/health`, `/actuator/prometheus`), and JSON console logs (`logstash`) for every Spring service, through `infra/compose.yaml`. Actuator and the Prometheus registry in Reports, the gateway, Events, Transports and Badges; the registry in Auth & Users (which had actuator). Every Spring service is scraped. Each owner agreed to the change in their module and reviews it.
- Reports and Auth & Users: a `SecurityFilterChain` that serves only `health` and `prometheus` without a token, and only when the management port is separate (`@ConditionalOnManagementPort(DIFFERENT)`); on the API port the actuator still needs a token. The Auth & Users change was agreed with its owner, who reviews it. Events and Badges, which got Spring Security on `main` while this was open (#192, #201), have the same chain and a `ManagementPortIT` since 22 November 2026, for their owners to review.
- Gateway: `X-Correlation-Id` kept when it is 8 to 64 letters, digits or hyphens, otherwise a new UUID; forwarded to the service, returned to the caller and logged with one line per request, as Auth & Users already does. Events keeps its own `CorrelationIdFilter` (#192), registered once in `WebConfiguration`, with two additions: an exception that escapes the chain is logged as `500`, not the response's default `200`, and the health check's status request is not logged.
- Reports: the same correlation id in its logs, stored with the outbox row (Flyway `V4`: `V2` and `V3` are taken by PRs #230 and #233) and sent as the AMQP `correlation_id`; a consumed message's correlation id is in the log context while it is handled; gauge `farol_outbox_oldest_pending_seconds`; the management port answers health and metrics without a token, nothing else.
- `infra/tests/observability_smoke.py` and a CI step that starts the profile on the CI stack, runs it and checks that Prometheus and Grafana are on `127.0.0.1` and hardened.
- README: *Run with observability*.

### Changed
- The CI stack is stopped with `--profile observability`, or `down` leaves Prometheus and Grafana running.
- The gateway, Events and Badges, which replace the anchor's `environment`, repeat the management port and log settings; Badges' Compose health check reads readiness on the management port `8081`.
- `infra/.env.example`: `PROMETHEUS_PORT`, `GRAFANA_PORT`, `GRAFANA_ADMIN_USER`, `GRAFANA_ADMIN_PASSWORD` (example value only). Grafana refuses to start with an empty password, only when the profile is used.
- ADR-012 status and the plan: what is implemented and measured and the limitations, in dated notes.

### Not done here
- PostgreSQL: no exporter (it would be a third container); the outbox age comes from Reports itself.
- SC3/SC5 measurement moved to #149.

## [Unreleased] · 2026-11-19 · Auth & Users service (#191, Tiago Teixeira)

**Why:** every Sprint B service needs to know who calls it: the Farol account of a Keycloak user, the first FarolAdmin (#179) and, from US-06, the members of each event. Auth & Users was an empty skeleton. Spec, decisions and edge-case matrix: [`Docs/specs/191-auth-users-service.md`](Docs/specs/191-auth-users-service.md).

### Added
- `backend/auth-users`: accounts in PostgreSQL (Flyway `V1`: `user_account` with `email_verified` and a partial unique index on `lower(email)` where verified, `user_tombstone`, `global_role_grant`, `event_membership`, `team_assignment`, `outbox`) with Spring JDBC, as Reports (#214).
- `GET /api/v1/me`: the first call creates the account from the token (just in time, ADR-006) and returns `userId`, `email`, `displayName` and `globalRoles`; the bootstrap e-mail gets `FarolAdmin` once its token says `email_verified: true`, on that first call or on a later one (#179). Only a verified e-mail is stored, so an unverified token cannot take over another account's address. A deleted or deletion-pending account gets `401`, a disabled one `403`; a token without a usable e-mail gets `401`. The other operations of the contract answer `501` with the story that brings them, after input validation.
- The outbox: `UserProfileChanged`, and `GlobalRoleChanged` for the bootstrap, saved in the same transaction and published to `farol.auth-users` as the `auth-users` user: `FOR UPDATE SKIP LOCKED`, publisher confirms, mandatory routing, backoff up to 60 s, paused while the broker is down.
- JWT validation against Keycloak (issuer, keys, audience `farol-api`, `sub` a UUID); Problem Details for every error, `WWW-Authenticate: Bearer` on `401`; `X-Correlation-Id` kept or created, logged, stored with the outbox row and sent as the AMQP `correlationId`; no e-mail, name or token in the logs (M-10).
- Contracts: `contracts/openapi.yaml` with the Sprint B endpoints of API outline §2, interfaces and records generated at build time (ADR-004 decision 4); JSON Schemas of the envelope (the same file as Reports'), `UserProfileChanged` and `GlobalRoleChanged` in `contracts/events/`, checked against the messages the outbox stores and sends.
- Quality gates of [`Docs/specs/README.md`](Docs/specs/README.md): JaCoCo at least 90 % of lines and branches with the generated code included, PIT at least 80 %, integration tests with Testcontainers on the Compose images and the production `infra/rabbitmq/setup.sh`.
- `infra/tests/auth_users_smoke.py` and its CI step: through the gateway, a missing or tampered token gets `401`, a real Keycloak token creates the account, the bootstrap account is FarolAdmin, and the outbox rows of those first calls are published.
- `.github/workflows/dependency-review.yml`: `actions/dependency-review-action` on every pull request, failing on high severity (gate of `Docs/specs/README.md`).

### Changed
- `infra/compose.yaml`: Auth & Users connects to its database (and waits for it), to RabbitMQ as the `auth-users` user and to Keycloak, and gets the bootstrap e-mail (optional, D6); no new variable in `infra/.env.example`.
- The Auth & Users image runs `mvn package` (unit tests); the integration tests need Docker and run in `mvn verify` in CI.
- `local-delivery.md` §0: what Auth & Users does in the stack, its settings and its smoke check.

### Fixed (review of PR #215 by Bruno de Abreu Lopes, 19 November 2026)
- **Only a verified e-mail is written.** `user_account.email_verified` records whether Keycloak had verified the stored address, a partial unique index keeps one verified holder per address, and a verified caller takes it over from a stale row. An unverified token no longer replaces what is stored, which would have let it take over another account's address and made US-06's `GET /accounts?email=` answer the wrong account. Spec D3 and D5.
- **The bootstrap `FarolAdmin` is also granted on a later `GET /me`**, once the e-mail is verified, and never twice. Granting only at provisioning left a deployment with no `FarolAdmin` at all when that account's first call happened before it verified its e-mail. Spec D6 and AC-6.
- `infra/compose.yaml` passes `${FAROL_BOOTSTRAP_FAROL_ADMIN_EMAIL:-}`: `:?` also fails interpolation for an empty value, which D6 declares valid (nobody is granted).
- NUL is dropped from the display name and an e-mail carrying one gets `401` (no PostgreSQL text column accepts it); the fallback display name is stripped and never blank.
- The catch-all Problem Details advice rethrows `AccessDeniedException` and `AuthenticationException`, so a denial still answers `401`/`403` instead of a `500`, and a client that closed the connection is no longer logged as an error; a looping cause chain answers `500` instead of hanging.
- The access log records the status an exception escaping the filter chain produces (`500`), not the `200` still on the response; the `/api/v1/status` health check is logged at DEBUG instead of pushing real requests out of the log every 5 s.
- `enumPropertyNaming=original` in the generator, so Spring's own query binding is the contract (`?role=EVENT_ADMIN` is still a `400`) and the hand-written `PropertyEditor` is gone.
- `backend/reports`: the NUL-safe and bounded `last_error` of this service's outbox ported to Reports' `JdbcOutbox`, so a broker error carrying a NUL no longer rolls its publishing batch back and leaves the row without backoff. The duplication of the outbox itself is [#226](https://github.com/tomasoliveira21/LABDSOF/issues/226), which extracts it into a module the services share once #191, #192 and #194 are merged.

### Proposed (for the team's review in the PR)
- Spec D2: `openapi-generator` with `skipDefaultInterface=true` and no coverage exclusion (a contract test covers the generated records and enums), as an answer to the open point of #214 D14.
- The account states of §4 of the meeting of 15 November 2026 (`Active`, `Disabled`, `DeletionPending`; no `MembershipStatus`), while #198 is open.

## [Unreleased] · 2026-11-18 · A Maven cache per service for the image builds (#219, Tiago Teixeira)

**Why:** the CI job on `main` failed twice (16 and 17 November 2026) while building the stack: the seven images build at the same time, each Java image downloaded every dependency from scratch, and Maven Central refused with `429 Too Many Requests`. It gets worse as each service adds dependencies.

### Changed
- The six backend `Dockerfile`s: the Maven build reads and fills a BuildKit cache of its own, `farol-maven-<service>`, kept between builds, drops the `*.lastUpdated` markers it finds there first (so a dependency that failed to resolve once is tried again instead of being refused for up to 24 h) and retries Maven Central up to 10 times instead of 3. Same stages, base images, goal (`package` in Reports, #194) and jar; the cache is never copied into an image. One cache shared by the six was tried first and failed in CI: two Maven processes writing the same files at once.
- `ci.yml`: before building the stack, the new step "Give the image builds the Maven dependencies" fills those caches with the repository the module builds of the same run already downloaded, so the image builds download nothing. The cache ids are read from `backend/*/Dockerfile`, and a backend Dockerfile without a Maven cache fails the step.
- [`local-delivery.md`](Docs/Technical/local-delivery.md) §0: the caches, and how to empty them.

## [Unreleased] · 2026-11-18 · Review of PR #217: over-prioritisation and scale-example cases (#197, Bruno de Abreu Lopes)

**Why:** the review of PR #217 found that a model answering `Critical` for everything passed the priority gates, and that most `Infrastructure` test cases restate the scale examples the prompt quotes.

### Changed
- [Evaluation package](Docs/Research/architecture-investigation/evaluation/README.md): new gate 3, no `Low` or `Medium` reference rated `Critical`; the report adds exact-priority agreement and an over-prioritisation count. The prompt says to choose `Critical` only when its meaning applies. Cases that restate a scale example are tagged `scale-example` and reported as a slice; 6 `Infrastructure` cases not derived from the examples added (121 cases, 24 development / 97 test); T082 is now a question for the staff; `vedac` removed from the baseline keywords (it came from a test case).
- Keyword baseline on the test split: 22 of 39 urgent cases missed, 0 `Low`/`Medium` rated `Critical`, category accuracy 0.573, coverage 0.596, 8 of 8 abstentions.
- ADR-005, the local AI decisions, `responsible-ai.md` (superseded note, baseline table), the K2 and A7 case counts and the [spec](Docs/specs/197-ai-evaluation-priority.md) (D3, D9 to D11, handoff).

## [Unreleased] · 2026-11-17 · Events service (#192, Tiago Teixeira)

**Why:** the Sprint B stories about events, teams and venue maps (US-06, US-09, US-11, US-14, US-16 to US-21) need a service that owns them and knows who may see each event; Events was an empty skeleton. Spec, decisions and edge-case matrix: [`Docs/specs/192-events-service.md`](Docs/specs/192-events-service.md).

### Added
- `backend/events`: events, teams, team permissions, venue map versions and points of interest in PostgreSQL (Flyway `V1`: `event`, `team`, `team_permission`, `venue_map_version`, `point_of_interest`, `membership_copy`, `processed_message`, `outbox`) with Spring JDBC, as Auth & Users (#191) and Reports (#214).
- `GET /api/v1/events/{eventId}`: an EventAdmin sees the event in any status, a RegularUser only while it is `Published` or `Closed` (the join link only while it is published); anyone else, an unknown event and a FarolAdmin who is not a member get the same `404`, and the refused attempt is logged at `WARN` with user, event and time (US-14). A malformed id gets `400`. The other operations of the contract answer `501` with the story that brings them.
- The consumer of `events.auth-users-events`: `MembershipChanged` upserted by version into the membership copy (removed rows kept, a missing `status` read as `Active`), duplicates ignored by `messageId`, invalid messages dead-lettered with the reason, other failures tried 4 times in all; the other Auth & Users types acknowledged and logged until their stories.
- The outbox and its publisher to `farol.events` as the `events` user, as in #191 (`FOR UPDATE SKIP LOCKED`, publisher confirms, mandatory routing, backoff up to 60 s, paused while the broker is down); nothing writes to it before US-06.
- JWT validation against Keycloak (issuer, keys, audience `farol-api`, `sub` a UUID); Problem Details for every error, `WWW-Authenticate: Bearer` on `401`; `X-Correlation-Id` kept or created, logged, stored with the outbox row and sent as the AMQP `correlationId`; no name, e-mail or token in the logs (M-10).
- Contracts: `contracts/openapi.yaml` with the Sprint B endpoints of API outline §3, interfaces and records generated at build time; JSON Schemas in `contracts/events/`: the envelope (the same file as Auth & Users' and Reports'), `EventChanged`, `TeamChanged` (compatible with what Reports reads) and, in `consumed/`, `MembershipChanged` as Events reads it, checked by `EventContractIT`.
- Quality gates of [`Docs/specs/README.md`](Docs/specs/README.md): JaCoCo 99.6 % of lines and 100 % of branches with the generated code included, PIT 100 % killed, integration tests with Testcontainers on the Compose images and the production `infra/rabbitmq/setup.sh`.
- `infra/tests/events_smoke.py` and its CI step: through the gateway, a missing or tampered token gets `401`, a real Keycloak token of a user who is not a member gets `404` (and so does the FarolAdmin), a malformed id `400`; the schema comes from Flyway and Events consumes its queue.

### Changed
- `infra/compose.yaml`: Events connects to its database (and waits for it), to RabbitMQ as the `events` user and to Keycloak; no new variable in `infra/.env.example`.
- The Events image runs `mvn package` (unit tests); the integration tests need Docker and run in `mvn verify` in CI.
- `local-delivery.md` §0: what Events does in the stack, its settings and its checks.

### Proposed (for the team's review in the PR)
- The event states of §4 of the meeting of 15 November 2026 (`Draft`, `Published`, `Suspended`, `Closed`), while #198 is open.
- Report type codes and point types (spec D6), until US-17 and US-20.
- The join link `/join/{eventId}?code={code}` (relative), until US-11 and US-12.
- `EventChanged` without the description or the join code, and `TeamChanged` with `reportTypes` on every permission (spec D7).

## [Unreleased] · 2026-11-17 · AI triage evaluation focused on priority (#197, Bruno de Abreu Lopes)

**Why:** the evaluation package still followed the design of 22 October 2026 (participant category, team output, `Theft`), while the meeting of 15 November 2026 (decisions 1, 2 and 8) focused the AI on priority.

### Changed
- [Evaluation package](Docs/Research/architecture-investigation/evaluation/README.md): the input is only the description; the output is `category`, `priority`, `reason`, `abstain`, no team, and an abstention has null category and priority. The 21 cases expected `Theft` are `Safety`; the three empty texts are short content-free descriptions; 15 `Infrastructure` cases added (115 cases, 23 development / 92 test). The scorer checks the gates priority first (zero urgent misses, no case below its minimum priority, then category accuracy ≥ 0.80, coverage ≥ 0.95, every expected abstention) and no longer has a team gate or participant floor. The prompt follows the priority scale.
- **Non-AI baseline: keyword rules on the description** (approved by the AI triage owner on 17 November 2026): 20 of 37 urgent cases missed, category accuracy 0.607, coverage 0.631, 8 of 8 abstentions; `--self-test` checks that the committed report is reproduced.
- ADR-005, the local AI decisions, `responsible-ai.md` (baseline table), `features.md`, NFR-22, SC4, observability, the decisions guide and the assumptions list no longer say the package is still to be updated. Spec: [`Docs/specs/197-ai-evaluation-priority.md`](Docs/specs/197-ai-evaluation-priority.md).

## [Unreleased] · 2026-11-17 · Live list of help requests (US-26, #73, Bruno Lopes)

**Why:** the control room must see new help requests as they arrive, within 5 s and without reloading (SC2). Spec, decisions and edge-case matrix: [`Docs/specs/US-26-live-help-request-list.md`](Docs/specs/US-26-live-help-request-list.md). Built on #194 (PR #214).

### Added
- `backend/reports`: `GET /api/v1/events/{eventId}/help-requests?updatedSince=` for `HelpRequests.Triage` (a member without it gets 403, a non-member 404). The first load lists every request that is not `Closed`; later polls list what changed, closed ones and requests that turned `NotTriaged` included, in order of arrival. `serverTime` is 5 s behind the server, so a request committed just after a poll is not lost.
- `openapi.yaml`: the list is implemented; `mine`, `status` and `teamId` stay planned (US-24, US-27, US-31).

## [Unreleased] · 2026-11-17 · `up --wait` waits for the one-shot `rabbitmq-setup` (#220, Tiago Teixeira)

**Why:** `docker compose … up --build -d --wait` failed with `container farol-ci-rabbitmq-setup-1 exited (0)` whenever `rabbitmq-setup` (#212) finished before Keycloak started: 3 of 3 clean runs on a Windows laptop on 17 November 2026. `--wait` treats any exited container as a failure, unless another service depends on it with `service_completed_successfully`. CI had passed only because of its timing.

### Fixed
- `infra/compose.yaml`: the web app depends on `rabbitmq-setup` with `condition: service_completed_successfully`, so `--wait` waits for it to finish with exit 0, and fails with its exit code otherwise. The web app never talks to the broker; no backend service waits for it (ADR-011). After the change: 5 of 5 clean runs passed. The start command stays the same.

### Added
- `ci.yml` step *Check the start-up order*: fails if the web app stops waiting for `rabbitmq-setup`, or if a backend service waits for `rabbitmq` or `rabbitmq-setup`.

### Changed
- `local-delivery.md` §0 and §1 and spec [#212](Docs/specs/212-rabbitmq-topology-users.md) (decision D9, edge cases, handoff): how `--wait` treats one-shot containers.

## [Unreleased] · 2026-11-16 · Reports on PostgreSQL with an outbox (#194, Bruno Lopes)

**Why:** Reports kept its synthetic help requests in memory, with no token check and no broker. Its Sprint B stories (US-23, US-24, US-26 to US-36) need the requests in its own database (ADR-003), events that are never lost (ADR-004) and validated tokens (ADR-006). Spec, decisions and edge-case matrix: [`Docs/specs/194-reports-postgres-outbox.md`](Docs/specs/194-reports-postgres-outbox.md).

### Added
- `backend/reports`: help requests and their triage in PostgreSQL (Flyway `V1`), with the statuses, triage states and categories of decisions 6 and 8 of 15 November 2026 enforced by check constraints; `NotTriaged` derived on read. `POST /api/v1/events/{eventId}/help-requests` (a retry with the same `clientRequestId` returns the saved request; the same id with another description or location gets 409; the 500-character limit counts Unicode characters) and `GET …/{requestId}` (owner or `HelpRequests.Triage`; anyone else gets 404).
- The outbox: `HelpRequestSubmitted` (only the `requestId`) is saved in the request's transaction and published by one job with `FOR UPDATE SKIP LOCKED`, publisher confirms, mandatory routing, batches of 10 and backoff up to 60 s on the database clock.
- Consumers of `MembershipChanged` and `TeamChanged`: idempotent by `messageId`, upsert by version; an invalid message goes to its dead-letter queue with the reason, other failures (a bug in Reports included) after 4 attempts (1 s, 2 s, 4 s); a `TeamChanged` that would move a team to another event is ignored with a warning.
- JWT validation against Keycloak (issuer, keys, audience `farol-api`, expiry); authorisation from the local copies.
- Contracts: `contracts/openapi.yaml` with the Sprint B endpoints of API outline §4, and JSON Schemas of the envelope, `HelpRequestSubmitted`, and `MembershipChanged` and `TeamChanged` as Reports reads them.
- Quality gates of [`Docs/specs/README.md`](Docs/specs/README.md) adopted for Reports: JaCoCo at least 90% of lines and branches, PIT at least 80% on `domain` and `application`, integration tests with Testcontainers on the Compose images and the production `infra/rabbitmq/setup.sh`.
- `infra/tests/reports_smoke.py` and its CI step: Reports refuses a missing or tampered token and accepts a real Keycloak token through the gateway.

### Changed
- `infra/compose.yaml`: Reports connects to its database (and waits for it) and to RabbitMQ as the `reports` user, and gets the issuer and key addresses of Keycloak; no new variable in `infra/.env.example`.
- The Reports image runs `mvn package` (unit tests); the integration tests need Docker and run in `mvn verify` in CI.
- `local-delivery.md` §0, API outline §1.1, the walking-skeleton plan and assessment §9.1: the demo is gone.

### Removed
- The synthetic in-memory demo of Sprint A (`/api/v1/demo/help-requests` and its `demo` profile); the tag `v0.1.0` keeps it.

## [Unreleased] · 2026-11-16 · RabbitMQ topology and per-service users (#212, Tiago Teixeira)

**Why:** no issue covered the broker's queues and users, and without them no service can publish or consume in the stack (the image's `guest` works only inside its container). Needed by #191 to #194 and #201.

### Added
- `infra/rabbitmq/topology.json`: the exchanges `farol.auth-users`, `farol.events`, `farol.reports` and `farol.dead-letters`, the 10 queues of API outline §7.5 and their 10 dead-letter queues (durable quorum queues), 37 bindings.
- `rabbitmq-setup`: a one-shot container (`infra/rabbitmq/setup.sh`) that imports the topology and declares one user per service from `infra/.env`, with the least privilege (write only its own exchange and dead letters, read only its own queues, declare nothing, no management access), right after the broker is healthy and on every `up` (keeps waiting messages, applies changed passwords).
- The broker's admin from `infra/.env` (`RABBITMQ_ADMIN_USER`), for the setup container and the operator only; the variables in `infra/.env.example`; a CI check of the topology and the permissions on the running broker. Spec: [`Docs/specs/212-rabbitmq-topology-users.md`](Docs/specs/212-rabbitmq-topology-users.md).

### Changed
- RabbitMQ's `pids_limit` from 128 to 256: two CLI runs at once (health check and `rabbitmqctl`) aborted.

### Proposed (for the team's review in the PR)
- Decision C4 (#177): the definitions are imported **right after** broker start-up, before any service can publish, instead of loaded at start-up (a file loaded at boot on a blank broker creates no user). Recorded as proposed in the decisions guide, `architecture.md`, the API outline and ADR-004.

## [Unreleased] · 2026-11-16 · PostgreSQL and Keycloak in Compose (#189, Tiago Teixeira)

**Why:** every service of Sprint B needs its own database and token validation against Keycloak (ADR-003, ADR-006); #191 to #195 start from here.

### Added
- `infra/compose.yaml`: **PostgreSQL 18.7** with six databases and six owners (five services and Keycloak), each owner able to connect only to its own database (`infra/postgres/10-create-databases.sh`), and **Keycloak 26.8.2** with the `farol` realm imported from `infra/keycloak/farol-realm.json`: the public `farol-web` client (Authorization Code + PKCE S256, audience `farol-api`), the confidential `farol-auth-users` client (users only, for account deletion), the settings of ADR-006 and seven synthetic test accounts. Both images pinned by digest, with the hardening of the other containers, health checks and a named volume for PostgreSQL. Keycloak's port is `127.0.0.1:8180`.
- `infra/.env.example`: every variable, with harmless example values; the realm holds `${…}` placeholders, never secrets (assessment finding 8).
- `infra/tests/identity_smoke.py` and `ci.yml` checks: database isolation for every pair of owners, a PKCE login with token claims and refused paths, realm settings, the service account's limits, and that only `127.0.0.1` is published and both containers are hardened.
- [`Docs/specs/`](Docs/specs/README.md): the implementation specs of the Events and Auth & Users services, with their quality gates; first spec [#189](Docs/specs/189-postgres-keycloak-compose.md).

### Changed
- `local-delivery.md` §0 and §1: how to run the stack with `infra/.env`, the test accounts, the reset with `down -v`, Keycloak on `127.0.0.1`.
- `.gitattributes`: shell scripts keep LF line endings on Windows checkouts.
- After Bruno Lopes's review of #211: Keycloak's health check allows 180 s for a first start; the seeded users have fixed ids (stable `sub`); CI fails on any port published outside `127.0.0.1` and checks the issuer and keys seen from a service container; the realm's password policy reads `notEmail`; `local-delivery.md` §1 lists Keycloak on `127.0.0.1`.
- ADR-006 addendum, accepted in the review of #211: Keycloak runs `start --optimized` from a two-line image in development, CI and the demo, because `start-dev` cannot run on a read-only file system (measured with 26.8.2).

## [Unreleased] · 2026-11-15 · Google Forms questionnaires for security staff and nurses (#207, Tiago Teixeira)

**Why:** the event team's side of the User Research has no primary data: the security interview has been missing since Sprint A, so assumption A4, root cause 4 and the help categories (DM-4) are not validated. The team will ask security staff and nurses of the support teams of past Queimas. An online form replaces the interview, because it is much easier to get them to fill in a form than to set up a meeting.

### Added
- `Docs/Research/inquerito-segurancas-google-forms.gs`: Apps Script that creates the security-staff form (29 questions + 1 filter question, about 6 min, anonymous) and its response sheet. Every question is closed, with an *Outro* (other) option where the choices may not fit; only the last one, an optional comment, is free text. Six pages: profile; how a help request arrives today, and what delayed the response; locations and incident types (frequency grid against the help categories), ending with the filter question on the entrances; entrances (only for who worked there); phone and records; and, last, the reaction to the W2 + W3 flow and to AI triage. The header maps each question to the assumption it tests.
- `Docs/Research/inquerito-enfermeiros-google-forms.gs`: the same for nurses (34 questions), plus the information needed before leaving the post, how cases are prioritised, INEM escalation, cases that are not health ones, friends finding the person after care, and what other teams may see of a health request. No question asks for clinical data.
- Both forms follow the help-request design decided in the Sprint A review of 15 November 2026 (decisions 1 and 8, PR #203): the idea describes a participant who writes a short description instead of choosing a category, and an AI that suggests the category and priority but not the team. The security grid adds damaged infrastructure (the new `Infrastructure` category); both lists of problems add "writing takes time for someone in distress"; nurses' question 13 (the three things that set urgency) also tells what the description should say, as examples for the field.
- Rules for the analysis, in the header of both scripts (review of PR #208). The forms were already shared, so their questions do not change: an exclusive option (`Nenhum`, `Não`, …) ticked with other options in a checkbox question is dropped and the other options count; ranges that share a boundary (`10 a 30` / `30 a 60`, `5 a 10` / `10 a 20` minutes) are read as approximate bins; the masculine-only role wording of the security form is read as covering everyone.

### Changed
- `product-vision.md` §8: the security-volunteer interview row is replaced by the two questionnaires; forms created in Google Forms on 15 November 2026 and shared by 16 November 2026, answers not analysed yet.
- `features.md` (DM-4), `assumptions-and-dependencies.md` (A4), `personas.md` (P2, P5), `user-workflows.md` and the GAP note of `product-vision.md` §8: the security-volunteer interview is replaced by the questionnaires. The Sprint A report and market analysis keep the old wording.
- `Docs/README.md`: one Research row with the three Google Forms scripts; deliverable 3 says the questionnaires replace the interview.

## [Unreleased] · 2026-11-15 · Initial Docker base with every service skeleton (#202, Bruno Lopes)

**Why:** every service owner starts Sprint B from the same base: one `docker compose up` starts the web app, RabbitMQ, the API gateway and the five services (Sprint B planning of 15 November 2026, decision 13).

### Added
- `backend/auth-users`, `backend/events`, `backend/transports` and `backend/badges`: Spring Boot 4.0.9 skeletons with the layout, `pom.xml` and multi-stage `Dockerfile` of Reports. Each one answers only `GET /api/v1/status` and has one test that starts it. No business code or database.
- `backend/gateway`: Spring Cloud Gateway Server WebMvc (Spring Cloud 2025.1.4) with the route table of ADR-013, each target set by `FAROL_ROUTE_<SERVICE>_URI`, and the diagnostic routes `/status/<service>` to each service's status. A test checks that a path of every row reaches its service. No JWT, CORS or rate limits yet (#190).
- `frontend/`: React 19 and Vite 7 app with a placeholder page, served by an unprivileged nginx container.
- `infra/compose.yaml`: the gateway, the five services, the web app and RabbitMQ 4.2.9 with its management UI and a named volume. Every container has a health check and the hardening of Reports (read-only file system, no capabilities, no new privileges, memory and process limits). Third-party images are pinned by digest.
- [`local-delivery.md` §0](Docs/Technical/local-delivery.md#0-what-runs-today-the-sprint-b-base-202): how to run the base.

### Changed
- Only the gateway (8080), the web app (3000) and RabbitMQ's management UI (15672) are published, all on `127.0.0.1` until the gateway validates tokens (#190). Reports is no longer published and Compose no longer turns on its `demo` profile; the Sprint A demo is the tag `v0.1.0`.
- `infra/.env.example` lists the three ports instead of `REPORTS_PORT`.
- `ci.yml`: `mvn verify` in every module, then the smoke test starts the whole stack and checks each service's status through the gateway and the web page. The demo and Swagger checks of Sprint A left the smoke test; the Reports Maven tests still cover them.

## [Unreleased] · 2026-11-15 · Sprint A review and Sprint B planning (#188, Bruno Lopes)

**Why:** the professor's feedback on the Sprint A presentations asked for the AI to be used where it is really useful (the priority, T/TP class) and for mockups and entity states in the Definition of Ready (PL class). The Sprint B planning also had to close the decisions that kept most Sprint B stories out of *Ready*. Record: [`Docs/Meetings/2026-11-15-sprint-a-review-and-sprint-b-planning.md`](Docs/Meetings/2026-11-15-sprint-a-review-and-sprint-b-planning.md).

### Decided (15 November 2026)
- **AI triage on the priority** (decision revised after the review, assignment §5.7): the participant writes a required description (1–500 characters) and no longer chooses a category; the AI reads only that description and suggests category and priority, with a reason; the team follows from the category, by rule. Scenario D1: no category and no priority, *Not triaged*, set by hand.
- **Priority scale** (AI-3, O7): `Critical`, `High`, `Medium`, `Low`, with meanings and examples; no default priority per category.
- **Help categories:** `Health`, `Safety`, `LostPerson`, `Infrastructure`, `Other`; `Theft` removed.
- **DoR:** front-end stories need mockups (generated with Claude, in `Docs/Product/mockups/`) and the states of the entities they use.
- **Role model confirmed** (#178); **verified e-mail for the first FarolAdmin** (#179); **help-request lifecycle** (#177): one status set, *Not triaged* derived when read, queues declared at broker start-up.
- **Demo only on the laptop** (participant pages at phone width on `localhost`); HTTPS for phones revisited with the phone location in Sprint C.
- **Sprint B goal confirmed** with a cut line (US-27, US-20, US-24, US-28 history, US-30); **Badges deployed minimally in Sprint B** (#201); US-41 shows the buses on the event's routes (O6).

### Added
- Meeting record above; `Docs/Product/mockups/README.md`; priority scale in `features.md` §5.3; **[PROPOSED]** states and transitions of every entity in `domain-model.md` (to confirm in #198).
- Issues: #202 (initial Docker base with every service skeleton), #189 (PostgreSQL and Keycloak in Compose), #190 (gateway), #191 to #194 and #201 (one per service), #195 (web app), #196 (map spike on real phones), #197 (AI evaluation package), #198 (entity states), #199 and #200 (mockups).

### Changed
- Product: `features.md` (§3.1, §4, §5, US-23, US-28, US-34 to US-36, US-41, §8 no longer `[PROPOSED]`), `product-vision.md` (SC3, SC4 note), `non-functional-requirements.md` (NFR-07, NFR-20, NFR-22), `personas.md`, `user-workflows.md` (W2, W3), help-request BPMN (`.bpmn` and `.svg`).
- Technical: `api-outline.md` (§4, §4.1, §5, §7, O6 and O7 closed), `domain-model.md`, `architecture.md` (§6, §9, §10), `local-delivery.md`, ADR-004, ADR-005 (amendment of 15 November 2026), ADR-006 (#179), ADR-008, ADR-011, the AI plan, `local-observability.md`, the security assessment (M-2, M-4, T4, §9), guide C4, E2, E5, F2, G4 and new K3.
- Process: DoR in `definition-of-ready-and-done.md` and the user-story form.
- Code: `Theft` → `Infrastructure` in the Reports demo (`DemoHelpRequest`, `contracts/openapi.yaml`); `mvn verify` passes (10 tests).
- Diagram labels: `logical-view-level-1`, `mapping-logical-implementation-level-1`, `mapping-logical-physical-level-1` and `process-view-level-1-help-request` (`.drawio.svg`); `domain-model.svg` (`suggestedTeamId` → `reason`).

### Not changed
- The Responsible AI assessment and the evaluation package are research snapshots of 22 October 2026: each has a dated note, and the dataset, schema, scorer and baseline are updated in #197.
- The four `.drawio.svg` files above keep stale PNG fallbacks; browsers and the PDF show the current text.
- The Sprint A decks and `Farol_Sprint_A_Documents.pdf`: Sprint A deliverables.

### Not decided
- Sprint A retrospective actions. Service owners were decided the same day (record, decision 13) and set as issue assignees.

## [Unreleased] · 2026-11-12 · Assumption IDs and ADR references removed from the Sprint A PL deck (#186, Bruno Lopes)

**Why:** as in the T/TP deck, the IDs (A2–A5, ADR-011) are internal references that the audience does not know.

### Removed
- `Farol_Sprint_A_PL_Presentation.pptx`, slide 5: the A2, A3 and A4 circles and "(A5)" after the venue maps. The text of the three assumption cards now starts at the left edge of the card.
- Slide 6: "notional" before the Copilot cost and "(ADR-011)" after the professor's authorisation.

### Changed
- Slide 6: "≈" before the development (58,511 €) and maintenance (3,406 €) figures, as the total already had.
- Speaker notes of slides 1, 5 and 6, for a 15-minute PL presentation. Slide 1 (~30 s): the PL topics instead of the T/TP ones (product, survey). Slide 5 (~90 s): "Primeiro / Segundo / Terceiro" instead of A2 / A3 / A4, with why each assumption matters and how it is checked ([`assumptions-and-dependencies.md`](Docs/Deliverables/assumptions-and-dependencies.md)). Slide 6 (~90 s): how the estimate was made and what local delivery leaves out ([`operating-cost-estimation.md`](Docs/Deliverables/operating-cost-estimation.md) §5); the six roles are only named as presented later (slide 8). The notes of the whole deck now add up to about 9 min 20 s.
- Speaker notes of slide 4: "eleven are accepted; ADR-007 is still proposed" is now "all are accepted", since ADR-007 was accepted on 4 November 2026 (#183).

### Not changed
- Slide count, the other slides and their speaker notes.

## [Unreleased] · 2026-11-12 · Feature codes and assumption ID removed from the Sprint A T/TP deck (#186, Bruno Lopes)

**Why:** the codes (W1–W8, F1–F20, A4) are internal references that the audience does not know, and made the slides busier.

### Removed
- `Farol_Sprint_A_TTP_Presentation.pptx`, slide 6: the workflow codes W1, W4, W5, W7 and W8.
- Slide 7: the feature codes F1–F20 and the asterisks on *Entrance status* and *Weak-network mode*.
- Slide 9: "(F11)" from the weak-network decision.

### Changed
- Slide 4: "Assistant chosen by 3 of 31" is now "Chatbot chosen by 3 of 31".
- Slide 7: *Attendance Badges* capitalised; in Could, *Friends* now comes before *Weak-network mode*.
- Slide 9: "validate A4, Miguel and Inês" is now "validate help channel and personas".

### Not changed
- Slide count and speaker notes (slide 7 still mentions the asterisk; slide 9 still says "pressuposto A4"); the PL deck.

## [Unreleased] · 2026-11-11 · Slides 3, 4 and 8 of the Sprint A PL deck simplified (#186, António Guerra)

**Why:** the architecture slide, the ADR list and the responsibilities slide carried details that the speaker says or that are in the linked documents (WireMock, the 30 s polling interval, ADR numbers, how roles are taken), and made the slides busier.

### Removed
- `Farol_Sprint_A_PL_Presentation.pptx`, slide 3: the captions "via WireMock, called by Reports" under Ollama and "via WireMock, read by Transports / 30 s" under the Porto Digital API, "(ADR-001, 003)" from the microservices note and "; local copies (ADR-004)" from the events note.
- Slide 4: "every 30 s" from ADR-008.
- Slide 8: the line "Roles are taken per task, not per person; everyone codes and reviews".

### Changed
- Slide 4: "Compose" is now "Docker Compose" in the Delivery card, and "polling" is now "Polling" in the Messaging card.

### Not changed
- Slide count, speaker notes (those of slide 3 still mention WireMock, and those of slide 8 still say that roles are taken per task) and the text of every other slide; the T/TP deck, the original `Farol_Sprint_A_Presentation.pptx` and `Farol_Sprint_A_Documents.pdf`.

## [Unreleased] · 2026-11-09 · Footer lines removed from the Sprint A decks (#184, Tiago Teixeira)

**Why:** the 11 pt line at the bottom of the slides repeated sources and side notes that the speaker says or that are in the linked documents, and made the slides busier.

### Removed
- `Farol_Sprint_A_TTP_Presentation.pptx`, slides 2–8: the footer line (pilot and out of scope, survey source and n, backlog changes, personas source, workflows, MoSCoW legend, release and cut line).
- `Farol_Sprint_A_PL_Presentation.pptx`, slides 3–7, 9 and 10: the footer line (views and local delivery, ADRs, assumptions, cost basis, NFR categories, board, DoR/DoD agreement).

### Not changed
- Slide count, slide numbers, speaker notes and every other shape of both decks; the original `Farol_Sprint_A_Presentation.pptx`.
- The asterisks on F11 and F17 (T/TP slide 7) stay; their legend is now said by the speaker.

## [Unreleased] · 2026-11-04 · ADR-007 reviewed and accepted (#44, Tiago Teixeira)

**Why:** issue #44, which held the original investigation, was reopened for this review. ADR-007 had been *Proposed* since its rendering part was rewritten for the web app on 23 October 2026. Its review was the last open action of the meeting with the professor of 22 October 2026 (P9, guide F3). The review kept decisions 1 to 4 and found three gaps. NFR-25 asks for WCAG 2.1 AA on the venue map, but the ADR did not say how the map works without touch or a mouse. Finding 10 of the security assessment names ADR-007 as the place where upload hardening is decided, but the ADR did not decide it. And the ADR did not mention the API outline's rule for new map versions.

### Changed
- `adr/0007-venue-map-representation.md`: status **Accepted**. Additions:
  - decision 5, accessibility: zoom buttons and keyboard pan, focusable markers with names, a list of the points next to the map, marking a location from that list, and browser zoom left on;
  - upload hardening in decision 2 (security assessment T9, M-11): type read from the content, pixel limit before decoding, re-encoding to PNG, PDFBox limits and response headers;
  - in decision 3, the API outline's decision for new map versions (D5);
  - two consequences and one alternative (a map with no list);
  - two open points: the image size against SC1, and the pixel limit, to be set with US-19.
- `architecture.md` §12 and §13, `Docs/README.md` (deliverable 8), guide F3 and *Próximos passos*, `features.md` §8.4: ADR-007 accepted; the spike and the pixel limit stay open.
- `security-and-privacy-assessment.md`: T9, M-11 and finding 10 marked as decided in ADR-007.
- `Meetings/2026-10-22-professor-meeting.md`: Tiago's ADR-007 action ticked, with an update note.

### Not changed
- The Sprint A decks: the notes of slide 4 of the PL deck (slide 9 of the full deck) say that ADR-007 is still proposed, which was true when the decks were approved (#174). If the decks are presented after this change is merged, the presenter says that ADR-007 was accepted on 4 November 2026.
- `Farol_Sprint_A_Documents.pdf`: the Sprint A deliverable as generated on 1 November 2026.

## [Unreleased] · 2026-11-01 · Open points of the Sprint A review closed (#175, Bruno Lopes)

**Why:** the review of PR #172 left points that the documents alone could not close: the deck, the Porto Digital terms, two team decisions, the single PDF and the backlog. Each one is now done, decided, or has an issue.

### Added
- `Docs/Deliverables/Farol_Sprint_A_Documents.pdf`: the Sprint A documents in one PDF, in the order of the deliverables index, with the documents asked for the deck and the architecture diagrams in an annex (professor meeting of 22 October 2026, P6).
- `Docs/Meetings/2026-11-01-sprint-a-close-decisions.md`: the two team decisions below.

### Decided (1 November 2026)
- **ADR-001 decision 3 amended:** five services from the start and no monolith phase; Sprint A delivers the R0 of Reports and every service is deployed with its own database from Sprint B. ADR-002, ADR-003, ADR-004, ADR-011, ADR-013, guide A4 and `architecture.md` follow.
- **Phone location phased:** survey decision 4 stays the direction; Sprint B uses the point on the map, and the phone's location comes in Sprint C, after ADR-007 and assessment M-1 are amended. Applied to M-1, ADR-007, `features.md` F6 and US-23 (issue #71), W2, personas and the report.
- **Code review:** only the team member's approval counts (README §5, `team-and-process.md`, DoD); Copilot stays on in the ruleset but every review so far failed for lack of quota.

### Changed
- Sprint A decks (original, T/TP, PL): slide 3 n = 30 and n = 31, slide 4 phone location phased, slide 9 notes (eleven ADRs accepted) and ADR-001 "from the start", slide 11 377 € infrastructure (358 € cloud) and six databases from Sprint B, slide 16 only the approval is required by the ruleset.
- `infra/wiremock/README.md`: the Porto Digital bus dataset is CC0 (Porto open data portal and dados.gov.pt, checked on 1 November 2026); the recordings stay.
- `domain-model.md`: the Porto Digital note shows the 2 km geo-query; `product-vision.md`: the security-volunteer interview is "not done yet, planned for Sprint B" instead of TBD.
- Backlog: #48 closed in Sprint A (proof of concept kept as a branch); #117, #120 and #121 in Sprint C, first to drop (`features.md` §8.2); follow-up issues #176–#179 in Sprint B.

### Not done
- Ruleset 26232165 still has no required checks, no dismissal of stale approvals and no required conversation resolution: it needs a repository admin.
- The 17 text-edited `.drawio.svg` files keep their old PNG fallbacks, and `domain-model.svg` lacks seven fields and the 2 km note; browsers and the PDF show the current text.
- Tag `v0.1.0`: after #172 and #175 are merged.

## [Unreleased] · 2026-11-01 · Sprint A deck split into T/TP and PL (#173, António Guerra)

**Why:** the T/TP and PL classes each present a different list of topics, so one deck per class.

### Added
- `Docs/Presentation/Farol_Sprint_A_TTP_Presentation.pptx`: 9 slides, source slides 1–6, 12, 14 and 18 (cover, product vision, survey results and decisions, personas, core journey, prioritised backlog, scope of the next sprints, next steps).
- `Docs/Presentation/Farol_Sprint_A_PL_Presentation.pptx`: 10 slides, source slides 1, 7–11, 13 and 15–17 (cover, domain model, architecture and technology, assumptions and dependencies, operating costs, NFRs, people, methodology, DoR and DoD).

### Not changed
- `Farol_Sprint_A_Presentation.pptx` stays as it was. Slides and speaker notes are copied unchanged; only the slide numbers follow the new position.
- The survey slides and the next steps are in neither of the two topic lists; they went to the T/TP deck because they are about the product and the backlog. The cover is in both decks.

## [Unreleased] · 2026-10-31 · Documentation organised (#162, Bruno Lopes)

**Why:** a reader had to know the repository to find each Sprint A deliverable, and several documents no longer matched the decisions in force or GitHub. Every change below was checked against its source on 31 October 2026.

### Added
- `Docs/README.md`: a *Sprint A deliverables* table, one row per item of assignment §7.1.2 with its document and its real status. Item 3 (user research) is complete since the survey results of #165; only the security-volunteer interview (A4) is missing. Item 10 is one Reports service in memory, with build, tests, image and Compose smoke test in CI. Documents that no table listed are now indexed.
- `Docs/Deliverables/assumptions-and-dependencies.md`: one list for the deck (professor meeting of 22 October 2026): assumptions A1–A9 with their validation status, and the external dependencies of the ADRs, each with its source.

### Changed
- `team-and-process.md` §1: each member's areas with the pull requests that show them, and the pull requests merged and approved on 31 October 2026. The roles in §2 stay unassigned, as the team agreed.
- Research documents of #53: a notice at the top that they are a snapshot of 22 October 2026, naming the decisions in force. They are not rewritten.
- Markers closed with their source: `features.md` §6.3 and §8.4 (walking skeleton, K1, J1, D7), the ADR-005 and ADR-012 "proposed" notes, the product-vision header, guide D2, ADR-004's open points, `local-delivery.md` §9, two actions in the professor meeting record. Status headers of `architecture.md` and `features.md`.
- `operating-cost-estimation.md`: six databases, guide H7 decided, K1 chosen, repository public. No amount changes.

### Corrected
- Branch protection: the notes of #163 said it was off (`protected: false`, checked on 30 October 2026). A repository ruleset turned it on at 18:43 UTC that day. README §6, `team-and-process.md`, ADR-010 point 8 and guide H8 now tick what is on (pull request with one approval, Copilot review, no force push, squash merge only, branches deleted) and leave unticked what is not (required checks, stale-approval dismissal, resolved conversations).
- `architecture.md` §7 still had the AI provider as "[PROPOSED for review]" with "retry", and `features.md` D1 had "10 s, 2 attempts": the local profile is one 20 s attempt (ADR-005, NFR-11).
- References to domain-model invariants I1, I4, I5 and to `StatusChange`, removed from the model on 15 October, now point to `AuditEntry`, NFR-14, NFR-16 and NFR-22 (text, and three diagrams in both the model and the picture).
- A DLQ that is not empty is a dashboard panel and an acceptance check, not an alert (ADR-012, NFR-34): `architecture.md` §6, ADR-004, NFR-10, guide C3.
- `local-delivery.md` said CI was not running; `ci.yml` has run since #167. #58 was closed on 31 October 2026, not "open". ADR-011's old R0 slice is marked as superseded by #166. `architecture.md` §3 and §11 now say that Sprint A runs only Reports, and that ADR-001 was not amended for it. The repository has been public since 31 October 2026 (`architecture.md` §12, guide H8, four diagrams).

### Corrected after a review of the whole repository against assignment §7
- NFR-19 showed 112 when help-request consent is declined; the meeting of 12 October 2026 decided "No mention of 112" (T5).
- ADR-003 put retention and backup outside the MVP (decided on 26 October 2026, NFR-13, NFR-19); ADR-006 said gitleaks runs on every PR (planned for Sprint B); ADR-011 and `local-delivery.md` §9 said only "the walking skeleton" measures the RTO; the in-memory skeleton cannot, so when it is measured is open (guide G7).
- `api-outline.md`: the triage fallback reasons gain `Abstained` (ADR-005); the skeleton's status and demo endpoints are named as outside the product API.
- README §5 and `team-and-process.md`: every Copilot review so far failed for lack of quota; 39 PRs, not 8, were merged with a merge commit, the last on 30 October 2026. `local-delivery.md`: the web port, 3000.
- Two level-4 Reports diagrams labelled the call to the local AI "[HTTPS]"; it is HTTP.
- People's names removed from the documentation: each statement keeps its source (date, issue, pull request, meeting record or guide item). Names stay only in the team list (README, `team-and-process.md` §1), the owners of the architecture decisions guide, the meeting records and older changelog entries. Owner columns removed from `features.md` §8.4 and `api-outline.md` §10.2; the assessment's §10 column now names the decision that settles each finding.
- English: Portuguese quotes in `user-workflows.md` and its service names, "teacher", stray spaces, and two false claims in the market analysis (§5.4).

### Corrected after a second check against assignment §5 to §8 (31 October 2026)
- D1 (`architecture.md` §9, `features.md` D1): the demo script assumed the hosted two-attempt profile; with the local profile (one attempt, minimum 4 calls) the circuit opens after the third failed request, so the script has one more request and the counter +3. The 15-minute re-triage after recovery is removed: it contradicted the accepted AI contract (the 30 s deadline is never reset, late results are discarded).
- `api-outline.md`: `suggestedReason` added to the triage object (the reason the operator must see, ADR-005); fallback reasons gain `Unavailable` and `NoEligibleTeam`; every outbound HTTP call is listed; `dataAsOf` used everywhere; SC6 is 15 s.
- `domain-model.md`: the help-request text, the suggestion's reason, the e-mail and the consent fields ([PROPOSED]) are in the model; an event can have no EventAdmin yet (D3 = B). The SVG still needs the same change in draw.io.
- `product-vision.md`: an *Expected community benefit* section (assignment §5.4), the MVP boundary now lists every Must, and §6 answers the Sprint A investor question (assignment §7.1.3).
- `responsible-ai.md`: the baseline numbers, where the AI must beat it (zero urgent misses), and the known limitations and how users are told (assignment §5.6.3).
- Security assessment: retention and consent shown as decided on 26 October 2026, 112 removed (decision of 12 October), ADR-005 and ADR-012 shown as accepted, and a section on the Sprint A skeleton, including the open gap: a rejected help-request text is written to the log by Spring's default handler.
- ADRs: a *Rationale* section in ADR-001, 003, 004, 008 and 009; dated notes that Sprint A runs one service (ADR-010 point 9); ADR-007's open points closed by later decisions; ADR-010 has the measured CI times; ADR-012 lists the dropped Collector/Tempo/Alertmanager stack.
- 18 diagrams: the AI suggests a team too, the DLQ is a panel, Auth & Users has no login, the `infra/` folders that exist, and "from Sprint B" for the independent deployment of each service. Their PNG fallback must be refreshed in draw.io.
- Market analysis: a dated note on the decisions taken since 6 October 2026 (live buses, no Q&A assistant, offline mode a Could); first person removed. Cost estimate: rounding, six databases, Keycloak and observability not priced.
- Survey results (#165) reflected in the deliverables table, the assumptions list and persona P1; product decision 4 (phone location first) is marked as still to reconcile with assessment M-1 and ADR-007.
- `.gitattributes` keeps the evaluation files LF, so their SHA-256 hashes match on Windows; `evaluate.py` reads UTF-8.

### Corrected after merging the split decks (1 November 2026)
- BPMN help-request journey (`.bpmn` and `.svg`): field teams see a routed request in their list by polling, not as a phone alert (US-29, US-31, guide C5); the participant may add a short text; the operator sees the AI's reason (ADR-005). Report journey: the lane is the report reviewer (`Reports.Review`). `user-workflows.md` lists what is not drawn, including the first-aid points shown when consent is declined, sending fails or the rate limit is reached.
- `personas.md` and the deliverables table: P1 is checked against the survey (#165); PE-1 done, apart from the phone location still to reconcile with assessment M-1.
- `Docs/README.md` indexes the three Sprint A decks; the Copilot count is 17 failed attempts on ten PRs up to #174. `team-and-process.md` §1 counts 48 merged PRs (#174).
- ADR-002 and ADR-013 point to ADR-001 *Status* where they say the services are deployed from Sprint A. Professor meeting record: the deck action (P5) ticked, with #165 and #174.

### Not changed
- Older entries of this changelog and the meeting records, except ticking two finished actions and two dated *Update 31 October 2026* notes (meetings of 12 and 22 October).
- Decisions that need the team or their owner; they are listed in the pull request under *Open for the team*.

## [Unreleased] · 2026-10-30 · Student survey results and Sprint A deck (Tiago Teixeira)

**Why:** the report's *Results*, *Limitations* and *Resulting product decisions* were still "TBD" (Sprint 1 deliverable 3; gap review of 8 October 2026, G1), and the Sprint A deck had no owner (meeting with the professor, 22 October 2026, P5). Bruno gave both tasks to Tiago.

### Added
- `Docs/Presentation/Farol_Sprint_A_Presentation.pptx`: 18 slides with every section the professor listed on 22 October 2026 (vision, personas, workflow, domain model, architecture and technology, assumptions and dependencies, costs, prioritised backlog, NFRs, scope of the next sprints, people, methodology, DoR and DoD), plus two slides on the survey results and decisions. Speaker notes in Portuguese.

### Changed
- `problem-opportunity-report-queima.md`, *User Research*: method (Google Forms, 3 to 6 and 30 October 2026, 33 answers, 1 marked invalid; n = 30 for Q2–Q6 and 31 for Q7–Q10; collection closed on 30 October 2026; *Outro* free-text answers excluded), results per question, V1 and V2, what the data says about A2, A3, A4 and root cause 1, limitations, and five product decisions taken from the data. §4 *weak evidence* points to the survey.
- `product-vision.md` §5 and §8: V1 met (87 %), V2 met (2.97), dependent on the answers of 30 October; the survey marked as done; the gap now only names the missing volunteer interview.

### Decided (Tiago, backlog owner, 30 October 2026; to present at the next planning)
- F17 entrance status per gate: Could → Should (80 % waited more than 30 min to get in).
- F11 weak-network mode reopened at sprint planning (battery 48 %, installing 39 % and weak network 32 % are the top barriers).
- F6 help request: ask for the phone's location; if the participant refuses, they mark the place on the venue map (71 % accept it, 26 % only the map).
- Applied in `features.md`: F17 to Should (heading, US-59 and US-60 in R2 "if there is time" and first after US-57/58 in the cut line, board table to sprint C); F11 note says it is reopened as a candidate for Should; F6 note and US-23 ask for the phone's location first, with the map as the fallback. The GitHub Projects fields (priority, size of US-23) still have to follow.

### Merged main (31 October 2026)
- `main` merged (#163 diagrams and corrections, #167 walking skeleton, #169 SonarQube Cloud). Conflict only in this CHANGELOG (both kept, this entry first).
- Deck aligned with them: ADR-005 and ADR-012 shown as accepted (slide 9 and notes); SonarQube in the delivery stack; Ollama reached through WireMock (slide 8); R0 walking skeleton done on 31 October with its narrowed scope (slide 14); the first next step is now the start of Sprint B (slide 18).
- Deck checked again against `main`: "112 first" removed from the core journey (slide 6 and notes; no mention of 112 since 12 October 2026, T5); the walking skeleton keeps its help requests in memory (slide 14 and notes); the architecture notes say only Reports runs today (slide 8); the Copilot review is requested but has not run so far (slide 16 and notes).

## [Unreleased] · 2026-10-31 · Domain model diagram redrawn (#170)

### Changed
- `domain-model.svg` redrawn as an editable draw.io diagram (the `mxfile` source is embedded in the SVG) to match `domain-model.md`, `features.md` §4 and ADR-006: event-defined `Team`, `TeamPermission` and `TeamAssignment` replace the fixed `ResponseTeam` / `ResponseTeamType`; `GlobalRoleGrant` (`FarolAdmin`) and per-event `EventMembership` are shown. The five service boundaries (Auth & Users, Events, Reports, Transports, Badges), the external Porto Digital API, all entities, labelled relations and cardinalities are kept, and venue-map `MapPosition` stays distinct from the geographic `GeoPosition` of bus observations.
- `domain-model.md` status note and an ADR-006 addendum record the redraw. They claim no new team vote and no runtime implementation.

### Unchanged
- The open product decision (default team when two teams handle the same category) is shown in the diagram as an open note. No routing tie-break rule was invented; production scope and application code are untouched.

## [Unreleased] · 2026-10-31 · SonarQube Cloud CI (#168)

### Added
- Separate SonarQube Cloud job for trusted PRs into main and main analyses: pinned Maven scanner, measured JaCoCo XML coverage and quality-gate wait/failure. Existing container CI remains in place.
- Owner activation guide with GitHub variables/secret, main baseline, automatic-analysis setting and explicit fork/Dependabot limits. Missing configuration fails visibly. After owner setup, run 41202153038 attempt 2 completed authenticated PR #169 analysis with quality gate PASSED; activation evidence is linked in the guide.

### Corrected
- ADR-010 and decisions-guide addendum record Tomás's Sonar request and public repository; correct the blanket private-project pricing claim. Application delivery remains local; full security/style checks and branch-protection activation remain separate work.

## [Unreleased] · 2026-10-31 · Deliver minimal executable skeleton (#166)

### Added
- One Java 21 / Spring Boot 4.0.9 Reports service, diagnostic OpenAPI contract and real random-port HTTP test; multi-stage Dockerfile, loopback-only Compose deployment and CI build/test/container smoke on every PR.
- Ignore rules for local env, Python caches, backups and Maven output; repeatable R0 commands and an actual branch execution record.
- Swagger UI at `/swagger-ui.html` loads the existing handwritten `/openapi.yaml`; HTTP/CI checks cover the UI, configuration and packaged contract.
- At Tomás's request, the meaningful R0 slice now creates/reads synthetic help requests in memory, with fixed demo identity/event and NotTriaged state. Demo routes require the explicit demo profile; status remains a health check. Production persistence/auth/outbox and US-23/24 acceptance stay in Sprint B.

### Corrected
- Reopened #58/#148: prior Markdown-only merges were documentary delivery, not runnable software. The corrective PR closes only #166 and leaves those runtime issues open for reviewed evidence.
- ADR-005/012 now record Accepted architecture based on the existing guide/NFR agreement from 26–27 October; Tiago's J1 approval is explicitly timeout/circuit policy, not model/telemetry validation. K2/privacy and runtime/SLO evidence remain pending.
- Narrowed Sprint A R0 to one endpoint/test/service. The full Keycloak/gateway/web/database/outbox/broker stack and full ADR-010 pipeline remain Sprint B increments; no cloud provisioning or complete application delivery is claimed.

## [Unreleased] · 2026-10-30 · Diagrams and false claims corrected (#161, Bruno Lopes)

**Why:** a review of the documentation against `main` and GitHub found diagrams that no longer followed the decisions in force (the local AI profile of 27 October 2026, WireMock in front of the local AI, J4) and process claims that GitHub does not show (branch protection, CI runs, the Sprint A dates, direct pushes). Each claim was checked again on 30 October 2026.

### Changed
- `process-view-level-{1,2,3,4}-help-request`: the AI call has one attempt and no retry; the branch labels are "[AI unavailable]", "[AI timeout or error]" and "[Timeout or error]"; the arrows are "[HTTP, timeout, one attempt]" (level 3) and "[HTTP, timeout, one attempt, circuit breaker]" (level 4). Aligned with `architecture.md` §9.1 (local AI, accepted on 27 October 2026), guide J1 and K1, NFR-11, and the AI plan (Ollama on `http://ollama:11434`, private network). The broker's "Reject, 4 attempts with backoff" is unchanged.
- `physical-view-level-{2,3}` and `mapping-logical-physical-level-{2,3}`: Reports → WireMock → Ollama (`HTTP (proxy)`) replaces the direct Reports → Ollama link; WireMock is the simulator "for Porto Digital and the AI provider"; the mappings link the logical AI provider to WireMock, as for Porto Digital. The hosted provider stays as the alternative. Aligned with guide J4 (confirmed on 26 October 2026, #155), `architecture.md` §9.2 and NFR-31.
- `local-delivery.md` §1: WireMock is in front of the local AI; the `ai` container is Ollama with `qwen3:4b` (guide K1). §8: D1 is shown with a WireMock stub, as in the demo script (`architecture.md` §9.3).
- Branch protection notes in `Docs/README.md` (§1 and §6), `team-and-process.md` (§3 rules table and §4), ADR-010 point 8 and guide H8: not active yet, with the action for Tomás, the repository owner (agreed on 8 October 2026). The H8 decision is unchanged.
- `2026-10-22-professor-meeting.md`: Bruno's two diagram actions ticked, with a note. `physical-view-level-3` shows six databases, not five (five services and Keycloak, ADR-003), and no diagram mentions a mobile app (#157, #55).

### Corrected
- ADR-010 point 8 said branch protection was "Active on `main`". The GitHub API returns `protected: false` for `main`.
- `local-delivery.md` §7 said the smoke checks "run in CI … on every push to `main`". No CI workflow exists yet: the only workflow is `conventions.yml`, and it runs only on pull requests (`gh run list`). Now written in the future tense, once `ci.yml` exists (ADR-010 point 9).
- `team-and-process.md` §3 said Sprint A ran "Until the review on 12 October 2026". The *Sprint A* milestone is due on 1 November 2026, and Sprint B starts on 2 November; 12 October was the Sprint 1 presentation.
- `team-and-process.md` §4, and the entry *2026-10-08 · Sprint 1 presentation artifacts* below, said `5ef2c4a`, `3a4ba04` and `e853854` were pushed directly to `main`. They were not: `5ef2c4a` is the commit of PR #1 and `3a4ba04` its merge commit, and `e853854` is the first commit of PR #21 (`gh pr view 1`, `gh pr view 21`, `git log --first-parent`). Every commit on `main` came through a PR, except the initial commit. Protection is still off.
- The entry *2026-10-23 · Local delivery and demo procedure* below put WireMock in front of "a hosted AI provider". It is in front of the local Ollama container (guide J4).

### Not changed
- The older entries of this changelog and the meeting records: the corrections are recorded here.
- `adr/0011-deployment-and-infrastructure.md` point 5 ("CI still builds and tests the images") is a decision, not a status.
- `architecture.md` §7 still describes the AI provider with "Timeout, retry and circuit breaker" and **[PROPOSED for review]**, against §9.1. Left for the documentation clean-up.

## [Unreleased] · 2026-10-29 · Assessment retention aligned with the NFRs (#159, António Guerra)

**Why:** the Security and Privacy Assessment still had its own proposal of 25 October 2026: application logs 14 days, traces 7 days, no backups. The team decided other values for NFR-19 and NFR-13 (non-functional requirements §5, 26 October 2026), and the telemetry ones changed again with the simplified observability plan (#153, 27 October 2026). The decisions guide (D5, G7) already had them.

### Changed
- `security-and-privacy-assessment.md`:
  - Summary and §7: retention is decided, no longer **[PROPOSED]**. Container logs rotated at 10 MiB × 2 files, sanitised log exports deleted within 14 days, metrics 1 day or 512 MiB, no traces stored. A dump of the six databases before every demo and every update, each kept at most 30 days.
  - §7: what restoring a dump means. Data deleted after the dump comes back, accounts included; accepted while the data is synthetic.
  - §3: the logs row names Docker and Prometheus, with no traces; new row for the database dumps.
  - §9: the backup laptop also needs full-disk encryption, and dumps are never committed or copied elsewhere.
  - §10, finding 13: decided; the clean-up jobs stay in Sprint C. §12: "No backups" replaced by the limits of the dumps.
  - Status and sources: update date; the NFRs, `local-delivery.md` and the observability plan added as sources.

### Not changed
- `non-functional-requirements.md` §5 keeps "logs 14 days, traces 7 days" in its 26 October 2026 entry: it records what was validated that day, and the later entries of the same section replace it.

## [Unreleased] · 2026-10-26 · Porto Digital simulator with recorded responses (#155, António Guerra)

**Why:** the professor asked for a simulator of the Porto Digital API, or recorded real responses, under the team's control (21 and 22 October 2026). Guide J4, owned by Guerra, had WireMock as Tiago's proposal (#43) waiting for confirmation. Real responses were recorded on 25 October 2026 to check whether WireMock can replay them as Transports will call it.

### Decided
- **J4: WireMock** is the simulator of the Porto Digital API, confirmed by Guerra, owner of J4. Evidence: the stubs below, played on WireMock 3.13.2.

### Added
- `infra/wiremock/recordings/porto_bus_responses_20261025.zip`: 300 real responses of the whole-city query (`q=vehicleType==bus&limit=1000`), Sunday 25 October 2026, 15:15–20:14 UTC, about one a minute with no gaps, and `manifest.csv` with the SHA-256 of each. 89–118 STCP buses per response; no invalid entries; no personal data (the driver's shift is always `na`).
- `infra/wiremock/scripts/convert_porto_digital.py`: turns the zip into stubs. It keeps only the buses within 2 km of the Queimódromo (`41.1724,-8.6841`, OpenStreetMap), as `georel=near;maxDistance:2000` would; renders each `observationDateTime` as `{{now offset='-N seconds'}}` with the bus's recorded age, so the data passes the 5 min freshness limit whenever it is replayed; and chains the snapshots as a WireMock scenario where each answers two calls, so the buses move at their real speed with the 30 s import. Same output on every run.
- `infra/wiremock/mappings/porto-digital/` (600 mappings) and `infra/wiremock/__files/porto-digital/` (300 bodies, 2–13 buses and about 9 KB each), generated from the zip.
- `infra/wiremock/scripts/check_porto_digital.py`: plays the whole scenario on a running WireMock and checks every answer against the zip. Run on 26 October 2026: all 600 calls right (snapshot and order, 2 km, freshness, each bus within 3 s of its recorded age), the loop back to the first snapshot, the percent-encoded query, 404 for another point, another distance and the whole-city query, and the scenario reset; median latency 45 ms.
- `infra/wiremock/README.md`: what Transports must send, how the replay works, how to regenerate and check, where the recordings come from, and the limits.

### Changed
- `architecture-decisions-guide.md`: J4 ✅ with the evidence; J2's status, owners table, *Feito* and *Em aberto* item 1 updated; status date.
- `architecture.md` §9 and §9.2 (recorded responses), §12 (technology table): WireMock confirmed.
- `ADR-008` (status and decision 4) and `ADR-004` (open points): the simulator tool is resolved.
- `local-delivery.md` §1: the `wiremock` container's root is `infra/wiremock/`; §9: the J4 open point removed.
- `features.md` §3.1, D1 and D2: WireMock is the simulator, no longer a proposal.
- `2026-10-22-professor-meeting.md`: Guerra's J4 action ticked.
- `security-and-privacy-assessment.md` §10, finding 5: done.

### Not changed
- The D2 failure stubs (503, timeout, invalid data for US-42 and US-43): written by the tests themselves and added by the presenter through the admin API during the demo (`local-delivery.md` §8).
- `infra/compose.yaml` does not exist yet (walking skeleton, #58); until then the README shows how to run WireMock on its own.
- The Porto Digital terms of use and attribution are not checked yet; the repository is private (guide H8).
## [Unreleased] · 2026-10-27 · Account deletion and data ownership (#135, Bruno Lopes)

**Why:** guide D7 was the last open data decision. The team needs to know whether account deletion (F2, US-05) is in the MVP and how a deleted user's data leaves each service. ADR-006 had fixed the flow, but left what each service does on `UserDeleted` to D7, and the assessment's proposal (§7) said Transports does nothing, while the outline has it consuming `UserDeleted`.

### Changed
- `architecture-decisions-guide.md`: D7 decided (✅). Account deletion is in the MVP: US-05 is Must (R2), and the GDPR gives the right to erasure (NFR-19). Also updated the flow, the per-service actions and what stays open; *Próximos passos*; status date.
- `api-outline.md`: §2 has the deletion flow in five steps: `422` for the last EventAdmin and for the last `FarolAdmin`; account disabled at once with `UserStatusChanged`; Keycloak, then Auth & Users, then `UserDeleted` through the outbox; a tombstone with only the `sub` in every service. §1.4: no just-in-time account for a deleted `sub`. §7.4: what each consumer of `UserDeleted` deletes or anonymises; `UserStatusChanged` is also published at the deletion request; `ReportConfirmed` and `ReportUnconfirmed` with no reporter are ignored by Badges.
- `security-and-privacy-assessment.md` §7: the per-service table is decided and no longer **[PROPOSED]**. A deleted user's help requests and reports lose their text and map point at once, not after 30 days; open help requests are closed; Transports deletes its membership copies.
- `adr/0003-database-and-data-ownership.md`: decision 5 (each service deletes or anonymises its own data and keeps a tombstone); open point closed.
- `features.md` §4.1: the last EventAdmin cannot delete their account either.

### Not changed
- `architecture.md` and the diagrams: the *account deletion [Admin API]* arrow from Auth & Users to Keycloak is already right.
- `domain-model.md`: the pending deletion is a state of `AccountStatus`, whose values the model does not list.
- Retention and backups (guide D5), out of scope; dead-letter messages and Keycloak login events that mention the `sub` expire within the D5 periods.

### Merged
- `main` merged (#133 architecture diagrams). Conflicts in this CHANGELOG (both kept, this entry first) and ADR-003 *Open points* (PostgreSQL servers closed from `main`, account deletion closed from this branch).

## [Unreleased] · 2026-10-27 · Architecture diagrams updated (#133, Bruno Lopes)

**Why:** the diagrams still showed the React Native app (removed on 22 October 2026, #125), had no API gateway or Keycloak (ADR-006, ADR-013) and showed a cloud platform still to choose. The professor asked for physical level 3 with the databases (meeting of 22 October 2026; guide *Em aberto* item 5).

### Changed
- **Physical view:** levels 1–3 show the local delivery (ADR-011, `local-delivery.md`). Level 3 has one machine with the web app, the API gateway, Keycloak, the five services (one instance each), RabbitMQ, WireMock and one PostgreSQL container with six databases, one user each (five services and Keycloak, Keycloak's marked third-party); the optional local AI model (K1) and Prometheus/Grafana (ADR-012) are dashed; a browser (phone or laptop) outside the machine; the AI provider and Porto Digital reached through WireMock. No ports and no HTTPS note (kept in `local-delivery.md`).
- **Logical view:** no mobile app; one web app with phone and laptop pages used by all five personas (level 3: one *User* Person, also in its two mappings); API gateway (Spring Cloud Gateway) without `[PENDING]`; Keycloak and its database as containers from level 2 (not external, so not in level 1); account deletion through the Admin API. The web app is opened at level 3 (`logical-view-level-3-web`): level 3 with the phone and laptop pages, data and polling, login (`oidc-client-ts`) and the API client in place of its box.
- **Implementation view:** the web app is `frontend/` itself (guide H2, ADR-010), `backend/gateway/` added, `infra/` holds the Compose file, the Keycloak realm and the PostgreSQL init script; "deploys" removed (local delivery). `implementation-view-level-3-web` is level 3 with `frontend/` opened into `pages/`, `data/`, `api/` and `auth/` (layout still `[PENDING: Tomás]`); event contracts are `contracts/events/` (one JSON Schema per event, `spec-driven-development.md` R3).
- **Process view, help request:** the request goes through the gateway (JWT, rate limit); the event carries only the request id and triage reads the request from Reports' database (assessment M-5); outbox every 1 s; an AI failure ends in the "Not triaged" fallback and an acknowledgement, while a processing failure gets 4 attempts (1 s, 2 s, 4 s) and then the dead-letter queue, moved back by hand (`architecture.md` §6).
- **Process view, transports:** web app instead of mobile app; import every 30 s and freshness limit 5 min (J1); bus positions and event shuttles instead of "regular lines" (ADR-008, API outline §5).
- **Role names** in every diagram: Field-team member, EventAdmin, FarolAdmin (`features.md` §4).
- **Mappings** rebuilt from the updated views; logical → physical links the AI provider and Porto Digital to WireMock and to the real system.
- `architecture.md` §14 without the mobile links and the *TO ALIGN* notes; §2 explains why Keycloak is not in the system context. ADR-009: 32 diagrams, physical view and identity-provider open points closed. ADR-003: one PostgreSQL server with six databases (open point closed). Guide *Em aberto* item 5 ✅.
- **Pending markers checked against `main`:** the AI provider is the local Ollama model (qwen3:4b, guide K1 ✅); in the physical view a hosted provider is dashed as the alternative, behind WireMock. Prometheus and Grafana only (#153), optional `observability` profile, without `[PENDING]`. WireMock stays without a marker (confirmed for J4 with the NFRs, #139). The only `[PENDING]` left is the `frontend/` folder layout.
- **Physical view, levels 2 and 3** (and logical → physical): each container shows its name first in bold and *Docker container* after it.
- **Every diagram** re-exported with draw.io so the content is centred, with equal margins.
- `architecture.md` §14 links the *3 web* diagrams; the system-context sketch and the *Not drawn* note no longer say `[PENDING]` for the AI model and observability. ADR-009: level 4 per service, the web app at level 3; only the `frontend/` layout marker left.

### Added
- `logical-view-level-3-web`, `implementation-view-level-3-web` and `mapping-logical-implementation-level-3-web`.

### Removed
- `logical-view-level-4-mobile`, `implementation-view-level-4-mobile` and `mapping-logical-implementation-level-4-mobile`.
- `logical-view-level-4-web`, `implementation-view-level-4-web` and `mapping-logical-implementation-level-4-web` (replaced by the *3 web* diagrams).

### Merged
- `main` merged (#123 API outline, #127 versioning, #129/#130 local delivery, #131/#132 ADR-010, #145 AI triage coverage, #58/#150 walking-skeleton decisions, #148/#151 local observability, #149/#152 AI evaluation, #153 simplified local demo tools). Conflicts in this CHANGELOG (both kept, this entry first) and the guide (*Em aberto* item 4 from `main`, item 5 ✅ from this branch).
- `main` merged again (#139 NFR list). Conflicts in this CHANGELOG (both kept, this entry first) and the guide (*Em aberto* item 5 from this branch, item 6 from `main`, marked merged). K1 (✅ Ollama + qwen3:4b) and I1 (✅ stack) are now closed in the guide, so the diagrams and `architecture.md` drop the *to review: K1* marker.

## [Unreleased] · 2026-10-24 · Non-functional requirements list (#137, Tiago Teixeira)

**Why:** in the meeting with the professor on 22 October 2026 the NFRs were *missing as one list* for the Sprint A deck (*Presentation contents*); the action was Tiago's.

### Added
- `Docs/Product/non-functional-requirements.md`: 34 NFRs in one table (ID, ISO/IEC 25010 category, requirement, measurable target, how it is verified, source), collected from the architecture drivers, the success criteria SC1–SC11, assignment §6, the degraded modes D1 and D2, ADR-004, ADR-005, ADR-008, ADR-011, ADR-012 and the architecture research. Values from the open PRs #52 (resilience, #43) and #47 (identity and gateway, #46) are marked as pending those PRs; targets that do not exist yet are **[PENDING]** with their owner. Open points at the end.

### Changed
- `Docs/README.md`: the page added to the Product row.
- `architecture.md` §1: link to the NFR list.
- `2026-10-22-professor-meeting.md`: NFR row of *Presentation contents* and Tiago's NFR action ticked.

### Decided (Tiago, 24 October 2026)
- Success-criteria targets SC1, SC2, SC4, SC6 and SC11 confirmed (`product-vision.md` §5), and the report rate limit of US-48 (`features.md`).
- **SC6 raised from 10 s to 15 s**, so the 10 s polling of guide J3 fits; US-44 and US-45 (*within 15 s*) and NFR-04 updated.
- Outbox alert: oldest pending row above **60 s for 2 min** (NFR-34; `observability.md` alert table; `architecture.md` §6 in PR #52).
- Accessibility (NFR-25): **WCAG 2.1 AA** on the main pages, owner Tiago.
- Availability and recovery measured locally (NFR-12, NFR-13); weak-network mode stays out while F11 is a Could.
- NFR-15, NFR-17 and NFR-18 take their values from ADR-006 and ADR-013 (identity and gateway, merged with #47 on 24 October 2026) instead of the open PR.

### Merged a third time and aligned with the simplified plans (27 October 2026)
- `main` merged (#131 CI/CD strategy, #153 simplified local demo tools and local AI). Conflicts: this CHANGELOG (both kept, this entry first); `architecture.md` §9.1 (the local AI row and its *why* bullet from #153, plus the hosted alternative); the guide's I1–I3, K1–K2 and *Feito* (rows from `main` with the confirmations of 26 October added).
- Tiago keeps the NFRs following Tomás's plans (`non-functional-requirements.md` §5): **NFR-11** takes the local AI profile (response 20 s, one attempt, slow above 16 s, at most 5 s waiting, start only with ≥ 23 s left) instead of 10 s and 2 attempts; **NFR-20** Ollama with `qwen3:4b`, no hosted fallback; **NFR-33** only Prometheus and Grafana, correlation IDs instead of tracing; **NFR-34** three Grafana alerts, the other signals as dashboard and acceptance checks; **NFR-19** metrics 1 day or 512 MiB, no traces stored.
- `architecture.md` §9.1: the local AI profile accepted by Tiago on 27 October 2026; the hosted row no longer says *to confirm with K1*. Guide: J1 and J2 status, the J1 table (hosted AI and Keycloak rows) and the local AI profile no longer wait for K1, E1 or Guerra's J4 confirmation; D5 takes the new telemetry retention.
- Not changed: ADR-005 and ADR-012 keep *Proposed* until the team review the plans ask for; the Security and Privacy Assessment §7 still says logs 14 days and traces 7 days (Guerra).

### Aligned with Tomás's plans (26 October 2026)
- NFR-19, NFR-20, NFR-33 and NFR-34 follow the merged observability plan (#148) and AI evaluation plan (#149), which Tiago chose as the reference: traces 24 h, container logs rotated at 10 MiB × 2 with exports deleted within 14 days, metrics 7 days or 2 GiB; Tempo, Collector and Alertmanager in the stack; the alert rules of the plan §4 (create-failure alert dropped; useful triage, urgent failure, missing telemetry and stale transport added); local Ollama for now, final choice through #149. Recorded in `non-functional-requirements.md` §5 and in guide D5, I1, I3 and K1.
- Not changed: the Security and Privacy Assessment §7 still says logs 14 days and traces 7 days (Guerra).

### Merged again (26 October 2026)
- `main` merged (#58 walking skeleton, #123 API outline, #127 versioning, #129 local delivery, #148 observability plan, #149 AI evaluation plan). Conflicts: this CHANGELOG (both kept, this entry first); `observability.md` (outbox row from this PR); the guide's header, G4–G7, I1–I3, *Feito* and *Em aberto* (rows from `main` with the confirmations of 26 October added; J4 and the Keycloak J1 values no longer open).
- `local-delivery.md` is now in `main`: NFR-13 and NFR-30 link it instead of PR #130, and the PR #130 open point is removed. NFR-13 and guide G7 say, as `local-delivery.md` §6 does, that on disk loss the last dump is recovered and what came after it is lost (no RPO guaranteed). Guide D5: retention and local backup decided, backup in production still 🔮.

### Validated with the team (26 October 2026)
- Tiago went through every **[PROPOSED]** target with Tomás, Guerra and Bruno; all confirmed (`non-functional-requirements.md` §5): NFR-03 (≥ 95 % in 30 s over 1 h; **abstentions count as misses**, also on a request with no text), NFR-06, NFR-11 (AI call values, whatever model K1 picks), NFR-12, NFR-13 (rollback and restore targets), NFR-19 (help-request consent, account data, retention periods), NFR-31 (WireMock) and NFR-33 (observability stack).
- Then the items that had no value: **NFR-13** backup as in PR #130 (dump of the six databases before every demo and update, kept at most 30 days; disk-loss RPO is the last dump); **NFR-30** the procedure and smoke test of PR #130, with no time limit; **NFR-34** the six other alerts of the observability research, on the demo machine's Grafana only, no spend alert; **NFR-20** local Ollama for now (K1), so no hosted-provider review. No NFR target is left open.
- `architecture-decisions-guide.md`: D5 (retention and backup), E5, G6, G7, I1, I2, I3, J4 and K1 record the confirmation; *Feito* and *Em aberto* updated.
- `architecture.md` §9.1: the AI values are recorded as confirmed (NFR-11) with local Ollama for now (K1); if the model needs more than 10 s on the demo machine, Tomás and Tiago review them. §9.2 and the technology table (§12): WireMock confirmed for J4. The ADR-012 dashboard is no longer called *proposed* in §9.1–§9.3.
- `architecture.md` §9.1, identity provider row: Keycloak in the local Compose (E1, ADR-006) instead of *only if external* and *mocked authentication*; the key timeouts (connect 2 s, response 3 s, no retry or circuit breaker) confirmed with Guerra on 26 October 2026. The guide's open action *J1 values for Keycloak with E1* (Tiago) is removed.
- Not changed: ADR-005, ADR-012, the observability research and the Security and Privacy Assessment (its §7 still says *no backups in the MVP*) still mark these values as proposed; their owners update them.

### Merged (26 October 2026)
- `main` merged (#43 resilience, #134 cost estimation, #138 board, #141 gateway limits, #143 Security and Privacy Assessment, #145 triage coverage). Conflicts in this CHANGELOG (both kept, this entry first) and in the *Presentation contents* of `2026-10-22-professor-meeting.md` (costs and backlog rows from `main`, NFR row from this PR).
- On-time AI triage: Tomás aligned ADR-005 and the observability research at **≥ 95 % within 30 s** over a one-hour window (#145). NFR-03 now links that definition, and the open point on 90 % vs 95 % is removed.
- Resilience values (#43, PR #52 merged on 25 October 2026): checked against `architecture.md` §6, §9.1 and §10.1, all unchanged. The *(PR #52)* marks and their *otherwise [PENDING]* removed from NFR-02, NFR-04, NFR-05, NFR-07, NFR-08, NFR-10, NFR-11, NFR-17, NFR-31 and NFR-34, with links to those sections instead of the PR; the AI values of NFR-11 stay to confirm with K1 (Tomás), as in §9.1. The *Merge PR #52* open point removed.
- NFR-19 takes the **[PROPOSED]** retention periods, help-request consent and account data of the Security and Privacy Assessment (#143, §6–§8): help-request content 30 days after the event closes, logs 14 days, traces 7 days, Keycloak login events 30 days. Its open point now says they wait for the team's review.

## [Unreleased] · 2026-10-23 · CI/CD strategy (#131, Bruno Lopes)

**Why:** close guide H4–H8 in one ADR, so the walking skeleton (R0) builds the pipeline from it (assignment §8.4, §8.5; ADR-011 point 5).

### Added
- `adr/0010-cicd-strategy.md`: `conventions.yml` kept (Dependabot PRs exempt) plus one `ci.yml`. PRs run build, unit and Testcontainers integration tests, Checkstyle, ESLint, the web build and gitleaks; pushes to `main`, tags and manual runs also build the images with Compose, scan them with Trivy and run the `local-delivery.md` smoke test on the runner. Documentation-only and draft PRs skip the code jobs, and older runs of a PR are cancelled, to save the private repository's Actions minutes. Tags run the same pipeline and nothing is published (no registry, no secrets, `contents: read`). Dependabot monthly grouped updates. Required checks: **Conventions** and **CI**. R0 implements all of it; alternatives (everything on every PR, a `dev` branch, GHCR, artefacts, self-hosted runner, paid scanners) recorded.

### Changed
- `architecture-decisions-guide.md`: section H closed (H4–H8 ✅, H6 does not apply); status date; *Próximos passos* (done, Bruno's open items, walking skeleton).
- `architecture.md` §10, §12 and §13 (ADR-010 *Accepted*, linked). `ADR-011` status and point 5: CI runs the smoke test on its own runner. `Docs/README.md`: ADR-010 in the index; §6 names the two required checks.
- `definition-of-ready-and-done.md`: the "deployed to the shared environment" item now asks for a green pipeline on `main` (delivery is local).

### Not changed
- No workflow file: `ci.yml`, `dependabot.yml` and the Dependabot exemption in `conventions.yml` belong to the walking skeleton (Tomás). The real job durations are measured there.

### Aligned with `main` (26 October 2026)
- **API gateway** (ADR-013): built and tested like the services (`backend` matrix); `delivery` builds seven images and the CI smoke test also checks that the gateway answers `401` without a token.
- **Security assessment, finding 12 (T18):** ADR-010 point 7 and guide H8 say that Dependabot and Trivy answer it; Guerra marks it in the assessment.
- **R0 scope** (point 9) marked as a proposal to agree with Tomás; guide *Em aberto* item 4 says the same.

### Merged
- `main` merged (#43 resilience, #46 identity and gateway, #125 mobile app removed, #134 operating cost estimation, #138 board, #141 gateway limits, #143 security and privacy assessment). Conflicts in this CHANGELOG (both kept, this entry first), `Docs/README.md` (ADR-010 added to main's *Technical* row) and the guide (status date, H9 and *Feito*/*Em aberto* from main; H4–H8 and the pipeline item in *Feito* from #131; H6 and H7 removed from Bruno's areas).
- `main` merged again (#127 versioning, #129 local delivery, #123 API outline, #145 AI triage coverage, #58 walking-skeleton decisions). Conflicts in this CHANGELOG (both kept, this entry first), `Docs/README.md` (ADR-010 added to main's *Technical* row), `ADR-011` (status and points 2–4 and 6 from #129; point 5 from #129 with the CI sentence from #131), `architecture.md` §12 (CI/CD bullet and row from #131, versioning bullet and row from #127) and §13 (ADR-010 row from #131, ADR-011 row from #129), and the guide (H4–H6 and H8 from #131; H7 from #127 with the CI sentence from #131; *Em aberto* items 1 and 2 from main, item 4 from main plus the pipeline). `local-delivery.md`, the research overview and the cost estimation now link ADR-010 instead of calling it not written.
- `main` merged a third time (#153 simplified local demo tools). Conflict only in this CHANGELOG (both kept, this entry first).

## [Unreleased] · 2026-10-26 · Simplify local demonstration tools (#153)

### Changed
- At Tomás's request, reduce local observability to Prometheus/Grafana, Actuator health/metrics and correlated Docker logs. Grafana-managed rules replace the separate Alertmanager; Collector/Tempo and distributed tracing become optional future extensions. Assignment §6.7's correlation-or-trace requirement is mapped to concrete minimum demo evidence.
- Keep one Ollama/model and one evaluation on the existing 20/80 dataset split; repeated/cross-provider/concurrency studies and a new blinded dataset are optional extensions. Preserve label/reason review, human control and the 95%/30 s and SC5 targets.
- Remove the fixed 24 GiB machine planning assumption from demo acceptance; use and measure the existing local machine. No runtime, capacity or quality result is fabricated; team review remains required.

## [Unreleased] · 2026-10-26 · Complete walking-skeleton and local delivery decisions (#58)

### Changed
- Replaced the broad draft plan with the concrete Scenario A-style thin slice from the supplied course slides: fixed synthetic request, real persistence and displayed stored state; AI/dispatch/transport business functionality remains in later increments.
- Answered G1–G7, F2 and C1: local Compose, no cloud region/provisioning, dev/test/demo isolation, local React/RabbitMQ, six owned databases including Keycloak, tag-based delivery and consistent dump/rollback procedure. Retained the original cloud/cost evidence.
- Defined the minimum R0 cut, endpoint/data/smoke contract, resource planning budgets and recovery targets. No runtime, model or measured sizing result is fabricated; executable #58 remains open for evidence.
## [Unreleased] · 2026-10-23 · Local delivery and demo procedure (#129, Bruno Lopes)

**Why:** delivery is local only (#53). The team needed one written procedure to start, update, roll back, check and demonstrate the system before the walking skeleton is built (guide G4–G7 and H5).

### Added
- `Docs/Technical/local-delivery.md`: one `infra/compose.yaml` with `ai` and `observability` profiles; one PostgreSQL instance with five databases and five users; `infra/.env.example` versioned and `infra/.env` ignored; synthetic demo data from demo-only Flyway migrations; only `docker compose` commands (no script or Makefile) to start, update, replace one service, roll back (build the previous tag, guide H7) and reset; a manual smoke-test checklist (containers healthy, web app opens, one RabbitMQ round trip); `pg_dump` of the five databases before every demo and update; demo on a team member's laptop with a backup laptop, phones on the laptop's LAN IP over plain HTTP; D1, D2, broker and service outages shown with `docker compose stop`, always using the J4 simulator.

### Changed
- `architecture-decisions-guide.md`: G4–G7 and H5 decided (Bruno defines, Tomás applies in the walking skeleton); owners table, status date and *Próximos passos* updated. The RTO and the minimum RAM are measured with the walking skeleton.
- `ADR-011`: status and points 2 and 4–6 now state the decided procedure. One PostgreSQL instance instead of separate containers. The mobile app line is replaced by phones opening the web app (#125).
- `architecture.md` §10, §12 and §13: link the procedure and summarise it.
- `deployment.md` (G6): the five-PostgreSQL-containers suggestion is marked as not taken.
- `2026-10-22-local-deployment-clarification.md`: follow-up line. `Docs/README.md`: the procedure in the index.

### Not changed
- D5 (retention and backup) stays deferred: the dumps only cover the synthetic demo data. Running the smoke test in CI belongs to ADR-010 (Bruno, not written yet).

### Aligned with `main` (26 October 2026)
- **Gateway and Keycloak** (ADR-013, ADR-006) added to the Compose file; the `web` container no longer proxies `/api/`: the app calls the gateway and Keycloak directly. **Six databases** on the one PostgreSQL instance (Keycloak's added), dumped before every demo; one RabbitMQ user per service.
- **Ports:** only the gateway, Keycloak and the web app reach the network (ADR-013); RabbitMQ management, WireMock's admin API and Grafana are published on `127.0.0.1` only; full-disk encryption on the demo laptop (assessment §9).
- **HTTPS for the phones left open for Guerra** (assessment §9, finding 2): over plain HTTP the PKCE login fails off `localhost` and tokens are readable on the network. The mkcert and device-mode proposals are listed; until Guerra decides, the phone pages are shown in device mode on `localhost`.
- **WireMock** (#43, J2; J4 proposal) replaces the generic simulator, in front of Porto Digital and a hosted AI provider; D1 and D2 shown with its failure stubs.
- **Smoke test:** the gateway answers 401 without a token; login works (on a phone once HTTPS is decided).
- **H6 closed** (✅): with no registry there is nothing to publish and no publishing credential.
- `ADR-011` points 2 (eleven containers, ports, HTTPS open), 5 and 6; guide G4, G5, G6, G7, H6, *Feito* and Bruno's areas; `architecture.md` §10 and §12; `features.md` §8.2 no longer says every merge to `main` is deployed.

### Merged
- `main` merged (#43 resilience, #46 identity and gateway, #125 mobile app removed, #138 board, #141 gateway limits, #143 security and privacy assessment). Conflicts in this CHANGELOG (both kept, this entry first), `Docs/README.md` (procedure added to main's *Technical* row), `architecture.md` §10 (procedure from #129, gateway and Keycloak sentence from main) and the guide (status date, G3, Guerra's row and *Em aberto* from main; G4–G7, Tomás's row and the procedure in *Feito* from #129; G4–G7 removed from Tomás's areas, local delivery added to Bruno's).
- `main` merged again (#134 operating cost estimation). Conflicts in this CHANGELOG (both kept) and the guide's *Feito* (both items kept). The cost estimation's two `local-delivery.md` mentions, marked "proposed in #130", are links again.
- `main` merged a third time (#145 AI triage coverage, #124 API outline). Conflicts in this CHANGELOG (both kept, this entry first), `Docs/README.md` (local delivery and API outline both in the *Technical* row) and the guide's *Em aberto* (item 2 from main; G4–G7 out of Tomás's areas, C8 and H6 out of Bruno's).
- `main` merged a fourth time (#128 versioning). Conflicts in this CHANGELOG (both kept, this entry first), `architecture.md` §12 (local delivery sentence from #129, versioning bullet from main) and §13 (ADR-010 row from main, ADR-011 row from #129), and the guide (H5 and H6 from #129, H7 from main; *Feito* keeps both items; Bruno's areas now only D7).

## [Unreleased] · 2026-10-23 · Versioning and release tags (#127, Bruno Lopes)

**Why:** close guide H7 so the pipeline (ADR-010) and the local delivery (ADR-011) know which version a build is and how to go back to an earlier one.

### Changed
- `architecture-decisions-guide.md`: H7 ✅. One SemVer version for the monorepo, annotated tag `vX.Y.Z` on `main`, images `farol-<service>:X.Y.Z` (other builds `dev`); 0.x during the sprints (`v0.1.0` Sprint A, `v0.2.0` Sprint B, `v1.0.0` Sprint C), PATCH only to fix a release already demonstrated, tagged on `main` with no release branches; git tags only, no registry and no GitHub Releases; release notes in this CHANGELOG. *Próximos passos*: H7 moved to done.
- `architecture.md`: versioning in §10 and §12; ADR-010 row in §13 says it includes versioning.

### Not changed
- No new ADR: versioning goes into ADR-010 (CI/CD), still to be written. H6 stays open, although with no registry there are no images to publish.

### Aligned with `main` (26 October 2026)
- **API gateway** (ADR-013): versioned with the services and the web app, so seven images of ours share the version.
- **Third-party images** (Keycloak from ADR-006, PostgreSQL, RabbitMQ, WireMock from #43, the observability stack): not versioned with Farol; exact versions pinned in the Compose file (ADR-011, point 4), changed only in a PR.
- **Releases:** `v0.1.0`, `v0.2.0` and `v1.0.0` are R0, R1 and R2 of `features.md` §8.2.
- Same changes in `architecture.md` §10 and §12.

### Merged
- `main` merged (#43 resilience, #46 identity and gateway, #125 mobile app removed, #138 board, #141 gateway limits, #143 security and privacy assessment). Conflicts in this CHANGELOG (both kept, this entry first) and the guide (status date and *Em aberto* from main, H7 removed from Bruno's areas; H7 added to *Feito*).
- `main` merged again (#134 operating cost estimation, #145 AI triage coverage). Conflicts in this CHANGELOG (both kept, this entry first) and the guide's *Feito* (both items kept).
- `main` merged a third time (#124 API outline). Conflicts in this CHANGELOG (both kept, this entry first) and the guide's *Em aberto* (item 2 from main; C8 and H7 both removed from Bruno's areas).

## [Unreleased] · 2026-10-23 · API outline and event catalogue (#123, Bruno Lopes)

**Why:** Sprint A deliverable 7 (assignment §7.1.2; guide C8). The team needs an agreed outline of each service's REST endpoints and of the events between services before writing the OpenAPI contracts and the stories (guide C7).

### Added
- `Docs/Technical/api-outline.md`: conventions (resource paths under `/api/v1` with `{eventId}`, state changes as `POST /{id}/<action>`, `updatedSince` polling, Problem Details errors, per-event authorisation from local copies); endpoints of Auth & Users, Events, Reports, Transports and Badges with the role or permission and the story; request and response fields of the core flow (help request, triage, field tasks); event catalogue (envelope, one topic exchange per producer, full-state payloads with a version, 12 events with producer, consumers and why, queue bindings); coverage matrix of the Must and Should stories; Could features; §10 decisions: D1–D12 taken by the outline owner on 23 October 2026 (the FarolAdmin names the first EventAdmin with a second call, D3; no endpoint for another user's badges, D9), and O1–O7 waiting for other owners.

### Changed
- `architecture-decisions-guide.md`: C8 decided (✅, #123); status date; *Próximos passos*.
- `architecture.md`: §5 links the outline; the §13 gap now covers only the walking skeleton.
- `Docs/README.md`: outline added to the index.

### Not changed
- `domain-model.md`: `EngagementPreferences` stays in Auth & Users until the team accepts moving it to Badges (outline §6, decision O5 in §10.2).
- `features.md`: US-41 still says STCP; left to its owner (Tiago).

### Merged
- `main` merged (#43 resilience, #46 identity and gateway, #125 mobile app removed, #138 board, #141 gateway limits, #143 security and privacy assessment). Conflicts in this CHANGELOG (both kept, this entry first), `Docs/README.md` (outline added to main's *Technical* row) and the guide (status date and *Em aberto* from main, C8 removed from Bruno's areas; outline added to *Feito*). The outline is then aligned with ADR-006 and ADR-013 (next section).
- `main` merged again (#134 operating cost estimation, #145 AI triage coverage). Conflict only in this CHANGELOG (both kept, this entry first).

### Aligned with ADR-006, ADR-013 and the Security and Privacy Assessment (26 October 2026)
**Why:** guide *Em aberto* item 2 and the action for Bruno in the [meeting of 22 October 2026](Docs/Meetings/2026-10-22-identity-and-gateway-decisions.md): the outline still followed the proposals that ADR-006 and ADR-013 decided.

- **O1–O3 closed:** paths follow ADR-013's route table; sign-up, login and logout in Keycloak, `POST /accounts` removed and the account created at the first `GET /me` (US-03); the token carries only the identity, and `userId` is the token's `sub`.
- **O4 closed:** `GET /accounts?email=` follows the assessment's AC-9 (exact match, id and display name only, audited; the FarolAdmin confirms the account with the organisation outside Farol).
- **Limits and errors:** ADR-013 rate limits in §1.7; `429` after 5 help requests in 10 minutes, `413` for a map over 20 MB, `503` with `Retry-After`.
- **Event catalogue:** new `UserStatusChanged` (`Active` | `Disabled`), so every service refuses a disabled account at once; `UserDeleted` defined (`userId`, `deletedAt`, consumed by Events, Reports, Transports and Badges); `UserProfileChanged` also at account creation; `actorUserId` (the acting user's `sub`) in the envelope, for audit. Queue bindings updated; 13 events.
- **Account deletion flow** (ADR-006) in §2: refused for the last EventAdmin, Keycloak then Auth & Users, retried while Keycloak is down. What each service deletes or anonymises stays with D7 (account-deletion issue).
- **M-5 decided (Bruno):** `HelpRequestSubmitted` carries only `requestId`; the triage worker reads the request from Reports' database, so no help-request text or location sits in RabbitMQ. The assessment's M-5 and finding 3 marked decided.
- `architecture-decisions-guide.md`: C8 row and *Em aberto* item 2 (✅). `2026-10-22-identity-and-gateway-decisions.md`: Bruno's action done.
- *Not changed:* O5–O7 still wait for their owners; the assessment's other proposals (AC-7, T6) are not in the outline.

## [Unreleased] · 2026-10-26 · Align AI triage coverage and observability (#145)

### Changed
- ADR-005 and the evaluation package use **≥95% valid suggestions stored within 30 s**, replacing the earlier 90% proposal and matching observability/NFR-03 in PR #139. The operational cohort is one hour; offline expected abstentions use a separate denominator and check.
- ADR-005 defines deadline/window accounting, failure/abstention misses, semantic validity, no-data handling and the independent zero-urgent-failure / SC5 visibility checks; ADR-012 and research documents reference it.
- The research overview and decisions guide distinguish delivered research from pending model choice, independent labels, runtime measurement, instrumentation, dashboards/alerts and team acceptance. The NFR branch remains with its owner.

### Verified
- Offline scorer regression checks exercise exact 95% coverage, below-threshold coverage, the inclusive 30 s deadline and invalid semantic outputs. Original synthetic inputs, prompt/schema and baseline evidence are preserved; no model or operational compliance result is claimed.

## [Unreleased] · 2026-10-23 · Operating cost estimation (#134, Bruno Lopes)

**Why:** the professor asked for an operating cost estimation with salaries and infrastructure for the Sprint A presentation (meeting of 22 October 2026, P7), and the report must explain that cost is why the delivery is local (ADR-011).

### Added
- `Docs/Deliverables/operating-cost-estimation.md`: six roles (one person per role, `team-and-process.md` §2) at Junior or Middle salaries (Teamlyzer, 23 October 2026) plus employer social security (23.75%), from 24 September 2026 to 3 January 2027: about 58,510 € for development, with 341 € of local infrastructure (Copilot Business only, notional: the team uses Copilot free through GitHub Education). Maintenance: 1 FTE plus continuous cloud, about 3,410 € per month. Cloud scenario from #53 (prices of 22 October 2026, converted at the ECB rate of that day): about 301 € for the Sprint B and C demo and 358 € per month always on, against a one-off credit of 89 €. AI cost per request from ADR-005. One summary table for the slide.

### Changed
- `architecture-decisions-guide.md`: G2 points to the estimate, and in *Próximos passos* the cost estimation moved from open to done.
- `2026-10-22-professor-meeting.md`: the operating costs row of the presentation contents exists; P7 action ticked.
- `Docs/README.md`: new *Costs* row in the index.

### Review fixes
- Copilot priced as Copilot Business ($19 per user per month, GitHub's official plans page) instead of Pro from a third-party blog; marked as notional, real cost 0 € through GitHub Education.
- "0 € extra" locally now says "0 € beyond Copilot, which is the same in both scenarios"; A8 Porto difference 0.5%, not 1%.
- Links to `local-delivery.md` and ADR-010 marked "proposed in #130" and "proposed in #132" until those PRs are merged; the "no registry" row marked "proposed in #127" (guide H7 is still open).

### Merged
- `main` merged (#43 resilience, #46 identity and gateway, #125 mobile app removed, #138 board, #141 gateway limits, security and privacy assessment). Conflicts in this CHANGELOG (both kept, this entry first), the professor meeting record (cost row from #134, backlog row from main) and the guide (G2 and the cost item in *Feito* from #134; status date 25 October, G3, *Feito* and *Em aberto* from main, with the cost item removed from *Em aberto*).

## [Unreleased] · 2026-10-25 · Security and Privacy Assessment (António Guerra)

**Why:** Sprint A deliverable 9 (assignment §7.1.2: initial threat model, sensitive data, access-control requirements, data-minimisation measures, retention considerations) was the open guide item E5, owned by Guerra since 8 October 2026. Assignment §6.4 and §6.6 also ask for retention, deletion, audit records and consent management, and US-03 to US-05 waited for it to write the sign-up terms.

### Added
- `Docs/Technical/security-and-privacy-assessment.md`: scope and method; trust boundaries TB1–TB8; inventory of the personal data per service, with help requests as possible special-category data (GDPR art. 9); STRIDE threat model T1–T21; access-control requirements AC-1–AC-11, with who may read and change each object inside an event; data-minimisation measures M-1–M-14; proposed retention periods and what each service does on `UserDeleted`; lawful basis, help-request consent and what the sign-up terms must say; a checklist before a hosted AI provider receives real text (ADR-005, item 5); the local demo environment; 15 findings with who decides; the security tests; known limitations. Every new control and number is marked **[PROPOSED]**.

### Proposed (to review with the team)
- **T4:** grant the bootstrap `FarolAdmin` only when the token says `email_verified: true`. Without it, whoever first signs up with the bootstrap e-mail becomes FarolAdmin, because e-mails are not verified. Amends ADR-006.
- **§9:** HTTPS for the local demo (e.g. mkcert), because phones on Wi-Fi would send tokens in clear text and the browser does not allow PKCE on plain-HTTP pages.
- **T11 / M-5:** the triage message carries only `requestId`, so the help-request text and map point never sit in RabbitMQ or a dead-letter queue (change to the API outline draft, #123).
- **T6:** a within-event case in the isolation test of US-14 (a participant opening another participant's help request).
- **AC-7:** operational actions need a login in the last 12 h (`auth_time`, RFC 9470 step-up), so a lost field-team phone with a 30-day session cannot act on help requests.
- **AC-9:** answer to outline O4, the FarolAdmin's account lookup by e-mail (exact match, id and name only, audited, confirmed with the organisation outside Farol).
- **§7:** help-request content deleted 30 days after the event closes, then anonymous statistics; Keycloak events 30 days; logs 14 days; traces 7 days.
- **§8.3:** help-request consent asked when joining an event (US-12), with 112 and the first-aid points shown if it is declined.

### Changed
- `architecture-decisions-guide.md`: E5 written (✅, team review 🔍); G3 privacy points to the assessment; owners table, *Feito* and *Em aberto* item 1 updated.
- `architecture.md` §8: the *GAP* note replaced by a link to the assessment.
- `features.md` §8.5: the sign-up terms follow the assessment §8.
- `2026-10-22-identity-and-gateway-decisions.md` (*Actions*): E5 written.
- `Docs/README.md`: *Security and privacy* row.

### Not changed
- ADR-006, ADR-007, the API outline draft (#123), the domain model and the stories: the changes the assessment proposes for them are listed in its §10, with who decides each.

## [Unreleased] · 2026-10-24 · Backlog criteria for the gateway limits (#141, Tiago Teixeira)

**Why:** the team meeting of 22 October 2026 on identity and the API gateway ([record](Docs/Meetings/2026-10-22-identity-and-gateway-decisions.md), ADR-013) left Tiago two backlog actions: tell a participant what to do when the help-request limit answers 429, and confirm the 20 MB limit on the venue-map upload.

### Changed
- `features.md` §7, **US-23** (#71): new criterion: after 5 help requests in 10 minutes, the next one is refused with a message saying when the participant can ask again, and the first-aid points are shown on the map (ADR-013 L-2, 429 with `Retry-After`).
- `features.md` §7, **US-19** (#68): the **20 MB** upload limit is confirmed, with a criterion for a file that is too large (ADR-013 L-4).
- Issues #71 and #68: same criteria in their *Acceptance criteria*.
- `architecture-decisions-guide.md` (*Próximos passos*, item 3) and `2026-10-22-identity-and-gateway-decisions.md` (*Actions*): Tiago's action marked done.

## [Unreleased] · 2026-10-24 · Backlog board linked, field rules applied (#138, Tiago Teixeira)

**Why:** the GitHub Projects board exists and holds issues #58 to #121, but the documents still said it did not exist. Sprint B (2 November) must be planned from the board, so its fields need rules.

### Added
- `Docs/README.md`: *Backlog* row with the [board](https://github.com/users/tomasoliveira21/projects/1) link (private, team members only).
- `features.md` §8.3: the board link and how its fields are used, approved by Tiago and applied on the board on 24 October 2026: *Status* (*Ready* only when no dependency blocks the story, §8.4), *Priority* (Must in the next sprint's release → P0, other Must → P1, Should and Could → P2), *Size* (from the number of acceptance criteria, one step up for an open or external dependency), sprint from the milestones instead of an *Iteration* field. Result: P0 28, P1 28, P2 7; XS 16, S 22, M 16, L 9; only #58 *Ready*.

### Changed
- `definition-of-ready-and-done.md`: the ⚠️ note now says what is done on the board (fields, workflows, issues, README link) and the field values applied, and what remains (board access for the professor).
- `features.md` §7.1: DoR row *On the board* no longer says the board does not exist.
- `team-and-process.md` (*Tools*), `2026-10-12-sprint-1-presentation-feedback.md` (T1, open action ticked) and `2026-10-22-professor-meeting.md` (backlog row): the board exists, holds the issues and has its fields applied.

### On the board (approved by Tiago, 24 October 2026)
- *Priority* and *Size* set on #58 to #121 with the rules of `features.md` §8.3; #58 moved to *Ready*, the other 62 stories stay in *Backlog*.
- Sprint shown with the milestones, not an *Iteration* field; the *Sprint A* milestone is due on 1 November 2026.
- DoR box "On the GitHub Projects board" ticked in the 62 story issues (#59 to #121; #58 is a task and has no such box).
- *Ready* and *Done* options described as "Meets the DoR" and "Meets the DoD", linking to `definition-of-ready-and-done.md`.
- Old feature issues #2 to #10 and #12 to #16 archived from the board (covered by the stories or out of scope); #11 closed as delivered.

### Not changed
- The professor's access to the private board (still to do, see `definition-of-ready-and-done.md`).
- `features.md` §8.4: still lists all the blockers as open, which is true on 24 October 2026 (its F3 row still points to #44, closed, while ADR-007 waits for Tiago's review).

## [Unreleased] · 2026-10-24 · Resilience, degraded modes and load testing (#43)

**Why:** Tiago's investigation of area J (resilience and degradation) and of the retry values left open in C3. It meets assignment §6.8, applies the professor's answer (Porto Digital as the source, with a simulator under the team's control) and prepares the Sprint C performance evidence and degraded-mode demonstration (§7.3.2, items 7 and 8). It also sets the x and y asked for in the meeting with the professor on 22 October (P4). Every value is recorded with the reason for it.

### Decided
- **J1:** **Resilience4j 2.4** (`resilience4j-spring-boot4`) in the outgoing adapters; timeout, retry and circuit-breaker values for the AI provider, the Porto Digital API (import every **30 s**, the meeting's *x*; only buses within 2 km of the venue) and the identity provider (if external), each with its reason (SC3's 30 s budget, measured API latency, low traffic at night).
- **C3:** 4 attempts in the consumer with backoff 1 s → 2 s → 4 s, then one DLQ per queue; DLQ messages are alerted on, never reprocessed automatically, and moved back by hand once the cause is fixed. An AI failure is a fallback, not a message failure.
- **J2:** D1 and D2 are triggered, in the demo and in the tests, by **WireMock** placed in front of the AI provider and the Porto Digital API (proxy to the real system, failure stubs on demand), with no fault-injection code in the services. Tested on every PR (US-36 for D1 and SC5; US-42 and US-43 for D2). Freshness limit of **5 min** for bus positions (the meeting's *y*); the 24 h proposed for a static GTFS timetable no longer applies. Step-by-step demo script.
- **J3:** design peak of ≈ 1,300 read requests/s for 10 min plus 1 help request/s, with its sources and assumptions; scaling order under one instance per service (Events scaled out first when C5 changes); load test with **k6**, scenarios L1–L5 and their pass criteria, run by hand on the local machine.

### Proposed
- **J4:** **WireMock** as the simulator of the Porto Digital API (proxy, recorded real responses, failure stubs), also used for the AI provider. Guerra, owner of J4 since the meeting of 22 October, confirms or changes it.

### Changed
- `architecture-decisions-guide.md`: C3 and J1–J3 marked ✅, J4 with the WireMock proposal, a table of values per external call and the reasons for them; *Próximos passos*: x and y done, moved to *Feito*.
- `architecture.md`: §6 retries, dead letters and outbox publisher; §7 AI row; §9.1–9.3 (patterns, values and reasons; how D1 and D2 are triggered, observed and tested; demo script); §10.1 (peak load, scaling, load test, pass criteria); resilience, simulator and load testing in the technology table.
- `features.md` §3.1: D1 and D2 detection, freshness limit, recovery, demo and test.
- ADR-004 and ADR-008: retry values, import interval, freshness limit and simulator recorded; their open points on these closed, except the simulator tool (Guerra).
- `2026-10-22-professor-meeting.md`: Tiago's x and y action ticked (done in #43) and the transport decision row filled in.

### Aligned with `main` (24 October 2026)
- **Local-only delivery** (#53, ADR-011): the demo and the load test run on the local machine with `docker compose`, WireMock as one more container. The load test no longer runs from GitHub Actions against a deployed environment (a public runner cannot reach a team member's machine); k6 runs from a second computer or with CPU limits on the Farol containers, and the results describe that machine. Local scaling is Compose limits and `--scale`; managed cloud scaling stays an evaluated alternative only. "Production" wording removed.
- **One React web app** (#125): the demo uses the web app's phone pages instead of the mobile app; polling only while the page is visible.
- **Observability** (ADR-012, proposed): the dashboard, DLQ alert and degraded-mode panels point to ADR-012, with the Actuator endpoints as the stand-in until it exists.
- **Story numbers** (features §7.1, 22 October): the D1 test is US-36 (SC5) and the D2 test US-42 and US-43, instead of SC5 alone and US-15 (now *Make or remove an EventAdmin*).
- **J4 owner** (#55): WireMock recorded as a proposal for Guerra instead of a closed decision.

### Decided on 24 October 2026 (Tiago, with the NFR list #137)
- **Outbox alert:** oldest pending row above **60 s for 2 min** (`architecture.md` §6), joining the 60 s of this PR and the 2 min window of the observability research, so a short peak does not alert.
- **SC6 raised to ≤ 15 s:** participant pages keep polling every 10 s, so the J3 peak (≈ 1,300 req/s) does not change; `architecture.md` §10.1 and load-test scenario L2 updated.

### Merged
- `main` merged (#45 backlog issues, #53 local delivery and research, #55 meeting with the professor, #56 role model, #44 ADR-007, #125 mobile app removed). Conflicts in this CHANGELOG (both kept, this entry first), `features.md` §3.1 (#43 values with main's team wording and story numbers), `architecture.md` §7 (AI row from #43, story numbers from main) and the guide (C3 and J from #43, C4 and *Próximos passos* from main).

### To confirm
- AI timeouts with K1 (Tomás), identity provider values with E1 (Guerra), the WireMock proposal for J4 (Guerra), the local Compose set-up for the demo and the load test with G5 and G6 (Tomás); the busiest-night figure with the organisers.

## [Unreleased] · 2026-10-24 · Identity and API gateway decided (#46, António Guerra)

**Why:** guide C6 and E1–E4 were open. The team decided them in the meeting of 22 October 2026.

### Added

- `adr/0006-identity-and-access.md` (**Accepted**): Keycloak; tokens carry identity only; roles, teams and permissions reach the services as events; every service validates the JWT and checks the permission in its use cases; `FarolAdmin` global in Auth & Users; Authorization Code + PKCE; one RabbitMQ user per service; secrets in `.env`, GitHub Actions secrets and gitleaks. Also the Keycloak setup, where each permission is checked, and the changes Bruno makes to the API outline (#123) and D7.
- `adr/0013-api-gateway.md` (**Accepted**): Spring Cloud Gateway Server WebMvc; the route table from the API outline draft (#123); CORS only at the gateway; rate limits per account (120/min, **5 help requests per 10 min**, 20 MB map upload); the report limit stays in Reports (US-48). Numbered 013 because 011 and 012 were taken.
- `Docs/Meetings/2026-10-22-identity-and-gateway-decisions.md`: the decisions of the meeting, and actions for Bruno and Tiago.

### Changed

- Both decisions follow the decisions of 22 October: one web app, the role model with teams and permissions (`FarolAdmin`, `EventAdmin`, `RegularUser`), services independent from Sprint A, local-only delivery, and the renumbered backlog.
- Hosting answered "Azure" and recorded within the local-only scope (G1, ADR-011): local `docker compose` for the delivery, Azure Container Apps if the cloud alternative is resumed.
- Token lifetimes for one web app: 12 h idle session, 30 days with Keycloak's *Remember me* (the accepted values were for two apps).
- `architecture-decisions-guide.md`: C6, E1–E4 ✅; owners; *Próximos passos* (done; Bruno aligns the API outline, event catalogue and D7; Tiago adds the 429 criterion to US-23).
- `architecture.md`: Keycloak and the gateway in the container view; §8, §10, §12 and §13 (ADR-006 and ADR-013).
- `features.md` §8.4: E1 and the E2 part of the role-model blocker closed.
- `Docs/README.md`: ADR-006, ADR-013 and the meeting record.

### Not changed

- The API outline (#123) and the account-deletion work (D7) are Bruno's; the changes they need are listed in ADR-006.
- The draw.io diagrams do not show Keycloak yet.

## [Unreleased] · 2026-10-23 · Mobile app removed from the documentation (#125, Bruno Lopes)

**Why:** in the meeting with the professor on 22 October 2026 (P9) the React Native mobile app was dropped. Farol is one React web app, and each page is built for the phone or for a laptop.

### Changed

- `adr/0002-backend-and-frontend-technology.md`: one React web app for every user; React Native moved to *Alternatives considered*; the app-store open point removed.
- `adr/0007-venue-map-representation.md`: rewritten for the web. The image with an SVG overlay inside `react-zoom-pan-pinch`, a spike on a real iPhone and Android phone, Pointer Events as the fallback. Coordinates, PDFBox conversion and storage unchanged. Back to **Proposed** until Tiago reviews it.
- `adr/0009-architecture-documentation.md`: level 4 per container without the mobile app; F4 removed from the **[PENDING]** list.
- `architecture.md`: context and container Mermaid diagrams with one web app, §10, §12 (frontend, venue map; React Native setup row removed), §13 (ADR-007 status) and a **[TO ALIGN]** note in §14 for the diagrams.
- `architecture-decisions-guide.md`: §0, B3, F1 and F3 updated; F4 and H9 closed (no longer apply); owners and *Próximos passos*.
- `features.md`: §7.1 (split rule 3 and the issue-type rule) and the Sprint B deliverables table in §8.5 speak of phone pages and laptop pages instead of two apps.
- `product-vision.md`, `Research/architecture-investigation/README.md`: app stores and mobile setup removed.
- `2026-10-22-professor-meeting.md`: P9, the decision and the open actions.

### Not changed

- The draw.io diagrams still show the mobile app (levels 1 to 3 and `*-level-4-mobile`); Bruno updates them later.
- Earlier meeting notes and CHANGELOG entries, which record what was decided at the time; competitor analyses, where "native apps" describe other products.

## [Unreleased] · 2026-10-22 · Backlog loaded as GitHub issues (#45)

**Why:** the stories in `features.md` §7 are now GitHub issues, so the backlog can be planned and tracked (assignment §8.2, DoR item "has a GitHub issue").

### Added (on GitHub)

- Issues **#58 to #121**: the walking skeleton (`task`, milestone *Sprint A*) and US-01 to US-62 (`user story`), from the user-story form, with persona, acceptance criteria, linked dependencies, DoR and DoD. Milestones *Sprint B* (27 stories) and *Sprint C* (30); the 5 Could stories have none.
- Milestones **Sprint B** (due 6 December 2026) and **Sprint C** (due 3 January 2027); label **`user story`**.

### Changed

- `features.md`: issue numbers in §8.3; walking skeleton in Sprint A, owner Tomás (§8.2, §8.4, §8.5); transport source no longer a blocker (Porto Digital, ADR-008; PoC #48 as reference); §7.1 and the status line say the issues exist.
- `2026-10-12-sprint-1-presentation-feedback.md`: T1 done; creating the board left as an open action.
- `2026-10-22-professor-meeting.md`: backlog row points to the issues.

### Not changed

- The old feature issues #2 to #16 stay open as Sprint A feature discovery. The GitHub Projects board does not exist yet, so the README has no board link.

## [Unreleased] · 2026-10-22 · Meeting with the professor (#55, Bruno Lopes)

**Why:** record the points discussed with the professor on 22 October 2026 and what is still without an owner.

### Added

- `Docs/Meetings/2026-10-22-professor-meeting.md`: diagrams (physical level 4 and view mappings to delete, five databases in physical level 3), AI hosting (K1, Tomás), degraded modes and the transport poll (x and y), the presentation contents mapped to the existing documents, one PDF with the Sprint A documents, operating cost estimation (salaries + infrastructure), walking skeleton.

### Changed

- `architecture-decisions-guide.md`: status date, history, owners table, J4 owner (Guerra), G2 linked to the cost estimation, and *Próximos passos* rewritten as done / open with an owner / without an owner (left for the end).
- `Docs/README.md`: meeting added to the index.
- Owners assigned: cost estimation (Bruno), walking skeleton (Tomás), NFR list (Tiago), Porto Digital simulator J4 (Guerra). Left for the end, without an owner: the deck, the single PDF and the list of assumptions and dependencies.

### Removed

- `physical-view-level-4-{mobile,web,reports,transports}` and `mapping-logical-physical-level-4-{mobile,web,reports,transports}` (professor, 22 October 2026: the physical view stops at level 3). ADR-009 and `architecture.md` §14 updated. Showing the five databases in physical level 3 is still to do (Bruno).

### Merged

- `main` merged (#53: local-only deployment). Conflicts in the guide (G1–G7 from #53; G2 and *Próximos passos* link the local-only scope to the cost estimation), `architecture.md` §14 (no physical level-4 links, label from #53), `Docs/README.md` (both meetings of 22 October) and this CHANGELOG.

## [Unreleased] · 2026-10-22 · Local-only deployment authorised because of costs (#53)

### Changed

- Recorded Tomás's report that the professor authorised local-only execution because cloud deployment costs are not justified for this project; the report and presentation must explain this reason.
- Kept the complete hosting/cost evaluation as supporting evidence and a possible future alternative. Cloud provisioning, paid hosting and automatic cloud deployment are not current delivery requirements.
- Aligned the guide, architecture, ADR-011, research summaries, observability/AI proposals and process notes. Independent service containers, five service-owned databases, build/test evidence and local smoke/failure tests remain in scope.
- Merged current `main`, preserving the updated backlog, role/team model and ADR-007 alongside the investigation.

### Added

- `Docs/Meetings/2026-10-22-local-deployment-clarification.md`: source, scope and the cost justification to reuse in the final report/presentation.

## [Unreleased] · 2026-10-22 · Deployment, observability and AI research (#53)

### Added

- `Docs/Research/architecture-investigation/`: sourced investigation covering guide G1–G7, I1–I3, K1–K2, F2, RabbitMQ hosting (C1) and PostgreSQL server topology (D2), with a dated public Azure price snapshot, budget gates, recovery limitations, SLI/SLO and dashboard/alert specifications.
- Responsible AI Opportunity Assessment, proposed triage prompt/output schema, 100 synthetic unreviewed cases (20 development / 80 test), offline scorer/checks and deterministic non-AI baseline. No model/provider benchmark or deployed performance is claimed.
- Proposed ADR-005 (AI), ADR-011 (deployment) and ADR-012 (observability); ADR-010 stays reserved for Bruno's pipeline work.

### Changed

- Architecture guide, architecture index, product AI checklist and documentation index link the research. Pending team decisions stay pending; no meeting or acceptance is invented.

## [Unreleased] · 2026-10-22 · Documents aligned with the role model (#56)

**Why:** the role, team and permission model of `features.md` §4 (#45, to confirm with the team) was only in `features.md`. The other documents still used the fixed roles (`Owner`, `Admin`, `Operator`, `Responder`, `PlatformAdmin`), the four fixed response teams and, in places, the old story numbers. This closes the *Still to align* list of #45.

### Changed

- `personas.md`: a *role or job* for each persona. P4 is the **FarolAdmin** (global role). P3 is an EventAdmin, P1 a RegularUser. P2 and P5 are **jobs given by team permissions**, not roles (`HelpRequests.Triage` and `Reports.Review` for P2; `HelpRequests.Respond` and `Reports.Respond` for P5). **PE-5** answered by features §4.1 (only the FarolAdmin creates events); **PE-6** updated (the `Responder` role is dropped). Both stay open only until the team confirms the role model.
- `domain-model.md` (owners Tomás and Guerra, to review): `EventMembership` with role `EventAdmin` or `RegularUser`, at least one EventAdmin per event; `GlobalRoleGrant` holds `FarolAdmin`; `ResponseTeam` (four fixed teams) replaced by **`Team`** (created per event, with its handled help categories) and **`TeamPermission`** (fixed list, report types for `Reports.Review`). Reports are no longer tied to one responsible team: they go to the members with `Reports.Review` for their type. The draw.io export `domain-model.svg` still shows the old model and is flagged for redrawing.
- `architecture.md` (§2 context, §3, §4 responsibilities, §7, §8): FarolAdmin and EventAdmin in the context diagram; Auth & Users holds the FarolAdmin grant, memberships and team assignments; Events holds teams, their permissions and help categories; new *Where roles and permissions live* note; authorisation row points to E2.
- `architecture-decisions-guide.md` (PT, owner Guerra for E2, to review): E2 records the role model and what is still open (what the token carries, where role + teams + permissions are joined); A2, C4 and the domain-model owners row aligned.
- `user-workflows.md`: W3 *Control room handles a help request* and W4 *FarolAdmin creates an event, EventAdmin sets it up* (teams, permissions and help categories, members join before they are added to teams); actors in W2 and W5 and the W7 steps use the permissions; story numbers added; broken anchors to the old features §4 fixed. The BPMN lanes stay as personas.
- `product-vision.md`: event team and platform team rows, SC3 wording.
- `features.md`: "response team" wording in §1, F8, D1 and §5 (AI-2) replaced by the event's teams.
- `ADR-003`, `ADR-004`: local-copy examples use teams and memberships.
- Old story numbers: ADR-007 (US-06, US-07, US-08, US-09, US-17, US-18 of 16 October → US-19 to US-23, US-27, US-46, US-47), guide F3 (US-07 → US-22), `architecture.md` §7 (US-09 → US-42, US-43).

### Merged

- `main` merged into this branch (it was cut from `docs/initial-backlog`, #45): conflicts in `features.md` (§3 and D2: the Porto Digital text from `main`, the role model and new story numbers from #45) and in this CHANGELOG.

### Not changed

- Meeting notes and earlier CHANGELOG entries keep the old names and numbers: they record what was decided at the time.
- The architecture diagrams (`Docs/Technical/diagrams/*.drawio.svg`) and the BPMN files name personas (e.g. *Responder (P5)*, *platform admins*), not roles; renaming them needs draw.io and is left to the diagram owner.

## [Unreleased] · 2026-10-22 · Backlog checked against the DoR, role model, sprint plan (#45)

**Why:** teacher feedback T1 ([`2026-10-12-sprint-1-presentation-feedback.md`](Docs/Meetings/2026-10-12-sprint-1-presentation-feedback.md)): every backlog item must meet the DoR before it goes to GitHub Projects. The assignment also asks for sprint objectives and an initial release plan (§7.1.2, item 5). On 22 October Tiago (backlog owner) asked for smaller stories and defined a new role model.

### Changed

- `features.md` §4: **roles, teams and permissions** (to confirm with the team). Global `FarolAdmin`; per-event `EventAdmin` and `RegularUser`, so the same user can be EventAdmin in one event and RegularUser in another. EventAdmins create their event's teams (e.g. Security, Nursing), give each team permissions from a fixed list (`HelpRequests.Triage`, `HelpRequests.Respond`, `Reports.Review`, `Reports.Respond`, `Announcements.Publish`, `Map.Edit`, `Transport.Edit`, `Entrances.Update`) and add RegularUsers to them. Replaces the fixed roles (`Owner`, `Admin`, `Operator`, `Responder`) and the four fixed response teams of 9 October; suggested pilot set-up in §4.4. §2 (F3, F4, F7), §3 and §6.1–§6.2 aligned.
- `features.md` §7: every user story checked against the DoR (persona, dependencies, testable criteria, AI fallback), then **split into 62 smaller stories, renumbered US-01 to US-62**, each one action and one PR. Old-to-new table, split rules, new numbers, rewritten criteria and issue types in §7.1.
- `.github/ISSUE_TEMPLATE/user-story.yml`: persona P5 (responder) added, P4 named FarolAdmin; several personas can be picked.
- `user-workflows.md` W4: EventAdmin instead of Owner, US-06 instead of US-25.
- `2026-10-12-sprint-1-presentation-feedback.md`: T1 DoR check done; issue creation left open.

### Proposed (to confirm with the team)

- `features.md` §8: sprint goals for Sprints B and C, initial release plan (R0 walking skeleton, R1 vertical slice with 27 stories, R2 MVP with 28), the Sprint C cut line, the story-to-issue table and the dependencies that still block *Ready*. §8.5 explains the Sprint B goal (mapped to every §7.2.2 deliverable), capacity and risks, the placement of the stories and the Sprint C cut order. Replaces the backlog GAP note.

### Still to align (other documents)

- The new role model is not yet in `personas.md` (PE-5, PE-6), `domain-model.md`, `architecture.md` or the architecture decisions guide (E2).

## [Unreleased] · 2026-10-22 · Venue map library and ADR-007 (#44)

**Why:** decisions guide F3 (venue map library, owner Tiago) was the last open item for the map (F5). The app is mainly mobile, the map is an uploaded image with no geo data (D1), and F4 (Expo or bare React Native) is still open, so the choice had to work on iOS and Android, with Expo and with bare React Native.

### Decided

- Mobile venue map: **`react-native-svg`** markers inside a **`react-native-zoom-toolkit`** zoom/pan container (Gesture Handler + Reanimated), normalised `MapPosition` coordinates, filtering by type with React state. Works on iOS and Android, with Expo and bare React Native.
- A **spike on real iOS and Android devices** checks `react-native-zoom-toolkit` with Gesture Handler 3 before the map is built; if it fails, pan and zoom are written directly with Gesture Handler and Reanimated.
- PDF maps (US-06) are **rendered to a PNG on upload** by the Events service with Apache PDFBox: single-page PDFs only, at most 4096 px on the long side; the original file and the rendered image are both kept.

### Added

- `Docs/Technical/adr/0007-venue-map-representation.md`: ADR-007 (Nygard format + *Alternatives considered*: WebView + Leaflet `CRS.Simple`, image-zoom components, `react-native-zoomable-view`, `react-native-maps`, Skia, PDF conversion on the device).

### Changed

- `architecture-decisions-guide.md`: F3 marked ✅ with the decision.
- `architecture.md`: §12 venue map row filled in; §13 ADR-007 marked *Accepted* and linked.
- `Docs/README.md`: ADR-007 added to the index.

## [Unreleased] · 2026-10-21 · Architecture diagrams: level 4 split and view mappings (#39, Bruno Lopes)

**Why:** review of the 4+1 diagrams. Legends added noise, separate personas at the top levels added nothing, and each level-4 diagram mixed several containers in one picture.

### Added

- Level 4 split into one diagram per container, in the logical, implementation and physical views: `*-level-4-mobile`, `-web`, `-reports` and `-transports`. The logical ones show the container's neighbours (personas, API gateway, database, RabbitMQ, AI provider or Porto Digital); the implementation ones show only what is inside. Transports gets its own components (bus import job, Porto Digital client) for the first time.
- 14 view-mapping diagrams: `mapping-logical-implementation-level-{1,2,3,4-*}` and `mapping-logical-physical-level-{1,2,3,4-*}`. Each one copies the full logical diagram on the left and the full implementation or physical diagram of the same level on the right, with dashed arrows linking each logical element to its counterpart. External systems have no counterpart in the code.

### Changed

- Legends removed from every diagram.
- Logical levels 1 and 2: the five personas become one **User**.
- Physical level 1 shows only Farol, the AI provider and Porto Digital. Levels 2 and 3 show a **Mobile app** and a **Web app** node instead of a smartphone, a computer and static hosting.

### Removed

- `logical-view-level-4`, `implementation-view-level-4` and `physical-view-level-4` (replaced by the per-container diagrams).

### Added (documentation decision)

- `Docs/Technical/adr/0009-architecture-documentation.md`: C4 inside the 4+1 views without scenarios, four levels per view with one level-4 diagram per container, view mappings, draw.io `.drawio.svg` files (source and image in one), no legends.
- `architecture.md` §14 links every diagram; §13 marks ADR-009 as accepted. `Docs/README.md` links the ADRs and the diagrams.

## [Unreleased] · 2026-10-21 · Professor's answer: ADR-001 and ADR-008 (#39, Bruno Lopes)

**Why:** the professor answered the email of 15 October. The Porto Digital urban platform (FIWARE NGSI v2 bus API) is accepted as the external integration, as long as the app handles unavailable, late and invalid data and the team keeps a simulator or recorded responses under its control. There is no imposed path: the architecture is defined from the start and any evolution is motivated by evidence, not by the calendar; Sprint B already requires two independently deployable backend components (§6.2). This closes guide A4 and the transport source (A2, B2).

### Decided

- **Microservices from Sprint A**; no modular-monolith phase. The ArchUnit test and the schema-per-module rule of that phase are dropped (guide A3, D2).
- Transport source: **Porto Digital urban platform**; STCP GTFS and the weather plan B are dropped.
- **Simulator of the Porto Digital API, or recorded real responses** (guide J4): for automated tests, the degraded-mode demo and presentation day. Form and tool still open, no owner.

### Added

- `Docs/Technical/adr/0001-architectural-style.md` and `0008-transport-data-source.md`.

### Changed

- `architecture-decisions-guide.md`: A2, A3, A4, B2 and D2 updated; *À espera do professor* becomes *Respostas do professor*.
- `architecture.md` (§2, §3, §7, §11, §13), `features.md` (F9, §3, degraded mode D2), ADR-003, `README.md` and the meeting record of 8 October updated to match.
- Diagrams (logical levels 1–3, physical levels 1–3, transport process views): the transport source is named Porto Digital (FIWARE NGSI v2), and the monolith note is replaced by "Each service is deployed on its own from Sprint A".

## [Unreleased] · 2026-10-21 · Professor's answer: transport source and microservices from the start (#38, Bruno Lopes)

**Why:** the professor answered the email of 15 October, and the team decided A4 from that answer. Summary in [`Docs/Meetings/2026-10-08-sprint-1-gap-review.md`](Docs/Meetings/2026-10-08-sprint-1-gap-review.md) (*Professor's answer and follow-up decisions, 21 October 2026*).

### Decided

- Transport source: **Porto Digital API** (FIWARE NGSI v2). The app must handle unavailability, delays and invalid data; an **API simulator or recorded responses** under our control is required (new guide item J4, no owner yet).
- **Microservices from the start** (A4): the five services deploy independently from Sprint A; the modular-monolith phase is dropped. Any later evolution needs evidence, not the calendar.

### Changed

- `architecture-decisions-guide.md`: A2, A3, A4, B2, D2, new J4, *Resposta do professor* replaces *À espera do professor*, *Próximos passos*.
- `architecture.md`: status, §2 context diagram, §3, §7, §9, §11, ADR list (ADR-001 and ADR-008 ready to write).
- ADR-002: services with their own deployment from Sprint A; hosting cost from the start.
- ADR-003: monolith-phase schema option removed; one database per service from Sprint A.
- ADR-004: context and consequences for independent deployment; new decision 5, external sources read by a scheduled poll with a configurable base URL for the simulator.

## [Unreleased] · 2026-10-16 · ADR-002, ADR-003 and ADR-004 (#38, Bruno Lopes)

**Why:** the technology, data and communication decisions confirmed on 11 and 15 October lived only in the decisions guide. The assignment asks for them as Architecture Decision Records (§7.1.2, item 8).

### Added

- `Docs/Technical/adr/` in the Michael Nygard format plus *Alternatives considered* (guide B7):
  - `0002-backend-and-frontend-technology.md`: Java 21, Spring Boot 4.x, Maven; React web app; React Native mobile app. Reason: the stacks the team already uses.
  - `0003-database-and-data-ownership.md`: PostgreSQL only, one database per service, `event_id` filtering with an isolation test per service, Flyway with *expand and contract*.
  - `0004-service-communication.md`: RabbitMQ with Spring AMQP, events only between services, outbox table, idempotent consumers, dead-letter queue, contract-first OpenAPI under `/api/v1`, polling.
- Each ADR cites the guide ids it records and lists its open points with their owner. Alternatives come from the options in the old `architecture.md` §12; reviewers should confirm the reasons given.

### Changed

- `architecture.md` §13: ADR-002, 003 and 004 marked *Accepted* and linked. `Docs/README.md`: ADRs added to the index.

## [Unreleased] · 2026-10-16 · Move README into Docs

### Changed

- Moved the repository README to `Docs/README.md` and adjusted its relative links.
- Updated README paths in the project instructions, process documentation, meeting notes and changelog.

## [Unreleased] · 2026-10-15 · Architecture decisions confirmed by the team (#35)

**Why:** the team meeting of 15 October confirmed the proposals below and split the remaining investigations. Summary in [`Docs/Meetings/2026-10-08-sprint-1-gap-review.md`](Docs/Meetings/2026-10-08-sprint-1-gap-review.md) (*Follow-up decisions, 15 October 2026, team meeting*).

### Decided

- Proposals of areas A, B, C, D and H are team decisions, except **A4** (evolution between sprints) and the **transport data source**, which wait for the professor.
- Diagrams in **draw.io**; **polling** for the MVP; cache, retention and backup are **future improvements**.
- Frontend: **React web app** for event management only, **React Native mobile app** for the rest.
- Deployment platform **reopened** (Azure, ECS or Vercel; Tomás investigates).

### Changed

- `architecture-decisions-guide.md`: rewritten as **Decisões Arquiteturais**: background, options and practice questions removed; only decisions, their status and owners; decisions credited to the team; *Próximos passos* added.
- `Docs/README.md`: index entry updated; issue title format `[<Type>] <Title>` (§1), also in `team-and-process.md` §4.
- `architecture.md`: rewritten to match the team decisions: five services, React web + React Native mobile, RabbitMQ with outbox, events only between services, polling, PostgreSQL per service, style and evolution (§11), technology table and ADR list with status. Open items marked **[PENDING]** with their owner.
- Owners assigned to the open items (gateway, Security & Privacy assessment, map library, mobile setup, account deletion, API outline, Responsible AI). Walking skeleton moved to a later phase (no owner yet); Bruno writes the ADRs that are ready (002, 003, 004, 009).

## [Unreleased] · 2026-10-15 · Architecture decisions proposed and SDD rules (Bruno Lopes)

**Why:** the architecture questions in the decisions guide blocked the walking skeleton. Bruno answered areas A, B, C, D and H; Tiago validates them and decides the rest. Summary in [`Docs/Meetings/2026-10-08-sprint-1-gap-review.md`](Docs/Meetings/2026-10-08-sprint-1-gap-review.md) (*Follow-up, 15 October 2026*).

### Proposed (to validate with Tiago)

- Microservices as the final state (Auth & Users, Events, Reports, Transports, Badges), built as a modular monolith in Sprints A–B and split in Sprint C.
- RabbitMQ with Spring AMQP, outbox table, events only between services, contract-first OpenAPI; PostgreSQL with one database per service, `event_id` filtering, Flyway.
- GitHub Actions in the current monorepo, Maven, Java 21, Spring Boot 4.x, multi-stage Dockerfiles, continuous deployment.

### Added

- `Docs/Process/spec-driven-development.md`: Spec-Driven Development rules and spec template (proposed).

### Changed

- `architecture-decisions-guide.md`: **Decisão** lines filled; items left to Tiago marked.
- `Docs/README.md`: SDD rules added to the documentation index.

## [Unreleased] · 2026-10-15 · Consolidated domain model and Porto Digital bus source

**Why:** consolidate current product decisions, consider the architecture-decisions-guide branch without merging it, and represent the project owner's selected bus-context API.

### Changed

- `Docs/Technical/domain-model.md`: one consolidated conceptual class diagram covering accounts, event permissions, reports, field dispatch, badges, check-in and transport; a high-level entity/responsibility table and a short notation guide below it. The introduction names the services without tying the document to a branch.
- Domain ownership follows the guide's proposed Auth & Users, Events, Reports, Transports and Badges split, preserving its pending-validation status.
- Porto Digital FIWARE appears as an external source in the same diagram, with bus observations and geographic coordinates separate from venue-map positions. The endpoint does not supply schedules/ETAs.

### Added

- `Docs/Meetings/2026-10-15-domain-model-transport-source.md`: project-owner source choice and technical review notes, without claiming a team meeting or approval of the architecture proposals.

## [Unreleased] · 2026-10-13 · Presentation feedback: BPMN journeys, report handling, no 112 (Bruno Lopes)

**Why:** after the first presentation on 12 October 2026, the teacher asked for BPMN diagrams of the main journeys, for no mention of 112, and, as the only feedback on the talk itself, for a clearer explanation of who receives the reports and how they are handled. The feedback is recorded in [`2026-10-12-sprint-1-presentation-feedback.md`](Docs/Meetings/2026-10-12-sprint-1-presentation-feedback.md).

### Added

- `Docs/Meetings/2026-10-12-sprint-1-presentation-feedback.md`: the six feedback items (T1–T6), the decisions and the open actions.
- `Docs/Product/bpmn/`: two BPMN 2.0 diagrams with one lane per actor (participant, Farol, operator, responder), each as `.bpmn` (editable in bpmn.io or Camunda Modeler) and `.svg`:
  - `help-request-journey`: W2 + W3 end to end. The AI triage runs in parallel and never holds the request back; the operator dispatches it or handles it remotely; the responder accepts it, goes to the place and resolves it.
  - `report-journey`: W7 end to end. The report goes to the team responsible for its type; the operator confirms or rejects it, if needed after a responder checks it on site; a responder fixes it when action is needed; otherwise it expires.
- `user-workflows.md`: section *Complete journeys (BPMN)* with both diagrams.

### Proposed (to confirm with the group, PE-6)

- `personas.md`: the incident operator is split into **P2 · Miguel, the control-room operator** (decides) and new **P5 · Inês, the responder** (in the field, acts).
- `features.md`: new §4.1 *Who receives what, and who acts*. New role `Responder` (F4) and story **US-26**. F7 and F13 list P5. US-05, US-10 and US-19 updated. §6.2 says who confirms a report, adds the on-site check and the *Resolved* status, and lists the report statuses.
- `user-workflows.md`: W2 sequence and W3 lifecycle with the responder (new status `OnTheWay`); W7 flow with the operator, the on-site check and the fix.
- `domain-model.md`: role `Responder`; `HelpRequest.acceptedBy`. `architecture.md` §2 and `product-vision.md` §3: responder added.

### Removed

- Every mention of **112**, as the teacher asked: `features.md` (F6, §6.1, US-08), `user-workflows.md` (W2, W6, W7), `personas.md` (P1, P2), `architecture.md` (system context, degraded modes), the report (§5: the app must make clear it is not an emergency service) and both market analyses (the 112 row and the "Call 112 first" items).

### Not changed on purpose

- `Docs/Presentation/Farol_First_Presentation.pptx`: it stays as presented. The BPMN diagrams are not for slides (too detailed to read on a projector).

## [Unreleased] · 2026-10-12 · Status slide, English docs and process setup (Bruno Lopes)

**Why:** the teacher asked by email for the state of four topics: DoR/DoD, team roles and work process, domain model and high-level architecture. Preparing that status showed what still kept the process topics from green: the DoR and DoD were not in the tool, the conventions kept drifting, and the language rule was undecided. The team decided on 12 October 2026 that **all documentation is in English and stays that way**.

### Added

- `Docs/Presentation/Farol_First_Presentation.pptx`: section *Status overview*, at the end, with one slide, "Process and technical status". One card per topic with a green/yellow/red status, what is done and what comes next; speaker notes in Portuguese (~45 s).
  - 🟢 DoR / DoD: agreed on 8 October and now in the issue forms and the PR template.
  - 🟡 Team roles and process: roles, GitHub Flow, sprints and meetings defined; the board, branch protection and squash-only merging are still to turn on.
  - 🟡 Domain model: DM-1 decided; DM-2 to DM-5 open; Report, Badge and PlatformAdmin not modelled.
  - 🟡 Architecture: work has started (views and the triage flow exist), but services vs modular monolith, technology stack, ADRs, API outline and walking skeleton are not decided yet.
- Deck review: the personas slide shows Sofia's success as "event configured and published"; the main-features slide no longer mentions 112 (the "Ask for help" item and its speaker notes).
- `.github/ISSUE_TEMPLATE/user-story.yml`: issue form with the DoR as required fields plus a checklist, and the story-level DoD pre-filled as a checklist.
- `.github/ISSUE_TEMPLATE/task.yml` (work that is not a story) and `config.yml` (blank issues disabled).
- `.github/workflows/conventions.yml`: the **Conventions** check fails a PR whose branch name, title or `Closes #133` line does not follow README §2 and §4.

### Changed

- **Translated to English:** the Problem and Opportunity Report, the Market and Competitor Analysis and its product-specific annex. Content unchanged.
- `Docs/Research/inquerito-estudantes-google-forms.gs`: comments in English; the survey questions stay in Portuguese, for Portuguese students.
- Quotes from the report in `features.md`, `product-vision.md`, `user-workflows.md`, `domain-model.md` and `architecture.md` now use the English text and section names.
- `Docs/README.md`: language rule recorded, with two exceptions (survey questions, speaker notes); documentation index marks every document as EN; branch protection includes the Conventions check.
- `team-and-process.md`: language decision recorded; process health check updated (merge commits up to PR #30, the `feat/` branch, the new check and issue forms).
- `definition-of-ready-and-done.md`: the "Open items" gap is replaced by *In the tool*, which says where each rule lives and what is left to set up on the board.

## [Unreleased] · 2026-10-11 · Technology decisions and architecture decisions guide (Bruno Lopes)

**Why:** the team chose the main technologies, so the next step is preparing the high-level architecture and its ADRs. Decisions listed in [`Docs/Meetings/2026-10-08-sprint-1-gap-review.md`](Docs/Meetings/2026-10-08-sprint-1-gap-review.md) (*Follow-up decisions, 11 October 2026*).

### Decided

- Backend **Spring Boot**, frontend **React**, deployment on **Azure** (Azure for Students; Azure details owned by Tiago).
- Architectural style: **microservices or modular monolith**, chosen after a documented evaluation (ADR-001); a monolith without enforced boundaries is ruled out.
- Architecture views follow the **C4 model**, all four levels. A full **CI/CD** pipeline is in scope.

### Added

- `Docs/Technical/architecture-decisions-guide.md` (Portuguese, working document): background (C4, microservices vs modular monolith, messaging, data, Kubernetes and Azure Container Apps, Azure for Students, Spring, React, CI/CD, observability, identity), open questions with options per area (A–K), and practice questions for the individual evaluation (assignment §10).

### Changed

- `architecture.md`: status line, §10 (deployment target gap closed), §11 and §12 updated with the decisions above.
- `Docs/README.md`: guide added to the documentation index.

## [Unreleased] · 2026-10-11 · User workflows slide (António Guerra)

**Why:** the workflows owner prepared the topic's slide for the presentation of 12 October 2026 (presentation plan, meeting §9). The talk lasts at most **6 minutes**, and the deck already takes about 3 min 05 s by its speaker-note timings, before the problem-and-vision slide is added. So the topic gets **one slide of about 60 s**.

### Added

- `Docs/Presentation/Farol_First_Presentation.pptx`: section *User workflows (António Guerra)*, after *Main features*, as in the presentation plan. It has one slide, "Help for people, reports for places".
  - Two four-step rows: W2 + W3 (ask for help: 112 first, AI suggestion, the operator routes, the participant follows the status) and W7 (report a problem: the responsible team confirms it, everyone sees it until it expires, it counts toward badges), as listed in the meeting plan.
  - Speaker notes in Portuguese (~60 s).
  - Chosen over a W2 + W3-only version (swimlanes plus the request statuses), because this one also covers the engagement journey.

### Not changed on purpose

- `user-workflows.md`: the journeys on the slide (W2, W3, W7) are already described there.

## [Unreleased] · 2026-10-10 · Personas slide and platform admin (Tiago Teixeira, #26)

**Why:** the personas owner prepared the topic's slide for the presentation of 12 October 2026 (presentation plan, meeting §9). While doing it, a gap showed up: Farol hosts many festivals (Queima do Porto, Braga, Coimbra, Lisboa, …) and each organisation manages only its own event, but nobody was defined to create events, name their Owner, or step in when the Owner leaves (board terms are annual). The `Owner`/`Admin`/`Operator` roles exist only inside an event.

> ⚠️ **To confirm with the group.** Everything marked **[PROPOSED]** below changes topics owned by other members (features: Bruno; workflows: António; vision: Tomás). Nothing here is agreed yet. If the group rejects P4, revert the items listed under *Proposed* and remove the fourth card from the slide.

### Added

- `Docs/Presentation/Farol_First_Presentation.pptx`: personas slide "Who we design for" after the cover. Four cards (Rita, Miguel, Sofia, Daniel), each with goal, pain and success, taken from `personas.md`. A band states that they are proto-personas and names what validates each one: student survey (Rita), security-volunteer interview (Miguel), organiser conversation (Sofia). Speaker notes in Portuguese (~70 s).

### Proposed (to confirm with the group)

- `personas.md`: new persona **P4 · Daniel, the platform admin**, an internal user from the Farol team. He creates events for verified organisations, names their first Owner, transfers the Owner role and suspends events. He **never sees** an event's help requests, reports or participants. Sofia (P3) now states that she manages only her own event. New open item **PE-5**.
- `features.md`:
  - F3: only the platform admin creates events; the Owner edits, publishes and closes them.
  - F4: new platform-wide role `PlatformAdmin`, outside every event.
  - New story **US-25** (platform admin creates an event and names its Owner). US-03 no longer includes "create". Stories are not renumbered.
- `user-workflows.md` W4: starts with the organisation's request, verification and creation by the platform admin; persona column is now P4 → P3.
- `product-vision.md` §3: new row *Platform team (internal)*.
- **Decision for the group:** events created by the platform admin only (proposed for the MVP, simpler and blocks fake events) or requested by organisations and approved by him.

### Changed

- `Docs/Presentation/Farol_First_Presentation.pptx`: deck sections are now *Cover*, *Personas* and *Main features*. The problem-and-vision slide (Tomás) still goes between the cover and the personas slide.

### Not changed on purpose

- `domain-model.md`: the `PlatformAdmin` role (global, outside `Membership`) is not modelled yet. The domain model is evaluated after the presentation (decision of 8 October); add it then if P4 is accepted.

## [Unreleased] · 2026-10-09 · Main features review (Bruno Lopes)

**Why:** the main-features owner closed the open items of the topic before the presentation of 12 October 2026. Decisions listed in [`Docs/Meetings/2026-10-08-sprint-1-gap-review.md`](Docs/Meetings/2026-10-08-sprint-1-gap-review.md) (*Follow-up decisions*).

### Added

- `Docs/Presentation/Farol_First_Presentation.pptx`: cover (name + team) and two main-features slides, speaker notes in Portuguese.
- `features.md`: login/logout, personal account management, event management, event role and response-team management, report confirmation, event check-in, friends (Could), chat (Won't); response teams (§4); degraded-mode scenarios D1 and D2 (§3.1); AI items still to define (§5.2); badge tracks and tiers (§6.3).
- `user-workflows.md` W8: check-in at the venue.
- `domain-model.md`: `UserAccount` entity.

### Changed

- Product name: **Farol**.
- Login is mandatory for every user (DM-1 → account): `features.md`, `user-workflows.md`, `personas.md`, `product-vision.md`, `architecture.md`, `domain-model.md`, report and market analysis updated.
- `features.md`: feature list renumbered F1–F20; F11 (offline mode) moved to Could; user stories rewritten as US-01 to US-24 (to validate).
- `product-vision.md`: vision statement no longer promises weak-network operation (F11 is a Could).

### Removed

- The anonymous participant web app feature (former F2).
- The separate project-context file and all references to it; `CLAUDE.md` now points to the README.

## [Unreleased] · 2026-10-08 · Team meeting decisions

**Why:** the team reviewed the gap analysis on 8 October 2026 and took the decisions listed in [`Docs/Meetings/2026-10-08-sprint-1-gap-review.md`](Docs/Meetings/2026-10-08-sprint-1-gap-review.md). This change applies them.

### Added

- `Docs/Meetings/2026-10-08-sprint-1-gap-review.md`: the meeting guide, with the decisions taken.
- `features.md` §5: community reports (Waze-style) and badges, with the five answers of assignment §5.5; stories US-12 to US-14.
- `user-workflows.md` W7: report a problem and earn a badge.
- `product-vision.md` §1: product name candidates.

### Changed

- `team-and-process.md`:
  - roles are described, not assigned;
  - António Guerra added to the team;
  - GitHub Projects chosen as the board;
  - sprints renamed A/B/C;
  - two meetings a week;
  - process-drift actions agreed.
- `definition-of-ready-and-done.md`:
  - removed the estimate, UI sketch and privacy items from the DoR;
  - DoD Level 3 removed;
  - new rule: one story = one issue = one PR.
- `features.md`:
  - MoSCoW agreed;
  - AI workflow = help-request triage;
  - external integration = STCP GTFS if public, otherwise a weather API.
- `product-vision.md`:
  - statement and pitch agreed;
  - success criteria rewritten as SC1–SC11, so they prove the product works (e.g. AI triage ≤ 30 s);
  - survey metrics moved to "validation of the problem".
- `personas.md`: success references updated to the new criteria.

### Not changed on purpose

- `domain-model.md` and `architecture.md`: they are evaluated after the Sprint A presentation. They will need Report/Badge entities and the integration decision.

## 2026-10-08 · Sprint 1 presentation artifacts

**Branch:** `docs/sprint-1-presentation-artifacts` (based on `main` at `e853854`)
**Why:** a gap analysis against the eight topics of the Sprint 1 presentation (12 October 2026) found that the product side was largely covered, while the process and technical artifacts were missing or incomplete. This change fills those gaps **using only information already in the repository** (the three deliverables, the survey script and the assignment PDF) and flags in each document what is still missing.
**Prepared with AI assistance** (Claude, Anthropic): the AI read the repository, drafted the documents and marked every inferred item as **[PROPOSED]**. Nothing in these documents is user-research evidence. All content needs review and agreement by the team before it is presented as the team's position.

### Status of the eight presentation topics

| # | Topic | Before | After (pending team agreement) | What still blocks a Green |
| --- | --- | --- | --- | --- |
| 1 | Product vision | 🟢 | 🟢 | Product name; baselines for the success criteria (survey, interview) |
| 2 | Personas | 🟡 | 🟡 | Proto-personas only: they need the survey results and the interview to be validated |
| 3 | Main features | 🟡 | 🟡 | AI workflow and engagement mechanism decisions; backlog in Jira |
| 4 | Workflows | 🟡 | 🟢 | Help-request statuses to confirm in the interview |
| 5 | DoR / DoD | 🔴 | 🟡 | Team agreement; set up in the project tool |
| 6 | Team roles and work process | 🟡 | 🟡 | Roles must be assigned by the team; Jira link; sprint dates |
| 7 | Domain model | 🔴 | 🟡 | Open questions DM-1 to DM-5 |
| 8 | High-level architecture | 🔴 | 🟡 | Technology choices, ADRs, target environment |

### Added

| File | Content | Topic |
| --- | --- | --- |
| [`Docs/Product/product-vision.md`](Docs/Product/product-vision.md) | Vision statement and one-line pitch **[PROPOSED]**; problem summary; users; value proposition; **measurable success criteria S1–S9** with metric, method, proposed target and baseline; MVP boundary; key risks; research status. Also defines the **legend** used by all new documents (**[PROPOSED]**, **[DECISION NEEDED]**, ⚠️ **GAP**) | 1 |
| [`Docs/Product/personas.md`](Docs/Product/personas.md) | Three **proto-personas**: P1 Rita (participant), P2 Miguel (incident operator), P3 Sofia (event admin). Splits the report's "event team" into operator and admin because their journeys and permissions differ. Every attribute is sourced or marked as a hypothesis linked to a survey question | 2 |
| [`Docs/Product/features.md`](Docs/Product/features.md) | Mapping root cause → feature; features F1–F12 (from components C1–C11) with MoSCoW and build order; traceability to the assignment's mandatory capabilities (§5.5, §5.6, §6.3, §6.5, §6.6, §6.8); **AI workflow options A (triage) and B (assistant)** with a recommendation for A; **ethical engagement options E1–E3** with a recommendation for E1 and draft answers to the five questions of §5.5; **11 draft user stories (US-01 to US-11)** with Given/When/Then acceptance criteria | 3 |
| [`Docs/Product/user-workflows.md`](Docs/Product/user-workflows.md) | Six journeys with Mermaid diagrams: W1 find information, **W2 ask for help (core journey, sequence diagram)**, **W3 handle a request (help-request lifecycle state diagram)**, W4 set up an event, W5 publish a live update, W6 degraded mode (network loss). Indicates which journeys to use in a 5–7 minute presentation | 4 |
| [`Docs/Process/definition-of-ready-and-done.md`](Docs/Process/definition-of-ready-and-done.md) | Definition of Ready (9 items); Definition of Done on three levels: PR (kept from README §7), user story, sprint increment | 5 |
| [`Docs/Process/team-and-process.md`](Docs/Process/team-and-process.md) | Team members found in the commit history; **six proposed roles** (PO, Scrum Master, tech lead, QA lead, DevOps lead, AI lead) with the *Member* column left for the team; summary of the README process; sprints and ceremonies; tools; **process health check** based on the git history | 6 |
| [`.github/pull_request_template.md`](.github/pull_request_template.md) | The PR template from README §7, which the README said to save but did not exist. GitHub will now pre-fill new PRs with it | 5, 6 |
| [`Docs/Technical/domain-model.md`](Docs/Technical/domain-model.md) | Two bounded contexts (Event Configuration, Incident Management); **Mermaid class diagram**; 11 entities and value objects, each traced to its source in the repository; invariants I1–I7; data lifecycle and privacy; open questions DM-1 to DM-5 | 7 |
| [`Docs/Technical/architecture.md`](Docs/Technical/architecture.md) | Architecture drivers D1–D9 traced to the repository and the assignment; **system context and container diagrams**; responsibilities and data ownership; sync/async communication; the **asynchronous triage workflow** with retries, idempotency, fallback and outbox; external integrations; security and authorisation; degraded modes; deployment view; services vs modular monolith trade-off; technology decisions (no technology chosen); list of ADRs to write | 8 |
| [`CHANGELOG.md`](CHANGELOG.md) | This file | — |

### Changed

| File | Change | Why |
| --- | --- | --- |
| [`Docs/README.md`](Docs/README.md) | Added a short project description and a **Documentation** index (with the language of each document) at the top | The README had no link to any document |
| [`Docs/README.md`](Docs/README.md) §7 | "Save as `.github/pull_request_template.md`" → "Saved as [link]" | The file now exists |

### Fixed

| File | Fix |
| --- | --- |
| [`Docs/Deliverables/market-and-competitor-analysis.md`](Docs/Deliverables/market-and-competitor-analysis.md) (line 4) | Reference to `02a-Anexo-Mercado-Especifico-do-Produto.md`, a file that does not exist, replaced with a link to `market-and-competitor-analysis-product-specific.md` |
| [`Docs/Deliverables/market-and-competitor-analysis-product-specific.md`](Docs/Deliverables/market-and-competitor-analysis-product-specific.md) (line 4) | Reference to `02-Analise-Mercado-e-Concorrencia.md`, a file that does not exist, replaced with a link to `market-and-competitor-analysis.md` |

No other content in the existing deliverables was changed.

### Not changed on purpose

- **Language of the existing deliverables.** The README requires English, but the three deliverables are in Portuguese. The new documents are in English, following the README. Translating the deliverables, or changing the rule, is a team decision (see *Decisions needed*).
- **"Sprint A" vs "Sprint 1".** The two market documents say "Sprint A"; the report and the assignment say "Sprint 1". Left as is because it may be intentional; the team should align it.
- **The report's "Visão de produto" section** was not rewritten. The new product documents summarise it and link back to it, so the report stays the source of truth for the problem.

---

### Open gaps flagged in the documents

Each item is marked ⚠️ **GAP** in the document listed, with what is needed to close it.

| # | Gap | Where it is flagged | Needed |
| --- | --- | --- | --- |
| G1 | User research findings are all "TBD" (results, limitations, product decisions) | `product-vision.md` §8 | Survey results (even preliminary, with *n*) and interview notes |
| G2 | No baselines for success criteria S1, S3, S5, S9 | `product-vision.md` §5 | Same as G1 |
| G3 | Success-criteria targets are proposals | `product-vision.md` §5 | Team confirms or changes them |
| G4 | The product has no name | `product-vision.md` §1 | A working name |
| G5 | Persona P2 (operator) is almost entirely hypothesis | `personas.md` | Interview with the security volunteer |
| G6 | Persona P3 (admin) and assumption A1 not validated | `personas.md` | One conversation with an event organiser |
| G7 | Feature priorities are proposals | `features.md` §2 | Team confirms in backlog refinement |
| G8 | AI workflow not chosen; Responsible AI assessment missing | `features.md` §4 | Decision A or B; assessment document; evaluation dataset description |
| G9 | Ethical engagement mechanism not chosen | `features.md` §5 | Decision; answers to the five questions of assignment §5.5 |
| G10 | Backlog not in Jira; no release plan or sprint goals | `features.md` §6 | Stories in Jira with estimates; sprint goals; release plan |
| G11 | Help-request statuses and response teams are assumptions | `user-workflows.md` W3 | Interview with the security volunteer |
| G12 | Degraded-mode scenario to demonstrate not chosen | `user-workflows.md` W6; `architecture.md` §9 | Team picks the scenario |
| G13 | DoR and DoD not agreed or set up in the tool | `definition-of-ready-and-done.md` | Team agreement; issue template and board rule |
| G14 | No one holds the Product Owner role (needed to accept stories) | `definition-of-ready-and-done.md` | Role assignment (G16) |
| G15 | Team list may be incomplete | `team-and-process.md` §1 | Full list of members |
| G16 | Roles not assigned | `team-and-process.md` §2 | Team assigns roles |
| G17 | Dates for Sprints 2 and 3 and ceremony schedule | `team-and-process.md` §3 | Team decision |
| G18 | No Jira (or equivalent) board referenced | `team-and-process.md` §3 | Link to the board |
| G19 | Retention period for help-request data | `domain-model.md` §5 | Number of days; part of the security and privacy assessment |
| G20 | Transport data source not confirmed | `architecture.md` §7 | Check whether the STCP GTFS feed is usable, or build a simulator |
| G21 | Security and Privacy Assessment missing (Sprint 1 item 9) | `architecture.md` §8 | The assessment document |
| G22 | Target deployment environment unknown | `architecture.md` §10 | Where the MVP runs and how teachers access it |
| G23 | ADRs, API outline and walking skeleton missing (Sprint 1 items 7, 8, 10) | `architecture.md` §13 | ADR-001 to ADR-008; API outline; minimal end-to-end code with build, test and container |

### Decisions needed from the team

| # | Decision | Where |
| --- | --- | --- |
| DN-1 | AI workflow: A (triage, recommended) or B (assistant) | `features.md` §4 |
| DN-2 | Engagement mechanism: E1 (confirm or flag information, recommended), E2 or E3 | `features.md` §5 |
| DN-3 | External integration: STCP GTFS or simulator | `features.md` §3; `architecture.md` §7 |
| DN-4 | Separate services or modular monolith (ADR-001) | `architecture.md` §11 |
| DN-5 | Technology stack (backend, frontend, database, broker, AI provider, identity, CI/CD) | `architecture.md` §12 |
| DN-6 | Domain questions DM-1 to DM-5 (participant identity, request vs incident, operator-created requests, categories, per-night configuration) | `domain-model.md` §6 |
| DN-7 | Role assignment | `team-and-process.md` §2 |
| DN-8 | Language of repository documentation (translate the deliverables or change the rule) | `team-and-process.md` §4 |

### Process findings from the git history

Recorded in `team-and-process.md` §4, not fixed here because they depend on repository settings:

- Commits made directly on `main` without a PR (`5ef2c4a`, `3a4ba04`, `e853854`): the "no direct pushes" rule is not enforced.
- PRs #18–#20 were merged with merge commits, although README §4 requires squash merge.
- Excluding the initial commit, 4 of 7 non-merge commits do not follow the commit-message convention.

### Notes for whoever opens the PR

- The commits on this branch have **no issue number**, because there is no issue for this work yet. Create one in `tomasoliveira21/LABDSOF` and use `Closes #133` in the PR description; with squash merge, the PR title becomes the commit on `main` (README §4).
- Suggested PR title: `Docs: Add Sprint 1 product, process and technical artifacts`.
- Mermaid diagrams render on GitHub. They were checked with the Mermaid CLI before committing.
