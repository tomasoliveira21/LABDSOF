"""Smoke test of the sign-up (US-03): run against a stack started with `docker compose up --wait`.

Drives Keycloak's real registration form, as the web app's Criar conta button opens it: the page shows the terms
of version 2026-12-28, with the contact for personal data, and the box; without the box, with a short password or
with an e-mail already used (any case) no account is created and the page says why in Portuguese; with the box,
and a forged `farol_terms_version` field that must be ignored, the user is signed in, the access token carries the
terms version and time, and the first GET /api/v1/me creates the Farol account with the terms, the accented name
unchanged, which psql reads back.
The Keycloak user the smoke creates is deleted at the end through the Admin API.

Standard library only; reuses the helpers of identity_smoke.py and auth_users_smoke.py. Values come from the
Compose env file; the compose project is optional:
    python3 -I infra/tests/signup_smoke.py infra/.env.example [compose-project]
Exit code 0 when every check passes; each failure is printed.
"""

from __future__ import annotations

import html
import json
import os
import re
import secrets
import sys
import urllib.error
import urllib.parse
import urllib.request
import uuid

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import auth_users_smoke as au  # noqa: E402 - path set above (python -I leaves the script's folder out)
import identity_smoke as idp  # noqa: E402

TERMS_VERSION = "2026-12-28"
CONTACT = "1190409@isep.ipp.pt"  # the contact for personal data in the terms (D13)
FORWARDED = "a equipa encaminha o pedido para a organização desse evento"
NOT_ACCEPTED = "Para criar a conta tens de aceitar os termos."
EMAIL_TAKEN = "Já existe uma conta com este e-mail."
FIRST_NAME = "Inês"
LAST_NAME = "Teste"
FULL_NAME = f"{FIRST_NAME} {LAST_NAME}"


def open_registration(base: str, redirect_uri: str, challenge: str):
    """Opens the registration page in a fresh session; returns (session, form action or None, body)."""
    session = idp.Session()
    params = {"client_id": idp.WEB_CLIENT, "response_type": "code", "scope": "openid", "redirect_uri": redirect_uri,
              "state": secrets.token_urlsafe(8), "code_challenge": challenge, "code_challenge_method": "S256"}
    _, _, body = idp.request(session, f"{base}/realms/{idp.REALM}/protocol/openid-connect/registrations?"
                             + urllib.parse.urlencode(params))
    match = re.search(r'<form[^>]*id="kc-register-form"[^>]*action="([^"]+)"', body)
    return session, html.unescape(match.group(1)) if match else None, body


def submit(session: idp.Session, action: str, fields: dict[str, str]) -> tuple[int, str, str]:
    status, headers, body = idp.request(session, action, fields)
    return status, headers.get("Location", ""), body


def users_by_email(base: str, admin: dict[str, str], email: str) -> list[dict]:
    status, _, body = idp.request(urllib.request.build_opener(idp.NoRedirect),
                                  f"{base}/admin/realms/{idp.REALM}/users?exact=true&email="
                                  + urllib.parse.quote(email), headers=admin)
    return json.loads(body) if status == 200 else [{"error": status}]


def form_fields(email: str, password: str, accepted: bool, **extra: str) -> dict[str, str]:
    fields = {"firstName": FIRST_NAME, "lastName": LAST_NAME, "email": email, "password": password,
              "password-confirm": password, **extra}
    if accepted:
        fields["termsAccepted"] = "on"
    return fields


