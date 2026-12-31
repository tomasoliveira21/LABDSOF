# Approval of the proposed decisions, 31 December 2026

**Meeting:** team meeting, 31 December 2026 · **Recorded:** 31 December 2026, with #346, from the account of Bruno de Abreu Lopes, who approved this record · **Present:** Tomás Oliveira, Tiago Teixeira, António Guerra, Bruno de Abreu Lopes · **Sources:** the specs, issues and pull requests cited in each row.

## 1. Decision

**The team approved every decision taken so far that was still marked *Proposed*.** They stand as written in their specs. Where a document still says *Proposed*, *for the team's review* or *to be confirmed by the team* about a decision taken up to this date, this record is the confirmation.

## 2. The start of the 30 days (#346)

The terms are live and the deletion cannot be undone, so [#346](https://github.com/tomasoliveira21/LABDSOF/issues/346) asked for a record of its own.

| # | Question | Options | Decision |
|---|---|---|---|
| 1 | When the 30 days of retention start, for help requests, community reports and check-ins | (a) at the closure; (b) a job that closes finished events; (c) at the event's end date, with no closure needed | **(c)**, or at the closure if it came first. In whole days of Europe/Lisbon: day 30 is still kept, and the data goes on day 31 ([spec 346](../specs/346-retention-after-the-event.md) D1, D2, D13) |
| 2 | The rest of [spec 346](../specs/346-retention-after-the-event.md) (D3 to D12, D14) | As in its §3 | **As written.** Among them: a record made after the end date keeps its own 30 days (D4), and an end date cannot be moved back to a day that has passed (D14) |

The sign-up terms do not change.

## 3. The other decisions covered

The list helps to find them; §1 applies to any that is missing here.

| Area | Decisions |
|---|---|
| Help requests | [US-29](../specs/US-29-route-help-request.md) D2, D7 · [US-30](../specs/US-30-close-help-request.md) D2 · [US-32](../specs/US-32-accept-field-task.md) D1, D3 |
| AI triage | [US-34](../specs/US-34-ai-triage-suggestion.md) D5, D7, D9, D10 · [US-35](../specs/US-35-accept-or-change-suggestion.md) D2, D3, D6 · [US-36](../specs/US-36-requests-without-ai.md) D4, D6, D7, D8 |
| The phone's location | The [record of 18 December 2026](2026-12-18-phone-location-decisions.md) · [US-23 AC-2](../specs/US-23-AC-2-phone-location.md) D3, D4, D8, D12 · [its pages](../specs/US-23-AC-2-phone-location-pages.md) D2, D3, D6 |
| Community reports | [US-49](../specs/US-49-confirmed-reports-on-the-map.md) D3, D4, D6 · [US-50](../specs/US-50-confirm-or-reject-report.md) D2, D4, D10, D11 · [US-51](../specs/US-51-unconfirm-a-report.md) D3, D4 · [US-52](../specs/US-52-check-a-report-on-site.md) D4, D8, D9, D13 |
| Fix a report ([#344](https://github.com/tomasoliveira21/LABDSOF/pull/344)) | US-53 D4 (a fix accepted before the report expired can still be resolved: `Expired → Resolved`), D5, D7 |
| Load target ([#348](https://github.com/tomasoliveira21/LABDSOF/pull/348)) | NFR-05 goes from about 1,300 to **200 requests a second**. 1,300 stays as the estimated peak, not demonstrated |
| Measurements | [#282](../specs/282-help-request-slis.md) D1, D2 · how NFR-03, NFR-12 and NFR-13 are measured, proposed on 3 December 2026 (#176) |
| Broker | [#212](../specs/212-rabbitmq-topology-users.md): the RabbitMQ definitions are imported right after start-up |

## 4. The questions that had no option chosen

An approval cannot settle a question that proposes nothing, so these were answered one by one after the meeting, on 31 December 2026, **by Bruno de Abreu Lopes. The rest of the team confirms them in the reviews of the pull requests that apply them.**

| # | Question | Answer | Where |
|---|---|---|---|
| 1 | Several teams handle the same category: is one the default ([US-34](../specs/US-34-default-team.md) D2) | No, the operator chooses | As today |
| 2 | Is the join code a credential ([US-12](../specs/US-12-join-event.md)) | No, only a marker. Known limit: the event id is enough to join a published event | As today |
| 3 | Can a suspended event be closed without being reactivated ([US-13](../specs/US-13-close-an-event.md)) | No | As today |
| 4 | Does an event past its end date, and not closed, take help requests ([spec 346](../specs/346-retention-after-the-event.md)) | Yes, only the closure ends them | As today |
| 5 | Does `Transport.Edit` also change and remove transport stops ([US-20](../specs/US-20-points-of-interest.md) D3) | **Yes**, and no other type of point | #351 |
| 6 | Can team members change in a suspended or closed event ([US-18](../specs/US-18-team-members.md) D11) | **No**, `409`, as for the teams themselves | #351 |
| 7 | Who corrects the organiser's name, and when ([#335](https://github.com/tomasoliveira21/LABDSOF/issues/335)) | **The FarolAdmin, in any status** | #351 |
| 8 | Check-ins and shuttles outside the dates of an event that shrank ([#336](https://github.com/tomasoliveira21/LABDSOF/issues/336)) | They stay as they are | As today |
| 9 | Mutation tests in CI ([ADR-010](../Technical/adr/0010-cicd-strategy.md)) | **In a pull request, only the modules it changes; on `main`, all** | #348 |
| 10 | Republish `MembershipChanged` when a team is deleted ([#67](https://github.com/tomasoliveira21/LABDSOF/issues/67)) | No: Events, Reports and Transports already ignore a deleted team (checked in the code) | As today |
| 11 | Does the gateway also refuse maps above 20 MB ([ADR-013](../Technical/adr/0013-api-gateway.md) L-4) | **Yes** | #344 |
| 12 | Keep expired Keycloak keys in use while Keycloak is down ([spec 283](../specs/283-remaining-nfr-checks.md) D5) | No | As today |
| 13 | A minimum of test coverage for the gateway | **Yes**, the one of the other services | #344 |
| 14 | Go beyond 200 requests a second (NFR-05) | No | As today |
| 15 | Try the map on real phones ([#196](https://github.com/tomasoliveira21/LABDSOF/issues/196)) | A member of the team does it, still to be named | #196 |

The approval of a decision does not replace the review of its pull request.

## Applied

- With #346: [spec 346](../specs/346-retention-after-the-event.md), [NFR-19](../Product/non-functional-requirements.md), the [assessment](../Technical/security-and-privacy-assessment.md) §7, [US-13](../specs/US-13-close-an-event.md) and `CHANGELOG.md`.
- The *Proposed* marks of the decisions in §3 were not removed one by one: this record settles them.
