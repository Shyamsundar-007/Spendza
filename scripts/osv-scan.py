#!/usr/bin/env python3
"""Fails if any library shipped in the release build has a known vulnerability in OSV (osv.dev)."""
import json, re, sys, urllib.request

deps = set()
for line in open(sys.argv[1]):
    m = re.search(r"--- ([\w.\-]+):([\w.\-]+)(?::([\w.\-]+))?(?: -> ([\w.\-]+))?", line)
    if m and (m.group(4) or m.group(3)):
        deps.add((f"{m.group(1)}:{m.group(2)}", m.group(4) or m.group(3)))
if len(deps) < 10:
    sys.exit("dependency list looks empty; refusing to report a clean scan")
deps = sorted(deps)
body = {"queries": [{"package": {"ecosystem": "Maven", "name": n}, "version": v} for n, v in deps]}
req = urllib.request.Request("https://api.osv.dev/v1/querybatch", json.dumps(body).encode(), {"Content-Type": "application/json"})
results = json.load(urllib.request.urlopen(req, timeout=60))["results"]
bad = [(d, [v["id"] for v in r["vulns"]]) for d, r in zip(deps, results) if r.get("vulns")]
print(f"checked {len(deps)} release dependencies")
for (n, v), ids in bad:
    print(f"::error::{n}:{v} {' '.join(ids)}")
sys.exit(1 if bad else 0)
