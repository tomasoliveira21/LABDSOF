# #282 (part 1) · Help-request SLIs: the NFR-06 histogram and the NFR-12 counts

> **Issue:** [#282](https://github.com/tomasoliveira21/LABDSOF/issues/282) · **Type:** test · **Service:** Reports (owner area: Reports, the AI triage and observability, decision 13 of the [meeting of 15 November 2026](../Meetings/2026-11-15-sprint-a-review-and-sprint-b-planning.md); Sprint C split, decision 1 of the [meeting of 15 December 2026](../Meetings/2026-12-15-sprint-c-planning.md)) · **Spec rules:** [README](README.md)
> **Sources:** [NFRs](../Product/non-functional-requirements.md) NFR-06 (*API ingress to database/outbox commit: p95 ≤ 2 s over 15 min; histogram metric*), NFR-12 and §7.1 (one window per demo or k6 run, at least 200 creates); [local observability plan](../Technical/plans/local-observability.md) (*Durable help creation*, *Commit latency*); [observability research](../Research/architecture-investigation/observability.md) (SLIs); [`architecture.md`](../Technical/architecture.md) §10.1 (k6 L1–L5); [ADR-012](../Technical/adr/0012-observability.md).
> **Base:** `main` at `8b6723d`. **Partial:** this PR is part 1 of #282. The k6 runs L1–L5 and their evidence are part 2, on the demo laptop with the whole stack (planned for 31 December 2026).

## 1. Source

**Outcome (#282):** the performance and availability NFRs are measured with k6 on the local stack, and the help-request metrics they need exist.

**This PR:** Reports exposes a histogram of the help-request create time (NFR-06) and the creates by outcome (NFR-12), and the Grafana dashboard shows both. **Not in it:** the k6 scenarios, their runs and their JSON summaries (part 2); NFR-05, NFR-02 under load, NFR-04 and NFR-17 under load, which only the runs measure.

| # | Acceptance criterion (#282 scope, first item) | Tests (name starts with `282 AC-1`) |
|---|---|---|
| AC-1 | Reports: a histogram of API ingress to database/outbox commit (NFR-06) and a counter of help-request creates by outcome (NFR-12) | `HelpRequestSlisIT` |

## 2. Quality gates

The gates of [#194](194-reports-postgres-outbox.md) §2 for `backend/reports`, unchanged. No endpoint and no contract change.

## 3. Decisions

*Proposed* marks what no document settles: it is built as written here and waits for the team's review.

| # | Decision | Options weighed and why |
|---|---|---|
| D1 | **Both SLIs come from Spring's `http.server.requests` timer, not from new meters** (*Proposed*). The create is `POST /api/v1/events/{eventId}/help-requests`; its timer starts when the request reaches Reports and stops after the response, which is written after the transaction with the request and its outbox row commits. It does not include the gateway hop, so it measures from Reports' ingress; the k6 run of part 2 measures the whole path. Reports now publishes the timer's buckets at 250 ms, 500 ms, 1 s, 2 s and 5 s (`management.metrics.distribution.slo.http.server.requests`), so NFR-06 reads as the share of creates within 2 s (p95 ≤ 2 s ⇔ that share ≥ 95 %), and the `status` tag is the outcome for NFR-12 | The dashboard already counts the saved requests from this timer (#148). *A custom timer in the service:* the same span less the JSON reading and writing, and code to keep. *A custom counter by outcome:* the status codes already are the outcomes. *A full percentile histogram:* about 70 buckets per series for every endpoint; five fixed buckets answer the 2 s question |
| D2 | **The outcomes of NFR-12** (*Proposed*, following §7.1 and the observability research): a *good* create is `201` (saved) or `200` (a retry of a saved one, spec 194 D2); a *bad* one is a `5xx`; `4xx` answers (invalid, unauthorised, `429`) are not valid attempts and count in neither. The share is good ÷ (good + bad) over the window, with at least 200 creates (NFRs §7.1). **The window is the stack's life:** each run starts on a fresh stack, and the panel reads the raw counters, because `increase()` drops the first sample of a series that appears mid-window (a `5xx` series exists only after the first failure), which at 200 creates could hide the one failure the budget allows (independent review) | *Timeouts and ambiguous commits* (research): a client timeout is not seen by the server; k6 reports it as a failed request in its summary, so part 2 adds those to the bad side |
| D3 | **Two dashboard panels**, in a new row *Help-request SLIs*: *creates within 2 s (NFR-06)* over 15 min and *successful creates (NFR-12)* since the stack started (D2), each with *No data* when there were no creates | The dashboard is where the demo shows the SLIs (ADR-012); the window is the run (§7.1). **The k6 summary of part 2 is the evidence**; the panels watch the run live |

## 4. Features (build order)

| # | Feature | Tests |
|---|---|---|
| F1 | `application.properties`: the SLO buckets of `http.server.requests` | `HelpRequestSlisIT` |
| F2 | `infra/observability/grafana/dashboards/farol-local.json`: the two panels | the observability smoke (the dashboard is provisioned) |
| F3 | Documentation: the NFRs (§7 rows NFR-06, NFR-12), `CHANGELOG.md`, this spec | `DocumentationIT` |

## 5. Edge-case matrix

| Case | Expected | Test |
|---|---|---|
| A create, a retry of it, an invalid one | Prometheus has the create's buckets up to 5 s with `status="201"`, the retry with `status="200"`, the invalid one with `status="400"`; the `le="2.0"` and `+Inf` buckets of the creates count the saved one | `HelpRequestSlisIT` · `282 AC-1 the create time histogram and the outcomes reach Prometheus` |
| The buckets | 0.25, 0.5, 1, 2, 5 s and `+Inf`, and no other (no `0.1`) | `HelpRequestSlisIT` · `282 AC-1 the create time histogram and the outcomes reach Prometheus` |
| The documentation | The changelog and the NFRs have the change; every test named here exists | `DocumentationIT` · `282 AC-1 the changelog and the NFRs have the SLIs, and every test its spec names exists` |

## 6. Handoff

- **Test first:** `HelpRequestSlisIT` failed without the property of F1 (no `le="0.25"` bucket for the create), and passes with it.
- **G8:** an independent review found that the first version of the IT could never pass: Prometheus writes `le` after the other labels, and the IT looked for it first (the IT had not been run yet). It also found that the small buckets could be empty on a slow machine, that `increase()` hides the first failures of a run (D2), that the panels did not set their reducer, and that the spec and the NFR row claimed more than was built. All five are fixed.
- **G1, G2:** `mvn verify` on `backend/reports`, 22 December 2026: 255 unit and 361 integration tests, none failed or skipped; JaCoCo 98.6 % lines, 96.6 % branches; PIT 372 of 372 killed (no new production code to mutate: only a property). Baseline on `main` (`8b6723d`): 255 unit, 359 integration, the same coverage and PIT.
- **G5:** not run locally: two smoke runs of the other branches of this day were stopped by the machine running out of memory. The `ci` job of the pull request runs the same steps, the observability profile included (the dashboard is provisioned).
- **G6:** guard against `8b6723d`: no blocking finding; census 1811 → 1813. One warning, `infra/observability/grafana/dashboards/farol-local.json` outside the listed paths: observability is the owner's area (decision 13 of 15 November 2026), and the file is the dashboard of #148.
