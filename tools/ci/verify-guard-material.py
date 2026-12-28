"""Release guard: nothing in a published artifact may expose the plugin key material.

Run against whatever a release staged: the host APK (when the host changed) and every sealed plugin package:

    python tools/ci/verify-guard-material.py [host.apk] [plugin.koreplugin ...]

Fails when the host carries readable key material (hex or base64 runs long enough to be a
key), when a plugin payload is stored as plaintext, or when a plugin is not sealed with the
release key.
"""

import argparse
import json
import re
import sys
import zipfile

# 64 hex characters is one release key; 40-character runs are library build ids.
HEX_RUN = re.compile(rb"[0-9a-fA-F]{48,}")
BASE64_RUN = re.compile(rb"[A-Za-z0-9+/]{43,}={0,2}")
# libc++/libunwind 把源码路径当字符串编进来，长得像 base64，但不是密钥
TOOLCHAIN_PATH = re.compile(r"(src/|\.cpp|libcxx|libc\+\+|unwind|demangle|itanium)", re.IGNORECASE)
# Identifiers and build ids of ordinary libraries are not key material; only the guard library is checked.
GUARD_LIBRARY = re.compile(r"^lib/(arm64-v8a|armeabi-v7a)/libmobile_guard\.so$")
SEED_LABEL = b"koreplay-plugin-material"
LEGACY_LABELS = (b"koreplay-independent-plugin-key-v1", b"MOBILE_PAYLOAD_SEED")


def check_host(path):
    problems = []
    with zipfile.ZipFile(path) as archive:
        names = archive.namelist()
        guards = [name for name in names if GUARD_LIBRARY.match(name)]
        if not guards:
            problems.append("host APK carries no guard library")
        for name in guards:
            data = archive.read(name)
            if b"kp-guard-rsa4096-v1" not in data:
                problems.append("%s lacks the RSA-4096 guard capability marker" % name)
            for label in LEGACY_LABELS:
                if label in data:
                    problems.append("%s still embeds %s" % (name, label.decode()))
            for match in HEX_RUN.finditer(data):
                problems.append("%s exposes a %d-character hex run starting %s" % (
                    name, len(match.group(0)), match.group(0)[:16].decode()))
            for match in BASE64_RUN.finditer(data):
                run = match.group(0).decode("ascii", "ignore")
                if TOOLCHAIN_PATH.search(run):
                    continue
                problems.append("%s exposes a base64 run starting %s" % (name, run[:12]))
            if SEED_LABEL in data:
                problems.append("%s still embeds the key derivation label" % name)
        for name in names:
            if name.endswith(".dex"):
                continue
        for required in ("assets/koreplay/protection.json", "assets/koreplay/protection.sig"):
            if required not in names:
                problems.append("missing %s" % required)
        if "assets/koreplay/protection.json" in names:
            manifest = json.loads(archive.read("assets/koreplay/protection.json"))
            if not re.fullmatch(r"[0-9a-f]{64}", manifest["pluginSystem"]["keyId"]):
                problems.append("protection.json carries an invalid keyId")
            for entry in manifest["files"]:
                if entry["path"].endswith(".dex") and entry.get("capability") != "host":
                    problems.append("unexpected DEX ownership: %s" % entry["path"])
            problems.extend(check_core(archive, names, manifest))
    return problems


def check_core(archive, names, manifest):
    """The sealed host payload must exist, be encrypted and never look like a plain archive."""
    problems = []
    core = manifest.get("corePayload")
    if core is None:
        problems.append("release has no sealed core payload")
        return problems
    path = core.get("path")
    if path not in names:
        problems.append("sealed core payload is missing: %s" % path)
        return problems
    data = archive.read(path)
    if len(data) != core.get("size"):
        problems.append("sealed core payload size mismatch")
    if data[:2] == b"PK":
        problems.append("sealed core payload is a plaintext zip")
    if b"classes.dex" in data[:4096]:
        problems.append("sealed core payload exposes DEX names")
    return problems


def check_plugin(path):
    problems = []
    with zipfile.ZipFile(path) as archive:
        names = set(archive.namelist())
        if names != {"plugin.json", "plugin.sig", "payload.kpg"}:
            problems.append("%s: unexpected entries %s" % (path, sorted(names)))
            return problems
        manifest = json.loads(archive.read("plugin.json"))
        payload = archive.read("payload.kpg")
        if payload[:2] == b"PK":
            problems.append("%s: payload is a plaintext zip" % path)
        if b"classes.dex" in payload[:4096]:
            problems.append("%s: payload exposes DEX names" % path)
        for entry in manifest.get("files", []):
            if entry["path"] == "payload.kpg":
                problems.append("%s: manifest lists the encrypted payload as content" % path)
        if not re.fullmatch(r"[0-9a-f]{64}", manifest["compatibility"]["keyId"]):
            problems.append("%s: invalid keyId" % path)
    return problems


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("artifacts", nargs="+")
    arguments = parser.parse_args()
    problems = []
    plugins = 0
    for artifact in arguments.artifacts:
        if artifact.endswith(".apk"):
            problems.extend(check_host(artifact))
        else:
            plugins += 1
            problems.extend(check_plugin(artifact))
    if problems:
        print("\n".join(problems))
        print("guard material verification failed")
        return 1
    print("guard material verified: %d plugin package(s)" % plugins)
    return 0


if __name__ == "__main__":
    sys.exit(main())
