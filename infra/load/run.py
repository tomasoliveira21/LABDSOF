"""Runs one k6 scenario of #282 against the running local stack and writes its evidence (README.md).

    python infra/load/run.py L3 --env infra/.env --project farol-load

1. Makes the accounts (Keycloak's Admin API, then a real login with PKCE for each), one published event with a map,
   and the members. It lengthens the realm's access tokens for the run: k6's virtual users cannot share the renewal of
   a refresh token, which works once. The stack is for the run only: take it down with `down --volumes` afterwards.
2. Puts the AI stub in WireMock: an answer after 2 to 5 s, or, in L5, a dropped connection.
3. Runs k6 in a container on the stack's network, and samples the CPU and memory of every container meanwhile.
4. Writes results/<scenario>-<time>.json: the machine, the commit, the limits, k6's summary, the restarts, and the
   NFR-06 and NFR-12 figures of Reports' own metrics. Also when a container or k6 did not survive the run.

Exit code 0 when every criterion holds. A trial (--scale, --hold, ...) is written with "trial": true and is not evidence.
Standard library only.
"""

from __future__ import annotations

import argparse
import concurrent.futures
import datetime
import json
import math
import os
import pathlib
import platform
import re
import secrets
import struct
import subprocess
import sys
import threading
import time
import urllib.parse
import urllib.request
import uuid
import zlib

HERE = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent / "tests"))
import account_smoke as acc  # noqa: E402 - path set above
import events_smoke as smoke  # noqa: E402
import identity_smoke as idp  # noqa: E402

K6 = "grafana/k6:1.4.0"
TARGET = 200  # NFR-05, reads a second
PER_ACCOUNT = 1.6  # requests a second: 96 a minute, under the gateway's 120
TOKEN_LIFE = 2 * 3600
SCENARIOS = ("L1", "L2", "L3", "L4", "L5")


def docker(*args: str, check: bool = True, **more) -> str:
    env = {**os.environ, "MSYS_NO_PATHCONV": "1"}
    return subprocess.run(["docker", *args], check=check, text=True, encoding="utf-8", stdout=subprocess.PIPE,
                          env=env, **more).stdout


def until(label: str, probe, seconds: float = 60) -> None:
    end = time.monotonic() + seconds
    while not probe():
        if time.monotonic() > end:
            sys.exit(f"gave up waiting: {label}")
        time.sleep(0.5)


def send(url: str, method: str, body: object, headers: dict[str, str]) -> tuple[int, str]:
    request = urllib.request.Request(url, method=method, headers={"Content-Type": "application/json", **headers},
                                     data=None if body is None else json.dumps(body).encode())
    try:
        with urllib.request.urlopen(request, timeout=60) as response:  # noqa: S310 - the local stack
            return response.status, response.read().decode()
    except urllib.error.HTTPError as error:
        return error.code, error.read().decode("utf-8", "replace")


class Stack:
    """The running stack, reached on 127.0.0.1: on Windows `localhost` first loses 2 s on IPv6."""

    def __init__(self, env_path: str):
        self.env = idp.read_env(env_path)
        host = self.env.get("PUBLIC_HOST", "localhost")
        port = self.env.get("KEYCLOAK_PORT", "8180")
        self.public = f"//{host}:{port}/"
        self.local = f"//127.0.0.1:{port}/"
        self.keycloak = f"http://127.0.0.1:{port}"
        self.gateway = f"http://127.0.0.1:{self.env.get('GATEWAY_PORT', '8080')}"
        self.wiremock = f"http://127.0.0.1:{self.env.get('WIREMOCK_PORT', '8090')}"
        self.redirect = f"http://{host}:{self.env.get('WEB_PORT', '3000')}/callback"

    def api(self, method: str, path: str, token: str, body: object = None) -> tuple[int, dict]:
        status, text = send(self.gateway + path, method, body, {"Authorization": f"Bearer {token}"})
        try:
            return status, json.loads(text) if text else {}
        except ValueError:
            return status, {}

    def login(self, email: str, password: str) -> str:
        verifier, challenge = idp.pkce_pair()
        session, status, action, _ = idp.start_login(self.keycloak, self.redirect, challenge)
        if action is None:
            raise RuntimeError(f"no login page ({status})")
        _, headers, _ = idp.request(session, action.replace(self.public, self.local),
                                    {"username": email, "password": password})
        query = urllib.parse.parse_qs(urllib.parse.urlparse(headers.get("Location", "")).query)
        token = acc.exchange(self.keycloak, self.redirect, query.get("code", [""])[0], verifier).get("access_token")
        if not token:
            raise RuntimeError(f"no token for {email}")
        return token


