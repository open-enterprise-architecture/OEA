#!/usr/bin/env python3
"""Generate the data of the response time measurement of the main window (REQ-225).

Change us-173-work-area-tabs, design D9. Works on a fresh local instance (setup not done yet, password login of
persons permitted by the operator: OEA_AUTH_PERSON_PASSWORD_ENABLED=true) and through the API only:

- the local system admin account, the starter package "TOGAF classic", one person each with the
  roles metamodel-admin and enterprise-architect, 50 persons with the role viewer
- 10,000 entities of the type Application Component; the first 500 by name, the ones the measurement selects, have a
  value for each of 50 properties, the others for 5; the batch endpoint takes 10 requests a minute, so this takes about
  three minutes unless oea.web.rate-limit.entity-batch-per-minute is higher
- a shared catalog of these entities and a diagram with 150 shapes

Prints what frontend/scripts/measure-main-window.mjs needs as JSON. Never run it against an instance in use.

Usage: python3 scripts/perf_seed.py --setup-token-file FILE [--url http://localhost:8080] > seed.json
"""

from __future__ import annotations

import argparse
import contextlib
import json
import secrets
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid
from pathlib import Path

from dev_seed import Api, ensure_second_factor, login

PACKAGE = "oea-starter-togaf-classic"
METATYPE = "Application Component"
PROPERTIES = 50
FULL = 500


class PerfApi(Api):
    """The client of the development seed with `If-Match` and an exit on an unexpected status."""

    def send(self, method: str, path: str, body: dict | None, etag: str) -> tuple[int, dict | list | None]:
        request = urllib.request.Request(self.base + path, data=json.dumps(body).encode(), method=method, headers={
            "Content-Type": "application/json", "Accept": "application/json, application/problem+json",
            "Cookie": f"__Host-OEA_SESSION={self.session}", "X-XSRF-TOKEN": self.csrf, "If-Match": etag})
        try:
            with urllib.request.urlopen(request, timeout=60) as response:
                raw = response.read()
                return response.status, json.loads(raw) if raw else None
        except urllib.error.HTTPError as error:
            return error.code, json.loads(error.read() or b"null")

    def must_send(self, method: str, path: str, body: dict | None, etag: str) -> None:
        status, answer = self.send(method, path, body, etag)
        if status >= 300:
            sys.exit(f"ERROR {method} {path}: HTTP {status} {json.dumps(answer)[:600]}")

    def expect(self, method: str, path: str, body: dict | None = None):
        status, answer, headers = self.call(method, path, body)
        while status == 429:  # the batch endpoint has a rate limit
            time.sleep(int(headers.get("Retry-After", 5)))
            status, answer, headers = self.call(method, path, body)
        if status >= 300:
            sys.exit(f"ERROR {method} {path}: HTTP {status} {json.dumps(answer)[:600]}")
        return answer, headers


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("--url", default="http://localhost:8080")
    parser.add_argument("--setup-token-file", required=True, type=Path)
    parser.add_argument("--entities", type=int, default=10_000)
    parser.add_argument("--readers", type=int, default=50)
    parser.add_argument("--shapes", type=int, default=150)
    args = parser.parse_args()
    host = urllib.parse.urlsplit(args.url).hostname
    if host not in ("localhost", "127.0.0.1", "::1"):
        parser.error("only a local instance is seeded")

    admin_password = "Perf-" + secrets.token_urlsafe(18) + "-1a"
    person_password = "Perf-" + secrets.token_urlsafe(18) + "-1a"
    email = "perf@oea.localhost"

    admin = PerfApi(args.url)
    admin.expect("POST", "/setup", {"setupToken": args.setup_token_file.read_text().strip(), "loginName": "admin",
                                    "password": admin_password, "instanceSlug": "perf"})
    login(admin, "admin", admin_password)
    ensure_second_factor_quietly(admin)
    change(admin, "/admin/settings/password-policy", {"personPasswordLogin": True})
    modeler = person(admin, args.url, "Perf Modeler", "perf-modeler@oea.localhost", person_password, "metamodel-admin")
    ensure_second_factor_quietly(modeler)  # the role is privileged and has no effect without one
    architect = person(admin, args.url, "Perf Architect", email, person_password, "enterprise-architect")

    modeler.expect("POST", f"/metamodel/starter-packages/{PACKAGE}/import")

    metatypes, _ = modeler.expect("GET", "/metamodel/metatypes")
    metatype = next(entry for entry in metatypes if entry["name"] == METATYPE)
    definitions = []
    for number in range(1, PROPERTIES + 1):
        definition, _ = modeler.expect("POST", "/metamodel/property-definitions",
                                     {"name": f"Measure {number:02d}", "dataType": "string"})
        _, headers = modeler.expect("GET", f"/metamodel/metatypes/{metatype['id']}")
        modeler.must_send("POST", f"/metamodel/metatypes/{metatype['id']}/property-mappings",
                          {"propertyDefId": definition["id"], "necessity": "optional", "sortOrder": 100 + number},
                          headers["ETag"])
        definitions.append(definition["id"])

    # the rate limit counts per person, so every reading session of the measurement is a person of its own
    readers = [f"perf-reader-{number}@oea.localhost" for number in range(1, args.readers + 1)]
    for number, reader in enumerate(readers, 1):
        person(admin, args.url, f"Perf Reader {number}", reader, person_password, "viewer")

    ids: list[int] = []
    while len(ids) < args.entities:
        start = len(ids)
        size = 100 if start < FULL else 500
        numbers = range(start + 1, min(start + size, args.entities) + 1)
        answer, _ = architect.expect("POST", "/entities/batch", {"atomic": True, "entities": [{
            "name": f"Application {number:05d}", "metatypeId": metatype["id"], "externalId": f"perf:{number}",
            "description": f"Generated for the measurement, number {number}",
            "properties": [{"propertyDefId": key, "value": f"value {number}-{at}"}
                           for at, key in enumerate(definitions if number <= FULL else definitions[:5], 1)]} for number in numbers]})
        ids += [item["id"] for item in answer["items"]]
        if len(ids) % 1000 == 0:
            print(f"{len(ids)} entities", file=sys.stderr)

    catalog, _ = architect.expect("POST", "/catalogs", {"name": "Applications", "scope": "instance",
                                                        "primaryMetatypeId": metatype["id"]})
    viewpoints, _ = architect.expect("GET", "/admin/viewpoints")
    diagram = draw(architect, viewpoints, ids[: args.shapes])
    print(json.dumps({"url": args.url, "loginName": email, "password": person_password,
                      "readers": readers, "catalogId": catalog["id"],
                      "diagramId": diagram, "entityIds": ids[:FULL]}))
    return 0


