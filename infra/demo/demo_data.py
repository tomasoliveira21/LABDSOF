"""Prepares the event of the live demo (Docs/Presentation/sprint-c-demo-script.md) on a running local stack.

Creates one published event for today, with everything the web app cannot create yet (points of interest,
shuttles) and what would take minutes by hand (map, reference points, teams, members). It only talks to the
API gateway and Keycloak on this machine, with the test accounts. Each run creates a new event.

Standard library only; reuses the login of infra/tests/identity_smoke.py:
    python3 -I infra/demo/demo_data.py infra/.env
"""

from __future__ import annotations

import datetime as dt
import json
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent / "tests"))
import identity_smoke as idp  # noqa: E402 - path set above (python -I leaves the script's folder out)

# The seeded accounts have fixed ids (local-delivery.md §0)
RITA, MIGUEL, SOFIA, INES = (f"00000000-0000-4000-8000-00000000000{n}" for n in range(2, 6))


class Api:
    def __init__(self, env: dict[str, str], email: str):
        host = env.get("PUBLIC_HOST", "localhost")
        keycloak = f"http://{host}:{env.get('KEYCLOAK_PORT', '8180')}"
        redirect = f"http://{host}:{env.get('WEB_PORT', '3000')}/callback"
        self.root = f"http://127.0.0.1:{env.get('GATEWAY_PORT', '8080')}/api/v1"
        verifier, challenge = idp.pkce_pair()
        _, location = idp.log_in(keycloak, redirect, email, env["FAROL_DEMO_PASSWORD"], challenge)
        code = urllib.parse.parse_qs(urllib.parse.urlparse(location or "").query).get("code", [""])[0]
        status, _, body = idp.request(
            urllib.request.build_opener(idp.NoRedirect), f"{keycloak}/realms/{idp.REALM}/protocol/openid-connect/token",
            {"grant_type": "authorization_code", "client_id": idp.WEB_CLIENT, "code": code,
             "redirect_uri": redirect, "code_verifier": verifier})
        if status != 200:
            sys.exit(f"{email} could not log in ({status}): is the stack up, and is this its .env file?")
        self.token = json.loads(body)["access_token"]
        self("GET", "/me")  # the first call creates the Farol account

    def __call__(self, method: str, path: str, body=None, content_type: str = "application/json"):
        data = body if isinstance(body, bytes) or body is None else json.dumps(body).encode()
        headers = {"Authorization": f"Bearer {self.token}", "Content-Type": content_type}
        # A service answers 403, 404 or 409 until the event of another one reaches it: wait, up to 45 s
        deadline = time.monotonic() + 45
        while True:
            request = urllib.request.Request(self.root + path, data=data, headers=headers, method=method)
            try:
                with urllib.request.urlopen(request, timeout=30) as response:
                    answer = response.read()
                    return json.loads(answer) if answer else None
            except urllib.error.HTTPError as error:
                if error.code not in (403, 404, 409) or time.monotonic() > deadline:
                    sys.exit(f"{method} {path} answered {error.code}: {error.read().decode(errors='replace')[:300]}")
                time.sleep(1)


