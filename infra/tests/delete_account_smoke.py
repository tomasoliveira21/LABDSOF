"""Smoke test of the account deletion (US-05): run against a stack started with `docker compose up --wait`.

Signs up two random users, makes both EventAdmins of one new event and the second one alone EventAdmin of another, and
then, through the API gateway:

- the second user, the last EventAdmin of the other event, gets 422 naming that event only, and still logs in (AC-3);
- the first user deletes the account (204): the token issued before gets 401 at the gateway, Keycloak's login refuses
  the password, the Admin API no longer finds the user (AC-1, AC-2, AC-5), and Events lists only the second user as
  the first event's EventAdmin (the UserDeleted event reached it).

It writes two Keycloak users (one deletes itself, the other is deleted at the end through the Admin API; its Farol
account stays) and two draft events named "US-05 check ...". The seeded users are not used, so no demo user changes.

Standard library only; reuses the helpers of identity_smoke.py, events_smoke.py, signup_smoke.py, account_smoke.py
and permission_change_smoke.py. Values come from the Compose env file; the compose project is not needed:
    python3 -I infra/tests/delete_account_smoke.py infra/.env.example
Exit code 0 when every check passes; each failure is printed.
"""

from __future__ import annotations

import datetime
import json
import os
import secrets
import sys
import uuid

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import account_smoke as acc  # noqa: E402 - path set above (python -I leaves the script's folder out)
import events_smoke as smoke  # noqa: E402
import identity_smoke as idp  # noqa: E402
import permission_change_smoke as steps  # noqa: E402
import signup_smoke as su  # noqa: E402

LAST_EVENT_ADMIN = "/problems/last-event-admin"


def sign_up(base: str, redirect_uri: str, gateway: str, email: str, password: str, **extra: str) -> str | None:
    """Signs a new user up through Keycloak's registration form; GET /api/v1/me creates the Farol account."""
    verifier, challenge = idp.pkce_pair()
    session, action, _ = su.open_registration(base, redirect_uri, challenge)
    if not action:
        return None
    _, location, _ = su.submit(session, action, su.form_fields(email, password, accepted=True, **extra))
    code = acc.returned(location, redirect_uri).get("code")
    token = acc.exchange(base, redirect_uri, code, verifier).get("access_token") if code else None
    status = smoke.call(gateway, "/api/v1/me", token)[0] if token else 0
    return token if status == 200 else None


