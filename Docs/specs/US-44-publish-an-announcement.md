# US-44 · Publish an announcement

[Issue #103](https://github.com/tomasoliveira21/LABDSOF/issues/103) · [F10](../Product/features.md#f10--announcements) · [API outline §3](../Technical/api-outline.md) · [Events contract](../../backend/events/contracts/openapi.yaml)

An EventAdmin or a member of a live team with `Announcements.Publish` opens **Avisos** in the event and publishes a message. The participant sees the notice and its publication time without reloading. The delivery target is 15 seconds with the event open and visible (SC6, NFR-04).

## Behaviour

| Case | Expected result | Automated check |
|---|---|---|
| AC-1 · Publish in a published event | HTTP 201 with server-assigned UUID and time. A participant's next poll includes the notice once. | AnnouncementsIT.liveFeed |
| AC-2 · A member lacks the permission or loses it after opening the form | HTTP 403. No new announcement. | AnnouncementsIT.rechecksPermission |
| A caller belongs to a different event or has been removed | GET and POST both return the same 404 as an unknown event. | AnnouncementsIT.hidden, events_smoke.py |
| A permitted reader tries to publish in a draft, suspended or closed event | HTTP 409. The feed follows the usual event visibility rules. | AnnouncementsIT.unpublishedEventsDoNotAcceptNotices |
| Blank text, invalid expiry or client-supplied publication time | HTTP 400. Content is rendered as plain text. | AnnouncementTest, AnnouncementsIT.invalidPublication |
| Expiry or a repeated delivery | Only active announcements remain, newest first, with one entry per ID. | AnnouncementsIT.activeOnly, announcements.test.mjs |

## Decisions

- Events owns the data. Flyway V3 adds `announcement`. V4 assigns positions to existing rows in their original order and indexes the event and position together. Publication needs no new broker message. The structured log after commit contains the correlation ID, event, announcement, actor and time. The text stays out of logs and the author stays out of the participant feed.
- The message is required and limited to 500 characters. Whitespace is trimmed. An optional local expiry becomes an ISO timestamp and must be later than the server's publication time. These limits and the published-only write rule are implementation choices for US-44.
- `GET /api/v1/events/{eventId}/announcements` returns `items`, `cursor`, `serverTime` and `canPublish`. The latter controls the form. POST checks the current membership and team grants independently. Neither operation trusts roles supplied by the browser.
- A visible event page polls once every 10 seconds plus up to one second of jitter. The next request sends the previous `cursor` as `after`. Positions are decimal strings on the wire to preserve 64-bit precision. Each writer holds an exclusive transaction advisory lock for its event while assigning the next position and committing. A reader takes the highest committed position and returns active items above `after` through that position. A later commit belongs to the next poll. Clock corrections cannot move a new notice behind an earlier cursor (`AnnouncementsIT.clockRollback`). [US-45](US-45-edit-or-remove-an-announcement.md) advances the cursor for edits and removals, preserves publication order and lists inactive changes in `removedIds`.
- A 401, 403 or 404 clears the feed and stops polling until a manual retry. A failed POST keeps the draft and failure visible even when the next poll revokes publication access. Only successful publication requests an immediate full refresh.
- The web app merges updates by ID and drops expired notices using server time. It clears the list on loss of access. Other event pages show the latest notice and link to **Avisos**. If several arrive in one poll, each gets a banner for that interval. Polls pause in a hidden tab and respect the shared retry policy. Editing and removal belong to [US-45](https://github.com/tomasoliveira21/LABDSOF/issues/104), weak-network mode to [US-46](https://github.com/tomasoliveira21/LABDSOF/issues/117).

## Reproduce

Run `mvn -f backend/events/pom.xml verify` with Docker available, then `npm test` and `npm run build` in `frontend/`.

Open a published event in two separate sessions. In the participant session leave the map visible. Immediately after a successful poll, publish “Entrada 3 fechada. Usa a entrada 1.” via **Avisos** in the admin session. Check that the participant sees it with the time within 15 seconds. Open the banner and verify that the list has one entry and no publication form for a participant without the permission. Repeat after granting and revoking the team permission. The browser suite and L2 load measurements are tracked in [#281](https://github.com/tomasoliveira21/LABDSOF/issues/281) and [#282](https://github.com/tomasoliveira21/LABDSOF/issues/282).

### Review regression checks

1. Type a notice as a member of a publishing team. Revoke the grant in a second session and submit before the next poll. The 403 must leave the draft and failure visible. Wait through another poll and verify that the text can still be copied and submission is disabled.
2. Remove an active reader from the event. In the network panel check that the first 404 clears the list and no more announcement GETs follow for at least 12 seconds. **Tentar novamente** must start a fresh read without a cursor.
3. For an automated clock rollback check, run `AnnouncementsIT.clockRollback`. The test moves the second publication's timestamp behind the first one and checks both the delta and the full feed.