def png(width: int = 1600, height: int = 1000) -> bytes:
    """A map of a realistic size (about 300 KB): blocks of noise, as a plan does not compress to nothing."""
    rows = bytearray()
    for y in range(height):
        if y % 4 == 0:
            line = b"".join(secrets.token_bytes(1) * 4 for _ in range(width // 4))
        rows += b"\0" + line

    def chunk(kind: bytes, data: bytes) -> bytes:
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))

    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 0, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(bytes(rows))) + chunk(b"IEND", b""))


def upload_map(stack: Stack, path: str, token: str) -> int:
    boundary = uuid.uuid4().hex
    body = (f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="map.png"\r\n'
            "Content-Type: image/png\r\n\r\n").encode() + png() + f"\r\n--{boundary}--\r\n".encode()
    request = urllib.request.Request(stack.gateway + path, data=body, method="POST", headers={
        "Authorization": f"Bearer {token}", "Content-Type": f"multipart/form-data; boundary={boundary}"})
    with urllib.request.urlopen(request, timeout=60) as response:  # noqa: S310 - the local stack
        return json.loads(response.read())["version"]


def prepare(stack: Stack, count: int) -> dict:
    """The accounts, logged in and members of one published event with a map."""
    run = uuid.uuid4().hex[:8]
    password = secrets.token_urlsafe(18)
    realm = f"{stack.keycloak}/admin/realms/{idp.REALM}"
    status, _ = send(realm, "PUT", {"accessTokenLifespan": TOKEN_LIFE}, acc.admin_headers(stack.keycloak, stack.env))
    if status != 204:
        sys.exit(f"cannot set the token life for the run ({status})")

    farol_admin = stack.login(stack.env["FAROL_BOOTSTRAP_FAROL_ADMIN_EMAIL"], stack.env["FAROL_DEMO_PASSWORD"])
    start = datetime.date.today() + datetime.timedelta(days=30)
    event: dict = {}

    def create_event() -> bool:
        stack.api("GET", "/api/v1/me", farol_admin)
        status, body = stack.api("POST", "/api/v1/events", farol_admin, {
            "name": f"k6 {run}", "organiserName": "Farol load test",
            "dates": {"start": start.isoformat(), "end": (start + datetime.timedelta(days=1)).isoformat()}})
        event.update(body if status == 201 else {})
        return status == 201

    until("the FarolAdmin creates the event", create_event)
    path = f"/api/v1/events/{event['eventId']}"

    lock = threading.Lock()
    admin_token = {"headers": {}, "at": 0.0}

    def keycloak_admin() -> dict[str, str]:
        with lock:  # admin-cli's tokens live 60 s
            if time.monotonic() - admin_token["at"] > 40:
                admin_token.update(headers=acc.admin_headers(stack.keycloak, stack.env), at=time.monotonic())
            return admin_token["headers"]

    def account(index: int) -> dict:
        email = f"k6-{run}-{index}@farol.test"
        status, body = send(f"{realm}/users", "POST", {
            "username": email, "email": email, "emailVerified": True, "enabled": True, "firstName": "Load",
            "lastName": f"Test {index}", "credentials": [{"type": "password", "value": password, "temporary": False}],
        }, keycloak_admin())
        if status != 201:
            raise RuntimeError(f"user {index}: {status} {body}")
        token = stack.login(email, password)
        if stack.api("GET", "/api/v1/me", token)[0] != 200:
            raise RuntimeError(f"account {index}: no Farol account")
        return {"token": token, "userId": idp.claims(token)["sub"]}

    def join(one: dict) -> None:
        until("an account joins the event",
              lambda: stack.api("POST", f"{path}/members/me", one["token"])[0] in (200, 201))

    began = time.monotonic()
    admin = account(0)
    until("the FarolAdmin names the EventAdmin", lambda: stack.api(
        "POST", f"{path}/members", farol_admin, {"userId": admin["userId"], "role": "EventAdmin"})[0] == 201)
    until("the EventAdmin publishes", lambda: stack.api("POST", f"{path}/publish", admin["token"])[0] == 200)
    version = upload_map(stack, f"{path}/map-versions", admin["token"])
    extra = 22  # 20 watchers (SC6) and the 2 accounts that reach the limits (NFR-17)
    with concurrent.futures.ThreadPoolExecutor(12) as pool:
        accounts = list(pool.map(account, range(1, count + extra + 1)))
        list(pool.map(join, accounts))
    # Each service has its own copy of the members, filled in the order of the joins
    last = accounts[-1]["token"]
    for probe in ("/announcements", "/transport-options", "/help-requests?mine=true"):
        until(f"{probe} knows the last member", lambda p=probe: stack.api("GET", path + p, last)[0] == 200, 180)
    until("Reports knows the event is published", lambda: stack.api("GET", f"{path}/triage-status", admin["token"])[0]
          == 200)
    print(f"{len(accounts)} accounts ready in {time.monotonic() - began:.0f} s", flush=True)
    return {"run": {"eventId": event["eventId"], "mapVersion": version, "gateway": "http://gateway:8080",
                    "admin": admin, "watchers": accounts[count:count + 20], "limited": accounts[count + 20:]},
            "accounts": accounts[:count]}


