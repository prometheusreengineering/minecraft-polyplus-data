#!/usr/bin/env python3
"""Takes PolyPlus's catalog out of a recording: catalog.py <published.jsonl> <cosmetics.json> <catalog.json>

Writes a JSON object of the catalog's groups as PolyPlus sent them, by "g" (grouped) or "c" and their id, since the two
kinds have ids of their own. A variant only cosmetics.json still has stays in its group.
"""
import json
import pathlib
import sys


def merge(known, groups):
    catalog = {}
    for group in groups:
        key = ("g" if group["grouped"] else "c") + str(group["id"])
        listed = {variant["id"] for variant in group["variants"]}
        gone = [variant for variant in known.get(key, {}).get("variants", []) if variant["id"] not in listed]
        catalog[key] = {**group, "variants": group["variants"] + gone}
    return catalog


def main(recording, known, out):
    known = pathlib.Path(known)
    known = json.loads(known.read_text(encoding="utf-8")) if known.exists() else {}
    with open(recording, encoding="utf-8") as lines:
        groups = [group for line in map(json.loads, lines)
                  if line.get("method") == "GET" and line.get("path", "").split("?")[0] == "/cosmetics"
                  for group in line["body"]["cosmetics"]]
    if not groups:
        sys.exit(f"{recording} has no catalog")
    catalog = merge(known, groups)
    pathlib.Path(out).write_text(json.dumps(catalog), encoding="utf-8")
    print(f"{len(catalog)} groups in PolyPlus's catalog")


if __name__ == "__main__":
    main(*sys.argv[1:])
