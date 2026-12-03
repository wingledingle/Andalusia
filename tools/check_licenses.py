#!/usr/bin/env python3
"""Fails if anything Silpa ships isn't Apache-2.0 or MIT (minus the documented exceptions).

Usage:  python3 tools/check_licenses.py        (run from the project root)
Reads the release runtime classpath from Gradle and each library's licence from its POM in the
local Gradle cache (follows parent POMs), so no network access is needed after a build.
"""
import glob, os, re, subprocess, sys, xml.etree.ElementTree as ET

ALLOWED = [r"apache", r"\bmit\b", r"mit license", r"the mit license"]
# Unavoidable exceptions, with the reason they're accepted.
EXCEPTIONS = {
    "com.google.android.gms": "Google Play services (AdMob, consent) - required to show Google ads",
    "com.google.android.ump": "Google User Messaging Platform - legally required ad-consent form",
    "com.android.billingclient": "Google Play Billing - the only way to sell the Pro upgrade on Play",
    "com.google.android.play": "Google Play libraries used by Play services",
    "com.google.protobuf": "Protocol Buffers (BSD-3-Clause) - required by MediaPipe; permissive, Apache-compatible",
    "com.google.firebase": "Firebase analytics shim pulled in by Google Mobile Ads",
    "com.google.android.datatransport": "Google data transport pulled in by Google Mobile Ads",
}
NS = "{http://maven.apache.org/POM/4.0.0}"
CACHE = os.path.expanduser("~/.gradle/caches/modules-2/files-2.1")

def deps():
    out = subprocess.run(["./gradlew", "-q", ":app:dependencies", "--configuration", "releaseRuntimeClasspath"],
                         capture_output=True, text=True).stdout
    found = set()
    for line in out.splitlines():
        m = re.search(r"--- ([\w.\-]+):([\w.\-]+):([\w.\-+]+)(?: -> ([\w.\-+]+))?", line)
        if m and not line.strip().endswith("(c)"):
            found.add((m.group(1), m.group(2), m.group(4) or m.group(3)))
    return sorted(found)

def pom(g, a, v):
    hits = glob.glob(f"{CACHE}/{g}/{a}/{v}/*/{a}-{v}.pom")
    return hits[0] if hits else None

def licenses(g, a, v, depth=0):
    p = pom(g, a, v)
    if not p or depth > 5: return []
    root = ET.parse(p).getroot()
    names = [e.text.strip() for e in root.iter() if e.tag in (NS + "name", "name") and e.text and _in_licenses(root, e)]
    if names: return names
    parent = root.find(NS + "parent")
    if parent is None: parent = root.find("parent")
    if parent is not None:
        f = lambda t: (parent.find(NS + t) if parent.find(NS + t) is not None else parent.find(t)).text
        return licenses(f("groupId"), f("artifactId"), f("version"), depth + 1)
    return []

def _in_licenses(root, el):
    for lic in list(root.iter(NS + "license")) + list(root.iter("license")):
        if el in list(lic): return True
    return False

bad, ok, excused = [], 0, []
for g, a, v in deps():
    if g.startswith("project"): continue
    lic = licenses(g, a, v)
    if lic and any(re.search(p, l, re.I) for p in ALLOWED for l in lic):
        ok += 1; continue
    reason = next((r for prefix, r in EXCEPTIONS.items() if g.startswith(prefix)), None)
    if reason: excused.append(f"{g}:{a}  ({', '.join(lic) or 'no licence in POM'}) - {reason}")
    else: bad.append(f"{g}:{a}:{v}  -> {', '.join(lic) or 'NO LICENCE FOUND'}")

print(f"Apache-2.0 / MIT: {ok} libraries")
print(f"Documented exceptions: {len(excused)}")
for e in excused: print("  ~ " + e)
if bad:
    print(f"NOT ALLOWED: {len(bad)}")
    for b in bad: print("  x " + b)
    sys.exit(1)
print("Licence check passed.")
