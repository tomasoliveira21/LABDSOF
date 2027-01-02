# Load tests L1 to L5 (#282): results of 29 and 31 December 2026

The five k6 scenarios of [`architecture.md` §10.1](../architecture.md#101-peak-load-and-scaling-j3), at the full rate, on a development laptop that also ran k6. How to repeat them: [`infra/load`](../../../infra/load/README.md). The measurements are the JSON files in [`infra/load/results`](../../../infra/load/results); the free memory and the causes in the gateway's log were noted apart from them.

**Result: one instance of each service on this laptop serves 200 requests a second for 10 minutes, with no errors and every criterion met. It does not serve the estimated peak of 1,300**: there, 33 to 38 % of the reads failed, the 3-minute ramp included. The limit is between 200 and 400. In every run, no confirmed help request was lost, no container restarted, and all of them were healthy at the end.

**The target of NFR-05 was lowered from 1,300 to 200 requests a second after the runs at 1,300** (29 December 2026; [approved by the team](../../Meetings/2026-12-31-approval-of-proposed-decisions.md) on 31 December 2026). The runs at 200 came after that decision, to check it for the whole 10 minutes. With the assumptions of §10.1, 200 a second is about 1,800 open apps, not the 12,000 of the busiest night.

## Results at the target, 200 requests a second

| Scenario | Criterion | Measured | |
|---|---|---|---|
| **L2** End of concert | Errors < 1 % | 0 of 137,740 reads | Passed |
| | p95 < 500 ms, p99 < 1.5 s | 85 ms, 200 ms | Passed |
| | No container restart | None; all healthy | Passed |
| | An announcement reaches the pollers in ≤ 15 s | Maximum 10.3 s; 14 of 14 published | Passed |
| **L3** Help during the peak | 600 of 600 help requests shown | 601 saved and 601 shown, no errors | Passed |
| | Time to the back office p95 ≤ 5 s | 2.0 s | Passed |
| | AI suggestion p95 ≤ 30 s (reported, not expected at this rate) | 12.8 s, for the 170 that had one; 431 *Not triaged* | Reported |
| | The criteria of L2 | 0 errors; p95 154 ms, p99 539 ms; announcements in 10.3 s at most | Passed |
| **L5** AI connection dropped | 100 % of the requests shown as *Not triaged* | 601 of 601 | Passed |
| | The other criteria of L3 | 0 errors; p95 158 ms, p99 383 ms; back office p95 2.0 s; announcements in 10.4 s at most | Passed |

**With Prometheus and Grafana running** (`--profile observability`), L2 was run once more on 31 December 2026, from `70268aa`, and passed too: 0 errors in 137,874 reads, p95 89 ms, p99 218 ms, no container restarted, and all 280 deliveries of the 14 announcements within 10.4 s. The two together used about 5 % of one core and 224 MiB. The runs above, and those at 1,300, were made without them.

The stress goal of 1.5 times the target, 300 a second, is **not shown**: L4 below goes from 200 to 400, and 400 failed. The script now has a step at 300. Its run was tried on 31 December and stopped by the system while it made the accounts, because the laptop was short of memory, so it has no result.

## Results at the estimated peak, 1,300 requests a second, and the limit

| Scenario | Criterion | Measured | |
|---|---|---|---|
| **L1** Smoke | 0 errors | 0 of 385 requests failed; p95 58 ms | Passed |
| **L2** End of concert | Errors < 1 % | 33.2 % | Failed |
| | p95 < 500 ms, p99 < 1.5 s | 6.9 s, 9.1 s | Failed |
| | No container restart | None; all healthy | Passed |
| | An announcement reaches the pollers in ≤ 15 s | Median 13.6 s, maximum 74 s, for the 11 of 13 that could be published | Failed |
| **L3** Help during the peak | 600 of 600 help requests shown | 374 saved and 374 shown. The other 227 that k6 sent got an error | Failed |
| | Time to the back office p95 ≤ 5 s | 26.2 s | Failed |
| | AI suggestion p95 ≤ 30 s (reported, not expected at this rate) | 37.2 s, for the 164 that had one; 210 *Not triaged* | Reported |
| **L4** Stress | None: records the limit. Goal then: 2,000 requests a second | **200 a second held** (p95 118 ms). At the step of 400 the p95 was 1.03 s with no errors, and the run ended there. k6 got through about 340 of the 400 | Goal not reached |
| **L5** AI connection dropped | 100 % of the requests shown as *Not triaged* | 372 of the 372 saved. 228 others got an error | Passed for the saved ones; the L3 criteria failed again |

L3 and L5 also carry the load of L2, and failed its criteria in the same way: 36.2 % and 37.7 % of errors, p95 of 7.2 s in both, announcements up to 109 s and 100 s. There, 5 of 13 and 8 of 13 announcements could be published.

## What it means for the NFRs

**At 200 requests a second**, L2, L3 and L5 meet NFR-02, NFR-04, NFR-05 (without its stress goal), NFR-06 (all the 606 creates of each run within 2 s), NFR-12 (no failed create in 601) and NFR-17 (five help requests saved and the sixth `429`; past 120 calls a minute `429`; both with `Retry-After`).

**At 1,300 requests a second:**

| NFR | Reading |
|---|---|
| NFR-02 | Not met at the peak: p95 of 26.2 s until the control room sees a request (L3) |
| NFR-04 | Not met at the peak: up to 74 s in L2, and 2 of the 13 announcements were not published |
| NFR-05 | Not met with the former target: the peak (L2) and the 2,000 a second of L4 |
| NFR-06 | Met by its definition, from Reports' ingress to the commit: 98.7 % of the creates within 2 s in L3, 99.2 % in L5. Only for the requests that reached Reports: through the gateway, the p95 of all the answers, errors included, was 7.7 s |
| NFR-12 | Not met. Reports counted no failed create, but the errors of the gateway count too ([spec 282](../../specs/282-help-request-slis.md) D2): 374 of 601 succeeded in L3 (62.2 %) and 372 of 600 in L5 (62.0 %) |
| NFR-17 | The limit of 120 calls a minute works under load: `429` with `Retry-After` in L3 and L5. The limit of five help requests was **not seen**: in both runs, some of the six sent to reach it failed at the gateway before. The runs at 200 show it |

A request with an error is not lost in silence: the app keeps it and sends it again with the same key (US-25). k6 does not repeat them, so these runs do not say how many would arrive in the end.

## What limits it above 200 a second

- **The rate falls beyond the limit.** With 1,300 a second to send, k6 got through 260 to 277 on average over the run, and 163 to 185 of those had a good answer.
- **The errors come from the session check.** The gateway asks Keycloak about every request and answers `503` when that call fails or takes over 2 s. In the part of its log that was kept, nearly every `503` has such a failure: 7,184 of 7,194 in L2, 6,338 of 6,338 in L3, 7,804 of 7,826 in L5. The log keeps only 20 MB, so most of the errors of the runs are not in it, and it was not saved.
- **Which side of that call is slow is not known.** The gateway reached its 512 MiB of memory and used more than two cores on average; Keycloak used 1.1 to 1.3. The time of the check, which [US-02](../../specs/US-02-logout.md) asks for, was not recorded.
- **k6 could not offer the whole rate.** All its virtual users were waiting for answers, so it dropped 676,000 to 686,000 requests in each of the three runs. The criteria failed at a lower load than the 1,300 of the scenario.

## Conditions, and what these runs do not show

- 12th Gen Core i5-12450H (12 threads), 16 GB; Docker with 12 CPUs and 7.6 GB; Windows 11, on mains power. The images were built from `6cb2e9f`: the product code of #344, because `main` still had the fault that stopped the gateway and Events under load.
- **k6 ran on the same machine**, limited to 4 CPUs, and used about 0.6 of one on average at the peak. A desktop session was open.
- **Memory was short.** Windows had 1.3 to 3.2 GB free during L2, L3 and L5, mostly under 2 GB, 2.2 to 2.8 GB during L4, and 2.2 to 3.7 GB in the runs at 200. An effect on the numbers cannot be excluded.
- **Prometheus and Grafana were off**, but for the L2 of 31 December. Two short trials of [US-02](../../specs/US-02-logout.md#first-k6-trials-282-29-december-2026) had found a limit of about 160 a second with them and 320 without, with a stray process on the laptop; the full run did not confirm the first number.
- In the L2 of 31 December, Windows had 2.0 to 2.8 GB free.
- The runs at 200 used the same images. `f110b59` only lets the script choose the peak.
- **A lost help request is found by comparing totals**, not ids. Reports' own counters leave no room for a hidden loss at 200 a second, and for at most 1 (L3) and 3 (L5) at 1,300.
- **One run of each scenario counts**, so there is no real measure of how much they vary.
- **An earlier set of runs on the same day was discarded.** A process left running by mistake used about one of the 12 threads and wrote to the disk all the time. It gave the same verdict in L2 to L5, with worse numbers: about 45 % of errors at the peak, and 200 a second held in L4. Its files are in the history of the pull request.
- **L1 was repeated.** Its first run on the clean machine had 21 `429` in 655 requests: the script made the EventAdmin's account go over 120 calls a minute. That is the limit doing its work, not a fault of the product. `8ce7428` makes the pause of L1 longer and changes nothing else. Both files are kept.
- The real limit is somewhere between 200 and 400.
- The files of 29 December have no count of the calls to the AI stub, which the script records since the review of the pull request. In L3, the suggestions show that the stub was used; in L5 nothing in the file does.
- The AI was a stub, and the tokens lived for 2 hours: see [what the run does and does not measure](../../../infra/load/README.md#what-the-run-does-and-does-not-measure).

## Decided on 31 December 2026

1. The target of NFR-05 is 200 requests a second on one laptop.
2. The team does not go above it for now (the record is in #351). Whoever does should first record how long the session check takes and try the gateway with more memory: one line in Compose and one more run of L2. If the check stays the limit, its design has to change, and [US-02](../../specs/US-02-logout.md) explains what a cache would cost.
