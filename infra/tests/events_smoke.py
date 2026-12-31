"""Smoke test of Events in the running stack (#192): run after `docker compose up --wait`.

Checks, through the API gateway, that Events validates real Keycloak tokens (ADR-006) and hides events from users
who are not members: no token and a tampered token get 401 Problem Details; Rita's real token is accepted and gets
404 for an event she is not a member of, and so does the bootstrap FarolAdmin, who is not a member either (same
problem), including on the teams of US-16, the publish of US-11, the map upload of US-19 and the three point
operations of US-20; a malformed id, a non-positive map version and a point type outside the contract's list get
400; an operation of a later story gets 501; the create and the list of US-06 and US-07 and the suspend and the
reactivate of US-09 refuse a caller who is not the FarolAdmin; the edit of US-10 refuses a non-member and a
request with no version; the close of US-13 refuses a non-member; a map upload without its file part is refused;
the X-Correlation-Id
comes back. Then it checks inside the stack that the `events` schema comes from Flyway, that the map directory of
US-19 is writable by the service's user, and that Events consumes its queue as the `events` broker user.

The smoke writes nothing of its own (the map probe's file is removed again): no use case creates an event before
US-06, so every event id is unknown, the team
operations of US-16 and US-17, the publish of US-11, the map upload of US-19 and the points of US-20 cannot be
reached past that 404, and a rerun gives the same result. The rows of `event` and `point_of_interest` are counted
before and after, and must not change (the NFR-15 smoke of #283 creates an event of its own, so they need not be 0).

Standard library only; reuses the PKCE login of identity_smoke.py and `docker compose exec` for psql and
rabbitmqctl. Values come from the Compose env file; the compose project is optional:
    python3 -I infra/tests/events_smoke.py infra/.env.example [compose-project]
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
CONSUMER_DEADLINE = 60  # seconds; the listener retries every 5 s until rabbitmq-setup has created its user and queue
RITA = "rita@farol.test"
QUEUE = "events.auth-users-events"
NOT_FOUND = "Event not found."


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


def call(gateway: str, path: str, token: str | None = None, correlation_id: str | None = None,
         post: bool = False) -> tuple[int, dict[str, str], str]:
    # No Accept header on purpose: with `Accept: application/json` Spring writes a Problem Details as application/json.
    headers = {}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    if correlation_id:
        headers["X-Correlation-Id"] = correlation_id
    status, response_headers, body = idp.request(urllib.request.build_opener(idp.NoRedirect), gateway + path,
                                                 {} if post else None, headers)
    return status, {name.lower(): value for name, value in response_headers.items()}, body


NEW_EVENT = ('{"name":"Queima das Fitas 2027","organiserName":"FAP",'
             '"dates":{"start":"2027-05-02","end":"2027-05-09"}}')


NEW_POINT = '{"type":"FirstAid","name":"Posto medico","position":{"x":0.25,"y":0.5}}'


def post_json(gateway: str, path: str, token: str | None,
              body: str) -> tuple[int, dict[str, str], str]:
    """A POST with a JSON body, which `call` cannot send: US-06 creates an event with one."""
    return send_json(gateway, "POST", path, token, body)


def send_json(gateway: str, method: str, path: str, token: str | None,
              body: str | None = None) -> tuple[int, dict[str, str], str]:
    """Any method with an optional JSON body: US-20 moves a point with a PATCH and removes it with a DELETE."""
    data = None if body is None else body.encode("utf-8")
    request = urllib.request.Request(gateway + path, data=data, method=method)
    if body is not None:
        request.add_header("Content-Type", "application/json")
    if token:
        request.add_header("Authorization", f"Bearer {token}")
    try:
        with urllib.request.urlopen(request, timeout=30) as response:  # noqa: S310 - fixed http://127.0.0.1 gateway
            headers, read = response.headers, response.read().decode("utf-8", "replace")
            status = response.status
    except urllib.error.HTTPError as error:
        headers, read, status = error.headers, error.read().decode("utf-8", "replace"), error.code
    return status, {name.lower(): value for name, value in headers.items()}, read


def upload(gateway: str, path: str, token: str | None = None) -> tuple[int, dict[str, str], str]:
    """A multipart/form-data POST with one small PNG part, as the map upload of US-19 takes it."""
    boundary = "farol-smoke-boundary"
    png = bytes.fromhex("89504E470D0A1A0A") + b"only the signature: the refusals here come first"
    lines = [f"--{boundary}",
             'Content-Disposition: form-data; name="file"; filename="map.png"',
             "Content-Type: image/png",
             ""]
    body = ("\r\n".join(lines) + "\r\n").encode() + png + f"\r\n--{boundary}--\r\n".encode()
    headers = {"Content-Type": f"multipart/form-data; boundary={boundary}", "Content-Length": str(len(body))}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    request = urllib.request.Request(gateway + path, data=body, headers=headers, method="POST")
    try:
        response = urllib.request.build_opener(idp.NoRedirect).open(request, timeout=15)
    except urllib.error.HTTPError as error:
        response = error
    with response:
        status = response.status if hasattr(response, "status") else response.code
        return (status, {name.lower(): value for name, value in dict(response.headers).items()},
                response.read().decode("utf-8", "replace"))


def is_problem(status: int, headers: dict[str, str], body: str, expected: int) -> bool:
    if status != expected or not headers.get("content-type", "").startswith("application/problem+json"):
        return False
    try:
        return json.loads(body).get("status") == expected
    except (ValueError, AttributeError):
        return False


def tampered(token: str) -> str:
    return token[:-4] + ("AAAA" if not token.endswith("AAAA") else "BBBB")


def problem(body: str) -> dict:
    try:
        data = json.loads(body)
    except ValueError:
        return {}
    return data if isinstance(data, dict) else {}


def same(p: dict) -> dict:
    """What two 404s must share; `instance` carries the path, so it differs."""
    return {key: p.get(key) for key in ("type", "title", "status", "detail")}


def exec_in(env_path: str, project: str | None, *args: str) -> tuple[bool, str]:
    """Runs `docker compose exec -T` with an argument list (no shell)."""
    argv = ["docker", "compose", *(["-p", project] if project else []), "-f", COMPOSE_FILE, "--env-file", env_path,
            "exec", "-T", *args]
    try:
        run = subprocess.run(argv, capture_output=True, text=True, timeout=60, check=False)
    except (OSError, subprocess.SubprocessError) as error:
        return False, str(error)[-300:]
    ok = run.returncode == 0
    return ok, run.stdout.strip() if ok else run.stderr.strip()[-300:]


def psql(env_path: str, env: dict[str, str], project: str | None, sql: str) -> tuple[bool, str]:
    """Runs one statement in the events database as its own user, over TCP like the isolation check of CI."""
    return exec_in(env_path, project, "-e", f"PGPASSWORD={env['EVENTS_DB_PASSWORD']}", "postgres", "psql", "-h",
                   "postgres", "-U", "events", "-d", "events", "-v", "ON_ERROR_STOP=1", "-tAc", sql)


def consuming(env_path: str, project: str | None) -> tuple[bool, str]:
    """True when QUEUE has a consumer and the `events` broker user is connected."""
    ok, queues = exec_in(env_path, project, "rabbitmq", "rabbitmqctl", "-q", "list_queues", "name", "consumers")
    if not ok:
        return False, queues
    counts: dict[str, int] = {}
    for line in queues.splitlines():
        name, _, count = line.partition("\t")
        if count.strip().isdigit():
            counts[name.strip()] = int(count.strip())
    ok, connections = exec_in(env_path, project, "rabbitmq", "rabbitmqctl", "-q", "list_connections", "user")
    if not ok:
        return False, connections
    users = {line.strip() for line in connections.splitlines() if line.strip()}
    return (counts.get(QUEUE, 0) >= 1 and "events" in users,
            f"consumers {counts.get(QUEUE, 0)}, connection users {sorted(users)}")


def wait_consuming(env_path: str, project: str | None) -> tuple[bool, str]:
    deadline = time.monotonic() + CONSUMER_DEADLINE
    result = consuming(env_path, project)
    while not result[0] and time.monotonic() < deadline:
        time.sleep(1)
        result = consuming(env_path, project)
    return result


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
    events_before = psql(env_path, env, project, "SELECT count(*) FROM event")
    points_before = psql(env_path, env, project, "SELECT count(*) FROM point_of_interest")

    unknown = f"/api/v1/events/{uuid.uuid4()}"
    status, headers, body = call(gateway, unknown)
    idp.check(is_problem(status, headers, body, 401) and headers.get("www-authenticate", "").startswith("Bearer"),
              "GET /api/v1/events/{id} without a token gets 401 Problem Details with WWW-Authenticate: Bearer"
              + ("" if status == 401 else f" (got {status})"))
    status, headers, body = call(gateway, unknown, tampered(rita))
    idp.check(is_problem(status, headers, body, 401),
              "GET /api/v1/events/{id} with a tampered token gets 401 Problem Details"
              + ("" if status == 401 else f" (got {status})"))

    correlation = f"smoke-{uuid.uuid4()}"
    status, headers, body = call(gateway, unknown, rita, correlation)
    seen = problem(body)
    idp.check(is_problem(status, headers, body, 404) and seen.get("detail") == NOT_FOUND,
              "GET /api/v1/events/{random id} with Rita's Keycloak token gets 404 Problem Details "
              "(token accepted, she is not a member)" + ("" if status == 404 else f" (got {status})"))
    idp.check(headers.get("x-correlation-id") == correlation,
              "the X-Correlation-Id sent through the gateway comes back")

    status, headers, body = call(gateway, f"/api/v1/events/{uuid.uuid4()}", daniel)
    idp.check(is_problem(status, headers, body, 404) and bool(seen) and same(problem(body)) == same(seen),
              "the bootstrap FarolAdmin, who is not a member, gets the same 404"
              + ("" if status == 404 else f" (got {status})"))

    status, headers, body = call(gateway, "/api/v1/events/not-a-uuid", rita)
    idp.check(is_problem(status, headers, body, 400),
              "GET /api/v1/events/not-a-uuid with a valid token gets 400 Problem Details"
              + ("" if status == 400 else f" (got {status})"))

    # US-16 and US-17 serve the teams of an event, so this path now hides an event Rita is not a member of
    status, headers, body = call(gateway, f"/api/v1/events/{uuid.uuid4()}/teams", rita)
    idp.check(is_problem(status, headers, body, 404) and problem(body).get("detail") == NOT_FOUND,
              "GET /api/v1/events/{id}/teams of an event Rita is not a member of gets the same 404 (US-16)"
              + ("" if status == 404 else f" (got {status})"))

    check_ins = f"/api/v1/events/{uuid.uuid4()}/check-ins"
    status, headers, body = call(gateway, check_ins + "/venue-code", rita)
    idp.check(is_problem(status, headers, body, 404) and problem(body).get("detail") == NOT_FOUND,
              "GET venue QR code hides an unrelated event (US-58)")
    status, headers, body = send_json(gateway, "POST", check_ins + "/me", rita,
                                      '{"venueCode":"' + str(uuid.uuid4()) + '"}')
    idp.check(is_problem(status, headers, body, 404) and problem(body).get("detail") == NOT_FOUND,
              "POST check-in hides an unrelated event (US-58)")

    announcements = f"/api/v1/events/{uuid.uuid4()}/announcements"
    status, headers, body = call(gateway, announcements, rita)
    idp.check(is_problem(status, headers, body, 404) and problem(body).get("detail") == NOT_FOUND,
              "GET announcements of an unrelated event gets the same 404 (US-44)")
    status, headers, body = send_json(gateway, "POST", announcements, rita, '{"message":"Gate 1"}')
    idp.check(is_problem(status, headers, body, 404) and problem(body).get("detail") == NOT_FOUND,
              "POST announcements of an unrelated event gets the same 404 (US-44)")

    target = f"{announcements}/{uuid.uuid4()}?version=1"
    for method, payload in (("PATCH", '{"message":"Gate 2"}'), ("DELETE", None)):
        status, headers, body = send_json(gateway, method, target, rita, payload)
        idp.check(is_problem(status, headers, body, 404) and problem(body).get("detail") == NOT_FOUND,
                  f"{method} an announcement of an unrelated event gets the same 404 (US-45)")

    # US-11 publishes a draft, so this path now hides an event Rita is not a member of too; no event can be
    # created yet (US-06), so a publish that goes through is only reachable in the integration tests
    publish = f"/api/v1/events/{uuid.uuid4()}/publish"
    status, headers, body = call(gateway, publish, post=True)
    idp.check(is_problem(status, headers, body, 401) and headers.get("www-authenticate", "").startswith("Bearer"),
              "POST /api/v1/events/{id}/publish without a token gets 401 Problem Details with "
              "WWW-Authenticate: Bearer" + ("" if status == 401 else f" (got {status})"))

    status, headers, body = call(gateway, publish, rita, post=True)
    idp.check(is_problem(status, headers, body, 404) and problem(body).get("detail") == NOT_FOUND,
              "POST /api/v1/events/{id}/publish of an event Rita is not a member of gets the same 404 (US-11)"
              + ("" if status == 404 else f" (got {status})"))

    # US-09 (#91): suspend and reactivate are the FarolAdmin's, so Rita — who is no FarolAdmin, the only one
    # being the bootstrap account, which is not driven here — is refused by the role gate before any event is
    # read, and the smoke still writes nothing
    for operation in ("suspend", "reactivate"):
        path = f"/api/v1/events/{uuid.uuid4()}/{operation}"
        status, headers, body = call(gateway, path, post=True)
        idp.check(is_problem(status, headers, body, 401)
                  and headers.get("www-authenticate", "").startswith("Bearer"),
                  f"POST /api/v1/events/{{id}}/{operation} without a token gets 401 Problem Details with "
                  "WWW-Authenticate: Bearer" + ("" if status == 401 else f" (got {status})"))

        status, headers, body = call(gateway, path, rita, post=True)
        idp.check(is_problem(status, headers, body, 403)
                  and problem(body).get("detail") == "Only the FarolAdmin may do this.",
                  f"POST /api/v1/events/{{id}}/{operation} for a caller who is not the FarolAdmin gets 403 "
                  "(US-09)" + ("" if status == 403 else f" (got {status})"))

    # US-13 (#93): the close is the event's own EventAdmin's, so Rita — a member of no event — gets the same 404
    # as for an unknown one, and nothing is written
    close = f"/api/v1/events/{uuid.uuid4()}/close"
    status, headers, body = call(gateway, close, post=True)
    idp.check(is_problem(status, headers, body, 401) and headers.get("www-authenticate", "").startswith("Bearer"),
              "POST /api/v1/events/{id}/close without a token gets 401 Problem Details with "
              "WWW-Authenticate: Bearer" + ("" if status == 401 else f" (got {status})"))

    status, headers, body = call(gateway, close, rita, post=True)
    idp.check(is_problem(status, headers, body, 404) and problem(body).get("detail") == NOT_FOUND,
              "POST /api/v1/events/{id}/close of an event Rita is not a member of gets the same 404 (US-13)"
              + ("" if status == 404 else f" (got {status})"))

    # US-10 (#92): the edit is the event's own EventAdmin's and carries the version it read. Rita is a member of
    # no event, so the gateway and Events refuse it before any row is touched, and a body with no version never
    # reaches the use case at all
    edit = f"/api/v1/events/{uuid.uuid4()}"
    status, headers, body = send_json(gateway, "PATCH", edit + "?version=1", None, '{"name":"Queima 2028"}')
    idp.check(is_problem(status, headers, body, 401) and headers.get("www-authenticate", "").startswith("Bearer"),
              "PATCH /api/v1/events/{id} without a token gets 401 Problem Details with "
              "WWW-Authenticate: Bearer" + ("" if status == 401 else f" (got {status})"))

    status, headers, body = send_json(gateway, "PATCH", edit + "?version=1", rita, '{"name":"Queima 2028"}')
    idp.check(is_problem(status, headers, body, 404) and problem(body).get("detail") == NOT_FOUND,
              "PATCH /api/v1/events/{id} of an event Rita is not a member of gets the same 404 (US-10)"
              + ("" if status == 404 else f" (got {status})"))

    status, headers, body = send_json(gateway, "PATCH", edit, rita, '{"name":"Queima 2028"}')
    idp.check(is_problem(status, headers, body, 400),
              "PATCH /api/v1/events/{id} without ?version= gets 400 before the event is read (US-10 D3)"
              + ("" if status == 400 else f" (got {status})"))

    # US-19 uploads a map version; as the publish, it is only reachable on an event the caller is a member of
    maps = f"/api/v1/events/{uuid.uuid4()}/map-versions"
    status, headers, body = upload(gateway, maps)
    idp.check(is_problem(status, headers, body, 401) and headers.get("www-authenticate", "").startswith("Bearer"),
              "POST /api/v1/events/{id}/map-versions without a token gets 401 Problem Details with "
              "WWW-Authenticate: Bearer" + ("" if status == 401 else f" (got {status})"))

    status, headers, body = upload(gateway, maps, rita)
    idp.check(is_problem(status, headers, body, 404) and problem(body).get("detail") == NOT_FOUND,
              "POST /api/v1/events/{id}/map-versions of an event Rita is not a member of gets the same 404 "
              "(US-19)" + ("" if status == 404 else f" (got {status})"))

    status, headers, body = call(gateway, maps, rita, post=True)
    idp.check(status in (400, 415),
              "POST /api/v1/events/{id}/map-versions without a file part is refused before anything is stored "
              "(US-19)" + ("" if status in (400, 415) else f" (got {status})"))

    status, headers, body = call(gateway, f"/api/v1/events/{uuid.uuid4()}/map-versions/current", rita)
    idp.check(is_problem(status, headers, body, 404) and problem(body).get("detail") == NOT_FOUND,
              "an outsider gets the same 404 for the current venue map")

    # US-06 and US-07 (#61, #89): the two platform operations. Rita is no FarolAdmin — the only one is the
    # bootstrap account, which is not driven here — so both refuse her and the smoke still writes nothing.
    status, headers, body = call(gateway, "/api/v1/events")
    idp.check(is_problem(status, headers, body, 401) and headers.get("www-authenticate", "").startswith("Bearer"),
              "GET /api/v1/events without a token gets 401 Problem Details with WWW-Authenticate: Bearer"
              + ("" if status == 401 else f" (got {status})"))
    status, headers, body = call(gateway, "/api/v1/events", rita)
    idp.check(is_problem(status, headers, body, 403),
              "GET /api/v1/events for a caller who is not the FarolAdmin gets 403 (US-07)"
              + ("" if status == 403 else f" (got {status})"))

    status, headers, body = post_json(gateway, "/api/v1/events", None, NEW_EVENT)
    idp.check(is_problem(status, headers, body, 401),
              "POST /api/v1/events without a token gets 401 Problem Details"
              + ("" if status == 401 else f" (got {status})"))
    status, headers, body = post_json(gateway, "/api/v1/events", rita, NEW_EVENT)
    idp.check(is_problem(status, headers, body, 403),
              "POST /api/v1/events for a caller who is not the FarolAdmin gets 403 (US-06)"
              + ("" if status == 403 else f" (got {status})"))

    # US-20 (#69): the three point operations. They are reachable only on an event the caller is a member of and
    # on its current map version, so every one of them stops at the same 404 and the smoke still writes nothing.
    points = f"/api/v1/events/{uuid.uuid4()}/map-versions/1/points-of-interest"
    status, headers, body = send_json(gateway, "POST", points, None, NEW_POINT)
    idp.check(is_problem(status, headers, body, 401) and headers.get("www-authenticate", "").startswith("Bearer"),
              "POST a point of interest without a token gets 401 Problem Details with WWW-Authenticate: Bearer "
              "(US-20)" + ("" if status == 401 else f" (got {status})"))

    status, headers, body = send_json(gateway, "POST", points, rita, NEW_POINT)
    idp.check(is_problem(status, headers, body, 404) and problem(body).get("detail") == NOT_FOUND,
              "placing a point on an event Rita is not a member of gets the same 404 (US-20)"
              + ("" if status == 404 else f" (got {status})"))

    one_point = f"{points}/{uuid.uuid4()}"
    status, headers, body = send_json(gateway, "PATCH", one_point, rita, '{"name":"Posto norte"}')
    idp.check(is_problem(status, headers, body, 404) and problem(body).get("detail") == NOT_FOUND,
              "moving a point of an event Rita is not a member of gets the same 404 (US-20)"
              + ("" if status == 404 else f" (got {status})"))

    status, headers, body = send_json(gateway, "DELETE", one_point, rita)
    idp.check(is_problem(status, headers, body, 404) and problem(body).get("detail") == NOT_FOUND,
              "removing a point of an event Rita is not a member of gets the same 404 (US-20)"
              + ("" if status == 404 else f" (got {status})"))

    status, headers, body = send_json(gateway, "POST", points.replace("/map-versions/1/", "/map-versions/0/"),
                                      rita, NEW_POINT)
    idp.check(is_problem(status, headers, body, 400),
              "a map version that is not positive is refused before the use case (US-20)"
              + ("" if status == 400 else f" (got {status})"))

    status, headers, body = send_json(gateway, "POST", points, rita, NEW_POINT.replace("FirstAid", "Bar"))
    idp.check(is_problem(status, headers, body, 400),
              "a point type outside the contract's list is refused before the use case (US-20)"
              + ("" if status == 400 else f" (got {status})"))

    ok, out = psql(env_path, env, project, "SELECT count(*) FROM event")
    idp.check(events_before[0] and ok and out == events_before[1],
              "no event was created: the smoke still writes nothing (US-06)"
              + ("" if events_before[0] and ok and out == events_before[1] else f" ({events_before[1]}, then {out})"))

    ok, out = psql(env_path, env, project, "SELECT count(*) FROM point_of_interest")
    idp.check(points_before[0] and ok and out == points_before[1],
              "no point of interest was placed: the smoke still writes nothing (US-20)"
              + ("" if points_before[0] and ok and out == points_before[1] else f" ({points_before[1]}, then {out})"))

    # The upload writes on the events-maps volume as user 10001, and no story reaches that write before US-06, so
    # the only check the smoke can make is that the directory is there and writable (review of #253)
    ok, out = exec_in(env_path, project, "events", "sh", "-c",
                      "touch /var/lib/farol/maps/.probe && rm /var/lib/farol/maps/.probe")
    idp.check(ok, "the events service can write on FAROL_MAP_DIRECTORY (US-19)" + ("" if ok else f" (got {out})"))

    ok, out = psql(env_path, env, project,
                   "SELECT count(*) FROM flyway_schema_history WHERE version = '1' AND success")
    idp.check(ok and out == "1", "the events schema comes from Flyway (V1 applied)"
              + ("" if ok and out == "1" else f" (got {out})"))

    ok, detail = wait_consuming(env_path, project)
    idp.check(ok, "Events consumes events.auth-users-events as the events broker user"
              + ("" if ok else f" (got {detail})"))

    for failure in idp.failures:
        print(f"::error::{failure}")
    return 1 if idp.failures else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1] if len(sys.argv) > 1 else "infra/.env.example",
                  sys.argv[2] if len(sys.argv) > 2 else None))
