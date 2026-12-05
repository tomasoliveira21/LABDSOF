# Decisions in reviews, 2 December 2026, and open points for the Sprint B review

**Reconstructed:** 3 December 2026 (#279) · **Sources:** the comments of the issues and pull requests cited in each row; the open points as listed by Bruno de Abreu Lopes on 3 December 2026. No meeting was held after the stand-up of [29 November 2026](2026-11-29-stand-up.md), so §1 records decisions taken in reviews, not minutes of a meeting.

## 1. Decisions

| # | Question | Decision | Source |
|---|---|---|---|
| 1 | US-33 D1: resolving another member's task | `409`, not `403`. The team's list already shows `acceptedBy`, so the `409` reveals nothing | [PR #265](https://github.com/tomasoliveira21/LABDSOF/pull/265), António Guerra: *"D1: agreed"* |
| 2 | US-33 D6: a member who left the team | Cannot resolve the task they accepted, and the control room closes the request. Accepted for US-33. The hand-back is followed up in #278 (§2, point 4) | [PR #265](https://github.com/tomasoliveira21/LABDSOF/pull/265), António Guerra: *"D6: fine for this story, but it needs a follow-up issue"* |
| 3 | US-33: resolving again after the control room closed the request | `409` *The task is no longer open*, with no description or point in the answer | [PR #265](https://github.com/tomasoliveira21/LABDSOF/pull/265), António Guerra and Bruno de Abreu Lopes (fixed in `9de261e`) |
| 4 | Privacy review before real data (#147, #267), confirms decision 10 of [15 November 2026](2026-11-15-sprint-a-review-and-sprint-b-planning.md) | Real data is not cleared: Farol stays on test accounts and synthetic data for the course. Phones over HTTPS are not needed while the demo runs only on the laptop | [Issue #147](https://github.com/tomasoliveira21/LABDSOF/issues/147), António Guerra, who carried out the privacy review: *"Real data is not cleared."* No pull request review was found |
| 5 | The invitation code at sign-in | The `/join/…` return keeps the code through sign-in | [PR #277](https://github.com/tomasoliveira21/LABDSOF/pull/277), Bruno de Abreu Lopes; approved by António Guerra |

## 2. To be decided in the Sprint B review

None of these has a decision in any source. Until the review they stay *to be confirmed by the team*.

| # | Point | Source |
|---|---|---|
| 1 | Decision C4 (#212): RabbitMQ definitions imported right after the broker starts. It changes decision 6 of 15 November 2026 (*loaded at start-up*). ADR-004 and `architecture.md` still say *proposed on 16 November 2026* | [PR #213](https://github.com/tomasoliveira21/LABDSOF/pull/213): one agreement, a second asked for |
| 2 | US-32 D3, team part: `Submitted → OnTheWay` when a request is routed without an acknowledge. Decision 6 of 15 November 2026 records only `Seen → OnTheWay` | [PR #264](https://github.com/tomasoliveira21/LABDSOF/pull/264) |
| 3 | US-32 D1: another team's task answers `404`, not `403` | [PR #264](https://github.com/tomasoliveira21/LABDSOF/pull/264): approved, the decision not discussed |
| 4 | #278: a member leaves the team while their task is `Accepted`. (a) return the task on `MembershipChanged`, or (b) let the control room route an `OnTheWay` request | [Issue #278](https://github.com/tomasoliveira21/LABDSOF/issues/278) |
| 5 | US-34 D2: the tie-break when several teams qualify as the default team | [PR #248](https://github.com/tomasoliveira21/LABDSOF/pull/248); [record of 21 November 2026](2026-11-21-report-type-codes-and-team-writes.md) |
| 6 | US-12 D1: is the join code checked (option 2) or only a marker (option 1)? | [Issue #63](https://github.com/tomasoliveira21/LABDSOF/issues/63), [PR #256](https://github.com/tomasoliveira21/LABDSOF/pull/256) |
| 7 | Can a 4B model on CPU meet the `Critical` ceiling? | [PR #228](https://github.com/tomasoliveira21/LABDSOF/pull/228) |
| 8 | US-35 D2 (changes through `PATCH`; any member value makes the triage `Changed`) and D3 (every decision in `help_request_change`) | [PR #233](https://github.com/tomasoliveira21/LABDSOF/pull/233): approved, not discussed |
| 9 | US-35: the transitions `Pending → Changed` and `Accepted → Changed` in the domain model | [CHANGELOG](../../CHANGELOG.md) entry of US-35 |
| 10 | US-36 D6: the web app polls `triage-status` every 2 s | [PR #232](https://github.com/tomasoliveira21/LABDSOF/pull/232): approved, not discussed |
| 11 | #191: `skipDefaultInterface=true`; account states `Active`, `Disabled`, `DeletionPending` | [PR #215](https://github.com/tomasoliveira21/LABDSOF/pull/215): approved, not discussed |
| 12 | #192: event states, point types, relative join link, the fields of `EventChanged` and `TeamChanged` | [PR #218](https://github.com/tomasoliveira21/LABDSOF/pull/218): approved, not discussed |
| 13 | #198: the states of every domain entity (15 November 2026, §4) | [PR #237](https://github.com/tomasoliveira21/LABDSOF/pull/237): approved, not discussed |
| 14 | US-31 D3 (the task carries the description) and D5 (the other two planned entries are not built) | [PR #261](https://github.com/tomasoliveira21/LABDSOF/pull/261), [PR #263](https://github.com/tomasoliveira21/LABDSOF/pull/263) |
| 15 | `GET …/map-versions/{version}`: built by the owner of Events with #70 (US-21) | [Issue #74](https://github.com/tomasoliveira21/LABDSOF/issues/74) |
| 16 | Republish `MembershipChanged` when a team is deleted | [Issue #67](https://github.com/tomasoliveira21/LABDSOF/issues/67) |
| 17 | US-18 D11: suspended or closed events still accept team-member changes | [Issue #67](https://github.com/tomasoliveira21/LABDSOF/issues/67) |
| 18 | Split US-14 into one sub-issue per service | [Issue #64](https://github.com/tomasoliveira21/LABDSOF/issues/64) |
| 19 | Gateway: a rate limit on `GET /accounts?email=` and the 20 MB `RequestSize` cap | [Issue #202](https://github.com/tomasoliveira21/LABDSOF/issues/202), [issue #68](https://github.com/tomasoliveira21/LABDSOF/issues/68) |
| 20 | Self-merge: does *approved by another person* satisfy the rule? | [PR #239](https://github.com/tomasoliveira21/LABDSOF/pull/239) |
| 21 | Mockup tool: decision 3 of 15 November 2026 says the mockups are *generated with Claude*, and the mockups of PR #240 are hand-written SVG. Keep the decision as it is, or record the tool used? | [PR #240](https://github.com/tomasoliveira21/LABDSOF/pull/240) |
| 22 | US-36 option 1: the triage status also looks at recent admission refusals | [PR #232](https://github.com/tomasoliveira21/LABDSOF/pull/232) |
| 23 | Revoking the bootstrap `FarolAdmin`: does a revocation stick? | [PR #215](https://github.com/tomasoliveira21/LABDSOF/pull/215) |
| 24 | A coverage gate for the gateway | [PR #259](https://github.com/tomasoliveira21/LABDSOF/pull/259) |
| 25 | `NOT_VISIBLE` means two things; auditing an unknown event in Events | [PR #260](https://github.com/tomasoliveira21/LABDSOF/pull/260) |
| 26 | Run the evaluation scripts in CI | [PR #262](https://github.com/tomasoliveira21/LABDSOF/pull/262) |
| 27 | SonarQube for every module | [PR #218](https://github.com/tomasoliveira21/LABDSOF/pull/218) |
| 28 | K2 marked done after a label review by one teammate | [PR #262](https://github.com/tomasoliveira21/LABDSOF/pull/262) |
| 29 | Recorded team decisions amended through a spec alone (US-29, US-31, US-32) | [PR #264](https://github.com/tomasoliveira21/LABDSOF/pull/264) |
| 30 | The Sprint A retrospective actions (decision 14 of 15 November 2026) | No source |
