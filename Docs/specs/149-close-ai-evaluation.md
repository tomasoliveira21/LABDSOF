# #149 · Apply the label review and close the AI provider and evaluation work

> **Issue:** [#149](https://github.com/tomasoliveira21/LABDSOF/issues/149) (parent tracker #147) · **Type:** docs · **Owner area:** AI triage and observability (decision 13 of the [meeting of 15 November 2026](../Meetings/2026-11-15-sprint-a-review-and-sprint-b-planning.md)) · **Base:** `main` at `6bb71f7` · **Spec rules:** [README](README.md)
> **Sources:** the [review of PR #235](https://github.com/tomasoliveira21/LABDSOF/pull/235#pullrequestreview-6012108379) (22 November 2026: label review of all 217 cases, three changes in line comments, each answered *agreed, applied in the close of #149*); the [label-review guide](../Research/architecture-investigation/evaluation/label-review/README.md); [spec 224](224-ollama-evaluation-run.md), [spec 227](227-critical-ceiling-holdout.md), [spec 234](234-ai-triage-end-to-end.md); [US-34 default team](US-34-default-team.md) and [US-29 routing](US-29-route-help-request.md) for AC-3; [ADR-005](../Technical/adr/0005-ai-triage-provider-and-evaluation.md); the [local AI decisions](../Technical/plans/ai-provider-evaluation.md) (K2 *Changes*: re-run the evaluation when the rubric changes).

## 1. Acceptance criteria

The checks run with `python -I` from `Docs/Research/architecture-investigation/evaluation/`. The names of AC-2 are printed by `label_review.py --check` or `label_review.py --verify-rescore`; the names of AC-3 are Java tests of Reports, run by `mvn verify` in CI.

| # | Acceptance criterion (#149) | Evidence |
|---|---|---|
| AC-1 | The team can review a provider/model/local-runtime recommendation, alternatives, cost/privacy constraints and a reproducibility manifest | [Local AI decisions](../Technical/plans/ai-provider-evaluation.md) (K1, K2, alternatives, cost, privacy); [#224 manifest](../Research/architecture-investigation/evaluation/runs/2026-11-19-local-qwen3/manifest.json) (image and model digests, settings, hashes, hardware). Unchanged by this PR |
| AC-2 | Independent label review and a fresh evaluation split; existing baseline evidence retained; model results distinct from scorer self-tests | The review of PR #235 (all 217 cases), applied here: `149 AC-2 the re-scored reports are the scorer's with the reviewed labels`, `149 AC-2 a changed figure, label, tag or case in the manifest is caught`, `234 AC-3 the table is what the script writes`; the [label-review log](../Research/architecture-investigation/evaluation/README.md#label-review). Fresh holdout: #227. The runs' files are unchanged and verify at `6bb71f7` (D1) |
| AC-3 | Only eligible teams of the current event; cross-event or ineligible values rejected; a missing eligible team handled by manual routing | US-34 AC-2 (#81, PR #248): the default team is the event's only team for the category with `HelpRequests.Respond`, none or several give none (`DefaultTeamIT`); US-29 (#76, PR #254): a route to another event's, a deleted or an unknown team, or one without `HelpRequests.Respond`, gets the same `422` and writes nothing (`RouteRequestIT` · `US-29 AC-3 an unknown, deleted or other event's team gets the same 422`), and the operator may route by hand to any responding team (D6) |
| AC-4 | Repeated runs and reason, urgent, injection and language-slice checks recorded honestly; an unavailable provider, funding or hardware is a documented gate, not a fabricated pass | #227: three v8 runs with identical predictions, slices reported per run; re-scored here with the reviewed labels, every run still fails. The human review of reasons is recorded as not done (§6) |
| AC-5 | SC3/SC5 claims only after integration evidence from #58/#81/#83; the ADR not labelled Accepted until actual team approval | #234 measured SC3 (failed, 0.924) and SC5 (passed) on the integrated stack, with the US-36 fallback (#83). ADR-005's status is not changed by this PR |

## 2. Gates

No Maven module, endpoint, contract or Compose file changes, so G1 to G4 have nothing to run on.

| Gate | Rule |
|---|---|
| Package checks | `evaluate.py --validate` (with and without `--cases holdout.jsonl dev-extra.jsonl`), `evaluate.py --self-test` (the committed baselines are reproduced byte for byte), `label_review.py --check`, `label_review.py --verify-rescore`, `run_ollama.py --self-test` and `e2e_triage.py --self-test` exit 0 with `python -I` |
| G5 | The skill's `smoke.sh` on a fresh stack of this branch |
| G6 | `guard.sh` exits 0 |
| G7 | CHANGELOG entry; ADR-005, `responsible-ai.md`, the local AI decisions, guide K2 and the evaluation README carry dated notes; every check named in §1 exists |
| G8 | Independent `code-review` at `high` on the whole diff |
| G9 | CI and SonarQube Cloud green on the PR |

No gate of the evaluation is lowered: a worse result after the review is reported as a result.

## 3. Decisions

| # | Decision | Why |
|---|---|---|
| D1 | **Labels changed in place** in `holdout.jsonl` and `cases.jsonl`; `labels.md` and both keyword baselines regenerated. The runs of 19 to 21 November keep their files; their `--verify` passes at `6bb71f7` and fails after it by design | *New files (`holdout-v2.jsonl`):* the scorer refuses the same text in two cases files (spec 227), and two copies of the dataset would leave the documents pointing at two truths. *A corrections overlay applied at scoring:* more scorer code, and `labels.md` would no longer show the labels used. In place is what the runner's docstring and K2 *Changes* expect: a changed package means the old runs measure the old one |
| D2 | **Re-score, not re-run.** The committed predictions are scored again with the reviewed labels; the reports and a manifest (before and after figures, prediction hashes, the review links) go in `runs/2026-11-28-label-review/`, and `label_review.py --verify-rescore` recomputes them (its own command, so the general `--check` keeps passing after a later change to the cases files) | The model's input is the text only, so the labels cannot change its output; a re-run would add machine noise and no information |
| D3 | **Tags follow the group:** H007's `plain` becomes `urgent`, T015's `urgent` becomes `plain` | Tags are descriptive (README *Dataset and rubric*) and the slice report groups by them; scoring derives urgency from the minimum priority either way |
| D4 | **One diagnostic run of v8 on the development split, not committed**, to answer whether v8 was tuned on a wrong label; never used to tune. The session stopped it for lack of memory after 29 of 48 cases, and it was not restarted (unattended run, §6). Its answer is reported as a diagnostic, not as evidence | T015 is a development case, and the development predictions of #227 were not committed, so without a run the answer would be a guess. The three holdout runs of #227 were byte-identical, so a run on the same machine is representative. An incomplete run cannot pass `--verify`, so it is not committed |
| D5 | **`Closes #149`**: every AC has its evidence in §1. ADR-005's status, the gate rules and the targets are not changed | AC-5 forbids changing the ADR's status without a meeting record of the team's approval; the failures are results, recorded, and operator triage stays the fallback |
| D6 | **AC-3's refusal is US-29's `422`**, not a `404` | US-29 D1: the request in the path exists, so a `404` would read as *request not found*; one `422` for every unusable team says nothing about other events' teams. AC-3 asks for a rejection, which this is |
| D7 | **The #234 run is not re-scored** | SC3 and SC5 count abstentions only (spec 234 D3), and no reviewed label is an abstention |

## 4. Features, in build order

1. The three labels, the table and the baselines (D1, D3).
2. The re-score and its check in `label_review.py --check` (D2).
3. The diagnostic development run (D4; interrupted, not committed).
4. Documents: evaluation README (label-review log), label-review guide, `responsible-ai.md`, ADR-005 *Acceptance evidence*, the local AI decisions, guide K2, CHANGELOG; #149's body.

## 5. Edge-case matrix

| Case | Expected | Check |
|---|---|---|
| A re-scored report edited by hand, or left at the old labels | `--verify-rescore` fails | `149 AC-2 the re-scored reports are the scorer's with the reviewed labels` |
| A figure in the manifest changed, a reviewed label or tag reverted in the cases file, or an unknown case | `--verify-rescore` fails | `149 AC-2 a changed figure, label, tag or case in the manifest is caught` |
| A committed prediction file changed after the re-score | `--verify-rescore` fails (its SHA-256 is in the manifest) | `149 AC-2 the re-scored reports are the scorer's with the reviewed labels` |
| `labels.md` not regenerated after the change | `--check` fails | `234 AC-3 the table is what the script writes` |
| A keyword baseline not regenerated | `--self-test` fails | `evaluate.py --self-test` |
| A label change that makes a run worse (H007) | Reported as a worse result, never undone | §6 and the README table |
| A review comment that is unclear | Not applied, listed | none was unclear (§6) |
| An old run verified at HEAD | Fails by design; passes at `6bb71f7` | §6 |

## 6. Handoff

**28 November 2026.**

- Unattended run. Start condition checked with `gh`: PR #235 merged (`be00722`), with an approving review that states the label review of all 217 cases; #248 (#81) and #254 (#76) merged. Branch from `origin/main` `6bb71f7`.
- Commits: spec `9ad6c9d`; labels `d1ba2f3`; re-score `9e7f9ac`; documents `bd90307`; G8 fixes in the next commit.
- Labels: H007 `Medium` → `High` (`plain` → `urgent`), H037 `Medium` → `Low`, T015 `High` → `Medium` (`urgent` → `plain`). No comment was unclear. H025 and T033, which the review called ambiguous in category, are unchanged, as it asked.
- Re-score, before → after: #224 test unchanged (failed on check 3, 5 ceiling failures); holdout v4 2 of 29 → **3 of 30** urgent missed, 1 ceiling failure; holdout v8 ×3 2 of 29 → **3 of 30** urgent missed, 2 ceiling failures, every run failing. Category accuracy, coverage and abstentions are unchanged. Keyword baseline on the holdout: 26 urgent missed (of 30), ceiling failures 2 → 1.
- D4: the diagnostic development run of v8 was stopped by Claude Code's memory-pressure reaper (the session was not started with `CLAUDE_CODE_DISABLE_BG_SHELL_PRESSURE_REAP=1`) after 29 of 48 cases. It was not restarted (the session's rule for a reaped command) and not committed. T015 was rated `Critical`, the only failure among those 29 under either set of labels.
- Package checks with `python -I`: `evaluate.py --validate` (both forms) and `--self-test` exit 0; `label_review.py --check` 5 of 5; `label_review.py --verify-rescore` 2 of 2 (red first: the tampered-manifest check failed before tags and unknown cases were checked); `run_ollama.py --self-test` 4 of 4; `e2e_triage.py --self-test` 14 of 14. `run_ollama.py --verify` and `e2e_triage.py --verify` on the runs of 19 to 21 November fail at HEAD by design (hashes) and pass at `6bb71f7`.
- G5 not run locally: no service, Compose or CI file changed, and the machine was short of memory (D4). CI's `ci` job runs the same steps on the PR. G6: `guard.sh` exits 0, 1379 test declarations before and after. G7: relative links in the changed documents resolve; two broken anchors predate this branch.
- G8 (`code-review` at `high` on `6bb71f7...HEAD`): 1 important finding and 6 minor ones, all applied. Important: the re-score check was part of `--check`, so the general check would have failed for good after the next change to a cases file. It is now its own command, `--verify-rescore`. Minor: H007 tagged `urgent` only; the scorer's `dataset_labels` says the labels were reviewed; a broken sentence in `responsible-ai.md`; tags and unknown cases checked in the manifest; this spec says where the AC-3 test names come from; the dataset count (217, not 121) in `responsible-ai.md`.
- Not done, and not claimed: the human review of reasons, a complete development run of v8, the one-hour SC3 cohort, the privacy review. ADR-005's status is unchanged.
