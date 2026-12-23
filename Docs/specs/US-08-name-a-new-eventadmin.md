# US-08 · Name a new EventAdmin

> **Issue:** [#90](https://github.com/tomasoliveira21/LABDSOF/issues/90) · **Type:** user story (F3, event management) · **Services:** Auth & Users · **Owner:** Tiago Teixeira · **Spec rules:** [README](README.md)
> **Sources:** issue #90; [`features.md`](../Product/features.md) US-08, §4.1 (what the FarolAdmin may do) and §8.5 (US-08 is on the cut line: the FarolAdmin can do it by hand); [API outline](../Technical/api-outline.md) §2 (`POST /events/{eventId}/members`) and D3; the [domain model](../Technical/domain-model.md) (`EventMembership`, `AuditEntry`); the [security and privacy assessment](../Technical/security-and-privacy-assessment.md) (§3 audit entries, M-7 and M-10 on names, §7.4 `UserDeleted`); the Auth & Users specs [#191](191-auth-users-service.md), [US-06](US-06-create-event.md) (D6, D7, D12 and its *Handoff*: this endpoint serves US-08 too) and [US-18](US-18-team-members.md) (D7, the lock); the Reports precedent for the actor's name in a decision record (`V11`, US-50, #108).
> **Base:** `main`. Dependency US-06 (#61) is merged (PR #257).
> **Decided by the owner on 20 December 2026:** the story is the **record** the acceptance criterion asks for, since the role change itself already works (D1); the record is an append-only table with the actor's name copied at the time (D2, D3); nothing reads it through the API yet (D5).

## 1. Source

**Story:** as the **FarolAdmin** (P4 · Daniel), I want to name a new EventAdmin for an event, so that an event is never left without someone in charge.

**This PR:** `POST /api/v1/events/{eventId}/members` has named EventAdmins since US-06 (#61), including on an event that already has members — a `RegularUser` is promoted and keeps their teams. What it does **not** do is the second half of this story's criterion: *the change is recorded with my name and the time*. Today the only trace is a log line with the actor's **id**, and the membership row keeps `updated_by` and `updated_at`, which the next change overwrites. This PR adds the record itself.

| # | Acceptance criterion | Tests |
|---|---|---|
| AC-1 | Given the organisation asks, when I name a new EventAdmin, then they get the role in that event *(issue; already served by US-06, covered here under this story's name)* | `NameEventAdminServiceTest`, `NameEventAdminIT` |
| AC-2 | …and the change is recorded with my name and the time *(issue)* | `MembershipChangeTest`, `NameEventAdminServiceTest`, `NameEventAdminIT`, `JdbcEventMembershipsIT` |
| AC-3 | Only the FarolAdmin may name one: an EventAdmin of that very event gets `403`, a user who is not the FarolAdmin gets `403`, and an unknown event, an event whose copy has not arrived and an unknown account get the same `404` *(DoD, authorisation; US-06 D6)* | `NameEventAdminIT` |
| AC-4 | The naming is logged with the correlation id *(DoD, structured logs)* | `LoggingIT`, `NameEventAdminIT` |

## 2. Quality gates

The gates of the [specs README](README.md) apply to `backend/auth-users`: JaCoCo 90 % of lines and branches, PIT 80 % on `domain` and `application`, Testcontainers PostgreSQL and RabbitMQ with the production migrations, and the security checks on the endpoint (unchanged from US-06, re-run here).

## 3. Decisions

| # | Decision | Why |
|---|---|---|
| D1 | **The role change is not rebuilt.** `POST …/members` already names the first EventAdmin of a new event and promotes an existing `RegularUser`, is idempotent, publishes `MembershipChanged` and is FarolAdmin-only (US-06 D6). This story adds the record, the tests that carry its own acceptance-criteria names (rule R5) and the documents | US-06's *Handoff* says this endpoint serves US-08 and US-15 and names what each still owes. Rewriting the use case would risk a merged, reviewed path for nothing |
| D1a | **One defect of that path is fixed here, because it is this story's own AC-1.** When `firstAdmin` loses its `insertIfAbsent`, the write it lost to is not always another naming: a **join** (US-12) inserts a `RegularUser` through the same key. The loser answered that row as it stood — `201`, nobody promoted, nothing recorded. It now takes the row's lock and promotes it, exactly as a caller that had found the row would | AC-1 says *they get the role in that event **and** the change is recorded*; the old branch delivered neither while answering as though it had. Found in my own review of #257 and left unfixed on merge (2026-11-27). D1 says not to rewrite the use case, and this does not: it reuses the promote-under-lock path the sequential case already took. The second defect of that review, `findByEmail` ignoring `email_verified`, is untouched — it has nothing to do with this story and needs its own PR |
| D2 | **An append-only record:** a Flyway `V8` adds `event_membership_change` (`change_id`, `event_id`, `user_id`, `role`, `actor_user_id`, `actor_name`, `occurred_at`), one row per change that happened. The membership row's `updated_by` and `updated_at` stay as they are | AC-2 asks for *the change*, not *the last change*: a single mutable row answers "who holds the role" but not "who gave it to them in May". An event whose EventAdmin is replaced twice has two answers, and the FarolAdmin's reason for asking (*its only EventAdmin left*) is exactly the case where the history matters |
| D3 | **The actor's name is copied into the row**, from the actor's own account, at the time of the change, and never updated afterwards | AC-2 says *my name*. A join to the account would show the name the actor has **today**, which is not what the record is for (the same reasoning as the Reports decision records, `V11` of US-50). The copy is personal data the assessment already accounts for in audit entries (§3, M-7) |
| D4 | **Only a change that happened is recorded.** Naming the same user EventAdmin again writes nothing and publishes nothing, as US-06 D6 decided, so it adds no row either; a refusal writes no row, only the `WARN` line that is already there | Otherwise a back office retrying a timed-out call would fill the history with "named again" rows that no one decided. The refusals are a log concern (US-14), not a record of who holds a role |
| D5 | **Nothing reads the record through the API in this story**, and the record is not in any answer | No Must or Should story shows it: `GET /events` already lists each event's EventAdmins for the FarolAdmin (US-07, #89), which is what the back office needs to *act*. Serving the history would be a contract change for a page nobody has asked for; the record exists because the criterion asks for it and because US-15 (#94, make or remove an EventAdmin) is the story that will show it |
| D6 | **The name is not logged.** The log line keeps the ids only, as M-10 asks of the log pipeline; the name lives in the database row | The assessment's M-10 keeps personal data out of the logs, and M-7 allows it in the audit rows. Reports made the same split in US-50 |
| D7 | **Account deletion clears the copied name, and it is done here.** The assessment (§7.4) says audit entries keep the opaque `userId` and lose the copied display name: `event_membership_change.actor_name` is one of those columns. The deletion of US-05 (#88) sets it to `NULL` where `actor_user_id` is the deleted account, and deletes no row — the record is append-only and belongs to the event, not to the member who wrote it | *Revised 23 December 2026, António Guerra's review of [PR #321](https://github.com/tomasoliveira21/LABDSOF/pull/321).* D7 first left this to US-05, which was not built. US-05 merged first (#322) and `JdbcAccountDeletions.delete` touches neither this table nor anything that cascades to it, so the name would have survived the deletion and broken US-05's AC-1. The PR that merges second owes the change; this is it |

## 4. Features (build order)

| # | Feature | Tests |
|---|---|---|
| F1 | Domain: the change a naming records (D2, D3) | `MembershipChangeTest` |
| F2 | Persistence: `V8` and the write, in the same transaction as the membership (D2, D4) | `MigrationIT` (the table and its constraints), `NameEventAdminIT` (the write) |
| F3 | The use case writes it for a change that happened, and not for a repeat (D4) | `NameEventAdminServiceTest`, `NameEventAdminIT` |
| F4 | Documents (CHANGELOG, API outline §2, `local-delivery.md`) and the smoke check. The domain model is unchanged: the record is a table of this service, not a concept of the product | `auth_users_smoke.py` |

## 5. Edge-case matrix

| Case | Expected | Test |
|---|---|---|
| The first EventAdmin of a new event | `201`, one row with the actor's name and the time | `NameEventAdminIT` |
| A `RegularUser` of an event with members promoted | `201`, their teams kept, one row | `NameEventAdminIT` |
| Naming the same user EventAdmin again | `201`, nothing published, **no second row** | `NameEventAdminIT` |
| Two name calls for one user at once | One row, one version, one `MembershipChanged` | `NameEventAdminIT` |
| An actor whose account has no display name yet | The row is written with the actor's id and no name | `MembershipChangeTest`, `NameEventAdminServiceTest` |
| A name of 100 characters; of 101 | Stored; refused by the column's own check | `MigrationIT` |
| An EventAdmin of that event naming someone; a RegularUser; a stranger | `403`, no row | `NameEventAdminIT` |
| An unknown event; an event whose copy has not arrived; an unknown account; a deleted account | The same `404`, no row | `NameEventAdminIT` |
| No token, expired token, wrong signature, issuer or audience; a malformed event id | `401`; `400` | `SecurityIT`, `ContractIT` |
| The naming line carries the correlation id and no name | One `INFO` line | `LoggingIT`, `NameEventAdminIT` |

## 6. Out of scope

- Making or removing a *further* EventAdmin and the `422` that protects the last one (US-15, #94); suspending an event (US-09, #91).
- Reading the record through the API or showing it (D5), and the back-office pages, which are the web app's (what they need is on #90).
- Deleting the rows of the record when an account is deleted: only the copied name goes (D7), and nothing else about the deletion is this story's.
- Verifying that the requester really represents the organisation: a human step with no field in the contract (US-06 D9).

## 7. Handoff and changelog

- **20 December 2026 · Spec.** Written before the code, from the issue and US-06's *Handoff*, which already named what US-08 still owed. The decisions the issue left open are D2 (a history, not a column), D3 (the name copied at the time) and D5 (nothing reads it yet).

- **20 December 2026 · Backend (F1 to F4).** The migration (then `V6`), the record, the acceptance-criteria tests and the documents. Two calls made while building:
  - **The actor's name is read from their own account in the use case**, right after the FarolAdmin check that already runs, so no second round trip is added for a caller who is refused.
  - **The record's time is the use case's `at`**, the same instant the membership row and the `MembershipChanged` carry, which `NameEventAdminIT` asserts by joining the two tables rather than comparing formatted strings.
  - Clean `mvn verify`: JaCoCo above 90 % of lines and branches, PIT 180 of 183 mutations killed (98 %).

- **22 December 2026 · Merged `main` and opened the PR.** The branch had waited since 20 December, 8 commits behind; only `CHANGELOG.md` conflicted, and `V6` was free in this service at that moment (US-05 took it hours later, hence the renumber below). Re-reading the use case before opening the PR turned up **D1a**: the lost-insert branch of `firstAdmin` could answer `201` for a `RegularUser` it never promoted, which is AC-1 of this very story. Fixed, with the case the existing race test was missing (its winner was always another naming, never a join). Clean `mvn verify` after both: 282 unit and 341 integration tests, PIT 181 of 184 (98 %).

- **23 December 2026 · António Guerra's review (changes requested).** US-05 (#322) merged first, on 22 December, and the friends stories took `V7` on the same day, so:
  - **The migration is `V8__event_membership_change.sql`**, not `V6`: `V6` is US-05's `account_deletion` and `V7` is US-61's `friends`. Every mention of it changed with the file (this spec, the API outline, `local-delivery.md`, the Javadoc of `JdbcEventMemberships` and the smoke check's message).
  - **D7 is revised and the clearing is done here** (see the decision): `JdbcAccountDeletions.delete` now sets `actor_name` to `NULL` for the deleted account, covered by `DeleteAccountIT · the name this account copied into the record of a role change goes`. It takes no lock of its own — no deletion touches another account's rows — and deletes no row.
  - **D1a now has an integration test on PostgreSQL**, `NameEventAdminIT · a naming racing a join of the same user`, since the fix rests on a real row lock that the in-memory fake only imitates. The service test stays for the branch itself.
  - **Three inaccuracies of this spec fixed:** F2 listed `JdbcEventMembershipsIT`, which never touches the record; F4 claimed the domain model changed, which it does not; F4 named `account_smoke.py` instead of `auth_users_smoke.py`.