def main(env_path: str) -> int:
    env = idp.read_env(env_path)
    host = env.get("PUBLIC_HOST", "localhost")
    base = f"http://{host}:{env.get('KEYCLOAK_PORT', '8180')}"
    redirect_uri = f"http://{host}:{env.get('WEB_PORT', '3000')}/callback"
    gateway = f"http://127.0.0.1:{env.get('GATEWAY_PORT', '8080')}"

    def send(method: str, path: str, token: str | None, body: object | None = None) -> tuple[int, str]:
        status, _, text = smoke.send_json(gateway, method, path, token, None if body is None else json.dumps(body))
        return status, text

    farol_admin = smoke.token_for(env, env["FAROL_BOOTSTRAP_FAROL_ADMIN_EMAIL"])
    idp.check(bool(farol_admin), "US-05 the FarolAdmin gets an access token")
    if not farol_admin:
        return steps.report()

    run = uuid.uuid4().hex[:8]
    leaver_email, stayer_email = f"us05-leaver-{run}@farol.test", f"us05-stayer-{run}@farol.test"
    leaver_password, stayer_password = secrets.token_urlsafe(18), secrets.token_urlsafe(18)
    try:
        leaver = sign_up(base, redirect_uri, gateway, leaver_email, leaver_password)
        stayer = sign_up(base, redirect_uri, gateway, stayer_email, stayer_password)
        idp.check(bool(leaver and stayer), "US-05 two new users sign up and get their Farol accounts")
        if not (leaver and stayer):
            return steps.report()
        leaver_id, stayer_id = idp.claims(leaver)["sub"], idp.claims(stayer)["sub"]

        def event_with(name: str, admins: list[str]) -> str | None:
            """A new draft event with these EventAdmins; None when a step failed."""
            start = datetime.date.today() + datetime.timedelta(days=30)
            created: dict = {}

            def create() -> int:
                status, text = send("POST", "/api/v1/events", farol_admin, {
                    "name": name, "organiserName": "Farol CI",
                    "dates": {"start": start.isoformat(), "end": start.isoformat()}})
                if status == 201:
                    created.update(json.loads(text))
                return status

            if not steps.ready(f"US-05 the FarolAdmin creates {name}", create, 201):
                return None
            members = f"/api/v1/events/{created['eventId']}/members"
            for user_id in admins:
                # Auth & Users answers 404 until its copy of the new event arrives
                if not steps.ready(f"US-05 the FarolAdmin names an EventAdmin of {name}",
                                   lambda who=user_id: send("POST", members, farol_admin,
                                                            {"userId": who, "role": "EventAdmin"})[0], 201):
                    return None
            return created["eventId"]

        def event_admins(event_id: str) -> list[str]:
            status, text = send("GET", "/api/v1/events", farol_admin)
            events = json.loads(text) if status == 200 else []
            return sorted(next((e["eventAdmins"] for e in events if e["eventId"] == event_id), []))

        # On a new stack the bootstrap account is created, FarolAdmin, by its first GET /me (#191)
        smoke.call(gateway, "/api/v1/me", farol_admin)
        shared = event_with(f"US-05 check {run} shared", [leaver_id, stayer_id])
        alone = event_with(f"US-05 check {run} alone", [stayer_id])
        if not (shared and alone):
            return steps.report()
        if not steps.ready("US-05 Events lists both EventAdmins of the shared event",
                           lambda: len(event_admins(shared)), 2):
            return steps.report()

        # AC-3: the last EventAdmin of an event stays, and is told which event
        status, text = send("DELETE", "/api/v1/me", stayer)
        problem = json.loads(text) if status == 422 else {}
        idp.check(status == 422 and str(problem.get("type", "")).endswith(LAST_EVENT_ADMIN)
                  and problem.get("events") == [{"eventId": alone, "name": f"US-05 check {run} alone"}],
                  f"US-05 AC-3 the last EventAdmin of an event gets 422 naming that event only ({status})")

        # AC-1: the first user deletes the account
        status, text = send("DELETE", "/api/v1/me", leaver)
        idp.check(status == 204 and not text, f"US-05 AC-1 a user deletes the account ({status})")

        # AC-5 and AC-2: nothing that worked before works now
        for path in ("/api/v1/me", "/api/v1/me/badges", f"/api/v1/events/{shared}/teams"):
            status = smoke.call(gateway, path, leaver)[0]
            last = path.split("/")[-1]
            idp.check(status == 401, f"US-05 AC-5 the token from before gets 401 from GET .../{last} ({status})")
        idp.check(not acc.sign_in(base, redirect_uri, leaver_email, leaver_password),
                  "US-05 AC-2 Keycloak's login refuses the deleted account's password")
        idp.check(su.users_by_email(base, acc.admin_headers(base, env), leaver_email) == [],
                  "US-05 AC-1 the Admin API no longer finds the user")
        steps.ready("US-05 AC-1 Events lists only the other EventAdmin of the shared event",
                    lambda: int(event_admins(shared) == [stayer_id]), 1)

        # AC-iso: the refused user kept everything
        again = acc.sign_in(base, redirect_uri, stayer_email, stayer_password).get("access_token")
        status = smoke.call(gateway, "/api/v1/me", again)[0] if again else 0
        idp.check(status == 200, f"US-05 AC-iso the user whose deletion was refused still logs in ({status})")
    finally:
        steps.delete_users(base, env, [leaver_email, stayer_email])
    return steps.report()


if __name__ == "__main__":
    sys.exit(main(sys.argv[1] if len(sys.argv) > 1 else "infra/.env.example"))
