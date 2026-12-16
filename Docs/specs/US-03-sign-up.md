# US-03 · Sign up

> **Issue:** [#86](https://github.com/tomasoliveira21/LABDSOF/issues/86) · **Type:** user story (F2, personal account management) · **Services:** Keycloak (realm, theme and a Farol extension), Auth & Users and the web app · **Owner:** António Guerra · **Spec rules:** [README](README.md)
> **Sources:** issue #86; [`features.md`](../Product/features.md) US-03 and §8.5 (why sign-up is in Sprint C); [ADR-006](../Technical/adr/0006-identity-and-access.md) (sign-up in Keycloak with the terms on the form, just-in-time accounts, tokens with the identity only); [API outline](../Technical/api-outline.md) §1.4 and §2 (O2: no sign-up endpoint, the account is created at the first `GET /me`); the [domain model](../Technical/domain-model.md) (`UserAccount.termsVersion`, `termsAcceptedAt`, proposed); the [security and privacy assessment](../Technical/security-and-privacy-assessment.md) §8.4 (what the terms say, and the proposed record of their version and time), §8.6 (consent records before real data), T4, T14, T15; [NFR-19](../Product/non-functional-requirements.md); the Auth & Users spec [#191](191-auth-users-service.md) (D5 to D7); the Keycloak 26.8.2 source (`RegistrationTermsAndConditions`, `TermsAndConditions`, `DefaultExportImportManager.importAuthenticationFlows`, `UserAttributeMapper`), read on 16 December 2026.
> **Base:** `main` at `12ed10d`. Dependency US-01 (#59) is done; the identity provider (guide E1) was decided in ADR-006.
> **Decided by the owner on 16 December 2026:** Auth & Users keeps the version and the time of the accepted terms (D1), written by a small Farol extension of Keycloak (D2), because Keycloak's own terms step on the registration form records nothing.

## 1. Source

**Story:** as a **new user** (P1 · Rita, P2 · Miguel, P3 · Sofia, P5 · Inês), I want to create an account, so that I can join events on Farol.

**This PR:** the web app's welcome page gets a *Criar conta* button next to *Iniciar sessão*, and Keycloak's login page a link to the same form. Keycloak's registration form, in the Farol theme and in Portuguese, asks for the e-mail, the first and last name and the password, shows the terms and asks the user to accept them. Only then is the user created in Keycloak, with the version and the time of the terms they accepted; Keycloak signs them in and sends them back to the web app, whose first `GET /api/v1/me` creates the Farol account and stores that version and time.

| # | Acceptance criterion | Tests |
|---|---|---|
| AC-1 | Given I am a new user, when I sign up and accept the terms, then my account is created and I am logged in *(issue)*. The account holds the version and the time of the terms I accepted *(assessment §8.4, D1)* | `signup_smoke.py`, `FarolTermsFormActionTest`, `MeServiceTest`, `MeIT`, `TokenIdentityTest` |
| AC-2 | Given I do not accept the terms, when I sign up, then no account is created *(issue)*: neither in Keycloak nor in Auth & Users | `signup_smoke.py`, `FarolTermsFormActionTest` |
| AC-3 | Given the e-mail is already used by an account, when I sign up, then no new account is created *(issue)*, whatever the case of the e-mail | `signup_smoke.py` |
| AC-4 | Recording the terms is logged with the correlation id; a token whose terms claims are malformed logs a warning and records nothing *(DoD, structured logs)* | `MeIT`, `MeServiceTest` |

The DoD's authorisation item does not apply: sign-up touches no event data, and the account it creates has no membership.

## 2. Quality gates

The gates of the [specs README](README.md) apply to `backend/auth-users`, as in #191: JaCoCo 90 % of lines and branches, PIT 80 % on `domain` and `application`, Testcontainers PostgreSQL. The Keycloak extension is not a service and the README's gates do not name it; it gets JaCoCo at 90 % of lines and branches in its own `mvn verify`, which CI runs with the services (D3). The web app has no coverage gate; its change is one button, checked in the browser and by `signup_smoke.py`, which drives the same Keycloak form over HTTP.

## 3. Decisions

| # | Decision | Why |
|---|---|---|
| D1 | **Auth & Users stores the version and the time of the accepted terms** (`user_account.terms_version`, `terms_accepted_at`) | **Decided by the owner on 16 December 2026.** The assessment (§8.4) proposed this record and §8.6 lists it as missing before real data; assignment §6.6 asks for *account and consent management*. *Keycloak only, no record:* Keycloak's terms step on the registration form (`RegistrationTermsAndConditions`, 26.8.2) checks the box and records nothing (`success()` is empty), so there would be no proof of what was accepted, or when. *The terms in the web app, after the first login:* the Keycloak user would exist before the terms are accepted, against AC-2 and ADR-006 (*"with the terms accepted on the form"*) |
| D2 | **A Farol extension of Keycloak writes the record:** a `FormAction`, `farol-registration-terms`, takes the place of Keycloak's terms step on the registration form. It renders the same checkbox (it sets `termsAcceptanceRequired`, so Keycloak's own template draws the terms and the box), refuses the form without `termsAccepted` with Keycloak's own message, and, once the user is created, writes two user attributes: `farol_terms_version` (from the step's configuration, D4) and `farol_terms_accepted_at` (seconds since the epoch, Keycloak's clock). It implements the public `FormAction` SPI (server-spi-private), not a subclass of the class in `keycloak-services`, which is internal | **Decided by the owner on 16 December 2026.** *Keycloak's user profile:* the box would become a profile attribute whose value is the version, and the time would have to be the user's creation time. No Java, but the box and the terms text are harder to shape, the account console would let the user change the attribute unless it is closed, and the creation time is not a claim Keycloak maps. *The `TERMS_AND_CONDITIONS` required action*, which records a time: it runs after the user is created, against AC-2 |
| D3 | **Where the extension lives and how it is built:** a Maven module `infra/keycloak/extension/` (Java 21, the Keycloak 26.8.2 SPI artifacts as `provided`, JUnit 5 and Mockito), built inside `infra/keycloak/Dockerfile` by a Maven stage with its own cache, `farol-maven-keycloak`, and copied into `/opt/keycloak/providers/` before `kc.sh build`. CI runs its `mvn verify` with the services' and fills its Maven cache like theirs (#219): both loops of `ci.yml` read the extension too | Next to the realm and the theme it belongs to, inside the Keycloak image's build context. The services' pattern (#191 D1, #219) keeps the image build free of Maven Central. `kc.sh build` must see the provider, or `start --optimized` refuses to start |
| D4 | **The version of the terms** is the date their text was approved, `2026-12-16`, set once in the realm file as the configuration of the step (`authenticatorConfig` *farol terms*, `termsVersion`). The terms text, in the theme, ends with that version. A step with no version configured refuses every registration (fail closed) | One place for the version the record uses, next to the flow; the smoke checks that the page shows the version the account stores. Asking users who accepted an earlier version to accept a new one is out of scope (§6) |
| D5 | **The realm file:** `registrationAllowed: true`; a registration flow of its own, `farol registration`, a copy of Keycloak's built-in one (user creation and password; its reCAPTCHA step, off by default, is left out) with `farol-registration-terms` **required** in place of Keycloak's terms step, set as `registrationFlow`; the other built-in flows are added by Keycloak at import (`DefaultAuthenticationFlows.migrateFlows`). Email as username, `duplicateEmailsAllowed: false`, the password policy (`length(10) and notEmail`) and brute-force detection stay as they are | ADR-006: *"Sign-up: off in Sprint B; on in Sprint C for US-03, with the terms accepted on the form"*. The realm import is the only way the realm is configured (#189) |
| D6 | **Two claims in the access token:** user-attribute mappers on `farol-web` put `farol_terms_version` (string) and `farol_terms_accepted_at` (number) in the access token only, not in the ID token or userinfo. The attributes stay unmanaged (the realm's `unmanagedAttributePolicy` stays unset), so no form or account API lets a user write them; the smoke posts a forged `farol_terms_version` field with the form and checks that the token still carries the configured version | ADR-006 decision 2 says tokens carry the identity only; these two claims describe the account, not a role or a permission, and change nothing about authorisation. **An addendum to ADR-006**, proposed in this PR, records it. `UserAttributeMapper` reads the attribute from the user model directly (`KeycloakModelUtils.resolveAttribute`), so unmanaged attributes reach the token |
| D7 | **Reading the claims (`TokenIdentity`):** the terms count only when both claims are there, `farol_terms_version` is a string of 1 to 32 characters from `[0-9A-Za-z.-]` and `farol_terms_accepted_at` is a whole JSON number greater than 0 and no later than 5 minutes after the service's clock. Anything else is *no terms*, with one `WARN` line naming which claim was refused (never its value) | Our own Keycloak signs the token, so a bad claim means a misconfiguration, not an attack; refusing the call would lock users out of Farol for it. The 5 minutes allow for clock drift between two containers |
| D8 | **Recording the terms (`MeService`):** at the call that creates the account (spec #191 D5), the account stores the terms the token carries, or none. On a later `GET /me`, an account with no terms stores the token's terms once; an account that has them never changes them. The `UPDATE` is guarded by `terms_version IS NULL`, so two calls at once write once. It publishes nothing and does not change the account's `version` (as an e-mail change, #191 D5: `UserProfileChanged` carries only the display name); it sets `updated_at` and writes one `INFO` line with the correlation id, the `userId` and the version | Seeded test accounts never see the form, so they have no terms, which is the truth. *Only at provisioning:* an account created by a call that lost its terms (a misconfigured mapper, fixed later) would never get them. *Overwrite with the latest:* the record is of what the user accepted; a later token must not rewrite it |
| D9 | **Schema `V3__terms_acceptance.sql`:** `user_account` gets `terms_version text` and `terms_accepted_at timestamptz`, both nullable, with a check that both are null or both are set, and one that the version has 1 to 32 characters. Backward compatible: existing rows have no terms | Expand only. The check makes a half record impossible whatever writes it |
| D10 | **`GET /me` and the events do not change:** the contract gains nothing and `UserProfileChanged` keeps carrying the display name only | Nobody reads the record yet; showing it to its owner belongs with the right of access, not this story. The smoke reads it from the `auth_users` database, as `auth_users_smoke.py` reads the outbox |
| D11 | **The web app:** a *Criar conta* button next to *Iniciar sessão* calls `keycloak.register()` with the same callback and the same remembered return path as `login()`. Keycloak's login page shows its own *Criar conta* link once registration is on | The register page is Keycloak's (ADR-006), so the web app's part is one button; the specs README gives pages to the web app's owner, and this is not a page. Tomás Oliveira is asked to review it |
| D12 | **The theme, in European Portuguese:** Keycloak 26.8.2 ships `messages_pt` for the base theme, so the Farol theme overrides only what Farol words differently or Keycloak does not have: the terms title, the terms text (HTML, sanitised by Keycloak), the box's label, the message when the box is not ticked, the e-mail-taken message and the register link; the terms sit in a box that scrolls at phone width | Same theme and wording style as the login page (#195) |
| D13 | **The terms text** covers, in short paragraphs, what the assessment's §8.4 asks for: who runs Farol (an ISEP LABDSOF 2026/27 academic prototype that uses only test accounts and synthetic data, §8.6) and who runs each event; what is collected and why, who sees it and for how long (§3, §7); that help requests are not an emergency service; that an AI may suggest a priority and a person always decides, on a model that runs locally; the user's rights (access, correction through US-04, deletion through US-05, withdrawing a consent, objecting, complaining to the CNPD); and that the help-request consent and badges are separate, optional choices. **Open for the owner in review:** the contact for personal-data questions | §8.4 is the checklist; the owner of the assessment reviews the wording |
| D14 | **The smoke test**, `infra/tests/signup_smoke.py`, standard library only like the others, reuses `identity_smoke.py`'s helpers and drives the real form: it registers a new random e-mail per run (`signup-<uuid>@farol.test`), so it runs again on a stack that is not fresh, and deletes that Keycloak user through the Admin API at the end. CI runs it after `auth_users_smoke.py`. `identity_smoke.py` now checks that sign-up is on, that the registration flow is `farol registration` with the Farol step required and configured | The Farol account the smoke creates stays in `auth_users`: there is no account deletion before US-05, and its subject can never sign in again once the Keycloak user is gone |

## 4. Features (build order)

| # | Feature | Tests |
|---|---|---|
| F1 | The extension: `FarolTermsFormAction` (render, validate, record, configuration, fail closed) and its factory registration (D2 to D4) | `FarolTermsFormActionTest` |
| F2 | The Keycloak image: the Maven stage and the provider in `kc.sh build`; CI's two loops (D3) | `docker compose build keycloak`, CI |
| F3 | The realm: registration on, the flow, the step's configuration and the two mappers (D4 to D6); `identity_smoke.py` updated (D14) | `identity_smoke.py` |
| F4 | The theme: the Portuguese texts, the terms and their box (D12, D13) | browser check at phone and laptop width |
| F5 | Auth & Users: `V3` (D9), the terms in `Identity`, `TokenIdentity`, `UserAccount` and `UserAccounts` (D7), and `MeService` (D8) | `MigrationIT`, `TokenIdentityTest`, `MeServiceTest`, `MeIT` |
| F6 | The web app's *Criar conta* button (D11) | browser check; `npm run build` |
| F7 | The smoke and CI (D14) | `signup_smoke.py` |
| F8 | Documents: the ADR-006 addendum (D6) and its Keycloak setup table, the assessment (§8.4 record built, §8.6 item 2 for the terms, T4 and T15 unchanged), the domain model (no longer proposed), the API outline (§2, the claims), NFR-19's status, the CHANGELOG | review |

## 5. Edge-case matrix

| Case | Expected | Test |
|---|---|---|
| The box is not ticked | The form comes back with the message; no Keycloak user, no Farol account | `signup_smoke.py` *US-03 AC-2*, `FarolTermsFormActionTest` |
| The e-mail belongs to a seeded account, as typed and in upper case | Keycloak's e-mail-taken message; the existing user keeps its id and is still the only one with that e-mail | `signup_smoke.py` *US-03 AC-3* |
| A forged `farol_terms_version` field posted with the form | Ignored; the token carries the configured version | `signup_smoke.py` |
| The Farol step has no version configured | Every registration is refused and no user is created | `FarolTermsFormActionTest` |
| Password shorter than 10 characters, or equal to the e-mail | Keycloak's policy message; no user | `signup_smoke.py` |
| A self-registered account | `email_verified` is `false` in its token, so it never becomes `FarolAdmin` (T4) | `signup_smoke.py`; #191's bootstrap tests |
| Token with no terms claims (a seeded account) | Account created with no terms; no warning | `MeServiceTest`, `MeIT` |
| Only one of the two claims; a version that is blank, too long, not a string or with other characters; a time that is a string, a fraction, zero, negative or more than 5 minutes ahead | No terms recorded; one `WARN` naming the claim, without its value | `TokenIdentityTest`, `MeServiceTest` |
| An account with no terms, then a token with terms | Recorded once, with an `INFO` line; `version` unchanged; no event | `MeServiceTest`, `MeIT` |
| An account with terms, then a token with another version or time | Unchanged | `MeServiceTest`, `MeIT` |
| Two first calls at once with the same token | One account, the terms written once | `MeIT` |
| A row with a version and no time, or the reverse; a version of 33 characters | Refused by the database | `MigrationIT` |
| A disabled, pending-deletion or tombstoned account with terms in its token | The answers of #191 D7; nothing recorded | `MeServiceTest` |

## 6. Out of scope

- E-mail verification and password reset by e-mail: no SMTP server (ADR-006, known limitation).
- A CAPTCHA or another limit on scripted sign-ups (T15): reCAPTCHA needs Google and the internet; known limitation (assessment §12).
- Asking users who accepted an earlier version to accept a new one: there is one version.
- Showing the terms record to its owner, or in `GET /me` (D10).
- The help-request consent asked when joining an event (US-12, assessment §8.3).
- Terms in English: the realm offers Portuguese only.

## 7. Handoff and changelog

- *16 December 2026:* spec written; D1 and D2 decided by the owner.
