# Load tests (k6, #282)

The five scenarios of [`architecture.md` §10.1](../../Docs/Technical/architecture.md#101-peak-load-and-scaling-j3), run by hand against the local stack. Their loads and pass criteria are defined there; `farol.js` writes them as k6 thresholds.

| File | What |
|---|---|
| `farol.js` | The scenarios L1 to L5 |
| `run.py` | Makes the accounts, the event and the AI stub, runs one scenario and writes its evidence |
| `results/` | The evidence: one JSON for each full run (committed), read in [the report](../../Docs/Technical/evidence/282-k6-runs.md) |
| `trials/`, `.state/` | Trials at a lower rate; the tokens of the run in progress (both ignored by git) |

## Run one scenario

Each scenario needs a **fresh stack** (the NFR-12 window is the stack's life, [spec 282](../../Docs/specs/282-help-request-slis.md) D2). From the repository root, with `infra/.env` made from the example, and the images built from the commit under test (`docker compose -f infra/compose.yaml --env-file infra/.env build`):

```bash
export FAROL_AI_URL=http://wiremock:8080
docker compose -p farol-load -f infra/compose.yaml --env-file infra/.env up -d --wait
python infra/load/run.py L3 --env infra/.env --project farol-load
docker compose -p farol-load -f infra/compose.yaml --env-file infra/.env down --volumes
```

`down --volumes` deletes that project's data: keep `-p farol-load`, so it is never the demo's.

| Scenario | Time, with the set-up |
|---|---|
| L1 | 2 min |
| L2, L3, L5 | 15 to 20 min |
| L4 | up to 40 min, after a minute of warm-up; it ends at the first step over 1 s of p95 or 5 % of errors, and `sustainedPerSecond` is the step before |

A **trial** checks the scripts in about a minute: `--scale 0.05 --ramp 10 --hold 40` (`--step 10` for L4, after its minute of warm-up, `--smoke 15` for L1). It goes to `trials/` with `"trial": true` and is never evidence.

`--peak 1300` runs L2, L3 or L5 at the estimated peak of the festival instead of the 200 requests a second of NFR-05. Under 200 it is a trial; under about 193, L3 and L5 have too few accounts for the limit of 5 help requests each in 10 minutes.

The script refuses to start when the project's own containers do not publish the ports of the `.env` file, so it cannot write to another stack. The result is written also when a container or k6 did not survive: `failed` says so, and `helpRequestSlis` is then not available. L3 and L5 fail when the AI stub got no call (`FAROL_AI_URL` not set).

## What the run does and does not measure

- **The gateway's limit stays on** (120 requests a minute per account): each account sends 96 a minute, so 200 requests a second need 125 accounts, and 1,300 need 813. Each one is a real Keycloak login, checked by the gateway as any other.
- **The realm's access tokens live 2 h** in the run, not 5 min, because k6's virtual users cannot share a refresh token that works once. The renewals (about 40 a second for 12,000 open apps) are therefore not in the load.
- **The AI is WireMock**, 2 to 5 s for an answer, or a dropped connection in L5. SC3 is reported in L3, without a criterion at this rate ([NFRs §7.1](../../Docs/Product/non-functional-requirements.md#71-how-nfr-03-nfr-12-and-nfr-13-are-measured)).
- **k6 calls the gateway inside the Compose network**, on the same machine, limited to 4 CPUs. Its CPU use is in the result, and `dropped_iterations` says whether it kept up with the rate.
- **A lost help request** is one that got `201` and is not in the control room's list 35 s after the last one.
- **The delays of an announcement and of a help request start before k6 sends it**, so they include the answer to its own `POST`. Announcements that failed to publish have no delay: `checks{kind:publish}` counts them.
- The transport polls find no shuttles: the event has none.
