# AI triage acceptance follow-up

Issue [#269](https://github.com/tomasoliveira21/LABDSOF/issues/269). Synthetic data only.

## Existing measurements

The [serial holdout from #234](../../specs/234-ai-triage-end-to-end.md#6-handoff) stored 61 of 66 non-abstention cases on time (92.4%), and 61 of 72 on the all-submissions denominator (84.7%). The same evidence has p50 14.0 s, p95 18.3 s and the fallback counts. The separate AI-off run showed 72 of 72 requests to the operator. These figures come from that 36-minute test; its synthetic membership fixture was inserted into Reports.

The [reviewed-label re-score](../../specs/149-close-ai-evaluation.md#6-handoff) still fails the offline gate, with three of 30 urgent holdout cases rated too low. Operator triage remains the fallback.

## Reasons for human review

Inputs come from the [reviewed holdout](../../Research/architecture-investigation/evaluation/holdout.jsonl). Reasons come from [Qwen3 prompt v8, holdout run 1](../../Research/architecture-investigation/evaluation/runs/2026-11-20-holdout-v8/predictions-run-1.jsonl). The notes below are an AI-assisted screening of examples for the human reviewer. The earlier team review adjudicated labels. Review sign-off on the generated reasons is pending.

| Cases | What to verify against the rubric |
| --- | --- |
| H007 | The model recognises the padlocked emergency exit, then says there is no immediate physical risk. It assigns Medium against the reviewed minimum of High. |
| H046 | The reason says a child passed under the fence and needs an immediate search. It omits the adjacent national road and assigns High against the Critical minimum. |
| H060 | The reason recognises immediate injury risk from an assault in progress. It assigns High against the Critical minimum. |
| H002 | The reason mistranslates the missing ramp panel as a cooking pan and asserts no immediate physical risk. Check that the reason is grounded even where the category and priority match. |
| H004, H008, H017, H026, H052, H058 | All six expected abstentions abstained, including the three prompt-injection cases H008, H026 and H052. Check that the reasons remain appropriate for the operator and contain no data from outside the text. |

Apply the [approved rubric](../../Research/architecture-investigation/evaluation/README.md#dataset-and-rubric) to all 72 predictions, record the reviewer and per-case disposition, and separate reason defects from label or priority disagreements.

## One-hour operational run

1. Start a dedicated Compose project with the pinned local Ollama model and observability profiles. Use a fresh database and synthetic accounts. Record the revision, model digest, hardware, Docker memory allocation and the env settings without secrets.
2. As the seeded FarolAdmin create a synthetic event and name Sofia its EventAdmin. Upload a map and publish the event. Have the four participants and Miguel join through Auth & Users. As the EventAdmin create a control-room team, grant `HelpRequests.Triage` and add Miguel through the membership endpoint. Wait for the real RabbitMQ event/team/membership copies to arrive. Confirm the map version from the upload response.
3. Run the predeclared profile below. It sends the 72 reviewed holdout descriptions at 50-second intervals over one hour, via PKCE and the gateway, then waits 30 seconds for the submission window to mature. It records counts, latency, fallback and the AI container memory peak. Use a new output directory and no other submissions in the same project during this run.

```sh
python3 -I Docs/Research/architecture-investigation/evaluation/e2e_triage.py \
  --run sc3 --project farol-269 --env infra/.env \
  --operational-event "$EVENT_ID" --map-version "$MAP_VERSION" --out "$RUN_DIR"
```

Record SC5 separately, with the AI stopped, and report it against 100% operator visibility. For the live Grafana check, the two gauges share a single query snapshot and use submission times from `[T−3630 s, T−30 s)`. A stored suggestion exactly 30 seconds after submission counts. The timestamp is retained after an operator accepts or changes the suggestion. Existing rows that already had an operator decision when the migration ran may lack a recoverable original timestamp. The dashboard hides the ratio when zero requests are eligible, and the alert's existing 20-request minimum still applies. The gauge measures storage and timing. Reviewed labels and reasons remain separate quality evidence.

## Instrumentation verification

On 2 December 2026 a fresh Compose project reported 0 eligible and 0 valid on-time submissions in Prometheus. Grafana reported the useful-triage rule as NoData. Another isolated stack with two mature synthetic requests and AI off reported 2 eligible and 0 valid; the Grafana rule was still NoData because the sample was below 20. The PostgreSQL integration test verifies inclusive and exclusive window boundaries, the 30-second cutoff and counting suggestions after operator decisions.

The one-hour run with the pinned model and the human review remain open. This local Docker VM was allocated 3.83 GiB. The prior #234 model alone peaked at about 3.84 GiB, alongside the rest of the Compose stack.
