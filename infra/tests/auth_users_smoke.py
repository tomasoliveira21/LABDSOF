"""Smoke test of Auth & Users in the running stack (#191): run after `docker compose up --wait`.

Checks, through the API gateway, that Auth & Users validates real Keycloak tokens (ADR-006) and keeps accounts in
its own database: no token and a tampered token get 401 Problem Details; Rita's real token creates her account at
the first GET /api/v1/me and the second call returns the same one; the bootstrap account (#179) is FarolAdmin; an
no operation answers 501 any more, because US-06 was the last one; the member list and the two team-assignment
operations of US-18 answer 401
without a token and 404 to a caller who is not a member of the event, and the join of US-12 answers 404 because no
event has a published copy before US-06, so the smoke still writes nothing; the X-Correlation-Id comes back. Then it reads the outbox in the `auth_users`
database: the rows of those first calls must have `published_at`, which is set after the broker's confirm. The
queue is not counted, because Events (#192) will consume it.

Standard library only; reuses the PKCE login of identity_smoke.py and `docker compose exec` for psql. Values come
from the Compose env file; the compose project is optional:
    python3 -I infra/tests/auth_users_smoke.py infra/.env.example [compose-project]
Exit code 0 when every check passes; each failure is printed.
"""

from __future__ import annotations

import json
import os
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import identity_smoke as idp  # noqa: E402 - path set above (python -I leaves the script's folder out)

COMPOSE_FILE = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "compose.yaml")
PUBLISH_DEADLINE = 30  # seconds; the outbox backs off 2 s, 4 s, 8 s... so a slow first publish still fits
RITA = "rita@farol.test"
RITA_ID = idp.SEEDED_USERS[RITA][1]
RITA_NAME = "Rita Participante"
DANIEL_NAME = "Daniel Admin"
EVENT_TYPES = {"UserProfileChanged", "GlobalRoleChanged"}


def token_for(env: dict[str, str], email: str) -> str | None:
    host = env.get("PUBLIC_HOST", "localhost")
    base = f"http://{host}:{env.get('KEYCLOAK_PORT', '8180')}"
    redirect_uri = f"http://{host}:{env.get('WEB_PORT', '3000')}/callback"
    token_url = f"{base}/realms/{idp.REALM}/protocol/openid-connect/token"
    verifier, challenge = idp.pkce_pair()
    _, location = idp.log_in(base, redirect_uri, email, env["FAROL_DEMO_PASSWORD"], challenge)
    code = urllib.parse.parse_qs(urllib.parse.urlparse(location or "").query).get("code", [""])[0]
    status, _, body = idp.request(urllib.request.build_opener(idp.NoRedirect), token_url,
                                  {"grant_type": "authorization_code", "client_id": idp.WEB_CLIENT, "code": code,
                                   "redirect_uri": redirect_uri, "code_verifier": verifier})
    return json.loads(body).get("access_token") if status == 200 else None


def call(gateway: str, path: str, token: str | None = None,
         correlation_id: str | None = None) -> tuple[int, dict[str, str], str]:
    # No Accept header on purpose: with `Accept: application/json` Spring writes a Problem Details as application/json.
    headers = {}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    if correlation_id:
        headers["X-Correlation-Id"] = correlation_id
    status, response_headers, body = idp.request(urllib.request.build_opener(idp.NoRedirect), gateway + path,
                                                 None, headers)
    return status, {name.lower(): value for name, value in response_headers.items()}, body


