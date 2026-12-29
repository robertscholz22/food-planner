#!/usr/bin/env python3
"""Loads the app's Firestore rules into the running Firebase emulator (tools/firebase.sh serve) and prints a
connection code for it. Project "demo-family" only: it never talks to the cloud."""
import base64, json, pathlib, random, re, textwrap, urllib.request
root = pathlib.Path(__file__).resolve().parent.parent
src = (root / "shared/src/commonMain/kotlin/io/github/robertscholz22/foodplanner/data/share/ShareRules.kt").read_text()
join = "".join(random.choices("abcdefghijkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789", k=24))
rules = textwrap.dedent(re.search(r'return """\n(.*?)"""', src, re.S).group(1)).replace("${'$'}", "$").replace("$joinCode", join)
req = urllib.request.Request("http://127.0.0.1:8080/emulator/v1/projects/demo-family:securityRules", method="PUT",
    data=json.dumps({"rules": {"files": [{"content": rules}]}}).encode(), headers={"Content-Type": "application/json"})
urllib.request.urlopen(req, timeout=30).read()
wire = json.dumps({"p": "demo-family", "k": "fake-api-key", "j": join}, separators=(",", ":"))
print("myhealth-share:1:" + base64.urlsafe_b64encode(wire.encode()).decode().rstrip("="))
