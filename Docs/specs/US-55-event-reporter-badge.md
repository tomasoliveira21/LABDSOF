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
- [GET /api/v1/me/badges](../../backend/badges/contracts/openapi.yaml) reads the authenticated account. Each `EventReporter` carries its event ID. The browser waits for memberships before rendering event rows. A failed request offers a retry and keeps the overall history visible. Missing or repeated names use the same short references as account deletion. The same access rules as *Os meus eventos* govern links. Account deletion removes both tracks and all credits.

## Reconciliation after rollback

If V6 ran and a pre-US-55 image later processed decisions, that image updated credits and history only. Flyway will skip V6 on the next upgrade. Rebuild the event rows once before restarting the newer image, even if the queues have already drained.

Take the [usual backup](../Technical/local-delivery.md#6-backup-and-recovery-g7). From the repository root on the new release, with PostgreSQL running, stop all Badges consumers before rebuilding. For the local Compose stack run the following in a shell.

```sh
set -e
migration=backend/badges/src/main/resources/db/migration/V6__backfill_event_reporter.sql
test -s "$migration"
docker compose -f infra/compose.yaml build badges
docker compose -f infra/compose.yaml stop badges
docker compose -f infra/compose.yaml exec -T postgres psql -X -U badges -d badges --single-transaction -v ON_ERROR_STOP=1 -c "DELETE FROM badge_progress WHERE track = 'EventReporter'" -f - < "$migration"
docker compose -f infra/compose.yaml up -d --no-deps badges
```

The delete and backfill commit together. This restores missing rows, updates changed counts and removes badges with zero credits. It preserves the other tracks, credits, preferences and Flyway history. On SQL failure, keep Badges stopped, fix the error and retry. After restart check that the queue drains and run the [smoke test](../Technical/local-delivery.md#7-smoke-test).

## Verification

Run `mvn -f backend/badges/pom.xml verify` with Docker and `npm test` followed by `npm run build` in `frontend/`. The integration tests in `BadgesIT` cover the table above, late and duplicate messages, the backfill, account isolation, preferences and deletion. The browser view tests cover duplicate and missing names, links and counts. To check a membership failure, delay and then fail `GET /api/v1/me/memberships` on a direct visit to `/distintivos`. Expect a loading message followed by **Tentar novamente**. Restore the endpoint and retry to see the event names without reloading.

To check manually, enable **Ganhar distintivos** in **Distintivos** before submitting reports. Have another account perform the reviews in the table. Check **Progresso** and **Ocorrências por evento** after each refresh. Hide the list, reload, then show it again to verify that the remaining badges are preserved.