def send(gateway: str, method: str, path: str, token: str | None = None,
         body: str | None = None) -> tuple[int, dict[str, str], str]:
    """A PUT, DELETE or POST with a body, which `call` cannot send: US-18 uses two, US-06 the third."""
    data = None if body is None else body.encode("utf-8")
    request = urllib.request.Request(gateway + path, data=data, method=method)
    if token:
        request.add_header("Authorization", f"Bearer {token}")
    if body is not None:
        request.add_header("Content-Type", "application/json")
    try:
        with urllib.request.urlopen(request, timeout=30) as response:  # noqa: S310 - fixed http://127.0.0.1 gateway
            headers, body = response.headers, response.read().decode("utf-8", "replace")
            status = response.status
    except urllib.error.HTTPError as error:
        headers, body, status = error.headers, error.read().decode("utf-8", "replace"), error.code
    return status, {name.lower(): value for name, value in headers.items()}, body


def is_problem(status: int, headers: dict[str, str], body: str, expected: int) -> bool:
    if status != expected or not headers.get("content-type", "").startswith("application/problem+json"):
        return False
    try:
        return json.loads(body).get("status") == expected
    except (ValueError, AttributeError):
        return False


def tampered(token: str) -> str:
    return token[:-4] + ("AAAA" if not token.endswith("AAAA") else "BBBB")


def psql(env_path: str, env: dict[str, str], project: str | None, sql: str) -> tuple[bool, str]:
    """Runs one statement in the auth_users database as its own user, over TCP like the isolation check of CI."""
    argv = ["docker", "compose", *(["-p", project] if project else []), "-f", COMPOSE_FILE, "--env-file", env_path,
            "exec", "-T", "-e", f"PGPASSWORD={env['AUTH_USERS_DB_PASSWORD']}", "postgres", "psql", "-h", "postgres",
            "-U", "auth_users", "-d", "auth_users", "-v", "ON_ERROR_STOP=1", "-tAc", sql]
    try:
        run = subprocess.run(argv, capture_output=True, text=True, encoding="utf-8", timeout=60, check=False)
    except (OSError, subprocess.SubprocessError) as error:
        return False, str(error)[-300:]
    ok = run.returncode == 0
    return ok, run.stdout.strip() if ok else run.stderr.strip()[-300:]


def outbox_row(env_path: str, env: dict[str, str], project: str | None, user_id: str,
               event_type: str) -> tuple[int, int, str]:
    """(rows, published rows, last error) of one user's event type; (-1, -1, error) when psql fails."""
    uuid.UUID(user_id)  # only constants reach the SQL below
    assert event_type in EVENT_TYPES, event_type
    ok, out = psql(env_path, env, project,
                   "SELECT count(*), count(published_at), regexp_replace(coalesce(max(last_error), ''), '\\s+', ' ', 'g') "
                   f"FROM outbox WHERE type = '{event_type}' AND body->'payload'->>'userId' = '{user_id}'")
    if not ok:
        return -1, -1, out
    parts = out.split("|", 2)
    try:
        return int(parts[0]), int(parts[1]), parts[2] if len(parts) > 2 else ""
    except (ValueError, IndexError):
        return -1, -1, out


def wait_published(env_path: str, env: dict[str, str], project: str | None, user_id: str, event_type: str,
                   expected: tuple[int, int] = (1, 1)) -> tuple[int, int, str]:
    deadline = time.monotonic() + PUBLISH_DEADLINE
    row = outbox_row(env_path, env, project, user_id, event_type)
    while row[:2] != expected and time.monotonic() < deadline:
        time.sleep(0.5)
        row = outbox_row(env_path, env, project, user_id, event_type)
    return row


