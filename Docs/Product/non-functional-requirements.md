# Non-Functional Requirements

> LABDSOF 2026/27 · Sprint A · Assignment §6 (Common Technical Requirements), §8.3–8.5 and §9 (*Requirements and quality attributes*)
> **Status (24 October 2026):** one list of the quality attributes already spread across the repository, for the Sprint A deck (meeting with the professor of 22 October 2026, *Presentation contents*; #137). **No new decisions:** every target comes from the linked source. **[PROPOSED]** targets are not agreed by the team yet; **[PENDING]** means no target exists yet, with the owner from the [architecture decisions guide](../Technical/architecture-decisions-guide.md) (owners table). **Updated the same day:** the success-criteria targets confirmed, SC6 raised to 15 s, the outbox alert and the accessibility target set (§4). **Updated on 26 October 2026:** the resilience values are merged ([#52](https://github.com/tomasoliveira21/LABDSOF/pull/52), #43, 25 October 2026) and checked against [`architecture.md`](../Technical/architecture.md) §6, §9.1 and §10.1, unchanged; NFR-03 follows the triage coverage aligned in #145; NFR-19 takes the retention and consent proposals of the [Security and Privacy Assessment](../Technical/security-and-privacy-assessment.md) (#143). **Validated with the team on 26 October 2026:** every **[PROPOSED]** target is confirmed, and the **[PENDING]** ones get a value (§5); no target is left open (§3). **Updated on 3 December 2026 (#176):** NFR-03, NFR-12 and NFR-13 say how they are measured, with the changes to NFR-03 and NFR-12 *Proposed, to be confirmed in the Sprint B review*; every NFR has a sprint and a test, evidence or issue (§7), and a short test strategy (§8).
> Legend: see [`product-vision.md`](product-vision.md#legend).

Functional requirements (features and user stories) are in [`features.md`](features.md). This page lists how well Farol must do them: each requirement has a measurable target and the test, demo or metric that proves it. Categories follow the ISO/IEC 25010 quality characteristics; observability (assignment §6.7) and privacy (GDPR) are listed on their own because the assignment asks for them separately. The architecture drivers behind most of them are in [`architecture.md` §1](../Technical/architecture.md#1-architecture-drivers).

## 1. Summary

| Category | NFRs | Count |
|---|---|---|
| Performance efficiency | NFR-01 to NFR-06 | 6 |
| Reliability: fault tolerance and availability | NFR-07 to NFR-12, NFR-35 | 7 |
| Reliability: recoverability | NFR-13 | 1 |
| Security | NFR-14 to NFR-18 | 5 |
| Privacy and compliance (GDPR) | NFR-19 to NFR-21 | 3 |
| Functional correctness (AI) | NFR-22 | 1 |
| Usability and accessibility | NFR-23 to NFR-25 | 3 |
| Maintainability | NFR-26 to NFR-29 | 4 |
| Portability and compatibility | NFR-30 to NFR-32 | 3 |
| Observability | NFR-33 to NFR-34 | 2 |
| **Total** | | **35** |

## 2. Requirements

| ID | Category | Requirement | Measurable target | How it is verified | Source |
|---|---|---|---|---|---|
| NFR-01 | Performance efficiency | The participant app opens fast, even on a weak venue network | QR scan to venue map, logged in: ≤ 5 s cold, ≤ 1 s from cache | Automated test with network throttling (slow 3G) | [SC1](product-vision.md#5-measurable-success-criteria) · [driver D3](../Technical/architecture.md#1-architecture-drivers) |
| NFR-02 | Performance efficiency | A help request reaches the event team at once, without reloading | Submit to visible in the backoffice: p95 ≤ 5 s; same ≤ 5 s for a routed request on a responder's phone | Automated end-to-end test; under load in k6 scenario L3 | [SC2](product-vision.md#5-measurable-success-criteria) · [US-31](features.md#71-dor-check-and-split) |
| NFR-03 | Performance efficiency | The AI triage suggestion arrives in time | Submission to stored suggestion ≤ **30 s** (team decision); in operation ≥ 95 % valid suggestions stored within 30 s over a one-hour window; errors, timeouts and abstentions count as misses, including an abstention on a request with no text ([definition](../Technical/adr/0005-ai-triage-provider-and-evaluation.md#coverage-definition-aligned-26-october-2026-145), #145). *Proposed on 3 December 2026, to be confirmed in the Sprint B review (#176):* the target holds for one request every 30 s on a fixed schedule (#234 D1, accepted on 22 November 2026), one model call at a time, measured with the real model in a complete one-hour cohort with at least 20 eligible requests on the demo laptop (#269); concurrent arrivals are not covered (§7.1) | Timer in the triage worker; load test with the evaluation set; SLI on the dashboard | [SC3](product-vision.md#5-measurable-success-criteria) · [ADR-005](../Technical/adr/0005-ai-triage-provider-and-evaluation.md) · [observability](../Research/architecture-investigation/observability.md#slis-and-proposed-slos-i2) |
| NFR-04 | Performance efficiency | Announcements reach participants who have the app open | Publish to visible on an open app ≤ 15 s (polling every 10 s plus the server time) | Automated end-to-end test; during k6 scenario L2 | [SC6](product-vision.md#5-measurable-success-criteria) · [US-44](features.md#f10--announcements) |
| NFR-05 | Performance efficiency | Hold the read peak at the end of a concert with one instance per service | **200 read req/s** for 10 min plus 1 help request/s (lowered from ≈ 1,300 on 29 December 2026 after the k6 runs, approved by the team on [31 December 2026](../Meetings/2026-12-31-approval-of-proposed-decisions.md); 1,300 stays as the estimated peak of the festival, not demonstrated): errors < 1 %, server p95 < 500 ms, p99 < 1.5 s, 0 lost help requests; stress limit goal ≥ 1.5 × this target, 300 req/s (approved with it) | k6 scenarios L1–L5, run by hand in Sprint C (*performance evidence*, §7.3.2 item 7) | [driver D2](../Technical/architecture.md#1-architecture-drivers) · guide J3, C5 · [`architecture.md` §10.1](../Technical/architecture.md#101-peak-load-and-scaling-j3) |
| NFR-06 | Performance efficiency | Saving a help request is fast | API ingress to database/outbox commit: p95 ≤ 2 s over 15 min | Histogram metric | [ADR-012](../Technical/adr/0012-observability.md) · [observability](../Research/architecture-investigation/observability.md#slis-and-proposed-slos-i2) |
| NFR-07 | Reliability: fault tolerance | No help request is lost when the AI fails (degraded mode D1) | 100 % of requests shown to the operator at once, with their description and *"Not triaged"* (no category, no priority; meeting of 15 November 2026), with the AI off or slow | Automated test with the AI stopped (WireMock in front of the provider, on every PR); D1 demo | [SC5](product-vision.md#5-measurable-success-criteria) · [D1](features.md#31-degraded-mode-scenarios-decided-9-october-2026) · [driver D6](../Technical/architecture.md#1-architecture-drivers) |
| NFR-08 | Reliability: fault tolerance | When the transport source is down, late or invalid, users see the last valid data and a warning (degraded mode D2) | Last valid data with *"Data from HH:MM"* and a warning; invalid data never replaces valid data; event shuttles unaffected. Import every 30 s, freshness limit 5 min (guide J1, J2) | Automated tests against the simulator: source stopped, late, invalid (US-42, US-43); D2 demo | [D2](features.md#31-degraded-mode-scenarios-decided-9-october-2026) · [ADR-008](../Technical/adr/0008-transport-data-source.md) · [`architecture.md` §7](../Technical/architecture.md#7-external-integration) |
| NFR-09 | Reliability: fault tolerance | A service or the broker being down does not stop the others | Other services keep working; with RabbitMQ down, help requests are still saved (outbox) and catch up when it returns | Integration tests that stop the broker and the AI separately | [`architecture.md` §9](../Technical/architecture.md#9-degraded-modes) · [ADR-004](../Technical/adr/0004-service-communication.md) · [ADR-011](../Technical/adr/0011-deployment-and-infrastructure.md) |
| NFR-10 | Reliability: fault tolerance | The asynchronous workflow loses no messages and handles duplicates | Outbox in the same transaction (0 lost events); idempotent consumers (duplicates ignored); then DLQ. Retries: 4 attempts, backoff 1 s → 2 s → 4 s (guide C3) | Integration tests with duplicate and poison messages; DLQ on the dashboard (NFR-34) | [ADR-004](../Technical/adr/0004-service-communication.md) · [`architecture.md` §6](../Technical/architecture.md#6-the-asynchronous-workflow-help-request-triage) · guide C3 |
| NFR-11 | Reliability: fault tolerance | Every external call has a timeout and, where useful, a retry and a circuit breaker | Local AI (Ollama, K1): connect 2 s, response 20 s, one attempt, whole call ≤ 22 s; circuit opens at ≥ 50 % failed or slow (> 16 s) calls; at most 5 s waiting before inference, which starts only with ≥ 23 s of the 30 s left ([AI plan](../Technical/plans/ai-provider-evaluation.md), #153). Porto Digital: connect 3 s, response 5 s, 3 attempts, circuit open 60 s. Keycloak keys: connect 2 s, response 3 s, no retry (guide J1) | WireMock integration tests on every PR (delay, 503, dropped connection, invalid body) | guide J1 · [`architecture.md` §9.1](../Technical/architecture.md#91-resilience-patterns-and-values-j1) · [ADR-004](../Technical/adr/0004-service-communication.md) |
| NFR-12 | Reliability: availability | Help requests can be created during service hours | Successful durable creates ≥ 99.5 % over a rolling 7 days, in advertised service hours. *Proposed on 3 December 2026, to be confirmed in the Sprint B review (#176):* metrics are kept 1 day, so the window is one demo or one k6 run instead of 7 days; a window counts only with at least 200 creates (one failure in 200 is the 99.5 % limit), otherwise it reads *insufficient sample* (§7.1). In practice only a k6 run reaches 200 creates, so NFR-12 is measured under k6, not during service hours | SLI on the dashboard; the result of each window in that run's evidence; empty windows count as *no data*, not 100 % | [ADR-012](../Technical/adr/0012-observability.md) · [observability](../Research/architecture-investigation/observability.md#slis-and-proposed-slos-i2) |
| NFR-13 | Reliability: recoverability | A bad release or lost state can be recovered | Code rollback ≤ 10 min; stateful restore ≤ 60 min; a process restart loses no committed rows. Backup: a dump of the six databases (Keycloak's included) before every demo and every update, kept at most 30 days; messages queued in RabbitMQ are not backed up; on disk loss, the state of the last dump is recovered and anything saved after it is lost, so no RPO is guaranteed ([`local-delivery.md` §6](../Technical/local-delivery.md#6-backup-and-recovery-g7)). *3 December 2026 (#176):* RTO is measured from the rollback or restore decision to the passing smoke checks; RPO is the state of the last dump (§7.1) | Recovery drill with measured RTO; RPO stated, not measured; Flyway *expand and contract* lets the previous image run. **Not measured yet** (§7) | [deployment research](../Research/architecture-investigation/deployment.md#rollback-and-recovery-g7) · [ADR-011](../Technical/adr/0011-deployment-and-infrastructure.md) · guide D6, G7 |
| NFR-14 | Security | Each event's data stays private to its members | 0 successful cross-event access attempts; `FarolAdmin` sees no event data | Integration test per service (a member of X cannot read or change Y); DoD item | [SC8](product-vision.md#5-measurable-success-criteria) · [driver D1](../Technical/architecture.md#1-architecture-drivers) · guide D3 |
| NFR-15 | Security | Every user is authenticated; tokens are validated | Login mandatory for every user, through **Keycloak** (Authorization Code + PKCE); access tokens of 5 min, refresh tokens rotated on every use; a role or permission change applies in ≤ 5 s | Tests with rejected and expired tokens; integration test of the role change | [ADR-006](../Technical/adr/0006-identity-and-access.md) · [`architecture.md` §8](../Technical/architecture.md#8-security-authentication-and-authorisation) · assignment §6.6 · guide E1, E2 |
| NFR-16 | Security: accountability | Every change to a help request is recorded | 100 % of request changes with an audit record (who, when, from, to) | Database query after the test suite | [SC9](product-vision.md#5-measurable-success-criteria) · [`architecture.md` §8](../Technical/architecture.md#8-security-authentication-and-authorisation) |
| NFR-17 | Security | Abuse is limited without blocking people at the venue | Limits per account, never per IP: every API call 120 req/min; help requests 5 per 10 min; community reports 5 per 10 min per event (US-48); venue-map upload ≤ 20 MB. A refused request gets 429 with `Retry-After` | Rate-limit tests (429 with `Retry-After`); k6 scenarios | [ADR-013](../Technical/adr/0013-api-gateway.md) · [US-48](features.md#71-dor-check-and-split) · guide C6 |
| NFR-18 | Security | Secrets and service-to-service access are protected | No secret in the repository (DoD); secrets from environment variables (`.env` locally, GitHub Actions secrets in CI); no HTTP between services, one RabbitMQ user per service limited to its own exchanges and queues | DoD review; gitleaks secret scan in CI, planned for Sprint B ([ADR-010](../Technical/adr/0010-cicd-strategy.md) point 9) | [ADR-006](../Technical/adr/0006-identity-and-access.md) · guide E3, E4 · [DoD](../Process/definition-of-ready-and-done.md) · assignment §8.4 |
| NFR-19 | Privacy and compliance (GDPR) | Location and help requests (possibly health data) are handled as sensitive data | Consent: no account without accepting the terms (US-03); help-request consent asked when joining an event, with a notice that the app is not an emergency service and the first-aid points shown if it is declined (no mention of 112: meeting of 12 October 2026, T5); account deletion removes personal data, memberships and badges (US-05; deletion D7). The account holds an e-mail and a display name only. Retention: help-request content, reports and check-ins deleted 30 days after the event's end date, or after its closure if that came first (#346, [meeting of 31 December 2026](../Meetings/2026-12-31-approval-of-proposed-decisions.md): it was the closure only), then, for help requests, only anonymous statistics; Keycloak login events 30 days; telemetry as in the [observability plan](../Technical/plans/local-observability.md) (#148, #153): container logs rotated at 10 MiB × 2 files, sanitised log exports deleted within 14 days, metrics 1 day or 512 MiB, no traces stored | Acceptance tests of US-03 and US-05; retention clean-up jobs (Sprint C); security review (§7.3.2 item 6) | [driver D5](../Technical/architecture.md#1-architecture-drivers) · [report §5](../Deliverables/problem-opportunity-report-queima.md) · [F2](features.md#f2--personal-account-management) · [Security and Privacy Assessment §7, §8](../Technical/security-and-privacy-assessment.md#7-retention-and-deletion) |
| NFR-20 | Privacy and compliance (GDPR) | The AI receives only what it needs | Input limited to the sanitised description (no participant category or priority floor since 15 November 2026, [record](../Meetings/2026-11-15-sprint-a-review-and-sprint-b-planning.md)); no identifiers or exact location; the AI runs on local Ollama with `qwen3:4b` ([AI plan](../Technical/plans/ai-provider-evaluation.md), #153), with cloud features off and no hosted fallback, so no text leaves the demo machine. A hosted provider would need a new cost and privacy approval, an ADR-005 update and a security review before real text (assessment §8.5) | Prompt and schema review; evaluation package | [ADR-005](../Technical/adr/0005-ai-triage-provider-and-evaluation.md) · [Responsible AI](../Research/architecture-investigation/responsible-ai.md) |
| NFR-21 | Privacy and compliance (GDPR) | Telemetry carries no personal data | No help-request text, prompts, exact location, names, tokens or credentials in logs; no user, request or event IDs as metric labels | Log inspection (ADR-012 acceptance evidence) | [ADR-012](../Technical/adr/0012-observability.md) · [observability](../Research/architecture-investigation/observability.md#measurement-contract) |
| NFR-22 | Functional correctness (AI) | The AI triage is correct where it matters and never overrides the operator | 0 urgent cases under-prioritised, checked first; then category accuracy ≥ 80 %; a suggestion never overwrites a member's category or priority. There is no default priority to lower since 15 November 2026 ([record](../Meetings/2026-11-15-sprint-a-review-and-sprint-b-planning.md)); the evaluation gates were updated on 17 November 2026 (#197) | Evaluation set compared with the non-AI baseline (guide K2); integration test | [SC4](product-vision.md#5-measurable-success-criteria) · [ADR-005](../Technical/adr/0005-ai-triage-provider-and-evaluation.md) · [D1](features.md#31-degraded-mode-scenarios-decided-9-october-2026) |
| NFR-23 | Usability | Asking for help is quick | Opening *Ask for help* to submitted: median ≤ 30 s | Usability test with students | [SC11](product-vision.md#5-measurable-success-criteria) |
| NFR-24 | Usability | Information and limitations are communicated clearly | 100 % of information items show their last-update time; degraded states show their banner or warning (D1, D2) | Automated UI test; D1 and D2 demos | [SC7](product-vision.md#5-measurable-success-criteria) · [driver D4](../Technical/architecture.md#1-architecture-drivers) · assignment §6.8 |
| NFR-25 | Usability: accessibility | The interface follows accessibility and usability principles | **WCAG 2.1 AA** on the main pages: *Ask for help*, the venue map and the backoffice list of help requests (24 October 2026) | Accessibility review against WCAG 2.1 AA (automated checker plus a manual keyboard and screen-reader check) and usability plan (Sprint C, §7.3.2 items 4 and 5) | Assignment §6.1 |
| NFR-26 | Maintainability: modularity | Backend services are independently deployable and loosely coupled | 5 services, each with its own `main`, Dockerfile and database; no shared code, only contracts (OpenAPI and events); hexagonal layout | Each service builds and is replaced on its own; review of dependencies | [ADR-001](../Technical/adr/0001-architectural-style.md) · [ADR-003](../Technical/adr/0003-database-and-data-ownership.md) · [driver D7](../Technical/architecture.md#1-architecture-drivers) · guide A3, A4 |
| NFR-27 | Maintainability: modifiability | APIs are contract-first and versioned | Hand-written OpenAPI per service under `/api/v1`, code generated; a breaking change is versioned | Generated code builds in CI; PR review | [ADR-004](../Technical/adr/0004-service-communication.md) · [Spec-Driven Development](../Process/spec-driven-development.md) · guide C7 |
| NFR-28 | Maintainability: testability | Every change is built and tested automatically | Every service checked on every PR, merge and tag; tests cover the acceptance criteria; CI green to merge | GitHub Actions; branch protection; DoD | guide H4 · [DoD](../Process/definition-of-ready-and-done.md) · [README §6](../README.md) · assignment §8.5 |
| NFR-29 | Maintainability | Database changes do not break the previous release | Flyway migrations compatible with the previous image (*expand and contract*) | Run the previous image against the migrated database | guide D6 · [`architecture.md` §10](../Technical/architecture.md#10-deployment-view) |
| NFR-30 | Portability: installability | Farol runs locally from containers, without cloud | Reproducible local startup/update with Compose on one machine and a smoke test, following the procedure and smoke test of [`local-delivery.md`](../Technical/local-delivery.md) §5 and §7. No time limit | Local startup and smoke test from a clean checkout | [ADR-011](../Technical/adr/0011-deployment-and-infrastructure.md) · guide G1, G6 · assignment §8.4 |
| NFR-31 | Portability: adaptability | External systems are replaceable by configuration | AI provider and Porto Digital URLs are configuration: the same code runs against the real system or the simulator | Tests and demo run against the simulator (guide J4: WireMock) | [ADR-004](../Technical/adr/0004-service-communication.md) decision 5 · [ADR-008](../Technical/adr/0008-transport-data-source.md) decision 4 |
| NFR-32 | Compatibility | One web app works on phones and laptops | Phone pages on Safari (iOS) and Chrome (Android), touch; laptop pages with mouse and wheel | Spike on a real iPhone and Android phone before the map is built | [ADR-002](../Technical/adr/0002-backend-and-frontend-technology.md) · [ADR-007](../Technical/adr/0007-venue-map-representation.md) |
| NFR-33 | Observability | The team can see the operational state of every container | Structured logs, health checks, metrics, correlation IDs across HTTP and AMQP, error reporting, one dashboard. Stack ([observability plan](../Technical/plans/local-observability.md), #148, #153): Micrometer/Actuator, Prometheus (scrape every 15 s) and Grafana, two extra containers; JSON logs in Docker with a `correlationId`; no trace backend, Collector, Alertmanager or log store | The same correlation ID in the HTTP, outbox, consumer and outcome logs of one help request | Assignment §6.7 · [ADR-012](../Technical/adr/0012-observability.md) · guide I1 |
| NFR-34 | Observability | Failures are visible and alerted | SLIs: fallback rate, outbox oldest age, DLQ additions, transport data age, circuit-breaker state. Three alerts in Grafana, as in the [observability plan](../Technical/plans/local-observability.md) §4 (#148, #153), evaluated every 15 s: an expected service or its telemetry down for 2 min; outbox oldest pending row above 60 s for 2 min (24 October 2026); useful triage below 95 % in a complete one-hour cohort with at least 20 eligible requests, for 5 min. The other signals of the plan (request not visible, urgent suggestion failure, triage stuck, DLQ, broker, stale transport) are dashboard and acceptance checks. Shown in the local Grafana only, no external notifications | Alert drill (trigger and resolve); degraded-mode demos | [observability plan §4](../Technical/plans/local-observability.md#4-i3-one-dashboard-and-the-alert-rules) · [observability](../Research/architecture-investigation/observability.md#dashboard-and-alert-specification-i3) · [D1](features.md#31-degraded-mode-scenarios-decided-9-october-2026) · [`architecture.md` §6](../Technical/architecture.md#6-the-asynchronous-workflow-help-request-triage) |
| NFR-35 | Reliability: fault tolerance | Participants can read the venue map and latest notices after losing connectivity | Open an event online and disconnect. Both remain visible with the last successful read time | Chrome offline check at phone and laptop widths | [SC10](product-vision.md#5-measurable-success-criteria) · [US-46](../specs/US-46-weak-network-mode.md) |

## 3. Open points

No target is open after 26 October 2026 (§5). One thing to watch:

- **If K1 moves to a hosted AI provider**, it needs a new cost and privacy approval and an ADR-005 update; NFR-20 needs a security review before real text is sent (checklist in the assessment §8.5), and NFR-11 goes back to the hosted values of `architecture.md` §9.1.

## 4. Decided on 24 October 2026

- **Success criteria confirmed:** SC1, SC2, SC4, SC6 and SC11 ([`product-vision.md` §5](product-vision.md#5-measurable-success-criteria)) and the report rate limit of US-48 (5 per 10 min per account). Only SC3 (30 s) had been set by the team before.
- **SC6 raised from 10 s to 15 s** (NFR-04): participant pages keep polling every 10 s, so the worst case (one interval plus the server time) fits, and the J3 peak of about 1,300 req/s does not change.
- **Outbox alert:** oldest pending row above **60 s for 2 min** (NFR-34), joining the 60 s of PR #52 and the 2 min window of the observability research, so a short peak does not alert.
- **Accessibility (NFR-25):** WCAG 2.1 AA on the main pages (*Ask for help*, the venue map and the backoffice list of help requests).
- **Availability and recovery (NFR-12, NFR-13)** stay, measured from local runs and a recovery drill, because delivery is local only ([ADR-011](../Technical/adr/0011-deployment-and-infrastructure.md)); no cloud high availability is claimed.
- **Weak-network mode (F11, SC10)** was conditional on implementation. Added as NFR-35 on 29 December 2026 with US-46.

## 5. Validated with the team on 26 October 2026

The proposed targets were checked with the owners of their sources (guide owners table). All confirmed:

- **NFR-03:** ≥ 95 % valid suggestions stored within 30 s over a one-hour window, as defined in ADR-005 (#145). **Abstentions count as misses**, including an abstention on a help request with no text, so the target asks the model to suggest whenever it can.
- **NFR-06:** saving a help request, p95 ≤ 2 s over 15 min. **NFR-12:** ≥ 99.5 % successful creates over a rolling 7 days, in service hours.
- **NFR-11:** the AI timeout, retry and circuit-breaker values of `architecture.md` §9.1 (connect 2 s, response 10 s, 2 attempts), whatever model K1 picks.
- **NFR-13:** code rollback ≤ 10 min, stateful restore ≤ 60 min, no committed rows lost on a restart.
- **NFR-19:** the help-request consent when joining an event, an account with an e-mail and a display name only, and the retention periods of the assessment §7 (help-request content 30 days after the event closes, counted from its end date or an earlier closure since #346, logs 14 days, traces 7 days, Keycloak login events 30 days).
- **NFR-31:** WireMock as the simulator of the Porto Digital API and the AI provider (guide J4).
- **NFR-33:** Micrometer/OpenTelemetry with Prometheus/Grafana, run locally (ADR-012).

Then, the same day, the items that had no value yet:

- **NFR-13, backup:** the proposal of PR #130 (`local-delivery.md` §6): a dump of the six databases before every demo and every update, queued messages not covered; on disk loss the last dump is recovered, with no RPO guaranteed for what came after it; dumps kept at most 30 days, so account deletions reach them (assessment §7).
- **NFR-30:** the procedure and smoke test of PR #130, **with no time limit**.
- **NFR-34:** the six other alerts proposed in the observability research, with their triggers; only on the Grafana of the demo machine, no external notifications. The spend alert is dropped: delivery is local.
- **NFR-20:** **local Ollama for now** (K1), so the hosted-provider review is not needed. If K1 moves to a hosted provider, the review applies again (§3).

Then, still on 26 October 2026, the list was aligned with the plans merged that day (#148, #149), which are now the reference:

- **NFR-19, telemetry retention:** traces 24 h instead of 7 days; container logs rotated at 10 MiB × 2 files, and sanitised log exports deleted within 14 days, instead of 14 days of application logs; metrics 7 days or 2 GiB. The help-request, account and Keycloak periods do not change.
- **NFR-33:** the stack of the observability plan, with Tempo for traces, the OpenTelemetry Collector and Alertmanager, and no Loki.
- **NFR-34:** the alert rules of the observability plan §4 replace the six alerts of the research: the create-failure alert (> 5 % over 5 min) is dropped; useful triage below 95 %, urgent suggestion failure, missing telemetry and stale transport data are added; the DLQ and broker triggers follow the plan.
- **NFR-20:** local Ollama stays for now; the final provider and model are chosen through the evaluation plan (#149).

On 27 October 2026, both plans were simplified (#153, PR #154) and the list follows them:

- **NFR-11:** the local AI profile replaces the confirmed 10 s and 2 attempts: response 20 s, one attempt, slow calls above 16 s, at most 5 s waiting and a start only with ≥ 23 s left. Two attempts of 20 s would not fit in the 30 s of SC3. The hosted values stay in `architecture.md` §9.1 as the alternative.
- **NFR-20:** Ollama with `qwen3:4b`, cloud features off and no hosted fallback.
- **NFR-33:** only Prometheus and Grafana are added; correlation IDs in the logs replace distributed tracing, so Tempo, the Collector and Alertmanager are dropped.
- **NFR-34:** three alerts in Grafana (service or telemetry down, outbox, useful triage); the other signals become dashboard and acceptance checks.
- **NFR-19, telemetry retention:** metrics 1 day or 512 MiB, no traces stored; logs unchanged.

## 6. Runtime evidence (20 November 2026, #148)

- **NFR-33:** the stack runs as the optional `observability` Compose profile; one help request's correlation id was followed through the gateway, Reports, the outbox and the AMQP message ([evidence](../Technical/evidence/148/README.md)). Every Spring service and RabbitMQ is scraped.
- **NFR-34:** the three alerts are provisioned in Grafana and evaluated every 10 s instead of 15 s (Grafana's scheduler refuses 15 s); the windows are unchanged. Service down fired and resolved in the drill; the useful-triage rule shows *No data* until #81–#83.

## 7. Sprint and test per NFR (3 December 2026, #176)

Rule (#176, 3 December 2026; *proposed, to be confirmed by the team*): **Sprint B** only where a test or evidence is already in the repository; **Sprint C** for everything else, including work in pull requests still open. *Test* means a test that runs in `mvn verify` on every PR, a CI step or a committed evidence file; *issue* is where the missing test is tracked. *Status* says what is true on 3 December 2026: nothing is marked measured without evidence. New issues get the owner of the service they measure as assignee (decision 13 of [15 November 2026](../Meetings/2026-11-15-sprint-a-review-and-sprint-b-planning.md)); cross-service ones are left to the team.

| NFR | Sprint | Test or evidence | Issue | Status (3 December 2026) |
|---|---|---|---|---|
| NFR-01 | C | [Venue QR on slow 3G][browser] | [#281] | Cold and cached thresholds in CI |
| NFR-02 | C | [`LiveListIT`][live] and [submit to control queue][browser] | [#281], [#282] (L3) | Browser p95 in CI. *29 December 2026:* met at 200 requests/s ([k6 runs][e282]: p95 2.0 s); not at 1,300 (26.2 s). Responder timing separate |
| NFR-03 | C (the one-hour cohort of #269 is still in an open PR) | [end-to-end run of 21 November 2026][e2e] (36 min, serial) | [#269], [PR #275] | Measured, not met (0.924, not a one-hour cohort) |
| NFR-04 | C | [Publish to an open participant page][browser] | [#281], [#282] (L2), US-44 [#103] | Browser threshold in CI. *29 December 2026:* met at 200 requests/s ([k6 runs][e282]: 10.4 s at most); not at 1,300 (up to 74 s in L2, and 2 of 13 announcements not published) |
| NFR-05 | C | [k6 runs][e282] | [#282] | *29 December 2026:* the lowered target of 200 requests/s is met on the laptop, with no errors, and again with Prometheus and Grafana running (31 December 2026); the stress goal of 1.5 × the target (300) is not shown. At 1,300, 33 % of errors |
| NFR-06 | C | *22 December 2026 (#282 part 1):* `HelpRequestSlisIT` (the create time buckets reach Prometheus, from Reports' ingress, the gateway not included); the Grafana panel *creates saved within 2 s* | [#282] (k6 runs) | *29 December 2026:* met at 200 requests/s ([k6 runs][e282]: 606 of 606 within 2 s in L3). At 1,300, 98.7 % of the requests that reached Reports; p95 7.7 s for all the answers of the gateway |
| NFR-07 | B | [`TriageFallbackIT`][fallback]; [end-to-end run][e2e] with the model stopped (72 of 72) | – | Verified on every PR and on the local stack |
| NFR-08 | B; C for the warnings in the app | Transports [`SourceImportIT`][import], [`ResilienceIT`][tresil], [`SourceDownScenarioIT`][sourcedown] (what the team and a participant read) | US-42 [#101], US-43 [#102] | Verified on every PR; *22 December 2026:* both warnings built (US-43, US-42), checked by hand in the browser; the D2 demo not rehearsed |
| NFR-09 | B | Reports [`OutboxIT`][outbox] (RabbitMQ down); [`TriageFallbackIT`][fallback] (AI down) | – | Verified on every PR |
| NFR-10 | B | `OutboxIT` (Auth & Users, Events, Reports); `DeadLettersTest` and `LocalCopiesIT` (Auth & Users, Events, Transports) | – | Verified on every PR |
| NFR-11 | B; C for the Keycloak keys | [`ResilienceTriageCircuitTest`][circuit], [`TriageFallbackIT`][fallback] (AI); [`ResilienceSettingsIT`][rsettings], [`ResilienceIT`][tresil] (Porto Digital); `KeycloakKeysTest` in every service (Keycloak keys, [spec #283][s283] D2–D4) | [#306] (Keycloak keys, part of [#283]) | AI and Porto Digital verified on every PR; *21 December 2026:* Keycloak keys verified on every PR (connect 2 s, response 3 s, no retry; the JDK's one resend on a closed connection stays inside the 3 s, D3) |
| NFR-12 | C | *22 December 2026 (#282 part 1):* `HelpRequestSlisIT` (the creates by status reach Prometheus); the Grafana panel *successful creates* | [#282] (k6 runs) | *29 December 2026:* met at 200 requests/s ([k6 runs][e282]: 601 of 601). Not at 1,300: 62.2 % with the gateway's errors, though Reports itself failed none |
| NFR-13 | C | – | [#271] (closed on 2 December 2026 with no evidence committed) | Not measured |
| NFR-14 | B | `SecurityIT` (Auth & Users, Events, Reports, Transports); Reports [`EventAccessTest`][access] | – | Verified on every PR |
| NFR-15 | B; C for the role change | `SecurityIT` and `SecurityProblemsTest`; CI smoke [`identity_smoke.py`][idsmoke], [`logout_smoke.py`][logout]; CI smoke [`permission_change_smoke.py`][permsmoke] (role and permission changes, [spec #283][s283] D6) | [#306] (role change ≤ 5 s, part of [#283]) | Tokens verified; *21 December 2026:* five role and permission changes measured on every PR, each seen by another service in 0.1–0.6 s on the local stack; *31 December 2026:* a sixth, an EventAdmin made RegularUser again (US-15) |
| NFR-16 | B | [`ChangeHistoryIT`][history] | – | Partly verified: `ChangeHistoryIT` runs on every PR; the database query after the suite is not run |
| NFR-17 | B | Gateway [`RouteTableTest`][routes] (429 with `Retry-After`); Reports [`SubmitLimitTest`][limit] | [#282] (k6); US-48 [#106] | Limits verified on every PR; *29 December 2026:* both limits also hold under load ([k6 runs][e282], at 200 requests/s) |
| NFR-18 | C | The `Secrets` job of `ci.yml`: gitleaks over the run's commits ([spec #283][s283] D1) | [#306] (gitleaks, part of [#283]) | *21 December 2026:* in CI on every run; the whole history has no secret (three false positives, in `.gitleaksignore`) |
| NFR-19 | C | US-03: [`signup_smoke.py`](../../infra/tests/signup_smoke.py) (CI), `FarolTermsFormActionTest`, `MeIT`; US-05: [`delete_account_smoke.py`](../../infra/tests/delete_account_smoke.py) (CI), `DeleteAccountIT`. Events `CheckInRetentionIT`, Reports `EventRetentionIT` | US-03 [#86], US-05 [#88]; [#283] (clean-up jobs) | Partly built: no account without accepting the terms, and their version and time recorded (US-03, 17 December 2026), and the account deletion (US-05, 21 December 2026); 30 days after the event's end date or earlier closure, Events removes the check-ins and Reports the help-request content and the reports (#346). Help-request consent remains pending |
| NFR-20 | B | [`TriagePackageIT`][package] (the prompt and schema are the evaluated files); [evaluation package][eval] | – | Verified on every PR |
| NFR-21 | B; C for the metric labels | `LoggingIT` (Auth & Users, Events, Transports: no token, e-mail or name in the logs); [evidence 148][e148] | [#283] (metric labels) | Logs verified on every PR in three services; metric labels not tested |
| NFR-22 | B | [evaluation package][eval]; [`TriageDecisionIT`][decision] | [#269] | Measured, not met (urgent cases under-prioritised on the holdout) |
| NFR-23 | C | [Script of the test][e284] | [#284] | Not measured |
| NFR-24 | C | [Information times and both warnings][browser] | [#281] | D1 and D2 on Compose |
| NFR-25 | C | [axe on the map, help form and queue][browser]; [keyboard check][e284] | [#281] (automated), [#284] (manual) | Automated part in CI. *2 January 2027:* keyboard checked, ten defects corrected, test in CI; the screen reader is not checked |
| NFR-26 | B | [`ci.yml`][ci] (each module built and tested on its own) | – | Verified on every PR |
| NFR-27 | B | `ContractIT` in each service; [`ci.yml`][ci] | – | Verified on every PR |
| NFR-28 | B | [`ci.yml`][ci]; [spec quality gates][gates] | – | Verified on every PR |
| NFR-29 | C | `MigrationIT` (migrations only, not the previous image) | [#271], [#283] | Previous image not run |
| NFR-30 | B | [`ci.yml`][ci] (Compose up and the smoke scripts); [walking skeleton evidence][skeleton] | – | Verified on every PR |
| NFR-31 | B | [`PortoDigitalSourceIT`][portodigital]; WireMock in [`compose.yaml`][compose] | – | Verified on every PR |
| NFR-32 | C | [WebKit participant journey][browser] | [#196], [#281] | Phone viewport in CI. Real devices remain with #196 |
| NFR-33 | B | [evidence 148][e148] (one correlation id followed) | – | Verified on 20 November 2026 |
| NFR-34 | B; C for two alerts | [evidence 148][e148] (service-down alert fired and resolved) | [#283] (outbox and useful-triage drill); [PR #275] (*No data*) | One alert drilled |
| NFR-35 | C | [Chrome offline test](../../frontend/tests/weakNetwork.browser.mjs) | [#117](https://github.com/tomasoliveira21/LABDSOF/issues/117) | Automated with local identity and API fixtures |

### 7.1 How NFR-03, NFR-12 and NFR-13 are measured

- **NFR-03:** one request every 30 s on a fixed schedule, as accepted for #234 (D1, Tiago Teixeira on [PR #235](https://github.com/tomasoliveira21/LABDSOF/pull/235), 22 November 2026), with the real model (`qwen3:4b`, local Ollama) in a complete one-hour cohort with at least 20 eligible requests, the same minimum as the useful-triage alert of NFR-34 (#269, [PR #275]). The runtime runs one model call at a time, so concurrent arrivals are not covered; the review of PR #235 already read the serial result as an optimistic bound. **At the peak this target does not hold, by design:** L3 of [`architecture.md` §10.1][peak] and NFR-05 send 1 help request/s, 30 times this rate, and with one call at a time and admission only with ≥ 23 s left most of those requests get no AI suggestion. They are shown as *Not triaged* and the operator triages them: that is the non-AI path of SC5 (D1 fallback), and it is what L3 checks at the peak, not SC3. *Proposed on 3 December 2026, to be confirmed in the Sprint B review.*
- **NFR-12:** metrics are kept 1 day or 512 MiB ([observability plan](../Technical/plans/local-observability.md)), so a rolling 7 days cannot be measured. Each demo or k6 run is one window: ≥ 99.5 % successful durable creates in it, with at least 200 creates (fewer reads *insufficient sample*; none reads *no data*, never 100 %). In practice only a k6 run reaches 200 (L3 sends 600, [#282]). *Proposed on 3 December 2026, to be confirmed in the Sprint B review.*
- **NFR-13:** RTO is measured from the decision to roll back or restore until the smoke checks of [`local-delivery.md` §7](../Technical/local-delivery.md#7-smoke-test) pass, including any build time: rollback ≤ 10 min, restore ≤ 60 min. RPO is the state of the last dump: everything saved after it is lost, queued RabbitMQ messages are outside it, and the worst case is the time since the dump taken before the demo or update. This states the targets confirmed on 26 October 2026 (§5); it does not change them. Not measured: [#271] was closed with no evidence in the repository (comment of 3 December 2026).

## 8. Test strategy (3 December 2026, #176)

| Level | Tool | Runs | NFRs it verifies |
|---|---|---|---|
| Unit and mutation | JUnit; PIT ≥ 80 % and JaCoCo ≥ 90 % ([quality gates][gates]) | `mvn verify`, every PR | Logic behind NFR-10, NFR-11, NFR-17 |
| Integration | Testcontainers (PostgreSQL, RabbitMQ, same Flyway migrations), WireMock for the AI and Porto Digital | `mvn verify`, every PR | Resilience, security and data (NFR-07 to NFR-11, NFR-14 to NFR-17, NFR-20, NFR-21, NFR-27, NFR-31) |
| Stack smoke | Compose and the Python scripts in [`infra/tests`][smoke] | CI, every PR | Deployment and identity (NFR-15, NFR-26, NFR-30, NFR-33) |
| Secret scan | gitleaks in the `Secrets` job of `ci.yml` ([#306]) | CI, every PR, push, tag and manual run | NFR-18 |
| Frontend unit | `node --test` ([`frontend/tests`][fetests]) | During the frontend image build in CI | Page logic only |
| Offline participant view | Playwright Core with Chrome and the production service worker | CI and `npm run test:offline` in `frontend` | NFR-35 |
| End-to-end and UI | [Playwright][browser] with network throttling, Chromium, WebKit and `@axe-core/playwright` | CI, against the Compose stack ([#281]) | Browser timings and pages (NFR-01, NFR-02, NFR-04, NFR-24, NFR-25 automated part, NFR-32 partial) |
| Load | k6, scenarios L1–L5 of [`architecture.md` §10.1][peak] | By hand on the demo laptop ([#282]) | NFR-02 and NFR-04 under load, NFR-05, NFR-06, NFR-12, NFR-17 |
| AI evaluation | The evaluation scripts and the one-hour cohort ([evaluation package][eval]) | By hand ([#269]) | NFR-03, NFR-22 |
| Drills and reviews | Rollback and restore, alert drills, usability test, manual accessibility check; evidence under `Docs/Technical/evidence/` | By hand ([#271], [#283], [#284]) | NFR-13, NFR-23, NFR-25, NFR-29, NFR-34 |

Playwright is proposed, to be confirmed by the team, because one tool covers the throttled timings, the pages on WebKit and the automated WCAG check; Cypress has no stable WebKit and weaker throttling.

[#86]: https://github.com/tomasoliveira21/LABDSOF/issues/86
[#88]: https://github.com/tomasoliveira21/LABDSOF/issues/88
[#101]: https://github.com/tomasoliveira21/LABDSOF/issues/101
[#102]: https://github.com/tomasoliveira21/LABDSOF/issues/102
[#103]: https://github.com/tomasoliveira21/LABDSOF/issues/103
[#106]: https://github.com/tomasoliveira21/LABDSOF/issues/106
[#196]: https://github.com/tomasoliveira21/LABDSOF/issues/196
[#269]: https://github.com/tomasoliveira21/LABDSOF/issues/269
[#271]: https://github.com/tomasoliveira21/LABDSOF/issues/271
[browser]: ../specs/281-browser-nfrs.md
[#281]: https://github.com/tomasoliveira21/LABDSOF/issues/281
[#282]: https://github.com/tomasoliveira21/LABDSOF/issues/282
[#283]: https://github.com/tomasoliveira21/LABDSOF/issues/283
[#306]: https://github.com/tomasoliveira21/LABDSOF/issues/306
[s283]: ../specs/283-remaining-nfr-checks.md
[#284]: https://github.com/tomasoliveira21/LABDSOF/issues/284
[PR #275]: https://github.com/tomasoliveira21/LABDSOF/pull/275
[e2e]: ../Research/architecture-investigation/evaluation/runs/2026-11-21-e2e/manifest.json
[eval]: ../Research/architecture-investigation/evaluation/README.md
[e148]: ../Technical/evidence/148/README.md
[e282]: ../Technical/evidence/282-k6-runs.md
[e284]: ../Technical/evidence/284-usability-and-accessibility.md
[skeleton]: ../Technical/evidence/walking-skeleton-2026-10-31.md
[gates]: ../specs/README.md#quality-gates
[peak]: ../Technical/architecture.md#101-peak-load-and-scaling-j3
[ci]: ../../.github/workflows/ci.yml
[compose]: ../../infra/compose.yaml
[smoke]: ../../infra/tests
[fetests]: ../../frontend/tests
[idsmoke]: ../../infra/tests/identity_smoke.py
[logout]: ../../infra/tests/logout_smoke.py
[permsmoke]: ../../infra/tests/permission_change_smoke.py
[live]: ../../backend/reports/src/test/java/pt/isep/labdsof/reports/LiveListIT.java
[fallback]: ../../backend/reports/src/test/java/pt/isep/labdsof/reports/TriageFallbackIT.java
[outbox]: ../../backend/reports/src/test/java/pt/isep/labdsof/reports/adapters/out/messaging/OutboxIT.java
[circuit]: ../../backend/reports/src/test/java/pt/isep/labdsof/reports/adapters/out/ai/ResilienceTriageCircuitTest.java
[access]: ../../backend/reports/src/test/java/pt/isep/labdsof/reports/domain/EventAccessTest.java
[history]: ../../backend/reports/src/test/java/pt/isep/labdsof/reports/ChangeHistoryIT.java
[limit]: ../../backend/reports/src/test/java/pt/isep/labdsof/reports/domain/SubmitLimitTest.java
[package]: ../../backend/reports/src/test/java/pt/isep/labdsof/reports/TriagePackageIT.java
[decision]: ../../backend/reports/src/test/java/pt/isep/labdsof/reports/TriageDecisionIT.java
[routes]: ../../backend/gateway/src/test/java/pt/isep/labdsof/gateway/RouteTableTest.java
[import]: ../../backend/transports/src/test/java/pt/isep/labdsof/transports/SourceImportIT.java
[tresil]: ../../backend/transports/src/test/java/pt/isep/labdsof/transports/ResilienceIT.java
[sourcedown]: ../../backend/transports/src/test/java/pt/isep/labdsof/transports/SourceDownScenarioIT.java
[rsettings]: ../../backend/transports/src/test/java/pt/isep/labdsof/transports/adapters/out/source/ResilienceSettingsIT.java
[portodigital]: ../../backend/transports/src/test/java/pt/isep/labdsof/transports/adapters/out/source/PortoDigitalSourceIT.java
