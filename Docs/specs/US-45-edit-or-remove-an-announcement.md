# US-45 · Edit or remove an announcement

[Issue #104](https://github.com/tomasoliveira21/LABDSOF/issues/104) · [US-44](US-44-publish-an-announcement.md) · [Events contract](../../backend/events/contracts/openapi.yaml) · [API outline §3](../Technical/api-outline.md)

In **Avisos**, an EventAdmin or a member of a live team with `Announcements.Publish` can correct an active notice or remove it after confirmation. Other readers see the updated text and edit time or lose the notice within 15 seconds on a visible event page with a working network (SC6, NFR-04).

## Behaviour

| Case | Expected result | Check |
|---|---|---|
| AC-1 · A participant has the event open when a notice changes | Within 15 s the participant sees the correction with its edit time or the notice disappears. | `AnnouncementsIT.changes` and `announcements.test.mjs` (US-45 AC-1) cover the delta, clock, polling budget and rendering data. Verification steps 1–3 measure delivery in a browser. |
| A member lacks the grant or loses it | 403, no change | `AnnouncementsIT.rechecksPermission` |
| Unknown notice, foreign ID or inaccessible event | 404 without disclosing the other event | `AnnouncementsIT.changesAreScoped`, `events_smoke.py` |
| Draft, closed or suspended event | 409 | `AnnouncementsIT.unpublishedEventsDoNotAcceptNotices` |
| Blank, oversized or invalid content, conflicting expiry or injected timestamp | 400 | `AnnouncementsIT.changesAreScoped`, `AnnouncementTest.messageIsBoundedPlainText` |
| Preserve, clear or shorten the expiry | Keep the exact instant unless changed. Remove an expired change on the next poll. | `AnnouncementsIT.changedExpiry`, `announcements.test.mjs` |
| A late edit follows removal | 404, no restoration | `AnnouncementServiceTest.changesUseTheServerClockAndCannotRestoreARemovedNotice` |
| Two editors save the same version | 409 on stale edit or removal. Missing version returns 400. | `AnnouncementsIT.staleVersion` |
| Older notice corrected or delivered twice | Newest publication remains first and each ID appears once | `AnnouncementsIT.changes`, `announcements.test.mjs`, step 4 |
| A notice disappears, changes or becomes inaccessible while editing | Preserve the draft, explain the refusal and prevent stale submission | `announcements.test.mjs`, steps 5–6 |

## Changes to an existing notice

Both operations use `/api/v1/events/{eventId}/announcements/{announcementId}?version={version}`. Each notice starts at version 1. Send the version read when opening the form. Events rechecks current membership, permissions and event status on each write. The notice must still be active in that event.

| Operation | Behaviour |
|---|---|
| PATCH | Send `message` as plain text with the same 1–500 character limit as publication. Send a future `expiresAt` to replace the deadline, omit it to keep it, or send `clearExpiry: true` to remove it. HTTP 200 returns the same ID and publication time with a server-assigned `editedAt` and the next version. |
| DELETE | HTTP 204. The server discards the original text and retains the position of the removal. Repeating the operation returns 404. |
| Refusals | Invalid content, a conflicting expiry request or a client-supplied timestamp returns 400. A member without the permission gets 403. An inaccessible event, a missing or inactive notice or a notice under another event returns 404. A stale version or a visible event outside Published returns 409. A missing version returns 400. |

The browser preserves the exact expiry when only text changes. The form stays above the list. If the notice expires, changes or disappears, or access is lost, the author can copy the draft and cancel. If the server returns 404 before the next poll, the browser closes the form and refreshes the list. An unsaved edit stays available to copy until dismissed. Events checks the version under the event lock before each edit or removal, even when two users save between polls. A removal cannot be undone by a late edit.

## Delivery

Flyway V7 adds edit and removal times, a version and a publication position. On the first change, the row keeps its original `feed_position` in `publication_position`. For unchanged notices the feed position still gives their publication order. Deletion replaces the text with a fixed placeholder and expires the row for earlier readers that only understand deadlines. The minimum expiry is one microsecond after publication to satisfy the existing database constraint even if the clock moves backwards. Writers use the existing event lock and move the row to a new position above the current maximum. Positions survive deletion of the last visible notice. A read uses one PostgreSQL snapshot for the cursor and the rows, so a concurrent edit belongs to this snapshot or a later poll.

- A fresh GET lists only active notices, newest publication first. Corrections replace notices in place. The map keeps the newest publication visible alongside corrections for one polling interval. A GET with `after` sends the latest state of each ID changed since that cursor. Several edits before one poll appear once.
- Only complete notices appear in `items`. A delta sends removed IDs separately in `removedIds`. This includes notices whose edited expiry passes before the next poll. Older tabs ignore this field and may retain a removed notice until expiry or reload. The client discards matching IDs in the list and the map banners, then advances the cursor even when nothing remains.
- A visible page polls every 10 seconds with up to 1 second of jitter. The existing hidden-tab and retry policy still applies. Successful edits and removals trigger a fresh read for the author. Logs include the correlation ID, actor, event, announcement ID and timestamp. They omit message text.

## Verification

Run `mvn -f backend/events/pom.xml verify` with Docker, then `npm test` and `npm run build` in `frontend/`. See `AnnouncementsIT`, `ContractIT`, `announcements.test.mjs` and the gateway checks in `infra/tests/events_smoke.py`.

1. Open a published event in two sessions. Keep the participant on the map. Publish a notice from **Avisos** as the administrator.
2. Select **Editar**, change the message and save. Within 15 seconds the banner should show the correction and **Editado em**. Open the banner and check that the original publication time is still present and there is only one entry.
3. Select **Remover** and cancel. Check that the notice remains. Repeat and confirm. Within 15 seconds the other session should lose the notice without reloading. A fresh visit should also omit it.
4. Publish two notices. Correct the older one. The newest stays first on the map, in the list and after reloading.
5. Open the same notice as two administrators. Save one correction and try to overwrite or remove it from the other session. Check that the first correction survives and the second draft can still be copied.
6. While editing, let a notice expire, remove it from another session or revoke access. Check that a warning appears, the text remains available and saving is disabled.
7. Submit an edit or confirm removal just after a colleague removes the notice, before the next poll. The 404 closes the form and refreshes the list. The edit text remains available to copy.