def main(env_path: str, project: str | None = None) -> int:
    env = idp.read_env(env_path)
    gateway = f"http://127.0.0.1:{env.get('GATEWAY_PORT', '8080')}"
    bootstrap = env["FAROL_BOOTSTRAP_FAROL_ADMIN_EMAIL"].strip().lower()

    rita = token_for(env, RITA)
    idp.check(bool(rita), "Keycloak gives Rita an access token")
    daniel = token_for(env, bootstrap)
    idp.check(bool(daniel), "Keycloak gives the bootstrap FarolAdmin an access token")
    if not rita or not daniel:
        for failure in idp.failures:
            print(f"::error::{failure}")
        return 1

    status, headers, body = call(gateway, "/api/v1/me")
    idp.check(is_problem(status, headers, body, 401) and headers.get("www-authenticate", "").startswith("Bearer"),
              "GET /api/v1/me without a token gets 401 Problem Details with WWW-Authenticate: Bearer"
              + ("" if status == 401 else f" (got {status})"))
    status, headers, body = call(gateway, "/api/v1/me", tampered(rita))
    idp.check(is_problem(status, headers, body, 401),
              "GET /api/v1/me with a tampered token gets 401 Problem Details"
              + ("" if status == 401 else f" (got {status})"))

    correlation = f"smoke-{uuid.uuid4()}"
    status, headers, body = call(gateway, "/api/v1/me", rita, correlation)
    first = json.loads(body) if status == 200 else {}
    idp.check(status == 200 and headers.get("content-type", "").startswith("application/json")
              and first == {"userId": RITA_ID, "email": RITA, "displayName": RITA_NAME, "globalRoles": []},
              "the first GET /api/v1/me with Rita's Keycloak token gets her account "
              "(fixed id, e-mail, name, no global role)" + ("" if status == 200 else f" (got {status})"))
    idp.check(headers.get("x-correlation-id") == correlation,
              "the X-Correlation-Id sent through the gateway comes back")

    status, _, body = call(gateway, "/api/v1/me", rita)
    idp.check(status == 200 and bool(first) and json.loads(body) == first,
              "a second GET /api/v1/me returns the same account")

    status, _, body = call(gateway, "/api/v1/me", daniel)
    admin = json.loads(body) if status == 200 else {}
    idp.check(status == 200 and admin.get("userId") == idp.BOOTSTRAP_ID
              and str(admin.get("email", "")).lower() == bootstrap and admin.get("displayName") == DANIEL_NAME
              and admin.get("globalRoles") == ["FarolAdmin"],
              "the bootstrap FarolAdmin (e-mail verified) gets FarolAdmin in globalRoles"
              + ("" if status == 200 else f" (got {status})"))

    status, _, body = call(gateway, "/api/v1/me/memberships", rita)
    idp.check(status == 200 and body.strip() == "[]", "The seeded user starts with no event memberships")

    # US-18 (#67): the three member operations are served, and nobody is a member of an event before US-06/US-12,
    # so each one answers the 404 of D2 — which is also what keeps this smoke from writing anything
    members = f"/api/v1/events/{uuid.uuid4()}/members"
    status, headers, body = call(gateway, members)
    idp.check(is_problem(status, headers, body, 401) and headers.get("www-authenticate", "").startswith("Bearer"),
              "GET /api/v1/events/{id}/members without a token gets 401 Problem Details with "
              "WWW-Authenticate: Bearer" + ("" if status == 401 else f" (got {status})"))
    status, headers, body = call(gateway, members, rita)
    idp.check(is_problem(status, headers, body, 404),
              "GET /api/v1/events/{id}/members of an event Rita is not a member of gets 404 Problem Details "
              "(US-18)" + ("" if status == 404 else f" (got {status})"))
    # US-12 (#63): the join needs a published event in the local copy, and no event is published before US-06
    join = f"{members}/me"
    status, headers, body = send(gateway, "POST", join)
    idp.check(is_problem(status, headers, body, 401),
              "POST /api/v1/events/{id}/members/me without a token gets 401 Problem Details"
              + ("" if status == 401 else f" (got {status})"))
    status, headers, body = send(gateway, "POST", join, rita)
    idp.check(is_problem(status, headers, body, 404),
              "POST /api/v1/events/{id}/members/me for an event with no published copy gets 404 Problem Details "
              "(US-12)" + ("" if status == 404 else f" (got {status})"))

    assignment = f"{members}/{uuid.uuid4()}/teams/{uuid.uuid4()}"
    for method in ("PUT", "DELETE"):
        status, headers, body = send(gateway, method, assignment)
        idp.check(is_problem(status, headers, body, 401),
                  f"{method} a team assignment without a token gets 401 Problem Details"
                  + ("" if status == 401 else f" (got {status})"))
        status, headers, body = send(gateway, method, assignment, rita)
        idp.check(is_problem(status, headers, body, 404),
                  f"{method} a team assignment of an event Rita is not a member of gets the same 404 (US-18)"
                  + ("" if status == 404 else f" (got {status})"))

    # US-06 (#61): the two platform operations. Rita is no FarolAdmin, so both refuse her — which is also what
    # keeps the smoke writing nothing: the only FarolAdmin is the bootstrap account, and it is not driven here.
    lookup = "/api/v1/accounts?email=ana%40farol.test"
    status, headers, body = call(gateway, lookup)
    idp.check(is_problem(status, headers, body, 401),
              "GET /api/v1/accounts without a token gets 401 Problem Details"
              + ("" if status == 401 else f" (got {status})"))
    status, headers, body = call(gateway, lookup, rita)
    idp.check(is_problem(status, headers, body, 403),
              "GET /api/v1/accounts for a caller who is not the FarolAdmin gets 403 (US-06)"
              + ("" if status == 403 else f" (got {status})"))
    idp.check("ana@farol.test" not in body and "ana%40farol.test" not in body,
              "the refused account lookup never echoes the e-mail it was asked about (US-06 D7, M-10)")

    name_admin = f'{{"userId":"{uuid.uuid4()}","role":"EventAdmin"}}'
    status, headers, body = send(gateway, "POST", members, None, name_admin)
    idp.check(is_problem(status, headers, body, 401),
              "POST /api/v1/events/{id}/members without a token gets 401 Problem Details"
              + ("" if status == 401 else f" (got {status})"))
    status, headers, body = send(gateway, "POST", members, rita, name_admin)
    idp.check(is_problem(status, headers, body, 403),
              "POST /api/v1/events/{id}/members for a caller who is not the FarolAdmin gets 403 (US-06)"
              + ("" if status == 403 else f" (got {status})"))

    ok, out = psql(env_path, env, project,
                   "SELECT count(*) FROM flyway_schema_history WHERE version = '1' AND success")
    idp.check(ok and out == "1", "the auth_users schema comes from Flyway (V1 applied)"
              + ("" if ok and out == "1" else f" (got {out})"))

    ok, out = psql(env_path, env, project, "SELECT count(*) FROM event_membership_change")
    idp.check(ok and out.isdigit(), "the record of who named an EventAdmin exists (Flyway V6, US-08)"
              + ("" if ok and out.isdigit() else f" (got {out})"))

    row = wait_published(env_path, env, project, RITA_ID, "UserProfileChanged")
    idp.check(row[:2] == (1, 1), "Rita's UserProfileChanged is published once (published_at set within 30 s)"
              + ("" if row[:2] == (1, 1) else f" (rows, published = {row[:2]}; last_error: {row[2]})"))
    row = outbox_row(env_path, env, project, RITA_ID, "GlobalRoleChanged")
    idp.check(row[:2] == (0, 0), "Rita has no GlobalRoleChanged"
              + ("" if row[:2] == (0, 0) else f" (got {row[:2]})"))
    for event_type in ("UserProfileChanged", "GlobalRoleChanged"):
        row = wait_published(env_path, env, project, idp.BOOTSTRAP_ID, event_type)
        idp.check(row[:2] == (1, 1), f"the bootstrap FarolAdmin's {event_type} is published once"
                  + ("" if row[:2] == (1, 1) else f" (rows, published = {row[:2]}; last_error: {row[2]})"))

    for failure in idp.failures:
        print(f"::error::{failure}")
    return 1 if idp.failures else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1] if len(sys.argv) > 1 else "infra/.env.example",
                  sys.argv[2] if len(sys.argv) > 2 else None))
