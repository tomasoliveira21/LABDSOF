# US-57 · Event attendance badge

[Issue #115](https://github.com/tomasoliveira21/LABDSOF/issues/115) · [Thresholds](../Product/features.md#63-badges-decided) · [Venue check-in](US-58-check-in-at-the-venue.md) · [Badge preferences](US-56-badge-preferences.md) · [API](../../backend/badges/contracts/openapi.yaml)

Rita enables **Ganhar distintivos** before scanning the venue QR. Her first valid check-in earns Madeira. She can check in again without changing the total. After attending three different events, she sees **Presença em eventos**, **Bronze**, **3 eventos**. The aggregate spans all years. The badge shows no event names, dates, map points or links.

## Decisions and delivery

1. **Proof of attendance.** Events validates the QR, membership and dates and publishes [CheckInRecorded](../../backend/events/contracts/events/check-in.recorded.schema.json). Badges consumes the existing `badges.events-events` queue. A check-in requires the Events producer, version 1, an event ID, a participant matching the actor and a check-in time. `EventChanged` shares the queue and earns nothing. A malformed delivery goes to the queue’s dead-letter queue. Storage failures follow the normal retry policy. The outcome log uses a correlation ID without account or event details.
2. **Eligibility.** As in US-56, earning starts off. Under the same account lock as changes to preferences and deletion, Badges checks the tombstone and compares `checkedInAt` with the beginning of the current earning period, inclusive. Delivery during a pause or from an earlier period earns nothing. Enabling later does not turn a repeat scan into a new first check-in. The setting, empty list and scan confirmation explain that earning must already be on at the first valid check-in for each event. Hiding suppresses the list and keeps the earning choice.
3. **Once per event.** In one transaction the consumer records the message ID, inserts a unique account and event key, counts that account’s keys and saves `EventAttendance` with a null `eventId`. A duplicate delivery with the original ID stops at `processed_message`. A fresh message ID for the same attendance stops at the V7 primary key. Both report tracks stay independent. A failed transaction leaves the delivery retryable.
4. **Retention.** V7 stores one SHA-256 digest of the two fixed-width UUIDs per account and credited event. Badges stores no raw event ID, scan time or QR for this track. A known pair can be matched against the digest, so this is personal data. The keys keep counts stable when Events [expires its records](283-remaining-nfr-checks.md#8-venue-check-in-retention-nfr-19). A pause preserves the keys. `UserDeleted` removes progress and preferences, cascading to the keys. A later delivery finds the tombstone. Sign-up terms `2026-12-28` explain this lifecycle.
5. **Read path.** `GET /api/v1/me/badges` uses the signed token subject. The existing private page refreshes its visible list and shows the aggregate even when event memberships are unavailable.

## Acceptance and regression checks

| Case | Expected result | Automated check |
|---|---|---|
| AC-1 · Broker redelivery, new message ID for the same event, three different events | One credit per event, only the owner can read it | `BadgesIT.attendanceThroughTheBroker` |
| AC-2 · 1, 3, 10, 50, 100 and 500 events | Wood, Bronze, Silver, Gold, Platinum and Diamond respectively. Reports keep their own progress. | `BadgesIT.attendanceTiers`, `BadgeTierTest` |
| Hidden, paused, pre-opt-in, resume, second account at the same event | Respect the saved choice and the scan time. Each account is independent. | `BadgesIT.attendancePreferences` |
| Duplicate writes and deletion in either order | Serialize, erase progress and keys, reject late deliveries | `BadgesIT.concurrentCheckInsAndDeletion`, `attendancePreferences` |
| Invalid participant, timestamp, producer or message version, unrelated event update | No credit, malformed messages dead-lettered | `AttendanceListenerTest`, `BadgesIT.invalidAttendanceGoesToItsOwnDeadLetterQueue` |
| Message passed between services | Fixture validates against both contracts | `ConsumedContractIT.checkInMatchesBothSidesOfTheEventsContract` |
| First check-in before opt-in or while paused, then a repeat after enabling | Attendance is confirmed. No new badge credit for that event. | `BadgesIT.attendancePreferences`, `CheckInIT.repeat`, `checkIn.test.mjs` |
| Owner view | Portuguese singular and plural, no event link | `badgeView.test.mjs` |

## Handoff

Run `mvn -f backend/badges/pom.xml clean verify` with Docker. In `frontend` run `npm test` and `npm run build`. For a manual check, enable earning, scan a running event twice and open **Distintivos**. Check in at two more events and verify Bronze. Hide and restore the list. With a fresh account, check in before enabling earning. Enable it and scan again at the same event. Verify that the empty list explains why the repeat cannot count.

Flyway applies V7 on startup. Pending messages on the existing queue use their original check-in time. No backfill from the Events database is performed. Keep the Events and PostgreSQL clocks synchronised and [update the terms version](../Technical/local-delivery.md) on an existing Keycloak realm.
