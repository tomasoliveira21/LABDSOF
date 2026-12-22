"""Smoke test of the friend requests (US-61) and of removing a friend (US-62): run against a stack started with
`docker compose up --wait`.

Signs up two random users, Rita and Miguel, and then, through the API gateway: Rita creates her friend link; Miguel
opens it, sees her name and sends her a request; she declines it and neither lists the other (AC-2); he asks again and
cannot accept his own request (AC-4); she accepts it and each is in the other's list (AC-1); he removes her and neither
lists the other (US-62 AC-1), and they become friends again; a new link stops the old one (AC-3); Miguel deletes his
account and her list is empty (AC-6). No answer of the friend operations carries an account id or an e-mail (AC-5).

It writes two Keycloak users (Miguel deletes himself, Rita is deleted at the end through the Admin API; her Farol
account stays). The seeded users are not used, so no demo user changes.

Standard library only; reuses the helpers of identity_smoke.py, events_smoke.py, delete_account_smoke.py and
permission_change_smoke.py. Values come from the Compose env file; the compose project is not needed:
    python3 -I infra/tests/friends_smoke.py infra/.env.example
Exit code 0 when every check passes; each failure is printed.
"""

from __future__ import annotations

import json
import os
import secrets
import sys
import uuid

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import delete_account_smoke as deletion  # noqa: E402 - path set above (python -I leaves the script's folder out)
import events_smoke as smoke  # noqa: E402
import identity_smoke as idp  # noqa: E402
import permission_change_smoke as steps  # noqa: E402

RITA_NAME = "Rita Teste"
MIGUEL_NAME = "Miguel Teste"
NOBODY = {"friends": [], "received": [], "sent": []}


def main(env_path: str) -> int:
    env = idp.read_env(env_path)
    host = env.get("PUBLIC_HOST", "localhost")
    base = f"http://{host}:{env.get('KEYCLOAK_PORT', '8180')}"
    redirect_uri = f"http://{host}:{env.get('WEB_PORT', '3000')}/callback"
    gateway = f"http://127.0.0.1:{env.get('GATEWAY_PORT', '8080')}"
    answers: list[str] = []  # every body of a friend operation, searched at the end (AC-5)

    def send(method: str, path: str, token: str, body: object | None = None) -> tuple[int, dict]:
        status, _, text = smoke.send_json(gateway, method, f"/api/v1/me/{path}", token,
                                          None if body is None else json.dumps(body))
        answers.append(text)
        return status, json.loads(text) if text and status < 300 else {}

    def lists(token: str) -> dict:
        """The three lists of GET /me/friends, as names only."""
        status, body = send("GET", "friends", token)
        return {key: [entry["displayName"] for entry in body[key]] for key in NOBODY} if status == 200 else {}

    def only(key: str, name: str) -> dict:
        return {**NOBODY, key: [name]}

    def request_id(token: str) -> str:
        """The friendshipId of the first request received; a random one, which gets 404, when there is none."""
        received = send("GET", "friends", token)[1].get("received", [])
        return received[0]["friendshipId"] if received else str(uuid.uuid4())

    run = uuid.uuid4().hex[:8]
    rita_email, miguel_email = f"us61-rita-{run}@farol.test", f"us61-miguel-{run}@farol.test"
    try:
        rita = deletion.sign_up(base, redirect_uri, gateway, rita_email, secrets.token_urlsafe(18), firstName="Rita")
        miguel = deletion.sign_up(base, redirect_uri, gateway, miguel_email, secrets.token_urlsafe(18),
                                  firstName="Miguel")
        idp.check(bool(rita and miguel), "US-61 AC-1 two new users sign up and get their Farol accounts")
        if not (rita and miguel):
            return steps.report()
        private = [idp.claims(rita)["sub"], idp.claims(miguel)["sub"], rita_email, miguel_email]

        status, body = send("POST", "friend-link", rita)
        code = body.get("code", "")
        idp.check(status == 201 and len(code) == 22, f"US-61 AC-1 Rita creates her friend link ({status})")
        status, body = send("GET", f"friend-links?code={code}", miguel)
        idp.check(status == 200 and body == {"displayName": RITA_NAME, "relation": "None"},
                  f"US-61 AC-1 Miguel opens the link and sees Rita's name, no relation yet ({status})")
        status, _ = send("POST", "friend-requests", miguel, {"code": code})
        idp.check(status == 201 and lists(rita) == only("received", MIGUEL_NAME)
                  and lists(miguel) == only("sent", RITA_NAME),
                  f"US-61 AC-1 Miguel sends a request, which both see as pending ({status})")

        status, _ = send("POST", f"friend-requests/{request_id(rita)}/decline", rita)
        idp.check(status == 204 and lists(rita) == NOBODY and lists(miguel) == NOBODY,
                  f"US-61 AC-2 Rita declines, and neither list has the other ({status})")

        status, _ = send("POST", "friend-requests", miguel, {"code": code})
        idp.check(status == 201, f"US-61 AC-2 Miguel can ask again after the decline ({status})")
        friendship_id = request_id(rita)
        status, _ = send("POST", f"friend-requests/{friendship_id}/accept", miguel)
        idp.check(status == 404 and lists(rita) == only("received", MIGUEL_NAME),
                  f"US-61 AC-4 Miguel cannot accept his own request ({status})")
        status, _ = send("POST", f"friend-requests/{friendship_id}/accept", rita)
        idp.check(status == 204 and lists(rita) == only("friends", MIGUEL_NAME)
                  and lists(miguel) == only("friends", RITA_NAME),
                  f"US-61 AC-1 Rita accepts, and each is in the other's list ({status})")

        status, _ = send("DELETE", f"friends?friendshipId={friendship_id}", miguel)
        idp.check(status == 204 and lists(rita) == NOBODY and lists(miguel) == NOBODY,
                  f"US-62 AC-1 Miguel removes Rita, and neither is in the other's list ({status})")
        status, _ = send("DELETE", f"friends?friendshipId={friendship_id}", rita)
        idp.check(status == 404, f"US-62 AC-1 there is nothing left for Rita to remove ({status})")
        send("POST", "friend-requests", miguel, {"code": code})
        status, _ = send("POST", f"friend-requests/{request_id(rita)}/accept", rita)
        idp.check(status == 204 and lists(rita) == only("friends", MIGUEL_NAME),
                  f"US-62 AC-1 Miguel asks again and Rita accepts ({status})")

        status, body = send("POST", "friend-link", rita)
        idp.check(status == 201 and body.get("code") not in (None, code),
                  f"US-61 AC-3 Rita replaces her link ({status})")
        status, _ = send("GET", f"friend-links?code={code}", miguel)
        idp.check(status == 404, f"US-61 AC-3 the old link no longer opens ({status})")

        status, _, text = smoke.send_json(gateway, "DELETE", "/api/v1/me", miguel)
        idp.check(status == 204 and not text, f"US-61 AC-6 Miguel deletes his account ({status})")
        idp.check(lists(rita) == NOBODY, "US-61 AC-6 Rita's list is empty after Miguel's account is deleted")

        idp.check(not any(value in answer for value in private for answer in answers),
                  "US-61 AC-5 no answer of the friend operations carries an account id or an e-mail")
    finally:
        steps.delete_users(base, env, [rita_email, miguel_email])
    return steps.report()


if __name__ == "__main__":
    sys.exit(main(sys.argv[1] if len(sys.argv) > 1 else "infra/.env.example"))
