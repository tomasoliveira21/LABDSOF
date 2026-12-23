# US-61 · Send and accept friend requests

> **Issue:** [#120](https://github.com/tomasoliveira21/LABDSOF/issues/120) · **Type:** user story (F18, friends; *Could*) · **Services:** Auth & Users, the web app and the text of the sign-up terms (Keycloak) · **Owner:** António Guerra · **Spec rules:** [README](README.md)
> **Sources:** issue #120; [`features.md`](../Product/features.md) F18, F19 (chat between friends is a *Won't*), US-61, US-62 and §8.2 (the cut line); the [Sprint C planning record](../Meetings/2026-12-15-sprint-c-planning.md) §1; [`architecture.md`](../Technical/architecture.md) §4 (Auth & Users owns friendships); the [API outline](../Technical/api-outline.md) §1.7, §2 (*Account deletion*, step 4) and §9; the [security and privacy assessment](../Technical/security-and-privacy-assessment.md) §3 (*Friends*: seen by the two users), T14, AC-9, M-6, M-10, §7 and §8.4; [ADR-013](../Technical/adr/0013-api-gateway.md) (the route `/api/v1/me/**`, L-1); specs [US-03](US-03-sign-up.md) (D4 the version of the terms), [US-04](US-04-edit-name-and-password.md) (D1 the name), [US-05](US-05-delete-my-account.md) (D24 the shared lock, D26 the deletion, D30 its page) and [US-12](US-12-join-event.md) (the event's link).
> **Base:** `main` at `6f976f3`. Dependency US-03 (#86) is done.
> **Decided by the owner on 22 December 2026:** a personal link with a QR code (D1), the page and its rules (D2, D4 to D8), the page in the same pull request (D13), and, with the approval of this spec, that the link exists only once the user creates it (D3), that the code stays out of every log (D9) and that a sent request cannot be withdrawn (§6).

## 1. Source

**Story:** as a **participant** (P1 · Rita), I want to send and accept friend requests, so that I can find people I know who use Farol.

**This PR:** a page *Amigos*. Rita creates her personal link, which she sends or shows as a QR code. Whoever opens it, logged in, sees her name and can send her a friend request. She accepts it, and each appears in the other's list, or declines it, and neither does. Auth & Users stores the links, the requests and the friendships. No other service learns about them.

| # | Acceptance criterion | Tests (name starts with `US-61 AC-<n>`) |
|---|---|---|
| AC-1 | Given I send a friend request and it is accepted, then each of us appears in the other's friend list *(issue)* | `FriendServiceTest`, `FriendsIT`, `friends_smoke.py` |
| AC-2 | Given a friend request is declined, then neither of us appears in the other's list *(issue)* | `FriendServiceTest`, `FriendsIT`, `friends_smoke.py` |
| AC-3 | Given a link that was replaced, or that never existed, when I open it, then I get `404`, see no name and can send nothing | `FriendServiceTest`, `FriendsIT` |
| AC-4 | Given a request sent to someone else, when I (its sender included) try to accept or decline it, then I get `404` and nothing changes *(DoD, authorisation)* | `FriendServiceTest`, `FriendsIT` |
| AC-5 | The other person learns my display name and nothing else: no e-mail, account id, event or location *(assessment M-6)* | `FriendsIT`, `friends_smoke.py` |
| AC-6 | Given I delete my account, then my link, my friendships and my requests are gone, for me and for the others *(assessment §7)* | `DeleteAccountIT`, `friends_smoke.py` |
| AC-7 | A link created, a request sent, accepted or declined, and a refusal each write one structured line with the correlation id, never with a name, a code or anything that joins who asked with who answered *(DoD, structured logs; M-10)* | `LoggingIT` |

## 2. Quality gates

The gates of the [specs README](README.md) apply to `backend/auth-users`: JaCoCo 90 % of lines and branches, PIT 80 % on `domain` and `application`, Testcontainers with the production migrations, and the security checks on every new operation. The web app has no coverage gate: its pure functions get `node --test` tests, which the image build runs with the type check, and the pages are checked in a browser on the local stack before the pull request leaves draft.

## 3. Decisions

| # | Decision | Why |
|---|---|---|
| D1 | **How one person reaches the other: a personal link**, also shown as a QR code. Opening it sends nothing; the visitor sees whose it is and chooses *Enviar pedido*. The owner of the link accepts or declines | **Decided by the owner on 22 December 2026.** Nobody can be searched for, and people already talk on WhatsApp (survey Q4: 60 %) or stand next to each other. Weighed and left: *the exact e-mail*, which opens to every participant a lookup that AC-9 keeps for the FarolAdmin, tells anyone whether an address has an account (T14), and rests on e-mails nobody verified; *the list of an event's participants*, which shows everyone who is at the event |
| D2 | **The code is random:** 16 bytes from `SecureRandom` in base64url, 22 characters, one per account. It is not the account id and says nothing about the account. It is stored as it is, because the owner has to see it again | 128 bits cannot be guessed at the gateway's 120 calls a minute. The `sub` cannot be replaced, so a link made of it could never be withdrawn |
| D3 | **The link exists only once its owner creates it** (*Criar o meu link*). *Gerar novo link* replaces the code; the old one stops working at once. Friendships and requests already made stay | Nobody can be reached before they choose to be, and the page tells them first who will see their name. *(The design approved first showed the link already there.)* |
| D4 | **One row per pair of people**, table `friendship`: pending while `accepted_at` is null, a friendship after. A unique index on the unordered pair makes a second row impossible, whoever asks first | The rule "each appears in the other's list" cannot be half true with one row. Weighed and left: *two tables*, requests and friendships, which have to be kept in step; *one row per direction*, which can disagree |
| D5 | **Declining deletes the row.** The sender is not told; the request leaves their *Enviados*, from which they can work it out. They can ask again while they have a link that works, and the owner stops that with a new link | No record is kept of who refused whom (data minimisation, §6.4 of the assignment). A *declined* state would need its own rules, retention and page |
| D6 | **Sending when something already exists** never adds a row. A request of mine still pending, or a friendship: nothing changes. A pending request **from that person to me**: my asking accepts it, and we are friends. My own link: `422` | Two people who scan each other's code both want the same thing. It also gives the page one button that is right in every case |
| D7 | **Only the person who got the request accepts or declines it.** Its sender, any other account, an unknown id and a request that no longer exists get the same `404`. Accepting twice answers `204`; declining something already accepted is `404` and leaves the friendship (removing it is US-62) | AC-4. One answer for all of them tells a stranger nothing. A repeated tap on *Aceitar* must not read as an error |
| D8 | **What the other person sees:** the display name, read from `user_account` at each request, so a new name (US-04) shows at once. The answers carry `friendshipId`, a random id of the row, and never the account id. People whose account is not `Active` are left out of every list, and their link answers `404` | AC-5. `friendshipId` is all the accept, the decline and US-62 need. An account being deleted (US-05) disappears before its deletion ends |
| D9 | **The code stays out of the logs.** In the web app it is in the fragment of the address, `/amigos/convite#<code>`, which a browser never sends to a server. In the API it is in the query string (`GET /me/friend-links?code=`) or in the body, never in the path | The gateway and every service log the path of each request, without the query string (`CorrelationIdFilter`), and nginx logs the whole request line. Whoever reads a log could otherwise open the link. `keycloak-js` 26.2.5 reads a fragment as a login answer only when it carries `state` (`#parseCallbackUrl`), so the code does not disturb it. The web app's own *Saltar para o conteúdo* is a link to `#conteudo` (`App.tsx`), which would replace the code, so it moves the focus without changing the address |
| D10 | **The operations**, all for the token's account: `GET /me/friends` answers `{ linkCode?, friends, received, sent }`, each entry `{ friendshipId, displayName }`; friends by name, requests with the newest first. `POST /me/friend-link` creates or replaces the link: `201` with `{ code }`. `GET /me/friend-links?code=` answers `{ displayName, relation }`, with `relation` one of `None`, `Own`, `RequestSent`, `RequestReceived`, `Friends`. `POST /me/friend-requests` with `{ code }` answers the same shape: `201` when it created a request, `200` otherwise. `POST /me/friend-requests/{friendshipId}/accept` and `…/decline` answer `204`. A code that is not 22 base64url characters is `400` | One read gives the whole page, so one poll keeps it fresh. The gateway already sends `/api/v1/me/**` to Auth & Users, so it does not change |
| D11 | **Consistency.** Every write that gives an account something new locks the account before any other row, `FOR SHARE` (`UserAccounts.lockShared`, US-05 D24), and needs it `Active`: a caller who is not gets `401`, or `403` if disabled, and another person who is not is `404`. *The link:* the caller, then one `INSERT … ON CONFLICT (user_id) DO UPDATE`. *Sending:* it reads the link to learn whose it is, locks both accounts in `user_id` order, and inserts with `ON CONFLICT DO NOTHING`; if nothing was inserted it reads the row and applies D6, and if that row was declined in between it inserts again. *Accepting:* it reads the row without a lock to learn the sender (the two people of a row never change), locks both accounts, then one `UPDATE … WHERE accepted_at IS NULL`. *Declining* gives nobody anything, so it is only one `DELETE … WHERE accepted_at IS NULL`. Both have the addressee in the condition | Two people asking each other at once end as friends, with one row. An accept and a decline at once: one wins, the other gets `404`, or `204` for an accept that finds the friendship made. Nobody becomes a friend of an account whose deletion has begun. The account comes first because step 4 of the deletion holds it when it reaches these rows; without its lock, a link created while the account is deleted would break the foreign key and answer `500` |
| D12 | **Account deletion.** Both tables reference `user_account` with `ON DELETE CASCADE`. `JdbcAccountDeletions.delete` first locks the account's `friendship` rows in `friendship_id` order, as it does with the memberships. Nothing is published: `UserDeleted` already goes out and no service has a copy | US-05 D26 leaves this to this story. The cascade takes rows in no given order, so three friends deleting their accounts at once could wait for each other in a circle |
| D13 | **The pages are in this pull request**, after the backend: a folder `frontend/src/friends/`, and small changes in `App.tsx`, `routes.ts` and `DeleteAccount.tsx`. The pull request opens as a **draft** until **Tomás Oliveira** agrees; if he declines, F6 to F8 leave it and what the page needs is written on #120 | **Decided by the owner on 22 December 2026.** The web app has its own owner (specs README, *Workflow*); US-39 D1 is the precedent (#100, still in the draft pull request [#324](https://github.com/tomasoliveira21/LABDSOF/pull/324)) |
| D14 | **The page *Amigos*** (`/amigos`), in the main navigation for every account. It reads `GET /me/friends` every **30 s** while visible. Sections: *O teu link* (*Criar o meu link*, or the address with *Copiar link*, the QR code and *Gerar novo link*, which asks first), *Pedidos recebidos* (*Aceitar*, *Recusar*), *Pedidos enviados* (*à espera*), *Amigos*. Two sentences are always there: *Quem tiver o teu link vê o teu nome e pode enviar-te um pedido.* and *Aceita só pessoas que conheces: cada um escolhe o nome que mostra.* | The names are chosen by their owners and the e-mails are not verified, so a name proves nothing. 30 s is the period of the transport warning (US-43), well inside L-1 |
| D15 | **The page of a link** (`/amigos/convite#<code>`) says what `relation` is: `None`, the name with *Enviar pedido* and *Esta pessoa vai ver o teu nome.*; `RequestReceived`, *Já te enviou um pedido.* with *Aceitar* (it sends, D6); `RequestSent`, *Já enviaste um pedido. Está à espera de resposta.*; `Friends`, *Já são amigos.*; `Own`, *Este é o teu link. Partilha-o com quem conheces.*; `400` or `404`, *Este link já não é válido. Pede um novo a quem to enviou.* A visitor with no session logs in or signs up and comes back to it: `signIn`, `signUp` and `changeAccountPage` also remember the fragment, and `canReturnTo` knows the two paths | A new user who scans a friend's code must end on the friend's name, not on the home page. `postLoginPath` already accepts a target with a fragment |
| D16 | **The terms** (§8.4) gain, under the name, that it is shown to whoever has the user's friend link, to whom they ask and to their friends, and a point on friendships: only the two people see them, and they are kept until the account is deleted. **The version becomes the day the text is written**, in `farol-realm.json`, `messages_pt.properties`, `identity_smoke.py` and `signup_smoke.py`. Accounts that accepted the old text keep their record (US-03 D8) and are told by the page itself (D14, D15) | US-03 D4: a changed text gets a new version. Nothing is shown before the user creates a link or sends a request, and both places say who will see the name. **Known cost:** the version is in the realm, which Keycloak imports only once, so a stack that already exists records the old version until `down -v` |
| D17 | **Logs:** a port `FriendAudit`, `INFO` for *link created*, *request sent*, *accepted* and *declined*, `WARN` for a refusal with its reason, each with `actorUserId` and `at` only. Never a code, a name, the other person's id or the `friendshipId`. A read that succeeds writes no line; opening a link that does not work is a refusal and writes one | AC-7. With the `friendshipId`, the lines *sent* and *declined* would join into the record of who refused whom that D5 does not keep. The id is still in the path of an accept or a decline, which the request log writes, but no line gives it to the sender, unless the sender calls that path, which the page never does |

**Schema, `V7__friends.sql`:**

```sql
CREATE TABLE friend_link (
    user_id    uuid        PRIMARY KEY REFERENCES user_account (user_id) ON DELETE CASCADE,
    code       text        NOT NULL UNIQUE CONSTRAINT friend_link_code CHECK (code ~ '^[A-Za-z0-9_-]{22}$'),
    created_at timestamptz NOT NULL
);

-- One row per pair: pending while accepted_at is null (D4)
CREATE TABLE friendship (
    friendship_id uuid        PRIMARY KEY,
    requester_id  uuid        NOT NULL REFERENCES user_account (user_id) ON DELETE CASCADE,
    addressee_id  uuid        NOT NULL REFERENCES user_account (user_id) ON DELETE CASCADE,
    requested_at  timestamptz NOT NULL,
    accepted_at   timestamptz,
    CONSTRAINT friendship_two_people CHECK (requester_id <> addressee_id)
);
CREATE UNIQUE INDEX friendship_pair
    ON friendship (LEAST(requester_id, addressee_id), GREATEST(requester_id, addressee_id));
CREATE INDEX friendship_requester ON friendship (requester_id);
CREATE INDEX friendship_addressee ON friendship (addressee_id);
```

It only adds tables, so the previous version of the service runs on the new schema. **The number depends on [#321](https://github.com/tomasoliveira21/LABDSOF/pull/321)**, which also has to take `V7`: whichever merges second takes `V8`.

## 4. Features (build order)

| # | Feature | Tests |
|---|---|---|
| F1 | `V7` and the domain: `Friendship` and what it is for each of the two (D4, D6, D7) | `MigrationIT`, `FriendshipTest` |
| F2 | The ports `Friendships`, `FriendLinks`, `FriendAudit` and the code generator, with their adapters (D2, D8, D11, D17) | `FriendshipsIT` |
| F3 | `FriendService`: the link, the lookup, sending, accepting, declining, the list (D3 to D8, D11) | `FriendServiceTest` |
| F4 | The six operations in `openapi.yaml` and `FriendsController` (D10) | `FriendsIT`, `ContractIT`, `SecurityIT`, `LoggingIT` |
| F5 | The deletion (D12) | `DeleteAccountIT` |
| F6 | Mockup `US-61-friends.svg` with every state of D14 and D15, linked from #120 | review |
| F7 | Web app: the texts and the routes (D14, D15) | `friendsView.test.mjs`, `routes.test.mjs` |
| F8 | Web app: the two pages, the navigation, the return after login, the skip link (D9), and *os teus amigos e pedidos de amizade* in the list of what *Eliminar conta* deletes | the browser check |
| F9 | The terms and their version (D16) | `identity_smoke.py`, `signup_smoke.py` |
| F10 | `friends_smoke.py` and its CI step: two new users, a link, a request, an accept, a decline, a deletion | itself |
| F11 | Documents: the API outline (§2, §8 and §9), the domain model (the two entities and the states of a friendship) and its diagram, `architecture.md` §4, the assessment (§3, the AC-3 table, T14, §7 and §8.4), `features.md` (F18 and the sprint of US-61), `local-delivery.md` (the reset of D16), the mockups README, the `CHANGELOG` | review |

## 5. Edge-case matrix

| Case | Expected | Test |
|---|---|---|
| An account that never created a link | No `linkCode`; the page offers *Criar o meu link* | `FriendsIT`, `friendsView.test.mjs` |
| A link replaced | The old code is `404`, the new one works; friends and requests stay | `FriendsIT` |
| Two *Gerar novo link* at once | One code is left, and it is the one the list shows | `FriendshipsIT` |
| A code with 21 or 23 characters, or with other characters | `400`, never quoted in the answer | `FriendsIT` |
| My own link, opened; a request sent to it | `Own`; `422`, no row | `FriendServiceTest`, `FriendsIT` |
| The same request sent twice, or again when already friends | `200`, one row, unchanged | `FriendServiceTest`, `FriendsIT` |
| I open the link of someone who already asked me, and send | Friends, `200`, the same row | `FriendServiceTest`, `FriendsIT` |
| Two people send to each other at the same moment | Friends, one row | `FriendshipsIT` |
| Accepted twice | `204` both times | `FriendsIT` |
| Accepted and declined at the same moment | One wins; the list agrees with it | `FriendshipsIT` |
| Declined twice; declined after accepted | `404`; `404` and still friends | `FriendsIT` |
| Declined, then asked again with the same link | A new request | `FriendsIT` |
| Declined while the sender asks again | A new request, or none; never an error | `FriendshipsIT` |
| The sender, or a third account, accepts or declines | `404`, nothing changes | `FriendsIT` |
| The other account is `DeletionPending` or `Disabled` | Not in the lists; opening its link, sending to it and accepting its request are `404`; declining its request deletes it, `204` | `FriendServiceTest`, `FriendsIT` |
| My account is deleted while I create my link | `401`, or the link goes with the account; never `500` | `FriendshipsIT` |
| Three friends of each other delete their accounts at once | All end, no deadlock | `DeleteAccountIT` |
| A friend changes their name | The new name at the next read | `FriendsIT` |
| A valid token with no Farol account yet | The list is empty, as in `GET /me/memberships`; every other operation `401`, as in US-12 | `FriendsIT` |
| No token, expired, wrong signature, issuer or audience | `401` on the six operations | `SecurityIT` |
| An unknown field in a body (`userId`, `accepted`) | `400` | `ContractIT` |
| A name with HTML | Shown as text | React's construction |
| The link opened with no session, then login or sign-up | Back on the same person's name | `routes.test.mjs`, the browser check |
| *Saltar para o conteúdo* used on the page of a link, before or after the login | The focus moves and the code stays in the address | the browser check |
| A poll fails after an answer | The last list stays, with the message and *Tentar novamente* | the browser check |

## 6. Out of scope

- Removing a friend: built in [US-62](US-62-remove-a-friend.md) (#121), with the id in the query string and not in the path, as planned here at first (its D1).
- Withdrawing a request already sent, and turning the link off without a new one: replacing it and not sharing the new one has the same effect.
- Blocking a person. A new link stops whoever has only the old one.
- What friends could do with each other: chat (F19, *Won't*), location, events in common, badges (outline D9).
- Telling the user of a new request outside the page (no push in the MVP).
- A limit on the number of requests. One row per pair, a link the sender must have and L-1 bound them; many scripted accounts stay the known limitation of T15.

**Known limit:** two friends with the same display name cannot be told apart, because the page shows nothing else about them (AC-5).

## 7. Handoff and changelog

- **22 December 2026 · Spec.** Written before the code, from the design the owner approved the same day.
- **22 December 2026 · Builder's read.** A reader who had to plan the build from this file alone checked it against the code. It changed D11 (creating the link locks the account first; how accepting finds the sender), D17 (no `friendshipId` in the lines, which contradicted D5), D9 and D15 (the skip link and the account pages dropped the code), and the answer to declining the request of an account being deleted.
- **22 December 2026 · Approved** by the owner, D3, D9 and §6 included. Still open: Tomás Oliveira's agreement to D13.
- **22 December 2026 · Built** (F1 to F11) on `feature/120-friend-requests`, not merged. The decisions of §3 are as written. The migration stays `V7` while #321 is open. Still to do for F6: the link to the mockup on #120.
- **22 December 2026 · Beyond D14.** After a new link, an accept or a decline that worked, the page stops offering what that write replaced (the old address with its QR code and *Copiar link*, or the request's buttons) until a newer read arrives. Without this, a read that failed after the write would leave on the page a link that no longer works.
- **22 December 2026 · Checks run.**
  - `mvn -f backend/auth-users/pom.xml verify`: `BUILD SUCCESS`, with 350 unit and 502 integration tests and no failure or skip; JaCoCo lines 1634/1643 (99.45 %) and branches 398/403 (98.76 %); PIT 303 of 309 mutations killed (98 %).
  - The web app: `npm test`, 81 of 81; the image build, with its type check.
  - On a local stack started from an empty database: `friends_smoke.py` (13 checks), `identity_smoke.py`, `signup_smoke.py`, `account_smoke.py` and `delete_account_smoke.py` passed.
  - In the browser (Chromium, 1280 and 375 px), 48 checks passed, counting those of the logs: AC-1 and AC-2 by link and by the address read from the QR code's pixels; the states of the mockup; the return after login and after sign-up; the skip link; another account on the same browser; a request already gone; a new link while the next read is slow or fails; a name with `<b>` and a name of exactly 100 characters with no space, both put into the answer in the browser, because sign-up refuses `<` and asks for two names; a failed read and a stopped service. After *Gerar novo link*, *Aceitar*, *Recusar* or *Enviar pedido* the focused button goes away and the keyboard focus returns to the page.
  - The logs of every service after those checks: no code and no display name; the web server's lines show `/amigos/convite` with nothing after it.
- **22 December 2026 · Seen in the browser, as built.** *Este pedido já não existe.* stays until the next answer or until the page is left. While the read after *Aceitar* fails, the request is hidden and the lists still read as before it, so the page can say that there are no requests and no friends.
- **22 December 2026 · D14's two sentences** are not there while the first read runs or if it fails: the page then shows only its heading and the loading text or the error.
- **22 December 2026 · Review of the whole branch:** done, with no critical or important finding. The minor ones are fixed, among them what a screen reader hears (WCAG 4.1.3): *Pedido aceite.*, *Pedido recusado.* and *Link criado.* on *Amigos*, and, on the page of a link, the text of the relation when an action changes it (*Já são amigos.*). The focus still goes to the page (`body`) when the button that had it goes away. After these fixes, the web tests (81 of 81), the image build and a browser run that read the elements with role `status` and `alert` after each action passed.
- **22 December 2026 · Not checked:** a real phone, a screen reader, a browser other than Chromium, reading the QR code with a camera, a real `http://<address>` origin (the missing clipboard was simulated on `localhost`) and the CI step, which runs only after a push.
- **23 December 2026 · Agreement to D13.** Tomás Oliveira approved the pages in this story, as António Guerra reported on 23 December 2026, so they stay in this pull request (#327). `main` is merged in again after US-39 (#324) and US-42 (#326); the only conflict was `CHANGELOG.md`, where every entry is kept.