def stub_ai(stack: Stack, drop: bool) -> None:
    answer = {"category": "Health", "priority": "High", "reason": "Fainted; needs first aid", "abstain": False}
    response = {"fault": "CONNECTION_RESET_BY_PEER"} if drop else {
        "status": 200, "jsonBody": {"message": {"role": "assistant", "content": json.dumps(answer)}, "done": True},
        "delayDistribution": {"type": "uniform", "lower": 2000, "upper": 5000}}
    status, body = send(f"{stack.wiremock}/__admin/mappings", "POST",
                        {"request": {"method": "POST", "url": "/api/chat"}, "response": response}, {})
    if status != 201:
        sys.exit(f"WireMock refused the AI stub: {status} {body}")


def ai_calls(stack: Stack) -> int:
    """The calls WireMock got as the AI; in its journal of the last 1,000 requests, so only 0 or not 0 means much."""
    return json.loads(send(f"{stack.wiremock}/__admin/requests/count", "POST",
                           {"method": "POST", "url": "/api/chat"}, {})[1])["count"]


def containers(project: str) -> dict[str, dict]:
    ids = docker("ps", "-q", "--filter", f"label=com.docker.compose.project={project}").split()
    found = {}
    for c in json.loads(docker("inspect", *ids)) if ids else []:
        host = c["HostConfig"]
        found[c["Config"]["Labels"]["com.docker.compose.service"]] = {
            "name": c["Name"].lstrip("/"), "image": c["Image"], "restarts": c["RestartCount"],
            "startedAt": c["State"]["StartedAt"], "health": c["State"].get("Health", {}).get("Status"), "memoryLimitMiB": host["Memory"] // 2**20,
            "cpuLimit": host["NanoCpus"] / 1e9 or None, "networks": list(c["NetworkSettings"]["Networks"]),
            "ports": sorted({int(p["HostPort"]) for bound in c["NetworkSettings"]["Ports"].values()
                             for p in bound or []})}
    return found


def not_ours(stack: Stack, running: dict[str, dict]) -> list[str]:
    """The addresses this script writes to that the project's own containers do not publish: another stack may have them."""
    return [f"{service} does not publish {url}" for service, url in (
        ("gateway", stack.gateway), ("keycloak", stack.keycloak), ("wiremock", stack.wiremock))
        if urllib.parse.urlparse(url).port not in running.get(service, {}).get("ports", [])]


