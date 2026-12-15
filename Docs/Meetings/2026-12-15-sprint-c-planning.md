# Sprint C planning, 15 December 2026

**Meeting:** online, 15 December 2026 · **Present:** Tomás Oliveira, Tiago Teixeira, António Guerra, Bruno de Abreu Lopes · **Recorded:** 15 December 2026, with US-47 (#105) · **Sources:** the *Sprint C* milestone on GitHub (40 open issues on 15 December 2026), [`features.md` §6.1 and §8.2](../Product/features.md#82-initial-release-plan), [ADR-007](../Technical/adr/0007-venue-map-representation.md), [ADR-013](../Technical/adr/0013-api-gateway.md), [issue #278](https://github.com/tomasoliveira21/LABDSOF/issues/278) and the Sprint B deck (#288, slides 15 to 21).

The split and decisions 2 to 7 were proposed before the meeting and agreed by the four members in it.

## 1. Who does what in Sprint C

Each member takes the stories of the service they built in Sprint B, so that a dependency chain stays with one person where possible. The stories each member presented in the Sprint B deck (#288) keep their owner: US-23 AC-2, US-37, US-25 and US-42. The load is balanced on the number of acceptance criteria of the Must stories: 15, 13, 11 and 14. Assigned on GitHub on 15 December 2026.

| Member | Area | Must | Should and Could | Tasks |
|---|---|---|---|---|
| Bruno de Abreu Lopes | Reports | US-47 to US-53 (#105–#111), US-23 AC-2 (#251) | — | #278, #282 |
| Tiago Teixeira | Events, Auth & Users | US-37 (#98), US-38 (#99), US-08 (#90), US-09 (#91), US-10 (#92), US-13 (#93), US-15 (#94), US-22 (#95) | US-59 (#118), US-60 (#119) | #284 |
| Tomás Oliveira | Web app, Badges | US-25 (#97), US-44 (#103), US-45 (#104), US-54 (#112), US-55 (#113), US-56 (#114) | US-58 (#116), US-57 (#115), US-46 (#117) | #281 |
| António Guerra | Transports, identity and privacy | US-39 (#100), US-42 (#101), US-43 (#102), US-03 (#86), US-04 (#87), US-05 (#88) | US-61 (#120), US-62 (#121) | #283 |

The announcements (US-44, US-45) are stored by Events but go with the web app: their polling is most of the read peak (SC6, load scenario L2), and US-46 depends on them. The accounts (US-03 to US-05) go with identity and privacy: the sign-up terms (assessment §8.4) and account deletion (guide D7).

**Order between members:**
1. US-37 and US-38 come before US-39 and US-42.
2. US-47, US-50 and US-51 come before US-54.
3. US-54 comes before US-05 (account deletion removes the badges).

**Not in the milestone:** #269 and #196 stay without an owner until a member takes them; #226 stays in the backlog (scope frozen at planning, Sprint B retrospective action).

## 2. Decisions

| # | Question | Options | Decision |
|---|---|---|---|
| 1 | The Sprint C split | As proposed in §1, or a different one | As in §1 |
| 2 | How long a report stays (`features.md` §6.1; the expiry times had been open since 9 October 2026) | (a) the §6.1 table as it is; (b) the table, with *Hazard* and *WrongInformation* also ending when the event closes; (c) 30 min for every type | **(a)**: `QueueAtEntrance` 30 min, `CrowdedArea` 20 min, `WcProblem` 60 min, `NoWater` 60 min, `TransportProblem` 30 min; `Hazard` and `WrongInformation` until the team closes them, with no limit |
| 3 | The report limit of US-48 (5 in 10 min: the number was confirmed on 24 October 2026, #137, but issue #106 still marks it *[PROPOSED]*, and how it counts was open) | (a) count as L-2 does: saved reports only, a retry with the same `clientRequestId` uses nothing up, `429` with `Retry-After`; (b) count every `POST` | **(a)**, with the key of [ADR-013](../Technical/adr/0013-api-gateway.md) L-3 unchanged: **the account and the event**. Only the way of counting is taken from L-2 ([record of 24 November 2026](2026-11-24-help-request-rate-limit.md)) |
| 4 | #278: a member leaves the team while their task is `Accepted` | (a) on `MembershipChanged`, their `Accepted` tasks are `Cancelled` and the request goes back from `OnTheWay` to `Seen`, as `returnToQueue` does for a deleted team; (b) let the control room route an `OnTheWay` request, which cancels the accepted task | **(a)**. It needs no one to notice, and it keeps US-29 D2 (no route once a member has accepted) |
| 5 | US-23 AC-2 (#251): how a phone position (latitude, longitude, accuracy) is placed on a map version that has no geographic data (ADR-007, phone-location note of 1 November 2026) | (a) three reference points set by the EventAdmin, with an affine transform; (b) two reference points (scale and rotation only); (c) no phone location in the MVP | **(a)**: the points are stored with the map version in Events. The owner of Reports builds that part, reviewed by the owner of Events. A position outside the map or too inaccurate asks the participant to mark the place by hand, as AC-3 says |
| 6 | US-47: do reviewers see who sent a report? | (a) no: type, map point and time only; (b) the display name | **(a)**. A report is about a place, not a person. Reports keeps the reporter's account id for US-48 and the badges, and never shows it |
| 7 | US-47: where pending reports appear in the backoffice | (a) a page of their own, *Reports*; (b) a tab on the help-request list (US-26) | **(a)**: a live list refreshed every 10 s, like the help-request list, filtered by the types the member reviews. US-50 adds confirm and reject there |

## Applied

- Decision 1: GitHub assignees of the 40 issues of the *Sprint C* milestone, 15 December 2026.
- Decision 2: [`features.md` §6.1](../Product/features.md#61-what-can-be-reported) and §8.4; [spec US-47](../specs/US-47-report-a-problem.md); `CHANGELOG.md` (#105).
- Decision 3: [`features.md` §7](../Product/features.md#7-initial-backlog-user-stories), *Why these numbers* (the key and the way of counting). The *[PROPOSED]* mark is no longer in `features.md`; it is left only in the text of issue #106, removed with US-48. The spec of US-48 follows it.
- Decisions 6 and 7: [spec US-47](../specs/US-47-report-a-problem.md); `CHANGELOG.md` (#105).
- Decision 4: applied with #278.
- Decision 5: ADR-007 and assessment M-1, applied with #251.
