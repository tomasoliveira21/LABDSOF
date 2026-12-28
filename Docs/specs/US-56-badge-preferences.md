# US-56 · Badge preferences

[Issue #114](https://github.com/tomasoliveira21/LABDSOF/issues/114) · [F14](../Product/features.md#f14--badges-for-confirmed-reports) · [API outline §6 and D9](../Technical/api-outline.md) · [OpenAPI](../../backend/badges/contracts/openapi.yaml)

Open **Distintivos** or **Preferências de distintivos** in the account area. Change either setting and select **Guardar preferências**. The account's saved settings control the list and earning independently.

| Choice | Effect |
|---|---|
| No preference saved | Earning is off and visibility is private. Reading the defaults creates no row. |
| Ganhar distintivos | Only new confirmations and first check-ins in the current opt-in period count. Pausing keeps existing progress. A withdrawal can still correct a previously credited report. |
| Ocultar os meus distintivos | The owner also sees an empty list. Showing the list again restores the view of saved progress. Hiding leaves the earning choice unchanged. |

## Storage and delivery

- US-56 implements the Badges option of API outline O5. The gateway already routes both operations to Badges. No new public or friend-facing read exists (D9). `Private` means visible only to the owner, `Hidden` suppresses the owner's list as well. Both use the signed subject of the access token.
- Flyway V4 creates `badge_preferences` keyed by account. The latest opt-in timestamp doubles as the earning flag. A null value means paused. Changes to visibility and repeated writes preserve an active start time. The old service-wide demo flag is retired. Existing progress stays private and new credit requires individual opt-in.
- The preference write and both badge listeners use the same transaction lock per account. [US-57](US-57-event-attendance-badge.md) applies the same boundary to `checkedInAt`. The listener checks the decision time in the Reports payload against the start of the active period. Delivery during a pause, before first opt-in or from an earlier period yields no new credit. Message IDs still suppress duplicate delivery. A withdrawal outside the active period can update only an existing report for the same account and event, with a higher version. It cannot create a new link.
- The service stores only the current preference. A pause followed by resumption starts a fresh window, so even confirmations from a previous enabled period that first arrive after resumption are skipped. The time comparison assumes synchronised Reports and PostgreSQL clocks. [US-05](US-05-delete-my-account.md) (D20 to D22) erases preferences, credits and progress with the account and drops the delayed events. A change of preferences takes the account's lock and gets `401` once the account is deleted, so it never writes the row again.
- The existing structured request log includes the method, path, status, duration and correlation ID. The preference body stays out of logs.

## Verification

Run `mvn -f backend/badges/pom.xml verify` with Docker available, then `npm test` and `npm run build` in `frontend/`.

| Check | Evidence |
|---|---|
| AC-1 · Another account cannot access a badge or change its visibility. Hiding and showing preserve progress. | BadgesIT.privateByDefault |
| AC-2 · Pausing blocks new credits, preserves existing ones and accepts corrections. Re-enabling skips delayed decisions from the pause. | BadgesIT.pauseAndResume, BadgesIT.disabledEarning |
| No token or an invalid body cannot change settings. The gateway serves the authenticated default. | BadgesIT.privateByDefault, BadgesIT.invalidPreferencesCannotOptIn, badges_smoke.py |

For a browser check, enable earning on a fresh synthetic account. Have a different reviewer confirm one report. Check for *Madeira*. Hide the list, reload, pause earning, then show the list again. The saved badge should still be there. Confirm a second report during the pause and resume. Only a new confirmation after resumption should raise the count.
