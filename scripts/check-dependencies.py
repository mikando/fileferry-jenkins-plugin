"""Check Jenkins core and all required HPI dependencies against Jenkins security warnings."""
import json
import re
from pathlib import Path
from urllib.request import urlopen
from zipfile import ZipFile


def manifest(path):
    with ZipFile(path) as archive:
        raw = archive.read("META-INF/MANIFEST.MF").replace(b"\r\n ", b"")
    return dict(line.split(": ", 1) for line in raw.decode().splitlines() if ": " in line)


plugin = manifest("target/fileferry.hpi")
if plugin["Short-Name"] != "fileferry" or not plugin["Plugin-Version"]:
    raise SystemExit("Unexpected plugin metadata")
versions = {"core": plugin["Jenkins-Version"]}
pending = [plugin]
while pending:
    parent = pending.pop()
    for dependency in parent.get("Plugin-Dependencies", "").split(","):
        if not dependency or ";resolution:=optional" in dependency:
            continue
        name, _ = dependency.split(":", 1)
        if name in versions:
            continue
        if not re.fullmatch(r"[\w.-]+", name):
            raise SystemExit("Invalid plugin name")
        dep = manifest(Path("target/test-classes/test-dependencies") / (name + ".hpi"))
        versions[name] = dep["Plugin-Version"]
        pending.append(dep)

with urlopen("https://updates.jenkins.io/current/update-center.actual.json", timeout=60) as response:
    warnings = json.load(response)["warnings"]
if not warnings or len(versions) < 5:
    raise SystemExit("Missing security data or dependencies")
affected = set()
for warning in warnings:
    name = warning["name"]
    if name not in versions:
        continue
    if not warning.get("versions") or any(
        re.fullmatch(v["pattern"], versions[name]) for v in warning["versions"]
    ):
        affected.add((name, versions[name], warning["url"]))
print("Checked", len(versions), "Jenkins components against", len(warnings), "security warnings.")
for finding in sorted(affected):
    print(*finding)
if affected:
    raise SystemExit("Review Jenkins security advisories before releasing.")