def main(env_path: str) -> None:
    env = idp.read_env(env_path)
    # At the same time: on Windows each connection to localhost waits 2 s for IPv6 before it uses 127.0.0.1
    with ThreadPoolExecutor() as pool:
        admin, sofia, rita, miguel, ines = pool.map(lambda email: Api(env, email), (
            env["FAROL_BOOTSTRAP_FAROL_ADMIN_EMAIL"],
            "sofia@farol.test", "rita@farol.test", "miguel@farol.test", "ines@farol.test"))

    # Until tomorrow, so that a demo near midnight stays inside the event's dates. The time tells the runs apart in
    # "Os meus eventos"
    today = dt.date.today()
    event_name = f"Queima Demo {dt.datetime.now():%d/%m %H:%M}"
    event = admin("POST", "/events", {"name": event_name, "organiserName": "Farol (synthetic)", "dates": {
        "start": today.isoformat(), "end": (today + dt.timedelta(days=1)).isoformat()}})
    path = f"/events/{event['eventId']}"
    admin("POST", f"{path}/members", {"userId": SOFIA, "role": "EventAdmin"})

    boundary = uuid.uuid4().hex
    image = (HERE / "venue.png").read_bytes()
    sofia("POST", f"{path}/map-versions",
          f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="venue.png"\r\n'
          "Content-Type: image/png\r\n\r\n".encode() + image + f"\r\n--{boundary}--\r\n".encode(),
          f"multipart/form-data; boundary={boundary}")
    version = f"{path}/map-versions/1"

    # The map covers 400 m x 235 m around the Queimódromo; the demo's phone position is its centre
    def point(x: float, y: float) -> dict:
        return {"position": {"x": x, "y": y}, "latitude": round(41.1724 + (0.5 - y) * 0.00211, 6),
                "longitude": round(-8.6841 + (x - 0.5) * 0.00477, 6)}
    sofia("PUT", f"{version}/reference-points", {"referencePoints": [point(.1, .1), point(.9, .1), point(.1, .9)]})

    stops = {}
    for kind, name, x, y in (("Entrance", "Entrada principal", .47, .37), ("FirstAid", "Posto médico", .37, .6),
                             ("Stage", "Palco", .7, .42), ("Wc", "WC", .65, .68),
                             ("TransportStop", "Paragem do shuttle", .41, .72)):
        stops[kind] = sofia("POST", f"{version}/points-of-interest",
                            {"type": kind, "name": name, "position": {"x": x, "y": y}})["poiId"]

    sofia("POST", f"{path}/publish")
    for account in (rita, miguel, ines):
        account("POST", f"{path}/members/me")

    for name, member, permissions, categories in (
            ("Sala de controlo", MIGUEL, ["HelpRequests.Triage", "Announcements.Publish"], []),
            ("Primeiros socorros", INES, ["HelpRequests.Respond"], ["Health"])):
        team = f"{path}/teams/{sofia('POST', f'{path}/teams', {'name': name})['teamId']}"
        if categories:
            sofia("PATCH", team, {"name": name, "handledCategories": categories})
        sofia("PUT", f"{team}/permissions", [{"permission": item} for item in permissions])
        sofia("PUT", f"{path}/members/{member}/teams/{team.rsplit('/', 1)[1]}")

    # Three hours of departures: the page lists them all. Run this on the day, on the backup laptop too
    now = dt.datetime.now(dt.timezone.utc).replace(second=0, microsecond=0)
    sofia("POST", f"{path}/transport-options", {
        "mode": "Shuttle", "name": "Shuttle Trindade", "stopPoiIds": [stops["TransportStop"]],
        "departures": [{"destination": "Trindade", "scheduledAt": (now + dt.timedelta(minutes=m)).isoformat().replace("+00:00", "Z")}
                       for m in (30, 60, 90, 120, 180)]})
    # With these five, every one of the 300 recorded snapshots has at least two buses
    for route in ("200", "205", "500", "502", "504"):
        sofia("POST", f"{path}/transport-options", {"mode": "ExternalBus", "externalRoute": route})

    code = sofia("GET", f"{path}/check-ins/venue-code")["venueCode"]
    web = f"http://{env.get('PUBLIC_HOST', 'localhost')}:{env.get('WEB_PORT', '3000')}{path}"
    print(f"Event             : {event_name}\nRita, participant : {web}\nRita, venue QR    : {web}#check-in={code}\n"
          f"Miguel, control   : {web}?view=control\nInês, field team  : {web}?view=field\nSofia, set-up     : {web}?view=setup\n"
          "Phone position    : 41.1724, -8.6841 (accuracy 12 m)")


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    main(sys.argv[1])