class Sampler(threading.Thread):
    """docker stats every few seconds: the highest and mean CPU (100 % is one core) and memory of each container."""

    def __init__(self, names: list[str]):
        super().__init__(daemon=True)
        self.names, self.stop, self.samples = names, threading.Event(), {}

    def run(self) -> None:
        while not self.stop.wait(10):
            out = docker("stats", "--no-stream", "--format", "{{json .}}", *self.names, check=False,
                         stderr=subprocess.DEVNULL)
            for row in map(json.loads, out.splitlines()):
                used = row["MemUsage"].split("/")[0].strip()
                number, unit = re.fullmatch(r"([\d.]+)(\w+)", used).groups()
                mib = float(number) * {"B": 1 / 2**20, "KiB": 1 / 1024, "MiB": 1, "GiB": 1024}[unit]
                self.samples.setdefault(row["Name"], []).append((float(row["CPUPerc"].rstrip("%")), mib))

    def result(self) -> dict:
        return {name: {"cpuMaxPercent": max(c for c, _ in s), "cpuMeanPercent": round(sum(c for c, _ in s) / len(s), 1),
                       "memoryMaxMiB": round(max(m for _, m in s)), "samples": len(s)}
                for name, s in self.samples.items()}


def creates(reports: str) -> dict[str, float]:
    """Reports' own counters of the help-request creates (spec 282 D1, D2), since it started."""
    text = docker("exec", reports, "wget", "-q", "-O", "-", "http://127.0.0.1:8081/actuator/prometheus")
    totals = {"saved": 0.0, "within2s": 0.0, "failed": 0.0}
    for line in text.splitlines():
        if not (line.startswith("http_server_requests_seconds_") and 'method="POST"' in line
                and 'uri="/api/v1/events/{eventId}/help-requests"' in line):
            continue
        value = float(line.rsplit(" ", 1)[1])
        if line.startswith("http_server_requests_seconds_bucket"):
            if 'status="201"' in line and 'le="2.0"' in line:
                totals["within2s"] += value
        elif line.startswith("http_server_requests_seconds_count"):
            if 'status="201"' in line:
                totals["saved"] += value
            elif re.search(r'status="5\d\d"', line):
                totals["failed"] += value
    return totals


