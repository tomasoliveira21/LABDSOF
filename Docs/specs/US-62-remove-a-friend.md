# US-62 · Remove a friend

> **Issue:** [#121](https://github.com/tomasoliveira21/LABDSOF/issues/121) · **Type:** user story (F18, friends; *Could*) · **Services:** Auth & Users and the web app · **Owner:** António Guerra · **Spec rules:** [README](README.md)
> **Sources:** issue #121; [`features.md`](../Product/features.md) F18, US-62 and §8.2 (the cut line); spec [US-61](US-61-friend-requests.md), which built the lists, the row and the page this story changes; the [security and privacy assessment](../Technical/security-and-privacy-assessment.md) §7, AC-3 and M-10.
> **Base:** `feature/120-friend-requests` at `731599d6` (US-61, draft pull request [#327](https://github.com/tomasoliveira21/LABDSOF/pull/327)); rebased onto `main` once #327 is merged.
> **Decided by the owner on 22 December 2026:** the design of §3, with the id out of the path (D1), which changes what US-61 §6 had planned.

## 1. Source

**Story:** as a **participant** (P1 · Rita), I want to remove a friend, so that I control who is in my list.

**This PR:** on the page *Amigos*, each friend has *Remover*, which asks first. The friendship is deleted and each leaves the other's list. No other service learns about it.

| # | Acceptance criterion | Tests (name starts with `US-62 AC-<n>`) |
|---|---|---|
| AC-1 | Given I remove a friend, then we no longer appear in each other's list *(issue)* | `FriendServiceTest`, `FriendsIT`, `friends_smoke.py` |
| AC-2 | Given a friendship of two other people, when I try to remove it, then I get `404` and nothing changes *(DoD, authorisation)* | `FriendServiceTest`, `FriendsIT` |
| AC-3 | A removal and a refusal each write one structured line with the correlation id, and no log line joins the two people *(DoD, structured logs; US-61 AC-7)* | `LoggingIT` |

## 2. Quality gates

Those of US-61 §2: the gates of the [specs README](README.md) on `backend/auth-users`, `node --test` for the pure functions of the web app, and the page checked in a browser on the local stack.

## 3. Decisions

| # | Decision | Why |
|---|---|---|
| D1 | **The operation is `DELETE /me/friends?friendshipId=<id>`**, for the token's account: `204`, with no body. A missing or malformed id is `400` | The services and the gateway log the path of each request, without the query string. The id is already in the path when a request is accepted, by the person asked. In the path of a removal too, the two lines would tell who was a friend of whom and who ended it, which US-61 AC-7 and D17 rule out. US-61 D9 does the same with the code. Weighed and left: *`DELETE /me/friends/{friendshipId}`*, as US-61 §6 had planned, for that reason; *a new id when a request is accepted*, which breaks accepting twice (US-61 D7) |
| D2 | **Either of the two removes**, whoever asked. The row is deleted and no record is kept of it. The other person is not told; the friend leaves their list at the next read | One row per pair (US-61 D4), so the two lists cannot disagree. The same as declining (US-61 D5) |
| D3 | **Only a friendship of mine is removed.** A friendship of others, a request still pending, an unknown id and a friendship already removed get the same `404` | AC-2. One answer tells a stranger nothing. With a pending request, the sender could withdraw it, which US-61 §6 left out |
| D4 | **Consistency:** one `DELETE` with the three conditions (the id, accepted, one of the two is me). It locks no account | It gives nobody anything (US-61 D11), and with one row it cannot deadlock with the deletion of an account |
| D5 | **After a removal**, either of them can ask again with a link that works, and it takes an *Aceitar* to be friends again. Who does not want new requests from someone creates a new link (US-61 D3) | US-61 D5. Blocking a person stays out of scope |
| D6 | **Logs:** `FriendAudit` gains *removed* (`INFO`) and the refusal `FRIENDSHIP_UNAVAILABLE` (`WARN`), each with `actorUserId` and `at` only | US-61 D17 |
| D7 | **The page:** each friend has *Remover*. It opens a question in its place, with the focus on *Cancelar*: *`<name>` deixa de aparecer na tua lista e tu deixas de aparecer na lista dessa pessoa.*, *Cancelar* and *Remover amigo*. After it: *Amizade removida.* On a `404`, *Esta amizade já não existe.* Either way the friend is not shown again until a newer read arrives | Removing by mistake costs a new link and a new request. The question is the one of *Gerar novo link*, so both use one component |
| D8 | **The page is in this pull request**, which depends on the same agreement of **Tomás Oliveira** as US-61 D13 | It changes only the page of US-61 |
| D9 | **The sign-up terms do not change** | What they say stays true: only the two people see a friendship, and it is deleted with either account. A changed text needs a new version (US-03 D4) |

No migration: the table is the one of US-61.

## 4. Features (build order)

| # | Feature | Tests |
|---|---|---|
| F1 | `Friendships.remove`, `FriendAudit.removed`, `FriendService.remove` (D2 to D6) | `FriendServiceTest`, `FriendshipsIT` |
| F2 | The operation in `openapi.yaml` and `FriendsController` (D1) | `FriendsIT`, `ContractIT`, `SecurityIT`, `LoggingIT` |
| F3 | Mockup [`US-62-remove-friend.svg`](../Product/mockups/US-62-remove-friend.svg) with every state of D7, and the web app: *Remover* and its question | `friendsView.test.mjs`, the browser check |
| F4 | `friends_smoke.py` removes a friend | itself |
| F5 | Documents: the API outline, the domain model, the assessment (§3 and §7), `features.md`, US-61 §6, the `CHANGELOG` | review |

## 5. Edge-case matrix

| Case | Expected | Test |
|---|---|---|
| The one who asked removes; the one who was asked removes | `204`; neither list has the other | `FriendServiceTest`, `FriendsIT` |
| Removed twice, by the same person or by both | `404` the second time | `FriendsIT` |
| Both remove at the same moment | One gets `204`, the other `404` | `FriendshipsIT` |
| A pending request, by its sender or by the person asked | `404`; the request stays | `FriendServiceTest`, `FriendsIT` |
| A third account; an unknown id | The same `404`, nothing changes | `FriendServiceTest`, `FriendsIT` |
| No id; an id that is not a UUID | `400`, nothing changes | `FriendsIT` |
| Removed, then asked again with a link that works | A new request, with another id | `FriendsIT` |
| Asked again while it is being removed | A new request | `FriendshipsIT` |
| My other friends and requests | Stay | `FriendsIT` |
| The friend's account is `DeletionPending` or `Disabled` | Not in my list; removing it with an id read before is `204` | `FriendsIT` |
| The friend's account is deleted while I remove them | `404`, never `500` | `FriendshipsIT` |
| A valid token with no Farol account yet; an account being deleted | `401` | `FriendServiceTest`, `FriendsIT` |
| No token, expired, wrong signature, issuer or audience | `401` | `SecurityIT` |
| *Cancelar* | Nothing is sent; the focus is on *Remover* | the browser check |
| The other person removed me before I press *Remover amigo* | *Esta amizade já não existe.*; the friend leaves the list | the browser check |
| The service fails | The error is shown and the friend stays | the browser check |
| A name of 100 characters with no space | It wraps; *Remover* stays inside the page | the browser check |

## 6. Out of scope

- Blocking a person, and telling the other person of a removal.
- Withdrawing a request already sent (US-61 §6).
- Undoing a removal: a new request does it.

## 7. Handoff and changelog

- **22 December 2026 · Spec.** Written from the design the owner approved the same day.
- **22 December 2026 · Built** (F1 to F5) on `feature/121-remove-a-friend`, cut from `feature/120-friend-requests`. The decisions of §3 are as written. *Gerar novo link*, *Aceitar* and *Recusar* of US-61 now share their code with *Remover* and behave as before.
- **22 December 2026 · Checks run.**
  - `mvn -f backend/auth-users/pom.xml verify`: `BUILD SUCCESS`, no failure or skip; JaCoCo lines 1652/1661 (99.46 %) and branches 402/407 (98.77 %); PIT 307 of 313 mutations killed (98 %).
  - The web app: `npm test`, 82 of 82, in the image build, with its type check.
  - `friends_smoke.py` (16 checks) on a local stack started from an empty database with Auth & Users, the gateway, Keycloak and the web app only. In the logs of the gateway, Auth & Users and the web server, no line holds the query string of a removal.
  - In the browser (Chromium, 1280 and 375 px): the question and *Cancelar* with the focus; a removal; a friend who had removed me first; a service and a gateway that are stopped; a name of 100 characters with no space; and *Aceitar*, *Recusar* and *Gerar novo link* again.
- **22 December 2026 · Seen in the browser.** With Auth & Users stopped, the removal waited more than 10 s before *O serviço está indisponível. Tenta novamente.*, because the gateway has no time limit on its calls to the services. It is not part of this story (deferred in [#324](https://github.com/tomasoliveira21/LABDSOF/pull/324)).
- **22 December 2026 · Not checked:** the other CI smokes, which run after a push; a real phone; a screen reader; a browser other than Chromium.
- **23 December 2026 · Agreement to D8, and the rebase.** Tomás Oliveira approved the page in this story, as António Guerra reported on 23 December 2026, so it stays in this pull request (#328). It is rebased onto `main` after US-61 (#327) was merged; the only conflict was the index of the mockups, where every row is kept.
