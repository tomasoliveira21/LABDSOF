# Where the name is edited, the other sessions box and the password change

**Recorded:** 18 December 2026 · **Source:** decisions D1, D9 and D10 of [spec US-04](../specs/US-04-edit-name-and-password.md), proposed by the owner of US-04 (António Guerra) on 18 December 2026 on PR [#300](https://github.com/tomasoliveira21/LABDSOF/pull/300), and accepted with the approval of that PR. D1 changes something the team agreed, the API outline's `PATCH /me`, so the specs README asks for this record. It also changes Auth & Users, whose owner is Tiago Teixeira (decision 13 of [15 November 2026](2026-11-15-sprint-a-review-and-sprint-b-planning.md)), so his review of that PR is asked for D1. This is a record of decisions, not minutes of a meeting.

## Decisions

| # | Question | Options | Decision |
|---|---|---|---|
| 1 | The API outline ([§2](../Technical/api-outline.md)) planned `PATCH /me` to change the display name, but the name lives in two places: the web app shows Auth & Users' copy, taken once when the account is created, and the help-request history copies the token's `name` claim at every change (decision 1 of [22 November 2026](2026-11-22-help-request-history-names.md)). Where is the name edited? | (a) on Keycloak's profile page, with Auth & Users following the name in the token; (b) `PATCH /me` only, as the API outline planned; (c) `PATCH /me` that also writes Keycloak through the Admin API | **(a)**. Keycloak's name is the only source. On every `GET /me`, Auth & Users stores the token's name when the token was issued after the stored name (`display_name_at`), and publishes `UserProfileChanged`. `PATCH /me` is dropped from the API outline. (b) was rejected because the history would keep recording the old name. (c) was rejected because one display name has to be split into Keycloak's first and last name, two writes have to be kept in step, and it needs a form page in the web app, which belongs to the web app's owner |
| 2 | Is the *Terminar sessão nos outros dispositivos* box on Keycloak's password page ticked by default? (spec D9) | (a) unticked, as Keycloak draws it; (b) ticked | **(a)**. Ticking it would sign out a participant's phone at the festival whenever they change the password on a laptop. The user chooses, and the page says what the box does |
| 3 | Does a password change leave a Farol log line or a stored event? (spec D10) | (a) none; (b) store Keycloak's `UPDATE_CREDENTIAL` event | **(a)**. The realm stores only `LOGIN` and `LOGIN_ERROR` (US-03 D5), and (b) would keep the IP address of each change, which the terms do not list (they name login events only). `account_smoke.py` is the evidence that the old password stops working. The Definition of Done's log item is met for the name change |

## Applied

- Decision 1: `V4__display_name_at.sql`, `MeService` and `UserAccount` in `backend/auth-users`; the description of `user-profile.changed.schema.json`; the web app's *Editar perfil* button; the [API outline](../Technical/api-outline.md) §2 and its story table; [spec #191](../specs/191-auth-users-service.md) D5; the [domain model](../Technical/domain-model.md); `CHANGELOG.md` (#87).
- Decision 2: the Farol theme words the box (`logoutOtherSessions`) and leaves it unticked; `account_smoke.py` checks that the other session still refreshes its token with the box unticked, and cannot with it ticked.
- Decision 3: nothing is stored or logged for a password change; the realm's event settings are unchanged.
- The [assessment](../Technical/security-and-privacy-assessment.md) §8.4 (correction built) and [ADR-006](../Technical/adr/0006-identity-and-access.md)'s Keycloak setup table (profile and password pages).

## Still open

- **Keycloak's account console** (`/realms/farol/account`) stays as Keycloak sets it up. A name changed there reaches Auth & Users in the same way (decision 1), at the next `GET /me`.
