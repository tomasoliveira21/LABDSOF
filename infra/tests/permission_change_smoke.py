"""NFR-15 check of the running stack (#283): a role or permission change applies in at most 5 s.

Every service checks access against its own copies of memberships and teams, which reach it as events through the
outbox and RabbitMQ (architecture.md §8, ADR-006: "target <= 5 s, measured in an integration test"). This smoke makes
each kind of change through the API gateway and measures, from the moment the change's answer arrives, how long the
member's next request in another service takes to see it:

1. the EventAdmin gives the member's team Transport.Edit and HelpRequests.Triage (Events, TeamChanged): Transports
   answers the transport source status and Reports the triage status;
2. the EventAdmin takes the member out of the team (Auth & Users, MembershipChanged): both refuse again (403);
3. the EventAdmin puts the member back in the team: both answer again;
4. the EventAdmin takes every permission away from the team: both refuse again;
5. the FarolAdmin names the member EventAdmin (Auth & Users, MembershipChanged): Events lists the event's teams to
   them and Transports answers the source status;
6. the EventAdmin makes the member a RegularUser again (US-15): both refuse (403), and then the EventAdmin, the last one
   left, cannot remove their own role (422).

It writes: two Keycloak users signed up through the registration form (deleted at the end through the Admin API, as
signup_smoke.py does; their Farol accounts stay, as account deletion is US-05), and one draft event named
"NFR-15 check ..." that the FarolAdmin creates and the smoke's EventAdmin publishes, with one team (spec #283 D6).
The seeded users are not used, so no demo user sees the smoke's event.

Standard library only; reuses the helpers of identity_smoke.py, events_smoke.py, signup_smoke.py and
account_smoke.py. Values come from the Compose env file; the compose project is not needed:
    python3 -I infra/tests/permission_change_smoke.py infra/.env.example
Exit code 0 when every check passes; each failure is printed.
"""

from __future__ import annotations

import datetime
import json
import os
import secrets
import sys
import time
import urllib.error
import urllib.request
import uuid

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import account_smoke as acc  # noqa: E402 - path set above (python -I leaves the script's folder out)
import events_smoke as smoke  # noqa: E402
import identity_smoke as idp  # noqa: E402
import signup_smoke as su  # noqa: E402

LIMIT = 5.0  # seconds: NFR-15, ADR-006
SETUP_DEADLINE = 60.0  # seconds a set-up step may wait for a copy (a listener retries every 5 s)
POLL = 0.1  # seconds between two probes while a change is on its way


def until(probe, wanted: int, deadline: float) -> tuple[int, float]:
    """Calls probe() until it answers `wanted` or `deadline` seconds have passed; returns (last status, seconds)."""
    start = time.monotonic()
    status = probe()
    while status != wanted and time.monotonic() - start < deadline:
        time.sleep(POLL)
        status = probe()
    return status, time.monotonic() - start


def applied(label: str, probe, wanted: int, changed_at: float) -> None:
    """NFR-15: the probe must answer `wanted` within LIMIT seconds of `changed_at`."""
    status, _ = until(probe, wanted, max(0.0, changed_at + 2 * LIMIT - time.monotonic()))
    seconds = time.monotonic() - changed_at
    print(f"NFR-15 {label}: {status} after {seconds:.1f} s")
    idp.check(status == wanted and seconds <= LIMIT,
              f"NFR-15 {label} within {LIMIT:.0f} s" + ("" if status == wanted and seconds <= LIMIT
                                                         else f" (got {status} after {seconds:.1f} s)"))


def ready(label: str, probe, wanted: int) -> bool:
    """A set-up step: waits for the copies the next step needs, without measuring."""
    status, seconds = until(probe, wanted, SETUP_DEADLINE)
    idp.check(status == wanted, label + ("" if status == wanted else f" (got {status} after {seconds:.0f} s)"))
    return status == wanted


