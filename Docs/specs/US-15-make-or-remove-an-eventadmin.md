# US-15 · Make or remove an EventAdmin

> **Issue:** [#94](https://github.com/tomasoliveira21/LABDSOF/issues/94) · **Type:** user story (F4, event roles, teams and permissions) · **Service:** Auth & Users · **Owner:** Tiago Teixeira · **Spec rules:** [README](README.md)
> **Sources:** issue #94; [`features.md`](../Product/features.md) US-15 and §4.1; [API outline](../Technical/api-outline.md) §2 (`PATCH /events/{eventId}/members/{userId}`); the [security and privacy assessment](../Technical/security-and-privacy-assessment.md) AC-5 and AC-10; specs [US-05](US-05-delete-my-account.md) (D23, D24: the locks and the last EventAdmin), [US-08](US-08-name-a-new-eventadmin.md) (the record of a role change) and [US-18](US-18-team-members.md) (D2, D7, D11).
> **Base:** `main` with #351 merged. Dependency US-12 (#63) is merged.

## 1. Source

**Story:** as an **EventAdmin** (P3 · Sofia), I want to make a member of my event an EventAdmin, or remove that role, so that I can share the management of the event.

| # | Acceptance criterion | Tests |
|---|---|---|
| AC-1 | Given a RegularUser of my event, when I make them EventAdmin, then they can manage this event only, and the change is recorded with my name and the time | `ChangeMemberRoleIT`, `ChangeMemberRoleServiceTest`, `EventMembershipTest` |
| AC-2 | Given an EventAdmin of my event, when I make them a RegularUser again, then they lose the EventAdmin permissions at their next action | `ChangeMemberRoleIT`, `ChangeMemberRoleServiceTest`; in the other services, `permission_change_smoke.py` (6), within the 5 s of NFR-15 |
| AC-3 | Given I am the last EventAdmin, when I try to remove my own role, then the action is refused | `ChangeMemberRoleIT`, `ChangeMemberRoleServiceTest`, `permission_change_smoke.py` (6) |

**Not in it:** the page (web app, note on #94); removing a member from the event, which no story asks for; reading the record of changes through the API (D6).

## 2. Quality gates

Those of the [README](README.md) for `backend/auth-users`, unchanged.

## 3. Decisions

| # | Decision | Why |
|---|---|---|
| D1 | **It only changes members.** A user who has not joined the event gets the same `404` as an unknown event, and no membership is created | The story says *a member of my event*. Creating one is the FarolAdmin's `POST …/members` (US-06, US-08) |
| D2 | **The rows of all the event's EventAdmins are locked before counting them**, ordered as the deletion of an account locks them (US-05 D23), and the count is a statement of its own after the lock | Locking only the member changed lets two EventAdmins remove each other at the same time and leave the event with none. The common order keeps this and an account deletion from deadlocking |
| D3 | **The caller's role is checked again under the lock** | The one who waited may have lost the role meanwhile. They get `403`, which is AC-2's *next action*, and not a change made with a role they no longer have |
| D4 | **The role the member already has gets `200` and changes nothing:** no version, no event, no record | A retry of a call that timed out must not fail nor fill the history (US-08 D4) |
| D5 | **Only an active account is made EventAdmin (`404` otherwise); any account can lose the role.** An EventAdmin whose account is disabled or being deleted does not count as one left | The first follows US-18 and US-05 D24. Refusing the second would leave the role with an account nobody can use. The count is the one US-05 AC-3 already uses |
| D6 | **The change is recorded in `event_membership_change` (`V8`) with the same fields as US-08, and no operation reads it.** No migration: the table already accepts `RegularUser` | US-08 D5 expected this story to show the record, but its criteria only ask for it to be recorded. Showing it needs a contract and a page of its own |
| D7 | **The `422` is the `last-event-admin` problem of `DELETE /me`**, with this event in `events` | One rule, one answer: the web app already knows it |
| D8 | **The member keeps their teams**, in both directions | A team's permissions are given and taken by US-17 and US-18. After losing the role, the member still has what their teams give |
| D9 | **A suspended or closed event takes no change of role: `409`**, also for the role the member already has. With no copy of the event yet, the change is made | The same rule as for its teams, decided on 31 December 2026 (US-18 D11, #351). The FarolAdmin can still name an EventAdmin there (US-08), so the event is not left without someone in charge |

## 4. Edge-case matrix

| Case | Expected | Test |
|---|---|---|
| A RegularUser with a team made EventAdmin, member of another event too | `200`; the team stays; the other event still refuses them; one record, one `MembershipChanged` | `ChangeMemberRoleIT` · `US-15 AC-1 a RegularUser made EventAdmin …` |
| An EventAdmin made RegularUser | `200`; their next call is `403` | `ChangeMemberRoleIT` · `US-15 AC-2 …` |
| The last EventAdmin; the only other one is disabled or being deleted | `422` with the event; nothing written | `ChangeMemberRoleIT`, `ChangeMemberRoleServiceTest` · `US-15 AC-3 …` |
| Two EventAdmins remove each other at once | One `200`, one `403`, one EventAdmin left | `ChangeMemberRoleIT` · `US-15 AC-3 two EventAdmins who remove each other at once leave one` |
| A suspended or closed event; a draft, or an event with no copy yet | `409`, nothing written (a RegularUser still gets `403`); `200` | `ChangeMemberRoleIT`, `ChangeMemberRoleServiceTest` · `US-15 D9 …` |
| The caller loses the role while the call waits | `403`, nothing changes | `ChangeMemberRoleIT` · `US-15 D3 …` |
| The other EventAdmin starts deleting their account first | `422` | `ChangeMemberRoleIT` · `US-15 AC-3 the other EventAdmin's account deletion begins first …` |
| The same role again | `200`, nothing written | `ChangeMemberRoleIT` · `US-15 D4 …` |
| A RegularUser of the event | `403` | `ChangeMemberRoleIT` · `US-15 AC-1 only an EventAdmin of this event …` |
| An EventAdmin of another event, the FarolAdmin, an unknown event, a user who is not a member | The same `404` | `ChangeMemberRoleIT` · the same test |
| A disabled account or one being deleted, made EventAdmin; made RegularUser | `404`; `200` | `ChangeMemberRoleServiceTest` · `US-15 D5 …` |
| No token, or a bad one | `401` | `SecurityIT` (every operation of the contract) |
| A malformed id; no body, no role, an unknown role, `FarolAdmin`, an unknown field | `400` | `SecurityIT` |

## 5. Handoff

- **31 December 2026:** `mvn clean verify` green: 386 unit and 565 integration tests, JaCoCo 1741 of 1750 lines and 428 of 433 branches, PIT 348 of 354. Run with #351 merged and D9 as it is now.
- **The lock of D2 was taken out on purpose in a copy:** the five runs of *two EventAdmins who remove each other* and the test of D3 failed. Put back, they pass.
- The new step of `permission_change_smoke.py` was not run locally; the *Build and check the stack* job of the pull request runs it.
- **Left:** the page, in *Membros do evento* (note on #94).
