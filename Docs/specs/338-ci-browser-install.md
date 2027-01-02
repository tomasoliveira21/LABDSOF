# 338 · A slow package mirror must not cancel the CI stack job

> **Source:** [#338](https://github.com/tomasoliveira21/LABDSOF/issues/338) · [ADR-010](../Technical/adr/0010-cicd-strategy.md) points 9 and 11 · [browser checks](281-browser-nfrs.md) (#281) · **Status:** in review, 31 December 2026

## 1. What was left of the issue

The issue proposed to split the job in two. #340 did it on 28 December 2026 (ADR-010 point 11): one job per module (limit 15 min) and *Build and check the stack* (limit 20 min). On 29 December the stack job reached its limit again, on #348, for another reason.

Where the time went, from the step times and the logs:

| | [Cancelled job](https://github.com/tomasoliveira21/LABDSOF/actions/runs/52610669757/job/162799766550) | Its repetition, same commit |
|---|---|---|
| Whole job | 20 min 18 s, cancelled | 8 min 50 s, passed |
| Build and start the stack | 254 s | 253 s |
| `playwright install`: system packages with `apt` | **about 12 min** (140 MB at 214 kB/s) | under 1 min (27.7 MB/s in [another run](https://github.com/tomasoliveira21/LABDSOF/actions/runs/52616949883)) |
| `playwright install`: the browsers | about 11 s | about 12 s |
| Browser tests | 129 s, then cancelled | about 2 min 20 s |

Eight other runs of the job on 29 December took 7 min 21 s to 9 min 31 s.

| AC | Criterion | Checked by |
|---|---|---|
| AC-1 | The browser checks do not use the Ubuntu package mirror | The job log: no `apt`; two green runs |
| AC-2 | A download that is too slow fails its own step and says why, before the job's limit | The step run alone with a stand-in `docker`: fast, failing, too slow, and slow only the first time |
| AC-3 | The same browser tests run, with the same thresholds, on every PR | `frontend/e2e` and `frontend/package.json` unchanged; 5 tests in the log |

## 2. Decisions

- **D1. The tests run in the official Playwright image**, pinned by digest like the other images. It holds the browsers and their system packages, so nothing is installed with `apt`. The `resolute` image is Ubuntu 26.04, as the runner. The container uses the runner's network, because the suite reaches the stack on `localhost`.

  | Option | Why not |
  |---|---|
  | Cache the browsers | They take 12 s. The time went to the system packages, which this cache does not hold |
  | Cache the `apt` packages | More steps, and the first run of each branch still depends on the mirror |
  | Keep `apt`, with a limit and a repetition | The mirror was slow for 12 minutes: the repetition would meet the same mirror |
  | A separate job for the browser tests | It would build and start the whole stack a second time, about 5 min |
  | A higher `timeout-minutes` | It hides the cause, as the issue says |

- **D2. The download is a step of its own**, with two attempts of at most 3 minutes. If both fail, the step fails with *Browsers not downloaded*, and GitHub reports a failure and not a cancelled job. With the slowest normal run (9 min 31 s) plus 6 minutes, the job stays under its 20 minutes.
- **D3. The image and `@playwright/test` have the same version.** If only one changes, Playwright finds no browser and its own message says so.

## 3. Mutation tests (answered on 31 December 2026)

The issue also asks whether mutation testing (PIT) must run on every push, or only for the modules that a pull request changes. That changes a quality gate, so it is **not decided or changed here**. It needs a meeting record.

**Answer** (31 December 2026, question 9 of the [record](../Meetings/2026-12-31-approval-of-proposed-decisions.md)): in a pull request, only the modules it changes; on `main`, tags and manual runs, all. Built with #282 ([ADR-010](../Technical/adr/0010-cicd-strategy.md) point 13).

## 4. Handoff

**31 December 2026.** Done: D1 and D2 in `ci.yml`; ADR-010 point 12; the browser checks page.

- First run with the image ([52871716106](https://github.com/tomasoliveira21/LABDSOF/actions/runs/52871716106)): the stack job passed in 7 min 41 s. The image took 14 s to download, `apt` does not appear in the log, and the 5 browser tests passed in 2 min 12 s. The measures are the same as before the change: NFR-01 4.0 s cold (4.0 s before), NFR-02 p95 2.8 s (2.8 s before).
- The download step alone, with a stand-in `docker` and a limit of 2 s: fast → passes; failing or too slow twice → fails with *Browsers not downloaded*; too slow only the first time → passes.
- Independent review of the diff: no important findings.
- No cache is used, so there is no run "with cache" to compare.
- Left: a slow image registry can still fail the job, in its own step and with its cause.
