#!/usr/bin/env python3
"""Make a running Tikmetok match the seed files.

Usage:  python3 tools/sync-lessons.py [--dry-run]

For every chapter and lesson in seed/course.json it:
  - creates missing chapters and lessons,
  - moves lessons into their seed chapter,
  - OVERWRITES the content of existing lessons with the seed file,
  - publishes every lesson,
  - reorders chapters and lessons to match course.json.
It never deletes anything. Edits made only on the teacher page are lost
for lessons that also exist in the seed, so copy them into the seed first.

Settings (environment variables, defaults fit the local docker compose setup):
  TIKMETOK_URL      http://localhost:8080
  KEYCLOAK_URL      http://localhost:8081/realms/tikmetok
  TIKMETOK_USER     teacher
  TIKMETOK_PASSWORD teacher   (the demo user from keycloak/tikmetok-realm.json)
"""
import json
import os
import sys
import urllib.parse
import urllib.request
from pathlib import Path

SEED = Path(__file__).resolve().parent.parent / "backend/src/main/resources/seed"
APP = os.environ.get("TIKMETOK_URL", "http://localhost:8080") + "/api/admin"
KC = os.environ.get("KEYCLOAK_URL", "http://localhost:8081/realms/tikmetok")
DRY = "--dry-run" in sys.argv


def token():
    form = urllib.parse.urlencode({
        "grant_type": "password", "client_id": "tikmetok-web",
        "username": os.environ.get("TIKMETOK_USER", "teacher"),
        "password": os.environ.get("TIKMETOK_PASSWORD", "teacher")}).encode()
    with urllib.request.urlopen(KC + "/protocol/openid-connect/token", form) as r:
        return json.load(r)["access_token"]


TOKEN = token()


def call(method, path, body=None):
    if DRY and method != "GET":
        print("  would", method, path)
        return {"id": -1}
    req = urllib.request.Request(APP + path, method=method,
                                 data=None if body is None else json.dumps(body).encode(),
                                 headers={"Authorization": "Bearer " + TOKEN, "Content-Type": "application/json"})
    with urllib.request.urlopen(req) as r:
        text = r.read()
        return json.loads(text) if text else None


def chapters():
    return call("GET", "/course")["chapters"]


course = json.loads((SEED / "course.json").read_text())
current = chapters()
chapter_id = {c["title"]: c["id"] for c in current}
existing = {l["slug"]: l for c in current for l in c["lessons"]}
created = updated = 0

for ch in course["chapters"]:
    if ch["title"] not in chapter_id:
        chapter_id[ch["title"]] = call("POST", "/chapters", {"title": ch["title"]})["id"]
        print("chapter created:", ch["title"])
    for slug in ch["lessons"]:
        content = json.loads((SEED / "lessons" / (slug + ".json")).read_text())
        old = existing.get(slug)
        if not old:
            call("POST", "/lessons", {"chapterId": chapter_id[ch["title"]], "slug": slug, "content": content})
            created += 1
        else:
            if old["chapterId"] != chapter_id[ch["title"]]:
                call("PUT", f"/lessons/{slug}/chapter", {"chapterId": chapter_id[ch["title"]]})
            call("PUT", f"/lessons/{slug}", {"content": content})
            updated += 1
        if not (old and old.get("published")):
            call("PUT", f"/lessons/{slug}/published", {"published": True})
print(f"lessons created: {created}, updated: {updated}")

if DRY:
    sys.exit(0)

# order: move each item up until it reaches its seed position (moves swap neighbours)
titles = [c["title"] for c in course["chapters"]]
for i, t in enumerate(titles):
    for _ in range([c["title"] for c in chapters()].index(t) - i):
        call("POST", f"/chapters/{chapter_id[t]}/move", {"direction": -1})
for ch in course["chapters"]:
    for i, slug in enumerate(ch["lessons"]):
        order = [l["slug"] for c in chapters() if c["title"] == ch["title"] for l in c["lessons"]]
        for _ in range(order.index(slug) - i):
            call("POST", f"/lessons/{slug}/move", {"direction": -1})

final = chapters()
in_order = [c["title"] for c in final[:len(titles)]] == titles and all(
    [l["slug"] for l in c["lessons"]][:len(ch["lessons"])] == ch["lessons"]
    for c, ch in zip(final, course["chapters"]))
print("order matches course.json:", in_order)
