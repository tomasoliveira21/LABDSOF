"""Smoke test of the name and password pages (US-04): run against a stack started with `docker compose up --wait`.

Drives Keycloak's own profile and password pages as the web app's Editar perfil and Alterar palavra-passe buttons open
them (application-initiated actions, `kc_action`), in the session of a user it signs up first: the profile page asks
only for the first and last name, refuses a blank last name and saves an accented name, which the next token carries
with the terms claims; GET /api/v1/me then answers it and Auth & Users publishes version 2, which the old token does not
undo; a cancelled page changes nothing. The password page has the Farol wording and an unticked box, refuses a short,
e-mail-equal or mismatched password and saves a new one, after which only the new one logs in; with the box unticked
another session still refreshes its token, with the box ticked it cannot. A crafted update-email action changes nothing.
The Keycloak user the smoke creates is deleted at the end through the Admin API.

Standard library only; reuses the helpers of identity_smoke.py, signup_smoke.py and auth_users_smoke.py. Values come
from the Compose env file; the compose project is optional:
    python3 -I infra/tests/account_smoke.py infra/.env.example [compose-project]
Exit code 0 when every check passes; each failure is printed.
"""

from __future__ import annotations

import html
import json
import os
import re
import secrets
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import auth_users_smoke as au  # noqa: E402 - path set above (python -I leaves the script's folder out)
import identity_smoke as idp  # noqa: E402
import signup_smoke as su  # noqa: E402

NEW_FIRST_NAME = "Conceição"
NEW_LAST_NAME = "Gonçalves"
NEW_NAME = f"{NEW_FIRST_NAME} {NEW_LAST_NAME}"
PROFILE_FORM = "kc-update-profile-form"
PASSWORD_FORM = "kc-passwd-update-form"
# The Farol theme's words (D11)
PROFILE_TITLE = "Editar perfil"
PASSWORD_TITLE = "Alterar palavra-passe"
LOGOUT_OTHERS = "Terminar sessão nos outros dispositivos"
MISMATCH = "As palavras-passe não coincidem."
# Keycloak's own Portuguese messages, which the theme keeps
REQUIRED = "Especifique este campo."
TOO_SHORT = "Palavra-passe inválida: deve ter pelo menos 10 caracteres."
EQUALS_EMAIL = "Palavra-passe inválida: não pode ser igual ao endereço de e-mail."


def open_action(base: str, session: idp.Session, redirect_uri: str, action: str):
    """Opens a Keycloak page as the web app's buttons do: `kc_action` with the PKCE parameters of open_registration,
    in a session that is signed in. Keycloak redirects to the page, which is followed here, or straight back to the
    web app. Returns (verifier, status, location, page)."""
    verifier, challenge = idp.pkce_pair()
    params = {"client_id": idp.WEB_CLIENT, "response_type": "code", "scope": "openid", "redirect_uri": redirect_uri,
              "state": secrets.token_urlsafe(8), "code_challenge": challenge, "code_challenge_method": "S256",
              "kc_action": action}
    status, headers, body = idp.request(session, f"{base}/realms/{idp.REALM}/protocol/openid-connect/auth?"
                                        + urllib.parse.urlencode(params))
    location = headers.get("Location", "")
    while status in (302, 303) and location.startswith(f"{base}/"):
        status, headers, body = idp.request(session, location)
        location = headers.get("Location", "")
    return verifier, status, location, html.unescape(body)


def post(session: idp.Session, page: str, form_id: str, fields: dict[str, str]) -> tuple[int, str, str]:
    """Submits the page's form as a browser would; returns (status, location, page) of Keycloak's answer."""
    match = re.search(rf'<form[^>]*id="{form_id}"[^>]*action="([^"]+)"', page)
    if not match:
        return 0, "", ""
    status, location, body = su.submit(session, match.group(1), fields)
    return status, location, html.unescape(body)


def heading(page: str) -> str:
    match = re.search(r'<h1[^>]*id="kc-page-title"[^>]*>(.*?)</h1>', page, re.S)
    return " ".join(re.sub(r"<!--.*?-->", "", match.group(1), flags=re.S).split()) if match else ""


def returned(location: str, redirect_uri: str) -> dict[str, str]:
    """The query of a redirect back to the web app; empty when Keycloak did not send the user back."""
    if not location.startswith(redirect_uri):
        return {}
    return {name: values[0] for name, values in urllib.parse.parse_qs(urllib.parse.urlparse(location).query).items()}