def main(env_path: str, project: str | None = None) -> int:
    env = idp.read_env(env_path)
    host = env.get("PUBLIC_HOST", "localhost")
    base = f"http://{host}:{env.get('KEYCLOAK_PORT', '8180')}"
    redirect_uri = f"http://{host}:{env.get('WEB_PORT', '3000')}/callback"
    gateway = f"http://127.0.0.1:{env.get('GATEWAY_PORT', '8080')}"
    plain = urllib.request.build_opener(idp.NoRedirect)

    status, _, body = idp.request(plain, f"{base}/realms/master/protocol/openid-connect/token",
                                  {"grant_type": "password", "client_id": "admin-cli",
                                   "username": env["KEYCLOAK_ADMIN_USER"], "password": env["KEYCLOAK_ADMIN_PASSWORD"]})
    admin = {"Authorization": "Bearer " + json.loads(body).get("access_token", "")} if status == 200 else {}
    idp.check(bool(admin), "US-03 the Keycloak admin can log in to read and delete the smoke's user")
    if not admin:
        return 1

    created: list[str] = []  # ids of the users this run created, deleted in the finally below
    password = secrets.token_urlsafe(18)
    email = f"signup-{uuid.uuid4()}@farol.test"
    try:
        # The page: the terms text, its version and the box
        verifier, challenge = idp.pkce_pair()
        _, action, page = open_registration(base, redirect_uri, challenge)
        page = html.unescape(page)
        idp.check(action is not None and 'id="kc-registration-terms-text"' in page and TERMS_VERSION in page
                  and 'name="termsAccepted"' in page,
                  f"US-03 the registration page shows the terms, version {TERMS_VERSION} and the box")
        idp.check(CONTACT in page and FORWARDED in page,
                  f"US-03 the terms give {CONTACT} for personal data, forwarded to the event's organisation (D13)")
        idp.check("QR de presença" in page and "uma presença por evento para os teus distintivos" in page
                  and "30 dias após o encerramento do evento" in page,
                  "US-58 the terms explain venue check-ins, badge counting and retention")
        idp.check("Se ativares a opção de ganhar distintivos" in page
                  and "uma chave por evento contabilizado" in page and "a contagem e as chaves" in page,
                  "US-57 the terms cover opt-in, duplicate prevention and account deletion")
        if action is None:
            print("::error::Keycloak did not offer the registration form")
            return 1

        # AC-2: without the box no account is created
        refused = f"signup-{uuid.uuid4()}@farol.test"
        session, action, _ = open_registration(base, redirect_uri, idp.pkce_pair()[1])
        status, location, body = submit(session, action, form_fields(refused, password, accepted=False))
        idp.check(status == 200 and not location and NOT_ACCEPTED in html.unescape(body)
                  and users_by_email(base, admin, refused) == [],
                  "US-03 AC-2 without the box no account is created")

        # The password policy (10 characters) still applies
        short = f"signup-{uuid.uuid4()}@farol.test"
        session, action, _ = open_registration(base, redirect_uri, idp.pkce_pair()[1])
        status, location, _ = submit(session, action, form_fields(short, "x" * 9, accepted=True))
        idp.check(status == 200 and not location and users_by_email(base, admin, short) == [],
                  "US-03 password policy refuses a short password")

        # The password may not be the e-mail (policy notEmail)
        same = f"signup-{uuid.uuid4()}@farol.test"
        session, action, _ = open_registration(base, redirect_uri, idp.pkce_pair()[1])
        status, location, _ = submit(session, action, form_fields(same, same, accepted=True))
        idp.check(status == 200 and not location and users_by_email(base, admin, same) == [],
                  "US-03 password policy refuses a password equal to the e-mail")

        # AC-3: an e-mail already used creates no account, whatever its case
        for used in (au.RITA, au.RITA.upper()):
            session, action, _ = open_registration(base, redirect_uri, idp.pkce_pair()[1])
            status, location, body = submit(session, action, form_fields(used, password, accepted=True))
            found = users_by_email(base, admin, used)
            idp.check(not location and EMAIL_TAKEN in html.unescape(body) and len(found) == 1
                      and found[0].get("id") == au.RITA_ID,
                      f"US-03 AC-3 an e-mail already used creates no account ({used})")

        # AC-1: sign-up with the terms signs the user in; a forged terms field must not reach the token
        verifier, challenge = idp.pkce_pair()
        session, action, _ = open_registration(base, redirect_uri, challenge)
        status, location, _ = submit(session, action, form_fields(email, password, accepted=True,
                                                                  farol_terms_version="forged"))
        code = urllib.parse.parse_qs(urllib.parse.urlparse(location).query).get("code", [""])[0]
        idp.check(status == 302 and location.startswith(redirect_uri) and bool(code),
                  "US-03 AC-1 sign-up with the terms sends the user back to the web app with a code")
        token = None
        token_status, _, body = idp.request(plain, f"{base}/realms/{idp.REALM}/protocol/openid-connect/token",
                                            {"grant_type": "authorization_code", "client_id": idp.WEB_CLIENT,
                                             "code": code, "redirect_uri": redirect_uri, "code_verifier": verifier})
        if token_status == 200:
            token = json.loads(body).get("access_token")
        for user in users_by_email(base, admin, email):
            created.append(user.get("id", ""))
        access = idp.claims(token) if token else {}
        accepted_at = access.get("farol_terms_accepted_at")
        idp.check(access.get("email") == email and access.get("email_verified") is False
                  and access.get("name") == FULL_NAME and access.get("farol_terms_version") == TERMS_VERSION
                  and isinstance(accepted_at, int) and not isinstance(accepted_at, bool)
                  and isinstance(access.get("iat"), int) and access["iat"] - 120 <= accepted_at <= access["iat"],
                  "US-03 AC-1 sign-up with the terms signs the user in: the token has the e-mail, the name, "
                  "the terms version (the forged field is ignored) and time")

        # AC-1: Auth & Users creates the account at the first GET /api/v1/me, with the terms
        status, _, body = au.call(gateway, "/api/v1/me", token) if token else (0, {}, "{}")
        me = json.loads(body) if status == 200 else {}
        idp.check(status == 200 and me.get("email") == email and me.get("displayName") == FULL_NAME
                  and me.get("globalRoles") == [],
                  "US-03 AC-1 the first GET /api/v1/me creates the Farol account with the terms")
        sub = access.get("sub", "")
        uuid.UUID(sub)  # only a UUID reaches the SQL below
        ok, out = au.psql(env_path, env, project,
                          "SELECT terms_version, extract(epoch FROM terms_accepted_at)::bigint, display_name "
                          f"FROM user_account WHERE user_id = '{sub}'")
        idp.check(ok and out == f"{TERMS_VERSION}|{accepted_at}|{FULL_NAME}",
                  "US-03 AC-1 the account row has the terms version, the token's time and the accented name")
    finally:
        for user_id in created:
            req = urllib.request.Request(f"{base}/admin/realms/{idp.REALM}/users/{user_id}", method="DELETE",
                                         headers=admin)
            try:
                with plain.open(req, timeout=15) as response:
                    status = response.status
            except urllib.error.HTTPError as error:
                status = error.code
            idp.check(status == 204, "US-03 the smoke's user is deleted from Keycloak")
        if not created:
            idp.check(False, "US-03 the smoke's user is deleted from Keycloak (no user was created)")

    print(f"\n{len(idp.failures)} failure(s)" if idp.failures else "\nAll sign-up checks passed")
    return 1 if idp.failures else 0


if __name__ == "__main__":
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    sys.exit(main(sys.argv[1] if len(sys.argv) > 1 else "infra/.env.example",
                  sys.argv[2] if len(sys.argv) > 2 else None))
