#!/usr/bin/env python3
"""Layout checks for seed lessons that the validator doesn't do.

Usage:  python3 tools/check-lessons.py [slug-or-number ...]
        (no arguments: every lesson listed in seed/course.json)

Checks, following docs/lesson-guide.md section 4.5:
  - nodes inside the safe area (x 8-92, y 6-78; y up to 84 if the node never shows a value)
  - nodes not too close to each other
  - names <= 18 and values <= 24 characters
  - notes (not failures): message texts over 18 characters, worth a look in the browser
  - captions <= 230 characters
  - names and values of neighbouring nodes don't overlap, at every step
  - links in linkState exist, quiz "correct" in range
Exit code 1 if any problem is found.
"""
import json
import sys
from pathlib import Path

SEED = Path(__file__).resolve().parent.parent / "backend/src/main/resources/seed"
CHAR_WIDTH = 2.05  # scene x-units per character of label text


def problems(lesson):
    """Returns (problems, notes)."""
    out, notes = set(), set()
    s = lesson.get("scene")
    if not s:
        return out, notes
    nodes = {n["id"]: n for n in s["nodes"]}
    links = {a + "-" + b for a, b in s.get("links", [])}

    has_value = {k for k, n in nodes.items() if n.get("value")}
    for step in s["steps"]:
        has_value |= {k for k, v in step.get("value", {}).items() if v}
    for n in s["nodes"]:
        bottom = 78 if n["id"] in has_value else 84
        if not (6 <= n["y"] <= bottom and 8 <= n["x"] <= 92):
            out.add(f"node {n['id']} at {n['x']},{n['y']} is outside the safe area")
        if len(n.get("name", "")) > 18:
            out.add(f"name too long: '{n['name']}'")
    ids = list(nodes)
    for i, a in enumerate(ids):
        for b in ids[i + 1:]:
            A, B = nodes[a], nodes[b]
            if abs(A["x"] - B["x"]) < 18 and abs(A["y"] - B["y"]) < 22:
                out.add(f"nodes {a} and {b} are too close")

    state = {k: n.get("state", "ok") for k, n in nodes.items()}
    value = {k: n.get("value", "") or "" for k, n in nodes.items()}
    for i, step in enumerate([{}] + s["steps"]):
        where = f"step {i}" if i else "start"
        for m in step.get("messages", []):
            if len(m.get("text", "")) > 18:
                notes.add(f"{where}: long message: '{m['text']}'")
        for v in step.get("value", {}).values():
            if len(v) > 24:
                out.add(f"{where}: value too long: '{v}'")
        for k in step.get("linkState", {}):
            if k not in links:
                out.add(f"{where}: no such link '{k}'")
        if len(step.get("caption", "")) > 230:
            out.add(f"{where}: caption is {len(step['caption'])} characters")
        state.update(step.get("state", {}))
        value.update(step.get("value", {}))
        visible = [k for k in nodes if state[k] != "hidden"]
        for x, a in enumerate(visible):
            for b in visible[x + 1:]:
                A, B = nodes[a], nodes[b]
                if abs(A["y"] - B["y"]) >= 10:
                    continue
                dx = abs(A["x"] - B["x"])
                for kind, ta, tb in (("names", A["name"], B["name"]), ("values", value[a], value[b])):
                    need = (len(ta) + len(tb)) / 2 * CHAR_WIDTH + 2
                    if ta and tb and need > dx:
                        out.add(f"{where}: {kind} of {a}/{b} overlap ('{ta}' / '{tb}': need {need:.0f}, have {dx})")

    q = lesson.get("quiz")
    if q and not 1 <= q.get("correct", 0) <= len(q.get("answers", [])):
        out.add("quiz: 'correct' out of range (counts from 1)")
    return out, notes


def main(args):
    course = json.loads((SEED / "course.json").read_text())
    slugs = [s for ch in course["chapters"] for s in ch["lessons"]]
    if args:
        slugs = [s for s in slugs if any(s == a or s.startswith(a.zfill(2) + "-") for a in args)]
    bad = 0
    for slug in slugs:
        f = SEED / "lessons" / (slug + ".json")
        if not f.exists():
            print(f"{slug}: file missing"); bad += 1; continue
        try:
            p, n = problems(json.loads(f.read_text()))
        except (ValueError, KeyError, TypeError) as e:
            p, n = {f"cannot read: {e}"}, set()
        if p or n:
            bad += bool(p)
            print(slug)
            for line in sorted(p):
                print("   ", line)
            for line in sorted(n):
                print("    note:", line)
    print(f"{len(slugs)} lessons checked, {bad} with problems")
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
