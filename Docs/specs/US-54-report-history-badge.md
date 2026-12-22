# US-54 · Report history badge

[Issue #112](https://github.com/tomasoliveira21/LABDSOF/issues/112) · [F14 and thresholds](../Product/features.md#63-badges-decided) · [API outline §6–7](../Technical/api-outline.md) · [ADR-004](../Technical/adr/0004-service-communication.md)

A participant earns one private badge for confirmed reports across all events and years. Reports decides which reviews count under [US-50](https://github.com/tomasoliveira21/LABDSOF/issues/108) and [US-51](https://github.com/tomasoliveira21/LABDSOF/issues/109). Badges consumes those decisions and serves the result to the account that made the reports.

Until [US-56](https://github.com/tomasoliveira21/LABDSOF/issues/114) adds individual preferences, earning is **off by default**. For a demo with synthetic accounts only, set `FAROL_BADGES_EARNING_ENABLED=true` in `infra/.env` and recreate the Badges container before confirming reports. This setting affects the whole service, including pending deliveries.

## Acceptance

| Case | Expected result | Automated check |
|---|---|---|
| AC-1 · 1, 3, 10, 50, 100, 500 eligible reports | Wood, Bronze, Silver, Gold, Platinum, Diamond respectively. Each lasts until the next threshold. | BadgeTierTest, BadgesIT.confirmations, BadgesIT.diamond |
| AC-2 · A confirmation is withdrawn | Recalculate the count and tier. 500 → 499 loses Diamond, 3 → 2 loses Bronze, 1 → 0 removes the badge. | BadgesIT.diamond, BadgesIT.withdrawals |
| An old or repeated message arrives, including a withdrawal first | Each report contributes at most once. A late confirmation cannot undo a newer withdrawal. | BadgesIT.confirmations, BadgesIT.outOfOrder |
| Two writes overlap, or one fails | Updates to the same account serialize. A rollback leaves the message available for a retry. | BadgesIT.concurrent, BadgesIT.rollback |
| Earning disabled | An eligible decision leaves only its message ID and processing time. Redelivery after enabling cannot grant credit. | BadgesIT.disabledEarning |
| Broker starts before the service user exists | The listener retries login after the real setup script creates the user. | BadgesIT.provisionAfterStartup and the broker tests |
| A write exhausts retries and the operator replays it | The original key and failure class survive. A new report type counts when returned via the default exchange. | BadgesIT.replayAfterRecovery |
| Publishing an invalid decision to the DLQ fails | Recovery keeps the original diagnosis without exposing exception text. | DeadLettersTest |
| Invalid or anonymised reporter | A malformed decision goes to the dead-letter queue. An empty reporter earns nothing. | BadgesIT.invalidEvents |
| Another account supplies the reporter's ID | The endpoint returns only the authenticated account's progress. | BadgesIT.confirmations and the US-14 isolation test |

## Processing and privacy

1. The existing queue `badges.reports-events` receives [ReportConfirmed](../../backend/reports/contracts/events/report.confirmed.schema.json) and [ReportUnconfirmed](../../backend/reports/contracts/events/report.unconfirmed.schema.json). The consumer validates the envelope and decision together. It accepts any nonblank report type. Manual replays can use the queue name as the routing key. A reviewer confirming their own report earns nothing. Reports already suppresses that event.
2. One PostgreSQL transaction records the message ID. When earning is off it stops there. Otherwise it takes an advisory lock for the account and upserts the latest state per report. The account and event are immutable. A withdrawal keeps the version even at zero. Expiry and resolution do not withdraw credit.
3. Count the account's confirmed rows and update only its `ReportHistory` row. Flyway V3 adds the source rows and processed IDs. No database reset or new queue is needed. The service can drain earlier decisions waiting in RabbitMQ.
4. Database errors follow ADR-004's four attempts. Invalid messages go directly to the dead-letter queue. Badges waits for broker confirmation before acknowledging a dead letter. Dead letters carry the original routing key (`x-original-routingKey`), reason (`x-farol-error`) and exception class (`x-farol-exception`). Once the underlying failure is fixed, move the message back to `badges.reports-events`. Logs for processed decisions carry the correlation ID, decision type and outcome. They omit the reporter, reviewer, location and payload.
5. [GET /api/v1/me/badges](../../backend/badges/contracts/openapi.yaml) reads the JWT subject. The visible *Distintivos* page polls every 10 seconds with jitter, showing the total and tier in Portuguese. The empty state explains how to earn the first badge.

## Verification and handoff

Run `mvn -f backend/badges/pom.xml verify` with Docker available. The integration tests use PostgreSQL, the production RabbitMQ bindings and separate service users. Run `npm test` and `npm run build` in `frontend/`.

To check the UI, enable earning with synthetic accounts as above and open `/distintivos` as a participant. Have another account review three of the participant's reports across two events. Expect *Bronze* with three confirmed reports. Withdraw one confirmation and expect *Madeira* with two. Withdraw the rest and check that the badge disappears. The reviewer's own list should be unchanged.

US-55 adds per-event badges and US-56 adds earning preferences. [US-05](US-05-delete-my-account.md) (part C, D20 and D21) erases both the user's progress and report credits when the account is deleted, and ignores delayed decisions for a deleted account. US-55 and US-56 remain separate.