def change(admin: PerfApi, path: str, values: dict) -> None:
    current, headers = admin.expect("GET", path)
    admin.must_send("PUT", path, current | values, headers["ETag"])


def person(admin: PerfApi, url: str, name: str, email: str, password: str, role: str) -> PerfApi:
    """A person with a role and a password of its own, logged in."""
    created, _ = admin.expect("POST", "/admin/persons", {"name": name, "email": email})
    initial, _ = admin.expect("POST", f"/admin/persons/{created['id']}/password", {"generate": True})
    admin.expect("POST", f"/admin/persons/{created['id']}/role-assignments", {"roleId": role})
    api = PerfApi(url)
    login(api, email, initial["password"])
    api.expect("POST", "/me/password", {"currentPassword": initial["password"], "newPassword": password})
    login(api, email, password)
    return api


def draw(api: PerfApi, viewpoints: list[dict], ids: list[int]) -> str:
    """The diagram in the first viewpoint that shows the metatype."""
    problem = "no viewpoint"
    for viewpoint in viewpoints:
        diagram, _ = api.expect("POST", "/diagrams", {"name": f"Measurement {viewpoint['name']}"[:200],
                                                      "viewpointId": viewpoint["id"]})
        shapes = [{"id": str(uuid.uuid4()), "entityId": entity, "x": (at % 15) * 200, "y": (at // 15) * 120,
                   "width": 160, "height": 80} for at, entity in enumerate(ids)]
        status, answer = api.send("PUT", f"/views/diagrams/{diagram['id']}", {"shapes": shapes}, f'"{diagram["version"]}"')
        if status < 300:
            return diagram["id"]
        problem = f"HTTP {status} {json.dumps(answer)[:300]}"
    sys.exit(f"ERROR no viewpoint shows {METATYPE}: {problem}")


def ensure_second_factor_quietly(api: Api) -> None:
    """The secret of a throw-away account does not belong on standard output, which is the JSON."""
    with contextlib.redirect_stdout(sys.stderr):
        ensure_second_factor(api)


if __name__ == "__main__":
    sys.exit(main())