def exchange(base: str, redirect_uri: str, code: str, verifier: str) -> dict:
    status, _, body = idp.request(urllib.request.build_opener(idp.NoRedirect),
                                  f"{base}/realms/{idp.REALM}/protocol/openid-connect/token",
                                  {"grant_type": "authorization_code", "client_id": idp.WEB_CLIENT, "code": code,
                                   "redirect_uri": redirect_uri, "code_verifier": verifier})
    return json.loads(body) if status == 200 else {}


def sign_in(base: str, redirect_uri: str, email: str, password: str) -> dict:
    """Logs in through the login form in a fresh session; returns its tokens, or {}."""
    verifier, challenge = idp.pkce_pair()
    _, location = idp.log_in(base, redirect_uri, email, password, challenge)
    code = returned(location or "", redirect_uri).get("code")
    return exchange(base, redirect_uri, code, verifier) if code else {}


def refresh(base: str, refresh_token: str) -> tuple[int, str]:
    """(status, the rotated refresh token) of a refresh-token grant."""
    status, _, body = idp.request(urllib.request.build_opener(idp.NoRedirect),
                                  f"{base}/realms/{idp.REALM}/protocol/openid-connect/token",
                                  {"grant_type": "refresh_token", "client_id": idp.WEB_CLIENT,
                                   "refresh_token": refresh_token})
    return status, json.loads(body).get("refresh_token", "") if status == 200 else ""


def admin_headers(base: str, env: dict[str, str]) -> dict[str, str]:
    """A new token of Keycloak's admin at each use: admin-cli's tokens live 60 s, and the smoke takes longer where
    each request to `localhost` first tries IPv6 for 2 s (Windows), since Keycloak is published on 127.0.0.1 only."""
    status, _, body = idp.request(urllib.request.build_opener(idp.NoRedirect),
                                  f"{base}/realms/master/protocol/openid-connect/token",
                                  {"grant_type": "password", "client_id": "admin-cli",
                                   "username": env["KEYCLOAK_ADMIN_USER"], "password": env["KEYCLOAK_ADMIN_PASSWORD"]})
    return {"Authorization": "Bearer " + json.loads(body).get("access_token", "")} if status == 200 else {}


def keycloak_user(base: str, env: dict[str, str], email: str) -> dict:
    found = su.users_by_email(base, admin_headers(base, env), email)
    return found[0] if len(found) == 1 else {}


def versions(env_path: str, env: dict[str, str], project: str | None, user_id: str) -> str:
    """The versions of the user's UserProfileChanged rows in the outbox, in order, as `1,2`."""
    uuid.UUID(user_id)  # only a UUID reaches the SQL below
    ok, out = au.psql(env_path, env, project,
                      "SELECT string_agg(body->'payload'->>'version', ',' ORDER BY id) FROM outbox "
                      f"WHERE type = 'UserProfileChanged' AND body->'payload'->>'userId' = '{user_id}'")
    return out if ok else ""