def sign_up(base: str, redirect_uri: str, gateway: str, email: str) -> str | None:
    """Signs a new user up through Keycloak's registration form; GET /api/v1/me creates the Farol account."""
    verifier, challenge = idp.pkce_pair()
    session, action, _ = su.open_registration(base, redirect_uri, challenge)
    if not action:
        return None
    _, location, _ = su.submit(session, action, su.form_fields(email, secrets.token_urlsafe(18), accepted=True))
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
    idp.check(bool(farol_admin), "NFR-15 the FarolAdmin gets an access token")
    if not farol_admin:
        return report()

    run = uuid.uuid4().hex[:8]
    emails = {"admin": f"nfr15-admin-{run}@farol.test", "member": f"nfr15-member-{run}@farol.test"}
    try:
        admin = sign_up(base, redirect_uri, gateway, emails["admin"])
        member = sign_up(base, redirect_uri, gateway, emails["member"])
        idp.check(bool(admin and member), "NFR-15 two new users sign up and get their Farol accounts")
        if not (admin and member):
            return report()
        member_id = idp.claims(member)["sub"]

        # Set-up: a draft event, its EventAdmin, published, the member joined and in a team without permissions
        start = datetime.date.today() + datetime.timedelta(days=30)
        end = start + datetime.timedelta(days=1)
        new_event = {"name": f"NFR-15 check {run}", "organiserName": "Farol CI",
                     "dates": {"start": start.isoformat(), "end": end.isoformat()}}
        created: dict = {}

        def create_event() -> int:
            status, text = send("POST", "/api/v1/events", farol_admin, new_event)
            if status == 201:
                created.update(json.loads(text))
            return status

        # On a new stack the bootstrap account is created, FarolAdmin, by its first GET /me (#191); Events answers
        # 403 until that GlobalRoleChanged arrives, and a refused create stores nothing
        smoke.call(gateway, "/api/v1/me", farol_admin)
        if not ready("NFR-15 the FarolAdmin creates the smoke's event", create_event, 201):
            return report()
        event_id = created["eventId"]
        event = f"/api/v1/events/{event_id}"
        # Auth & Users answers 404 until its copy of the new event arrives (NameEventAdminService)
        if not ready("NFR-15 the FarolAdmin names the smoke's EventAdmin",
                     lambda: send("POST", f"{event}/members", farol_admin,
                                  {"userId": idp.claims(admin)["sub"], "role": "EventAdmin"})[0], 201):
            return report()
        if not ready("NFR-15 the EventAdmin publishes the event",
                     lambda: send("POST", f"{event}/publish", admin)[0], 200):
            return report()
        if not ready("NFR-15 the member joins the event",
                     lambda: 200 if send("POST", f"{event}/members/me", member)[0] in (200, 201) else 0, 200):
            return report()
        status, text = send("POST", f"{event}/teams", admin, {"name": "NFR-15"})
        team_id = json.loads(text).get("teamId") if status == 201 else None
        idp.check(bool(team_id), "NFR-15 the EventAdmin creates a team" + ("" if team_id else f" ({status})"))
        if not team_id:
            return report()
        team_member = f"{event}/members/{member_id}/teams/{team_id}"
        if not ready("NFR-15 the EventAdmin puts the member in the team",
                     lambda: send("PUT", team_member, admin)[0], 204):
            return report()

        def transports() -> int:
            return smoke.call(gateway, f"{event}/transport-source-status", member)[0]

        def reports() -> int:
            return smoke.call(gateway, f"{event}/triage-status", member)[0]

        def events() -> int:
            return smoke.call(gateway, f"{event}/teams", member)[0]

        if not (ready("NFR-15 Transports knows the member, without Transport.Edit", transports, 403)
                and ready("NFR-15 Reports knows the member, without HelpRequests.Triage", reports, 403)):
            return report()
        permissions = f"{event}/teams/{team_id}/permissions"

        # 1. A permission given to the member's team (TeamChanged)
        status, _ = send("PUT", permissions, admin,
                         [{"permission": "Transport.Edit"}, {"permission": "HelpRequests.Triage"}])
        changed_at = time.monotonic()
        idp.check(status == 200,
                  f"NFR-15 the EventAdmin gives the team Transport.Edit and HelpRequests.Triage ({status})")
        applied("a permission given: Transports answers the member", transports, 200, changed_at)
        applied("a permission given: Reports answers the member", reports, 200, changed_at)

        # 2. The member taken out of the team (MembershipChanged)
        status, _ = send("DELETE", team_member, admin)
        changed_at = time.monotonic()
        idp.check(status == 204, f"NFR-15 the EventAdmin takes the member out of the team ({status})")
        applied("the member out of the team: Transports refuses", transports, 403, changed_at)
        applied("the member out of the team: Reports refuses", reports, 403, changed_at)

        # 3. The member put back in the team (MembershipChanged)
        status, _ = send("PUT", team_member, admin)
        changed_at = time.monotonic()
        idp.check(status == 204, f"NFR-15 the EventAdmin puts the member back in the team ({status})")
        applied("the member back in the team: Transports answers", transports, 200, changed_at)
        applied("the member back in the team: Reports answers", reports, 200, changed_at)

        # 4. Every permission taken away from the team (TeamChanged)
        status, _ = send("PUT", permissions, admin, [])
        changed_at = time.monotonic()
        idp.check(status == 200, f"NFR-15 the EventAdmin takes every permission away from the team ({status})")
        applied("the permissions taken away: Transports refuses", transports, 403, changed_at)
        applied("the permissions taken away: Reports refuses", reports, 403, changed_at)

        # 5. A role change: the member named EventAdmin (MembershipChanged)
        if not ready("NFR-15 Events refuses the event's teams to the member", events, 403):
            return report()
        status, _ = send("POST", f"{event}/members", farol_admin, {"userId": member_id, "role": "EventAdmin"})
        changed_at = time.monotonic()
        idp.check(status == 201, f"NFR-15 the FarolAdmin names the member EventAdmin ({status})")
        applied("the member named EventAdmin: Events lists the teams", events, 200, changed_at)
        applied("the member named EventAdmin: Transports answers", transports, 200, changed_at)

        # 6. The role taken back by the event's own EventAdmin (US-15, MembershipChanged)
        status, _ = send("PATCH", f"{event}/members/{member_id}", admin, {"role": "RegularUser"})
        changed_at = time.monotonic()
        idp.check(status == 200, f"US-15 AC-2 the EventAdmin makes the member a RegularUser again ({status})")
        applied("the member a RegularUser again: Events refuses the teams", events, 403, changed_at)
        applied("the member a RegularUser again: Transports refuses", transports, 403, changed_at)
        status, text = send("PATCH", f"{event}/members/{idp.claims(admin)['sub']}", admin, {"role": "RegularUser"})
        idp.check(status == 422 and "last-event-admin" in text,
                  f"US-15 AC-3 the last EventAdmin cannot remove their own role ({status})")
    finally:
        delete_users(base, env, emails.values())
    return report()


def delete_users(base: str, env: dict[str, str], emails) -> None:
    """Deletes the Keycloak users this run signed up, through the Admin API."""
    admin = acc.admin_headers(base, env)
    for email in emails:
        for user in su.users_by_email(base, admin, email):
            if not user.get("id"):
                continue
            request = urllib.request.Request(f"{base}/admin/realms/{idp.REALM}/users/{user['id']}", method="DELETE",
                                             headers=admin)
            try:
                with urllib.request.urlopen(request, timeout=30):  # noqa: S310 - the stack's own Keycloak
                    pass
            except urllib.error.URLError as error:
                print(f"::warning::could not delete the smoke's user {email}: {error}")


def report() -> int:
    for failure in idp.failures:
        print(f"::error::{failure}")
    return 1 if idp.failures else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1] if len(sys.argv) > 1 else "infra/.env.example"))