def slis(before: dict[str, float], after: dict[str, float] | None) -> dict | str:
    """NFR-06 and NFR-12 of the run, in the words of the dashboard's panels (spec 282 D3)."""
    if after is None:
        return "not available: Reports restarted, or was gone, and its counters with it"
    d = {k: after[k] - before[k] for k in after}
    tried = d["saved"] + d["failed"]
    return {"creates": d,
            "nfr06ShareWithin2s": round(d["within2s"] / d["saved"], 4) if d["saved"] >= 20 else "insufficient sample",
            "nfr12Successful": (round(d["saved"] / tried, 4) if tried >= 200 else
                                "insufficient sample" if tried else "no data")}


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("scenario", choices=SCENARIOS)
    parser.add_argument("--env", default="infra/.env")
    parser.add_argument("--project", default="farol-load")
    parser.add_argument("--k6-cpus", default="4", help="k6's CPU limit, so it does not take the stack's")
    parser.add_argument("--peak", type=int, default=TARGET,
                        help="reads a second: 200 is NFR-05, 1300 the design peak; under 200 is a trial")
    parser.add_argument("--scale", type=float, default=1, help="trial: a share of the design rates")
    parser.add_argument("--ramp", type=int, default=180, help="trial: seconds")
    parser.add_argument("--hold", type=int, default=600, help="trial: seconds")
    parser.add_argument("--step", type=int, default=120, help="trial: seconds of each L4 step")
    parser.add_argument("--smoke", type=int, default=60, help="trial: seconds of L1")
    args = parser.parse_args()
    trial = (args.scale, args.ramp, args.hold, args.step, args.smoke) != (1, 180, 600, 120, 60) \
        or args.peak < TARGET

    stack = Stack(args.env)
    before = containers(args.project)
    if wrong := not_ours(stack, before):  # before anything is written
        sys.exit(f"the Compose project {args.project} is not the stack of {args.env}: {'; '.join(wrong)}")
    peak = {"L1": 10, "L4": 3000}.get(args.scenario, args.peak) * args.scale
    state = HERE / ".state"  # holds tokens: ignored by git, and deleted below
    state.mkdir(exist_ok=True)
    k6 = f"farol-k6-{uuid.uuid4().hex[:8]}"
    try:
        (state / "run.json").write_text(json.dumps(prepare(stack, max(10, math.ceil(peak / PER_ACCOUNT)))))
        stub_ai(stack, drop=args.scenario == "L5")
        send(f"{stack.wiremock}/__admin/requests", "DELETE", None, {})  # so ai_calls counts this run's only
        counted = creates(before["reports"]["name"])
        sampler = Sampler([c["name"] for c in before.values()] + [k6])
        sampler.start()
        started = datetime.datetime.now(datetime.timezone.utc)
        values = {"SCENARIO": args.scenario, "PEAK": args.peak, "SCALE": args.scale, "RAMP_S": args.ramp, "HOLD_S": args.hold,
                  "STEP_S": args.step, "SMOKE_S": args.smoke}
        code = subprocess.run(
            ["docker", "run", "--rm", "--name", k6, "--network", before["gateway"]["networks"][0], "--user", "0",
             "--cpus", args.k6_cpus, "-v", f"{HERE}:/load:ro", "-v", f"{state}:/state",
             *(f"-e={k}={v}" for k, v in values.items()), K6, "run", "--quiet", "--no-usage-report", "/load/farol.js"],
            env={**os.environ, "MSYS_NO_PATHCONV": "1"}, check=False).returncode
        sampler.stop.set()
        sampler.join()
        after = containers(args.project)
        written = state / "summary.json"
        k6_result = json.loads(written.read_text(encoding="utf-8")) if written.exists() else {
            "failed": [f"k6 ended with {code} and no summary"], "summary": None}
        failed = k6_result["failed"]
        changed = [s for s in before if s not in after or after[s]["startedAt"] != before[s]["startedAt"]]
        if changed:
            failed.append(f"containers restarted or gone: {', '.join(changed)}")
        sick = [s for s, c in after.items() if c["health"] == "unhealthy"]
        if sick:
            failed.append(f"unhealthy after the run: {', '.join(sick)}")
        counters = None
        if "reports" not in changed:
            try:
                counters = creates(after["reports"]["name"])
            except subprocess.CalledProcessError:
                failed.append("Reports did not answer with its metrics")
        calls = None
        if args.scenario in ("L3", "L5") and "wiremock" not in changed:
            calls = ai_calls(stack)
            if not calls:  # without FAROL_AI_URL every request is Not triaged, and L5 would pass for nothing
                failed.append("the AI stub got no call: is FAROL_AI_URL=http://wiremock:8080 set?")
        if code not in (0, 99) and k6_result["summary"]:  # 99: a threshold failed, already in the list
            failed.append(f"k6 ended with {code}")
        info = json.loads(docker("info", "--format", "{{json .}}"))
        commit = subprocess.run(["git", "describe", "--always", "--dirty", "--abbrev=12"], cwd=HERE, text=True,
                                check=True, stdout=subprocess.PIPE).stdout.strip()
        result = {
            "scenario": args.scenario, "trial": trial, "parameters": values, "startedAt": started.isoformat(),
            "commit": commit, "passed": not failed, "failed": failed,
            "machine": {"processor": platform.processor(), "system": platform.platform(),
                        "dockerCpus": info["NCPU"], "dockerMemoryMiB": info["MemTotal"] // 2**20, "k6": K6,
                        "k6Cpus": args.k6_cpus, "k6OnTheSameMachine": True},
            "containers": after, "usage": sampler.result(),
            **({"sustainedPerSecond": k6_result["sustained"]} if "sustained" in k6_result else {}),
            "helpRequestSlis": slis(counted, counters), "aiStubCalls": calls,
            "k6": k6_result["summary"]}
    finally:
        for left in ("run.json", "summary.json"):
            (state / left).unlink(missing_ok=True)
    results = HERE / ("trials" if trial else "results")
    results.mkdir(exist_ok=True)
    out = results / f"{args.scenario}-{started:%Y%m%dT%H%M%SZ}.json"
    out.write_text(json.dumps(result, indent=1), encoding="utf-8")
    for line in failed:
        print(f"FAIL {line}")
    print(f"{args.scenario} {'passed' if not failed else 'FAILED'}{' (trial)' if trial else ''}: {out}")
    return 0 if not failed else 1


if __name__ == "__main__":
    sys.exit(main())
