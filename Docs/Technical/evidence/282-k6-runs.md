# Load tests L1 to L5 (#282): results of 29 December 2026

The five k6 scenarios of [`architecture.md` §10.1](../architecture.md#101-peak-load-and-scaling-j3), at the full rate, on a development laptop that also ran k6. How to repeat them: [`infra/load`](../../../infra/load/README.md). The measurements are the JSON files in [`infra/load/results`](../../../infra/load/results); the conditions below and the causes in the gateway's log were noted by hand during the runs.

**Result: one instance of each service on this laptop does not serve the peak of 1,300 requests a second (NFR-05).** It holds 200 a second and passes 1 s of p95 at the next step, 400. In the three runs with the peak, about 45 % of the requests failed, the 3-minute ramp included. No confirmed help request was lost, no container restarted, and all of them were healthy at the end.

## Results

| Scenario | Criterion | Measured | |
|---|---|---|---|
| **L1** Smoke | 0 errors | 0 of 550 requests failed; p95 84 ms | Passed |
| **L2** End of concert | Errors < 1 % | 44.5 % | Failed |
| | p95 < 500 ms, p99 < 1.5 s | 8.4 s, 11.5 s | Failed |
| | No container restart | None; all healthy | Passed |
| | An announcement reaches the pollers in ≤ 15 s | Median 11.5 s, maximum 114 s, for the 8 of 14 that could be published | Failed |
| **L3** Help during the peak | 600 of 600 help requests shown | 321 saved and 321 shown. The other 276 that k6 sent got an error, and 3 were not sent | Failed |
| | Time to the back office p95 ≤ 5 s | 37.9 s | Failed |
| | AI suggestion p95 ≤ 30 s (reported, not expected at this rate) | 43 s, for the 164 that had one; 157 *Not triaged* | Reported |
| **L4** Stress | None: records the limit. Goal 2,000 requests a second | **200 a second held** (p95 371 ms). At the step of 400 the p95 was 1.17 s with no errors, and the run ended there. k6 got through about 320 of the 400 | Goal not reached |
| **L5** AI connection dropped | 100 % of the requests shown as *Not triaged* | 323 of the 323 saved. 276 others got an error | Passed for the saved ones; the L3 criteria failed again |

L3 and L5 also carry the load of L2, and failed its criteria in the same way (45 % of errors, p95 of 9.0 s and 8.6 s, announcements up to 127 s and 84 s). There, 10 of 14 and 5 of 13 announcements could be published.

## What it means for the NFRs

| NFR | Reading |
|---|---|
| NFR-02 | Not met at the peak: p95 of 37.9 s until the control room sees a request (L3) |
| NFR-04 | Not met at the peak: up to 114 s in L2, and 6 of the 14 announcements were not published |
| NFR-05 | Not met: the peak (L2) and the 2,000 a second of L4 |
| NFR-06 | Met by its definition, from Reports' ingress to the commit: 98.5 % of the creates within 2 s in L3, 98.8 % in L5. Only for the requests that reached Reports: through the gateway, the p95 of all the answers, errors included, was 9.5 s |
| NFR-12 | Not met. Reports counted no failed create, but the errors of the gateway count too ([spec 282](../../specs/282-help-request-slis.md) D2): 321 of 597 succeeded in L3 (53.8 %) and 323 of 599 in L5 (53.9 %) |
| NFR-17 | The limit of help requests works under load: in L5 five were saved and the sixth was `429` with `Retry-After`. In L3 it was not seen, because one of the six failed before. The limit of 120 calls a minute also answered `429`, but only as the load ended: the calls went one by one and were too slow to reach it before |

A request with an error is not lost in silence: the app keeps it and sends it again with the same key (US-25). k6 does not repeat them, so these runs do not say how many would arrive in the end.

## What limits it

- **The rate falls beyond the limit.** With 1,300 a second to send, k6 got through 220 to 240 on average over the run, and 121 to 132 of those had a good answer.
- **The errors come from the session check.** The gateway asks Keycloak about every request and answers `503` when that call fails or takes over 2 s. In the part of its log that was kept, nearly every `503` has such a failure: 8,702 of 8,715 in L2, 6,947 of 6,948 in L3, 9,098 of 9,105 in L5. The log keeps only 20 MB, so most of the errors of the runs are not in it, and it was not saved.
- **Which side of that call is slow is not known.** The gateway reached its 512 MiB of memory and used more than two cores on average; Keycloak used 1.2 to 1.3. The time of the check, which [US-02](../../specs/US-02-logout.md) asks for, was not recorded.
- **k6 could not offer the whole rate.** All its virtual users were waiting for answers, so it dropped about 710,000 requests in each of the three runs. The criteria failed at a lower load than the 1,300 of the scenario.

## Conditions, and what these runs do not show

- 12th Gen Core i5-12450H (12 threads), 16 GB; Docker with 12 CPUs and 7.6 GB; Windows 11, on mains power. The product code is that of #344 (`f9e4753`): `main` still had the fault that stopped the gateway and Events under load.
- **k6 ran on the same machine**, limited to 4 CPUs, and used 0.7 of one on average at the peak. A desktop session was open.
- **Memory was short.** Windows had about 2 GB free during the first attempt at L3, 3 to 4 GB during L3 and both runs of L4, and 2.7 to 4 GB during L5. It was not recorded for L1 and L2. The system stopped the runner twice for that, once during L3 and once at the start of L5. Those two attempts left no result and were run again from a fresh stack. An effect on the numbers cannot be excluded.
- One run of each scenario (two of L4), so there is no measure of how much they vary.
- **L4 ran twice.** In the first run a mistake in the script ended the step of 400 after 2 seconds: k6 counts the delay of a threshold from the start of the run, not of the step. With the delay corrected, the step had its 30 seconds and failed as well. The table has the second run; both files are kept.
- After the runs, three checks of the script were made stricter: every announcement must be published, a step of L4 only holds if k6 sent its rate, and the limit of 120 calls is tried in parallel. Only short trials used them. Every result above that is marked as failed would still be. The real limit is somewhere between 200 and 400.
- The AI was a stub, and the tokens lived for 2 hours: see [what the run does and does not measure](../../../infra/load/README.md#what-the-run-does-and-does-not-measure).

## For the team to decide

1. NFR-05: measure on a larger machine, or lower the target for the MVP.
2. Before that, record how long the session check takes and try the gateway with more memory: one line in Compose and one more run of L2. If the check stays the limit, its design has to change, and [US-02](../../specs/US-02-logout.md) explains what a cache would cost.