def main(env_path: str, project: str | None = None) -> int:
    env = idp.read_env(env_path)
    host = env.get("PUBLIC_HOST", "localhost")
    base = f"http://{host}:{env.get('KEYCLOAK_PORT', '8180')}"
    redirect_uri = f"http://{host}:{env.get('WEB_PORT', '3000')}/callback"
    gateway = f"http://127.0.0.1:{env.get('GATEWAY_PORT', '8080')}"
    plain = urllib.request.build_opener(idp.NoRedirect)

    admin = admin_headers(base, env)
    idp.check(bool(admin), "US-04 the Keycloak admin can log in to read and delete the smoke's user")
    if not admin:
        return 1

    created: list[str] = []  # ids of the users this run created, deleted in the finally below
    email = f"account-{uuid.uuid4()}@farol.test"
    p1, p2, p3 = (secrets.token_urlsafe(18) for _ in range(3))
    try:
        # 1. Sign up with P1 (as Inês Teste); T1's GET /api/v1/me creates the Farol account, version 1
        verifier, challenge = idp.pkce_pair()
        session, action, _ = su.open_registration(base, redirect_uri, challenge)
        status, location, _ = su.submit(session, action, su.form_fields(email, p1, accepted=True)) \
            if action else (0, "", "")
        created = [user["id"] for user in su.users_by_email(base, admin, email) if user.get("id")]
        code = returned(location, redirect_uri).get("code")
        t1 = exchange(base, redirect_uri, code, verifier).get("access_token") if code else None
        status, _, _ = au.call(gateway, "/api/v1/me", t1) if t1 else (0, {}, "")
        if status != 200:
            print("::error::the smoke's user could not sign up and reach GET /api/v1/me")
            return 1
        first = idp.claims(t1)
        user_id = first.get("sub", "")
        # iat counts whole seconds and Auth & Users follows only a later token (D4): a name saved within the
        # sign-up's second would not be followed, so wait for the next one (spec §5, same-second row)
        time.sleep(max(0.0, first.get("iat", 0) + 1 - time.time()))

        # 2. The profile page (D3: Keycloak hides the e-mail and the username)
        verifier, _, _, page = open_action(base, session, redirect_uri, "UPDATE_PROFILE")
        idp.check(heading(page) == PROFILE_TITLE and 'name="firstName"' in page and 'name="lastName"' in page
                  and 'name="email"' not in page and 'name="username"' not in page,
                  "US-04 D3 the profile page asks only for the first and last name")

        # 3. A blank last name: the page comes back with Keycloak's required-field message under the field
        status, location, page = post(session, page, PROFILE_FORM, {"firstName": su.FIRST_NAME, "lastName": ""})
        idp.check(status == 200 and not location and re.search(
                      rf'id="input-error-lastName".*?{re.escape(REQUIRED)}', page, re.S) is not None
                  and keycloak_user(base, env, email).get("lastName") == su.LAST_NAME,
                  "US-04 a blank last name is refused and changes nothing")

        # 4. AC-1: the accented name is saved and the returning token T2 carries it
        status, location, _ = post(session, page, PROFILE_FORM, {"firstName": NEW_FIRST_NAME,
                                                                  "lastName": NEW_LAST_NAME})
        back = returned(location, redirect_uri)
        t2 = exchange(base, redirect_uri, back["code"], verifier).get("access_token") if back.get("code") else None
        second = idp.claims(t2) if t2 else {}
        idp.check(back.get("kc_action_status") == "success" and second.get("name") == NEW_NAME,
                  "US-04 AC-1 the profile page saves the new name")

        # 5. UpdateProfile writes only the page's attributes (spec §5): the terms attributes stay
        idp.check(second.get("farol_terms_version") == su.TERMS_VERSION
                  and isinstance(second.get("farol_terms_accepted_at"), int)
                  and second.get("farol_terms_accepted_at") == first.get("farol_terms_accepted_at"),
                  "US-04 the terms claims survive a profile save")

        # 6. AC-1: Auth & Users follows the name in T2 and publishes UserProfileChanged version 2
        status, _, body = au.call(gateway, "/api/v1/me", t2) if t2 else (0, {}, "")
        me = json.loads(body) if status == 200 else {}
        idp.check(me.get("displayName") == NEW_NAME and versions(env_path, env, project, user_id) == "1,2",
                  "US-04 AC-1 GET /me answers the new name and Auth & Users publishes version 2")

        # 7. D4: T1 still carries the old name and was issued before the stored one
        status, _, body = au.call(gateway, "/api/v1/me", t1)
        me = json.loads(body) if status == 200 else {}
        idp.check(me.get("displayName") == NEW_NAME and versions(env_path, env, project, user_id) == "1,2",
                  "US-04 D4 the old token does not put the old name back")

        # 8. Cancel, with another name in the fields, as the browser sends them
        _, _, _, page = open_action(base, session, redirect_uri, "UPDATE_PROFILE")
        status, location, _ = post(session, page, PROFILE_FORM, {"firstName": "Outro", "lastName": "Nome",
                                                                  "cancel-aia": "true"})
        user = keycloak_user(base, env, email)
        idp.check(returned(location, redirect_uri).get("kc_action_status") == "cancelled"
                  and (user.get("firstName"), user.get("lastName")) == (NEW_FIRST_NAME, NEW_LAST_NAME),
                  "US-04 a cancelled profile page changes nothing")

        # 9. Another device: a second, fresh session with P1
        r2 = sign_in(base, redirect_uri, email, p1).get("refresh_token", "")

        # 10. The password page (D9: the box starts unticked)
        _, _, _, page = open_action(base, session, redirect_uri, "UPDATE_PASSWORD")
        box = re.search(r'<input[^>]*name="logout-sessions"[^>]*>', page)
        idp.check(heading(page) == PASSWORD_TITLE and LOGOUT_OTHERS in page
                  and box is not None and "checked" not in box.group(0),
                  "US-04 the password page has the Farol wording and the unticked box")

        # 11. The realm's policy (length(10) and notEmail) and the confirmation; P1 still works
        refused = []
        for new, confirm, message in (("x" * 9, "x" * 9, TOO_SHORT), (email, email, EQUALS_EMAIL),
                                      (secrets.token_urlsafe(18), secrets.token_urlsafe(18), MISMATCH)):
            status, location, page = post(session, page, PASSWORD_FORM, {"password-new": new,
                                                                          "password-confirm": confirm})
            refused.append(status == 200 and not location and message in page)
        status, location = idp.log_in(base, redirect_uri, email, p1, idp.pkce_pair()[1])
        idp.check(all(refused) and status == 302 and bool(returned(location or "", redirect_uri).get("code")),
                  "US-04 a short, e-mail-equal or mismatched password is refused")

        # 12. AC-2: P2, with the box unticked; then P1 gets no code and P2 does
        status, location, _ = post(session, page, PASSWORD_FORM, {"password-new": p2, "password-confirm": p2})
        saved = returned(location, redirect_uri).get("kc_action_status") == "success"
        old_status, old_location = idp.log_in(base, redirect_uri, email, p1, idp.pkce_pair()[1])
        new_status, new_location = idp.log_in(base, redirect_uri, email, p2, idp.pkce_pair()[1])
        idp.check(saved and old_status == 200 and not old_location and new_status == 302
                  and bool(returned(new_location or "", redirect_uri).get("code")),
                  "US-04 AC-2 only the new password works")

        # 13. D9: the second session outlives a change with the box unticked
        status, _ = refresh(base, r2) if r2 else (0, "")
        idp.check(status == 200, "US-04 D9 an unticked box keeps the other session")

        # 14. D9: a third session, alive before the change (its first refresh), ends when the box is ticked
        r3 = sign_in(base, redirect_uri, email, p2).get("refresh_token", "")
        alive, r3 = refresh(base, r3) if r3 else (0, "")
        _, _, _, page = open_action(base, session, redirect_uri, "UPDATE_PASSWORD")
        status, location, _ = post(session, page, PASSWORD_FORM, {"password-new": p3, "password-confirm": p3,
                                                                   "logout-sessions": "on"})
        saved = returned(location, redirect_uri).get("kc_action_status") == "success"
        ended, _ = refresh(base, r3) if r3 else (0, "")
        idp.check(alive == 200 and saved and ended == 400, "US-04 D9 a ticked box ends the other sessions")

        # 15. D3: UPDATE_EMAIL is disabled. Keycloak 26.8.2 shows no page for it (empty body): /auth answers 302
        # straight back to the web app's redirect URI with kc_action_status=error, a code, state, session_state and
        # iss, and no kc_action; the session stays signed in (seen on 18 December 2026)
        _, status, location, page = open_action(base, session, redirect_uri, "UPDATE_EMAIL")
        idp.check(status == 302 and returned(location, redirect_uri).get("kc_action_status") == "error"
                  and 'id="kc-update-email-form"' not in page
                  and keycloak_user(base, env, email).get("email") == email,
                  "US-04 D3 a crafted update-email action changes nothing")
    finally:
        admin = admin_headers(base, env)
        for created_id in created:
            req = urllib.request.Request(f"{base}/admin/realms/{idp.REALM}/users/{created_id}", method="DELETE",
                                         headers=admin)
            try:
                with plain.open(req, timeout=15) as response:
                    status = response.status
            except urllib.error.HTTPError as error:
                status = error.code
            idp.check(status == 204, "US-04 the smoke's user is deleted from Keycloak")
        if not created:
            idp.check(False, "US-04 the smoke's user is deleted from Keycloak (no user was created)")

    print(f"\n{len(idp.failures)} failure(s)" if idp.failures else "\nAll account checks passed")
    return 1 if idp.failures else 0


if __name__ == "__main__":
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    sys.exit(main(sys.argv[1] if len(sys.argv) > 1 else "infra/.env.example",
                  sys.argv[2] if len(sys.argv) > 2 else None))
