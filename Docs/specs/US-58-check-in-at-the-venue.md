# US-58 · Check in at the venue

[Issue #116](https://github.com/tomasoliveira21/LABDSOF/issues/116) · [F16](../Product/features.md#f16--event-check-in-should) · [API outline §3 and D7](../Technical/api-outline.md) · [Screen states](../Product/mockups/US-58-venue-check-in.svg)

Rita has joined the event (US-12). She scans the QR at the entrance with her phone camera and sees the event map. A successful check-in records attendance for the [event attendance badge](https://github.com/tomasoliveira21/LABDSOF/issues/115).

## Behaviour

| Case | Expected result | Automated check |
|---|---|---|
| AC-1 · First scan in a running event | The participant sees *Presença registada.* Events records the server time and sends one message to Badges. | `CheckInIT.checkIn`, `EventContractIT.attendanceMessage`, `checkIn.test.mjs` |
| AC-2 · A repeated scan, including concurrent requests | 204 with the original timestamp unchanged, even after the event ends. One row and one message per event and user. | `CheckInIT.repeat` |
| AC-3 · First scan before the first day, after the last day or closed | The event still opens. 422 and no new attendance. | `CheckInIT.outside`, `checkIn.test.mjs` |
| Single-day event, midnight and summer time | Both dates are inclusive in Europe/Lisbon. | `CheckInServiceTest.bothEndsOfASingleLisbonDayCount`, `outsideTheLocalDayDoesNotCount` |
| Ordinary page, invitation or friend link | No check-in request | `checkIn.test.mjs` |
| Missing token, wrong issuer or audience | 401 | `SecurityIT` over the [Events contract](../../backend/events/contracts/openapi.yaml) |
| Suspended event (US-09) | A participant gets 404 even on a repeat. An EventAdmin can confirm their own existing attendance with a valid code. No new attendance is allowed. Reactivation restores participant access. | `CheckInIT.suspended` |
| Not a member, removed membership or hidden event | 404 without disclosing the event | `CheckInIT.accessAndInput`, `events_smoke.py` |
| Member requests the QR, submits the invitation or a different event’s code | 403 | `CheckInIT.accessAndInput` |
| Missing or malformed code, extra user ID | 400 | `CheckInIT.accessAndInput` |
| Event or membership changes between access check and lock | No write with stale permissions | `CheckInServiceTest.onlyPublishedEventsHaveAVenueQr` |
| Connection failure or lost response | Retry is offered. A repeated POST is safe. | `checkIn.test.mjs`, `CheckInIT.repeat` |
| Account deletion | The participant’s check-ins and pending and published outbox messages are deleted across events. | `CheckInIT.deletionErasesPublishedAndPendingCheckInsAcrossEventsForThisUserOnly` |

## Decisions and contracts

1. **Venue QR.** Events V8 gives each existing and new event a random UUID independent of its join code. In **Configuração**, an EventAdmin can reveal or save the QR via `GET /api/v1/events/{eventId}/check-ins/venue-code` for a published event. Printing before opening day is allowed. The response has `Cache-Control: no-store`. Only display the code at the venue. A static QR can be photographed and forwarded, so it proves possession of the code, not physical location.
2. **Opening the map.** The QR encodes `/events/{eventId}#check-in={venueCode}`. The fragment survives sign-in and stays out of HTTP request paths. Once signed in, the app removes the fragment from both the address and the return path. The current account’s scan survives view changes within the event. Reading the same QR again starts a fresh request. A 404 triggers bounded retries for a delayed membership update, then offers a manual retry. The page remains available independently of check-in. The invitation flow still handles membership. Scanning never joins an event.
3. **Identity and time.** `POST /api/v1/events/{eventId}/check-ins/me` accepts only `{ "venueCode": "…" }`. The token subject identifies the member. Events uses the server clock, the published status and the local dates. Shared locks on the checked event and membership versions keep those decisions valid through commit. The participant can still see a closed event under existing access rules.
4. **Exactly one attendance.** The primary key of `attendance_check_in` is `(event_id, user_id)`. Only the successful insert enqueues [CheckInRecorded](../../backend/events/contracts/events/check-in.recorded.schema.json) in the same transaction. The existing outbox routes it via `farol.events` and `check-in.recorded` to `badges.events-events`. The structured log and outbox carry the correlation ID. The log records the opaque user ID and distinguishes `RECORDED`, `REPEAT` and `REPEAT_OUTSIDE_WINDOW`. Only `RECORDED` sets `recorded` to true. Neither contains the code. Removing membership keeps the versioned copy and the original attendance. `UserDeleted` deletes the copy and cascades to attendance. Events then deletes that account’s pending and published check-in messages (US-05 D18). V9 indexes the user ID in `CheckInRecorded` outbox rows regardless of publication status. The sign-up terms (`2026-12-24`) describe the data, badge purpose and retention period in [the assessment §7](../Technical/security-and-privacy-assessment.md).

## Verification and handoff

Run `mvn -f backend/events/pom.xml verify` with Docker. In `frontend` run `npm test` and `npm run build`. The gateway checks are in `infra/tests/events_smoke.py`.

1. As an EventAdmin open **Configuração** for a published event. Select **Mostrar QR de presença** and save the image for display at the entrance.
2. As a member open the ordinary event page, then scan the venue QR twice. Check the confirmation, the map and absence of the code in the address after each scan.
3. Repeat with a published future event. The map opens with an explanation that attendance was not recorded.

**Sprint C follow-up for Events (NFR-19).** Account deletion is implemented. Automatic expiry 30 days after closure is still pending. Once [US-13](https://github.com/tomasoliveira21/LABDSOF/issues/93) supplies the closure time, the scheduled job must remove attendance and its outbox copies for the expired event. Test both sides of the deadline, repeated runs, isolation from other events and preservation of the badge count. The related [NFR checks](https://github.com/tomasoliveira21/LABDSOF/issues/283) currently mention help requests.

US-58 supplies the attendance record and producer. US-57 owns consumption, deduplication on delivery, deleted-account checks and the badge tier. No new broker binding is needed.
