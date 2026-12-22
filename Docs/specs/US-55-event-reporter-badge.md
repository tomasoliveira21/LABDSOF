# US-55 · Event reporter badge

[Issue #113](https://github.com/tomasoliveira21/LABDSOF/issues/113) · [Thresholds](../Product/features.md#63-badges-decided) · [Report history](US-54-report-history-badge.md) · [Preferences](US-56-badge-preferences.md)

A participant earns a separate badge in each event where the team confirms at least one eligible report. A confirmation counts once in that event and once in the participant's overall history. Help requests and attendance never count towards either track.

## Acceptance

| Action | History | Event X | Event Y |
|---|---|---|---|
| Confirm three reports in X and one in Y | 4 · Bronze | 3 · Bronze | 1 · Wood |
| Withdraw one confirmation in X | 3 · Bronze | 2 · Wood | 1 · Wood |
| Withdraw both remaining confirmations in X | 1 · Wood | Absent | 1 · Wood |

Both tracks use the same thresholds. A report that expires or is resolved retains its credit. Only a newer decision for the same report, participant and event can change it.

## Implementation and rollout

- The existing Reports consumer locks the account, checks deletion and earning preferences and applies the versioned credit. One aggregate query counts all confirmed credits for the account and those for the affected event. The transaction updates both rows in `badge_progress`, removing a row when its count reaches zero. The message ID, credit and both badges commit together.
- Flyway V6 groups existing confirmed credits by account and event to populate missing badges. The credits already reflect eligibility. This preserves earlier progress when earning is paused or the list is hidden. No message replay, broker changes or database reset are needed.
- [GET /api/v1/me/badges](../../backend/badges/contracts/openapi.yaml) reads the authenticated account. Each `EventReporter` carries its event ID. The browser uses the existing memberships list for names and links, with a short event reference when the name is unavailable. The same access rules as *Os meus eventos* govern links. Account deletion removes both tracks and all credits.

## Verification

Run `mvn -f backend/badges/pom.xml verify` with Docker and `npm test` followed by `npm run build` in `frontend/`. The integration tests in `BadgesIT` cover the table above, late and duplicate messages, the backfill, account isolation, preferences and deletion. The browser view tests cover event names, links and counts.

To check manually, enable **Ganhar distintivos** in **Distintivos** before submitting reports. Have another account perform the reviews in the table. Check **Progresso** and **Ocorrências por evento** after each refresh. Hide the list, reload, then show it again to verify that the remaining badges are preserved.
