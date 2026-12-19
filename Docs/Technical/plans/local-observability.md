# Local observability decisions

**Issue:** [#148](https://github.com/tomasoliveira21/LABDSOF/issues/148) · **Tracker:** [#147](https://github.com/tomasoliveira21/LABDSOF/issues/147) · **Updated:** 26 October 2026

**I1–I3 architecture accepted; implementation/evidence pending.** Status reconciled on 31 October (#166) against the guide/NFR agreement recorded on 26–27 October. This document selects the local software, data paths, endpoints, storage bounds, SLIs, dashboard and alert rules. Instrumentation, configuration files, live panels and measured compliance remain implementation/evidence, not an unanswered architectural choice or a result fabricated by this PR.

## 1. I1: minimum local demonstration stack

Assignment §6.7 (PDF pp.10–11) requires structured logs, health checks, relevant metrics, **correlation or trace identifiers**, error reporting and a small dashboard. Therefore correlation IDs satisfy the identification requirement; a distributed tracing platform is unnecessary for this academic demo. This simplification supersedes the earlier Collector/Tempo/separate Alertmanager proposal from #151.

Use the shared `infra/compose.yaml` and optional `observability` profile. **Only two extra containers: Prometheus and Grafana.**

| Tool | Minimum use | Access/storage |
|---|---|---|
| Spring Boot Actuator + Micrometer | Existing Java processes expose health, HTTP/JVM and a few business metrics | Private management port 8081; `/actuator/health` and `/actuator/prometheus`; no LAN management mapping |
| Prometheus | Scrape service and RabbitMQ metrics every 15 s | UI `127.0.0.1:9090`, private scrape network; named volume, 1-day retention and 512 MiB cap |
| Grafana | One small dashboard and Grafana-managed alert rules using Prometheus | `127.0.0.1:3001`; local credentials; built-in alert handling, no external receiver or separate Alertmanager container |
| Docker console logs | Structured errors and correlation across the request path | `docker compose logs`; rotation 10 MiB × 2 files/container; sanitised evidence exports deleted within 14 days |

Enable RabbitMQ's private `rabbitmq_prometheus` plugin on 15692. No separate log store, trace backend, OpenTelemetry agent/Collector, Tempo, Jaeger, cloud account or notification integration is required. The previous larger stack remains an optional future alternative, not a demo dependency. [Grafana's built-in Alertmanager](https://grafana.com/docs/grafana/latest/alerting/set-up/configure-alertmanager/) handles Grafana-managed rules; operators inspect firing/resolved states in the UI. This demonstrates local error/alert reporting, not delivery of email/Slack notifications.

Start with the existing laptop; record `docker stats --no-stream` during the demo. No 24 GiB machine or extra fixed RAM reservation is an acceptance requirement. Actual capacity is measured, not guaranteed. Pin compatible image versions when creating the implementation; do not use mutable `latest` in its committed Compose.

## 2. Small configuration and correlation contract

Version one `infra/observability/prometheus.yml`, Grafana's Prometheus datasource and one dashboard JSON. Create the three core Grafana rules through the UI, then export their provisioning configuration into Git so the demo can be reproduced; no plugin or external alert service. Secrets stay in ignored `infra/.env`. These are files to implement, not configuration claimed to exist already.

- Generate a random `correlationId` at ingress. Preserve it in the HTTP response, structured service logs and AMQP `correlation_id`; reject/replace invalid or excessive incoming values. A log entry records time, level, service, operation, outcome and this ID. Show the same ID on submit, outbox publication, consumption and final outcome. This is **log correlation**, not a claimed distributed trace.
- Never log incident text, prompt/completion, coordinates, names, tokens or credentials. IDs are log fields, never metric labels. Bound labels to service, environment, operation and outcome.
- Persist submission/commit/suggestion timestamps in Reports; compute the full submission-to-storage latency from those milestones, not provider-only timing. Counters cover failures/fallbacks; gauges expose outbox age and cohort counts.
- Read errors with `docker compose --env-file infra/.env -f infra/compose.yaml logs --tail=100 reports`; filter the displayed logs by the correlation ID when demonstrating one request. No separate log viewer is needed.
- Down/no-data is displayed explicitly; an empty graph is not evidence of a healthy service.

## 3. I2: exact indicators and targets

The [ADR-005 coverage definition](../adr/0005-ai-triage-provider-and-evaluation.md#coverage-definition-aligned-26-october-2026-145) remains authoritative. All targets below are **specified targets, not measured achievements**.

| Indicator | Formula/window | Target |
|---|---|---|
| Durable help creation | Successful committed creates / valid authorised attempts, rolling 7 advertised-service days | ≥99.5%; 5xx, timeout and unresolved ambiguous commits are misses |
| Commit latency | API ingress → DB/outbox commit; count failures separately, 15 min with ≥20 attempts | p95 ≤2 s |
| Operator visibility | Committed request visible through authorised polling within 5 s / committed requests, 1 h | ≥99.9% operational target; **100% with AI off in SC5 test** |
| Useful AI triage | Schema/semantic-valid non-abstained suggestion (category and priority; the team is no longer an AI output since 15 November 2026) stored within 30 s / **all pre-defined AI-eligible submissions in a 1 h cohort** | **≥95%**; errors, invalid/late output and abstentions remain misses |
| Event propagation | Oldest unpublished outbox age and publish-to-consumer delay | p95 ≤10 s in normal 15 min windows; expose broker failures explicitly |
| Transport freshness | Age of the last validated import | Warning after **5 min**, polling **30 s**, matching guide J1/J2 |
| Quality | Reviewed offline dataset and raw model output, separate from live traffic | First zero urgent-case failures, then ≥80% category accuracy and correct expected abstentions (team gate dropped on 15 November 2026) |

*3 December 2026 (#176), Proposed, to be confirmed in the Sprint B review:* metrics are kept 1 day, so durable help creation is measured per demo or k6 run with at least 200 creates instead of rolling 7 days, and useful AI triage holds for one request every 30 s, one model call at a time ([NFRs §7.1](../../Product/non-functional-requirements.md#71-how-nfr-03-nfr-12-and-nfr-13-are-measured)).

**One-hour accounting implementation:** at time `T`, the cohort contains submissions in `[T−3630 s, T−30 s)`, so every included request's 30 s deadline has expired. Query the persisted submission/outcome timestamps in a single consistent snapshot and expose two bounded-label gauges: `farol_triage_window_eligible` and `farol_triage_window_valid_on_time`. Export these every 15 s; the ratio is numerator/denominator **only when the denominator > 0**. Do not reconstruct submission cohorts from successful completion timestamps or omit unprocessed requests. Provider outcome counters are complementary, not a substitute for this denominator.

Show the full cohort count/ratio and degraded periods together. Empty cohorts display **No data**. Offline expected-abstention cases are scored separately and cannot inflate the live numerator. A deliberate AI-off demo can have 0% useful AI triage while SC5 still passes; it is evidence of fallback, not a reason to report a false 95% success.

## 4. I3: one dashboard and the alert rules

**One dashboard, four groups of panels:**

1. Service health, request/error counts and HTTP latency.
2. Saved requests, AI useful/on-time numerator/denominator, fallback counts and end-to-end latency.
3. Outbox age, RabbitMQ queue/DLQ depth and broker health.
4. Transport data age and JVM memory. Inspect container CPU/RAM with `docker stats`; no host exporter needed.

**Three core alerts** are enough for the small demonstration: service/telemetry down, outbox stalled and useful triage below target. Keep the additional product signals below as dashboard/manual acceptance checks; they do not require a separate alert rule for every row.

| Rule | Trigger/window | Severity and local response |
|---|---|---|
| **Service down** | **Prometheus `up == 0` for an expected service for 2 min** (the core rule below). An authenticated API probe (two failed 30 s probes in succession) is a later option: nothing in the stack obtains a Keycloak token for it yet | Critical: inspect gateway/DB/release; preserve data and roll back bad code |
| Committed request not visible | Any reconciled committed request still missing after 5 s on two checks | Critical: reconcile request visibility; AI may be disabled but the saved request cannot disappear |
| Useful triage below target | Mature 1 h ratio <95%, at least 20 eligible requests, for 5 min | Warning: inspect queue/model/validation; keep manual handling. With fewer than 20 requests show the ratio/count but avoid noisy percentage paging |
| Urgent suggestion failure | Any reviewed/known urgent case under-prioritised or missing/late | Critical test/review failure; do not suppress it behind an aggregate percentage |
| Triage stuck | Oldest eligible pending request >30 s for 2 min | Warning: mark degraded, verify fallback and worker/provider |
| **Outbox stalled** | **Oldest pending row >60 s for 2 min** | Warning: inspect broker alarm/connection/confirm. This adopts the 60 s decision in NFR #139/resilience; the old 30 s research trigger is superseded |
| DLQ not empty | DLQ depth >0 for 1 min | Warning: inspect sanitised reason/schema, fix then replay manually; never auto-delete to silence it |
| Broker down / alarm | Broker down >60 s, or memory/disk alarm persists 30 s | Critical: check container/disk; durable saves should continue through outbox |
| Telemetry missing | Expected target/collector produces no sample for 2 min | Warning: monitoring failure, separate from application success/failure |
| Transport stale | Last valid data age >5 min | Warning: show stale-data notice; preserve last valid rows and event shuttles |

Grafana evaluates the three core rules every 15 s, with the thresholds/windows above: expected service down for 2 min, outbox >60 s for 2 min, and the mature one-hour triage ratio <95% for 5 min with >=20 eligible submissions. Configure no-data/error as a visible degraded state. The remaining table rows guide inspection and acceptance tests. View firing and recovery in Grafana; no email, Slack or paid receiver is configured.

## 5. Verification and documentary closure

| Assignment §6.7 point | Smallest evidence to show |
|---|---|
| Structured application logs | One JSON log entry from Reports |
| Health checks | Actuator health plus Compose service status |
| Relevant metrics | A request changes a Prometheus counter |
| Correlation or trace identifiers | The same correlation ID in HTTP/outbox/consumer log entries |
| Error reporting | Stop a dependency: error/fallback log and Grafana alert state |
| Small operational dashboard | The four-group Farol dashboard |
| Meaningful SLIs | Display counts/latency and the defined 95%/30 s cohort, with honest no-data/window state |


Minimum evidence: (1) healthy services and one live metric/dashboard, (2) the same correlation ID in submit/outbox/consumer/outcome logs, (3) stop/restart a service to show an alert firing and resolving, (4) with AI off the saved request stays visible and fallback increases, and (5) sanitised logs plus observed container usage. Record the tag/machine and screenshots or a short run record. Demonstrate an outbox delay with the broker stopped as part of the existing resilience demo.

The >=95%/30 s target and one-hour cohort remain the product specification. A short demonstration, a small sample or a provider-only benchmark cannot establish an hour-long SLO; show actual counts/window and no-data until the cohort is mature. SC5 still requires 100% visibility in its AI-off test.

**I1–I3 have explicit answers with two added containers.** More panels, distributed tracing, centralised log storage and external alert routing are optional extensions. Runtime files and results remain implementation evidence, separate from this documentary decision; architectural acceptance is based on those existing records and does not assert runtime success.

## 6. Implementation notes (20 November 2026, #148)

The files this plan names now exist: `infra/observability/prometheus.yml`, the Grafana data source, the dashboard JSON and the three alert rules as provisioning files (written directly, not exported from the UI), under the `observability` profile of `infra/compose.yaml`. Differences from §1–§4, measured or found while running it ([evidence](../evidence/148/README.md)):

- Rules are evaluated every **10 s**: Grafana's scheduler ticks every 10 s and refuses a 15 s interval. Scrape stays 15 s; the `for` windows are unchanged.
- Prometheus keeps **1 day or 512 MB**, Grafana keeps no state (provisioned at every start); both 256 MiB.
- The service-down rule also fires when Prometheus cannot be queried or returns nothing (telemetry down), shown in the drill.
- Correlation: the gateway and Reports accept 8 to 64 letters, digits or hyphens, the rule Auth & Users already used (#191). Reports stores the id with the outbox row and sends it as the AMQP `correlation_id`.
- Every Spring service and RabbitMQ is scraped; Events, Auth & Users, Reports and the gateway log the correlation id. No PostgreSQL exporter. No code emits `farol_triage_window_eligible` and `farol_triage_window_valid_on_time`, so the useful-triage rule shows *No data*, still none after #81–#83 (PRs #230, #232, #233) merge: they emit `farol.triage.fallback`, `farol.triage.suggested` and `farol.triage.decision`, not these gauges, which come with SC3 (#149); an empty triage panel does not mean triage is fine. The *Transport data age* panel (`farol_transport_data_age_seconds`) has data since US-40 (#84): Transports emits the seconds since its last valid import (`NaN` before the first one). SC3/SC5 measurement belongs to #149.

*22 November 2026 (#148, merge of `main`):* Events and Badges got Spring Security on `main` (#192, #201), so the scrape of their management port would have answered `401`. Both now have the management-port chain of Reports and Auth & Users, tested by a `ManagementPortIT`. Events keeps the `CorrelationIdFilter` of #192, registered once, plus this plan's two rules: an escaped exception is logged as `500`, and the status request is not logged. The gateway, Events and Badges repeat the management settings in their own `environment`, and Badges' health check reads readiness on `8081` ([evidence](../evidence/148/README.md#update-22-november-2026-after-merging-main)).

**Sprint B follow-up (#269).** Reports now publishes both mature-cohort gauges from one scheduled SQL snapshot. The lower bound is inclusive and the upper bound is exclusive. The immutable suggestion timestamp survives operator edits. An empty cohort has zero submissions and zero valid suggestions; the dashboard excludes it from the coverage ratio and the alert stays NoData. See the [synthetic follow-up and run protocol](../evidence/269-triage-cohort.md).
