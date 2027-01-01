"""Smoke test of Reports in the running stack (#194): run after `docker compose up --wait`.

Checks, through the API gateway only, that Reports validates real Keycloak tokens (ADR-006) and reaches its
database: no token and a tampered token get 401; a valid token of a seeded user who is not a member of the
event gets 404 (the token passed, the membership check ran against Reports' own database).

Standard library only; reuses the PKCE login of identity_smoke.py. Values come from the Compose env file:
    python3 -I infra/tests/reports_smoke.py infra/.env.example
Exit code 0 when every check passes; each failure is printed.
"""

from __future__ import annotations

import json
import os
import sys
import urllib.parse
import urllib.request
import uuid

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import identity_smoke as idp  # noqa: E402 - path set above (python -I leaves the script's folder out)


def call(gateway: str, path: str, token: str | None, body: dict | None = None, method: str | None = None) -> int:
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(gateway + path, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=15) as response:
            return response.status
    except urllib.error.HTTPError as error:
        return error.code


def main(env_path: str) -> int:
    env = idp.read_env(env_path)
    host = env.get("PUBLIC_HOST", "localhost")
    base = f"http://{host}:{env.get('KEYCLOAK_PORT', '8180')}"
    redirect_uri = f"http://{host}:{env.get('WEB_PORT', '3000')}/callback"
    gateway = f"http://127.0.0.1:{env.get('GATEWAY_PORT', '8080')}"
    token_url = f"{base}/realms/{idp.REALM}/protocol/openid-connect/token"

    verifier, challenge = idp.pkce_pair()
    _, location = idp.log_in(base, redirect_uri, "rita@farol.test", env["FAROL_DEMO_PASSWORD"], challenge)
    code = urllib.parse.parse_qs(urllib.parse.urlparse(location or "").query).get("code", [""])[0]
    status, _, body = idp.request(urllib.request.build_opener(idp.NoRedirect), token_url,
                                  {"grant_type": "authorization_code", "client_id": idp.WEB_CLIENT, "code": code,
                                   "redirect_uri": redirect_uri, "code_verifier": verifier})
    token = json.loads(body).get("access_token") if status == 200 else None
    idp.check(bool(token), "a seeded user gets an access token from Keycloak")
    if not token:
        return 1

    path = f"/api/v1/events/{uuid.uuid4()}/help-requests"
    submit = {"clientRequestId": str(uuid.uuid4()), "location": {"mapVersion": 1, "x": 0.5, "y": 0.5},
              "description": "Synthetic smoke test"}
    idp.check(call(gateway, path, None, submit) == 401, "Reports refuses a request without a token (401)")
    tampered = token[:-4] + ("AAAA" if not token.endswith("AAAA") else "BBBB")
    idp.check(call(gateway, path, tampered, submit) == 401, "Reports refuses a token with a wrong signature (401)")
    idp.check(call(gateway, path, token, submit) == 404,
              "Reports accepts the Keycloak token and answers 404 to a user who is not a member of the event")
    idp.check(call(gateway, f"{path}/{uuid.uuid4()}", token) == 404,
              "Reports reads its database and does not reveal another event's request (404)")
    # US-24 (#72): the participant's own requests go through the gateway with the query string
    idp.check(call(gateway, f"{path}?mine=true", None) == 401, "following my requests needs a token (401)")
    idp.check(call(gateway, f"{path}?mine=true", token) == 404,
              "following my requests answers 404 to a user who is not a member of the event")
    # US-36 (#83): the triage status of scenario D1, on the default stack, which has no `ai` service
    status = path.replace("/help-requests", "/triage-status")
    idp.check(call(gateway, status, None) == 401, "the triage status needs a token (401)")
    idp.check(call(gateway, status, token) == 404,
              "the triage status answers 404 to a user who is not a member of the event")
    # US-35 (#82): the control room's decisions go through the gateway, PATCH included
    request = f"{path}/{uuid.uuid4()}"
    idp.check(call(gateway, request, None, {"priority": "High"}, "PATCH") == 401,
              "setting the category or priority needs a token (401)")
    idp.check(call(gateway, request, token, {"priority": "High"}, "PATCH") == 404,
              "setting the category or priority answers 404 to a user who is not a member of the event")
    idp.check(call(gateway, f"{request}/accept-suggestion", token, {}) == 404,
              "accepting a suggestion answers 404 to a user who is not a member of the event")
    # US-28 (#75): the acknowledge and the change history go through the gateway
    idp.check(call(gateway, f"{request}/acknowledge", None, {}) == 401, "acknowledging needs a token (401)")
    idp.check(call(gateway, f"{request}/acknowledge", token, {}) == 404,
              "acknowledging answers 404 to a user who is not a member of the event")
    idp.check(call(gateway, f"{request}/history", token) == 404,
              "the change history answers 404 to a user who is not a member of the event")
    # US-29 (#76): the route goes through the gateway with its body
    route = {"teamId": str(uuid.uuid4())}
    idp.check(call(gateway, f"{request}/route", None, route) == 401, "routing a request needs a token (401)")
    idp.check(call(gateway, f"{request}/route", token, route) == 404,
              "routing a request answers 404 to a user who is not a member of the event")
    # US-30 (#77): the close goes through the gateway
    idp.check(call(gateway, f"{request}/close", None, {}) == 401, "closing a request needs a token (401)")
    idp.check(call(gateway, f"{request}/close", token, {}) == 404,
              "closing a request answers 404 to a user who is not a member of the event")
    # US-31 (#78): the field team's list goes through the gateway
    tasks = path.replace("/help-requests", "/field-tasks")
    idp.check(call(gateway, tasks, None) == 401, "the field team's tasks need a token (401)")
    idp.check(call(gateway, tasks, token) == 404,
              "the field team's tasks answer 404 to a user who is not a member of the event")
    # US-32 (#79): accepting a task goes through the gateway
    accept = f"{tasks}/{uuid.uuid4()}/accept"
    idp.check(call(gateway, accept, None, {}) == 401, "accepting a task needs a token (401)")
    idp.check(call(gateway, accept, token, {}) == 404,
              "accepting a task answers 404 to a user who is not a member of the event")
    # US-33 (#80): resolving a task goes through the gateway
    resolve = f"{tasks}/{uuid.uuid4()}/resolve"
    idp.check(call(gateway, resolve, None, {}) == 401, "resolving a task needs a token (401)")
    idp.check(call(gateway, resolve, token, {}) == 404,
              "resolving a task answers 404 to a user who is not a member of the event")
    # US-47 (#105): making and listing community reports go through the gateway
    reports = path.replace("/help-requests", "/reports")
    report = {"type": "Hazard", "location": {"mapVersion": 1, "x": 0.5, "y": 0.5}, "clientRequestId": str(uuid.uuid4())}
    idp.check(call(gateway, reports, None, report) == 401, "reporting a problem needs a token (401)")
    idp.check(call(gateway, reports, token, report) == 404,
              "reporting a problem answers 404 to a user who is not a member of the event")
    idp.check(call(gateway, reports, token) == 404,
              "the reports list answers 404 to a user who is not a member of the event")
    # US-50 (#108), US-51 (#109): confirming, rejecting and unconfirming a report go through the gateway
    for action in ("confirm", "reject", "unconfirm"):
        decide = f"{reports}/{uuid.uuid4()}/{action}"
        idp.check(call(gateway, decide, None, {}) == 401, f"{action} a report needs a token (401)")
        idp.check(call(gateway, decide, token, {}) == 404,
                  f"{action} a report answers 404 to a user who is not a member of the event")
    # US-52 (#110): sending a report to be checked on site, and the team's answer, go through the gateway
    dispatch = f"{reports}/{uuid.uuid4()}/dispatch"
    check = {"teamId": str(uuid.uuid4()), "purpose": "Verify"}
    idp.check(call(gateway, dispatch, None, check) == 401, "sending a report to a team needs a token (401)")
    idp.check(call(gateway, dispatch, token, check) == 404,
              "sending a report to a team answers 404 to a user who is not a member of the event")
    # US-53 (#111): the same path sends it to be fixed; resolving the task is US-33's path, checked above
    idp.check(call(gateway, dispatch, token, check | {"purpose": "Fix"}) == 404,
              "sending a report to be fixed answers 404 to a user who is not a member of the event")
    answer = f"{tasks}/{uuid.uuid4()}/answer"
    idp.check(call(gateway, answer, None, {"found": True}) == 401, "answering a task needs a token (401)")
    idp.check(call(gateway, answer, token, {"found": True}) == 404,
              "answering a task answers 404 to a user who is not a member of the event")

    for failure in idp.failures:
        print(f"::error::{failure}")
    return 1 if idp.failures else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1] if len(sys.argv) > 1 else "infra/.env.example"))
