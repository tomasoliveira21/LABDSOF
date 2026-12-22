# US-45 · Edit or remove an announcement

[Issue #104](https://github.com/tomasoliveira21/LABDSOF/issues/104) · [US-44](US-44-publish-an-announcement.md) · [Events contract](../../backend/events/contracts/openapi.yaml) · [API outline §3](../Technical/api-outline.md)

In **Avisos**, an EventAdmin or a member of a live team with `Announcements.Publish` can correct an active notice or remove it after confirmation. Other readers see the updated text and edit time or lose the notice within 15 seconds on a visible event page with a working network (SC6, NFR-04).

## Changes to an existing notice

Both operations use `/api/v1/events/{eventId}/announcements/{announcementId}`. Events rechecks current membership, permissions and event status on each write. The notice must still be active in that event.

| Operation | Behaviour |
|---|---|
| PATCH | Send `message` as plain text with the same 1–500 character limit as publication. Send a future `expiresAt` to replace the deadline, omit it to keep it, or send `clearExpiry: true` to remove it. HTTP 200 returns the same ID and publication time with a server-assigned `editedAt`. |
| DELETE | HTTP 204. The server discards the original text and retains the position of the removal. Repeating the operation returns 404. |
| Refusals | Invalid content, a conflicting expiry request or a client-supplied timestamp returns 400. A member without the permission gets 403. An inaccessible event, a missing or inactive notice or a notice under another event returns 404. A visible event outside Published returns 409. |

The browser preserves the exact expiry when only text changes. A poll that sees another edit while the form is open disables submission until the author reopens the form. Concurrent writes that arrive before either browser sees the other change are serialized by Events. A removal cannot be undone by a late edit.

## Delivery

Flyway V6 adds edit and removal times. Deletion replaces the text with a fixed placeholder and expires the row for earlier readers that only understand deadlines. The minimum expiry is one microsecond after publication to satisfy the existing database constraint even if the clock moves backwards. Writers use the existing event lock and move the row to a new position above the current maximum. Positions survive deletion of the last visible notice. A read uses one PostgreSQL snapshot for the cursor and the rows, so a concurrent edit belongs to this snapshot or a later poll.

- A fresh GET lists only active notices, latest change first. A GET with `after` sends the latest state of each ID changed since that cursor. Several edits before one poll appear once.
- A removed notice is represented only by `{"announcementId":"…","removed":true}`. This also clears a stale item when an edited expiry passes before the next poll. The client discards matching IDs in the list and the map banners, then advances the cursor even when nothing remains.
- A visible page polls every 10 seconds with up to 1 second of jitter. The existing hidden-tab and retry policy still applies. Successful edits and removals trigger a fresh read for the author. Logs include the correlation ID, actor, event, announcement ID and timestamp. They omit message text.

## Verification

Run `mvn -f backend/events/pom.xml verify` with Docker, then `npm test` and `npm run build` in `frontend/`. See `AnnouncementsIT`, `ContractIT`, `announcements.test.mjs` and the gateway checks in `infra/tests/events_smoke.py`.

1. Open a published event in two sessions. Keep the participant on the map. Publish a notice from **Avisos** as the administrator.
2. Select **Editar**, change the message and save. Within 15 seconds the banner should show the correction and **Editado em**. Open the banner and check that the original publication time is still present and there is only one entry.
3. Select **Remover** and cancel. Check that the notice remains. Repeat and confirm. Within 15 seconds the other session should lose the notice without reloading. A fresh visit should also omit it.
