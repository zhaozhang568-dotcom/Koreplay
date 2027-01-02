#!/usr/bin/env python3
"""Verify the actual release APK before copying it into the upload directory."""
import hashlib
import json
import os
import re
import shutil
import subprocess
import zipfile
from pathlib import Path
import importlib.util

_protection_spec = importlib.util.spec_from_file_location("verify_protection", Path(__file__).with_name("verify-protection.py"))
_protection_module = importlib.util.module_from_spec(_protection_spec)
_protection_spec.loader.exec_module(_protection_module)


FLAVOR_ABIS = {
    "universal": {"armeabi-v7a", "arm64-v8a"},
    "java32": {"armeabi-v7a"},
    "java64": {"arm64-v8a"},
    "python32": {"armeabi-v7a"},
    "python64": {"arm64-v8a"},
}


def sdk_command(build_tools, name):
    if os.name == "nt":
        if name == "apksigner":
            java = Path(os.environ["JAVA_HOME"], "bin", "java.exe")
            return [str(java), "-jar", str(build_tools / "lib/apksigner.jar")]
        return [str(build_tools / (name + ".exe"))]
    return [str(build_tools / name)]


def verify_apk_contents(apk, flavor):
    expected_abis = FLAVOR_ABIS[flavor]
    with zipfile.ZipFile(apk) as archive:
        files = {entry.filename: entry for entry in archive.infolist() if not entry.is_dir()}
        protection = json.loads(archive.read("assets/koreplay/protection.json"))
        plugin_ids = {plugin["id"] for plugin in protection.get("plugins", [])}
        if not {"ui", "java", "quickjs", "node", "media3", "ijk"} <= plugin_ids:
            raise SystemExit("Release is missing standalone executable plugin packages")
        if any(name.startswith("assets/koreplay/plugins/") for name in files):
            raise SystemExit("Standalone plugin payloads must not be embedded in the base APK")
        native_files = {name: entry for name, entry in files.items() if name.startswith("lib/")}
        abis = {name.split("/")[1] for name in native_files}
        if abis != expected_abis or not any(
            re.fullmatch(r"lib/[^/]+/[^/]+\.so", name) and entry.file_size > 0
            for name, entry in native_files.items()
        ):
            raise SystemExit(f"APK native ABIs {sorted(abis)} do not match {flavor} ({sorted(expected_abis)})")

        has_python = "python" in plugin_ids
        if flavor.startswith("java"):
            if has_python:
                raise SystemExit("Java APK unexpectedly contains the Python runtime")
        else:
            # Chaquopy 17's Common.java and PythonTasks.kt define these runtime paths.
            build_json = "assets/chaquopy/build.json"
            python_version = protection.get("pythonVersion")
            if not isinstance(python_version, str) or not re.fullmatch(r"3\.\d+", python_version):
                raise SystemExit("Python APK has an invalid runtime version")
            for abi in expected_abis:
                matches = [plugin for plugin in protection["plugins"] if (plugin["id"], plugin["abi"]) == ("python", abi)]
                if len(matches) != 1:
                    raise SystemExit(f"Missing Python plugin for {abi}")
                python_files = {file["path"]: file for file in matches[0]["files"]}
                required = {build_json, "assets/chaquopy/bootstrap.imy", "assets/chaquopy/stdlib-common.imy",
                    f"assets/chaquopy/stdlib-{abi}.imy",
                    f"assets/chaquopy/bootstrap-native/{abi}/java/chaquopy.so",
                    f"lib/{abi}/libchaquopy_java.so",
                }
                missing = sorted(name for name in required if name not in python_files or python_files[name]["size"] == 0)
                if missing:
                    raise SystemExit(f"Python {abi} plugin is missing runtime files: {', '.join(missing)}")
                interpreter = f"lib/{abi}/libpython{python_version}.so"
                if interpreter not in files or files[interpreter].file_size == 0:
                    raise SystemExit(f"Python interpreter is missing from the APK native library directory: {interpreter}")
                if interpreter in python_files:
                    raise SystemExit(f"Python interpreter must remain in the APK native library directory: {interpreter}")
        if any(name.startswith(("assets/chaquopy/", "assets/nodejs/")) for name in files):
            raise SystemExit("Runtime assets leaked outside encrypted capability packs")
        clear_app_assets = [
            name for name in files
            if name.startswith("assets/")
            and not name.startswith(("assets/dexopt/", "assets/licenses/", "assets/koreplay/", "assets/home_themes/", "assets/festival_splash/", "assets/festival_bg/"))
        ]
        if clear_app_assets:
            raise SystemExit("Application assets leaked outside encrypted capability packs: " + ", ".join(sorted(clear_app_assets)))
    return sorted(abis)


def main():
    module = "app-mobile"
    flavor = os.environ["RELEASE_FLAVOR"]
    tag = os.environ["RELEASE_TAG"]
    if flavor not in FLAVOR_ABIS:
        raise SystemExit("Unsupported build flavor")
    if not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._-]{0,79}", tag):
        raise SystemExit("Invalid release tag")
    client = "mobile"
    expected_id = f"com.koreplay.{client}"
    apk_dir = Path(module, "build/outputs/apk", flavor, "release").resolve()
    metadata = json.loads((apk_dir / "output-metadata.json").read_text(encoding="utf-8"))
    elements = metadata["elements"]
    if metadata["applicationId"] != expected_id or len(elements) != 1:
        raise SystemExit("Unexpected APK application ID or output count")
    output_file = elements[0]["outputFile"]
    if not isinstance(output_file, str) or not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._-]*\.apk", output_file):
        raise SystemExit("APK output filename is not an allowed basename")
    apk = (apk_dir / output_file).resolve()
    if apk.parent != apk_dir or not apk.is_file() or not apk.stat().st_size:
        raise SystemExit("APK is missing, empty, or outside the expected output directory")
    build_tools = Path(os.environ["ANDROID_HOME"], "build-tools", os.environ["ANDROID_BUILD_TOOLS"])
    signature = subprocess.run(sdk_command(build_tools, "apksigner") + ["verify", "--verbose", "--print-certs", str(apk)], check=True, capture_output=True, text=True).stdout
    print(signature)
    certificates = re.findall(r"^Signer #\d+ certificate SHA-256 digest: ([0-9a-fA-F]{64})\s*$", signature, re.MULTILINE)
    if len(certificates) != 1:
        raise SystemExit("APK must have exactly one verified signing certificate")
    signing_certificate_sha256 = certificates[0].lower()
    protection = _protection_module.verify_protection(apk, signing_certificate_sha256)
    badging = subprocess.run(sdk_command(build_tools, "aapt") + ["dump", "badging", str(apk)], check=True, capture_output=True, text=True).stdout
    package = re.search(r"^package: name='([^']+)' versionCode='([^']+)' versionName='([^']+)'", badging, re.MULTILINE)
    if not package or package.group(1) != expected_id or "application-debuggable" in badging:
        raise SystemExit("APK manifest is not the expected non-debuggable release application")
    if str(elements[0]["versionCode"]) != package.group(2) or elements[0]["versionName"] != package.group(3):
        raise SystemExit("APK version does not match Gradle output metadata")
    expected_version = os.environ.get("EXPECTED_HOST_VERSION", "").strip()
    if expected_version and package.group(3) != expected_version:
        raise SystemExit(f"Expected APK versionName {expected_version}, got {package.group(3)}")
    abis = verify_apk_contents(apk, flavor)
    plugin_dir = Path(module, "build/outputs/mobile-plugins", flavor + "Release")
    plugin_paths = sorted(plugin_dir.glob("*/*/*.koreplugin"))
    expected_plugins = {"ui", "java", "quickjs", "node", "media3", "ijk"}
    if flavor.startswith("python") or flavor == "universal":
        expected_plugins.add("python")
    # Extension plugins: one per app-mobile/src/main/java/.../mobile/ext/<id> source package.
    extension_root = Path(module, "src/main/java/com/github/tvbox/osc/mobile/ext")
    expected_plugins |= {path.name for path in extension_root.iterdir() if path.is_dir()} if extension_root.is_dir() else set()
    if {(path.parent.parent.name, path.parent.name) for path in plugin_paths} != {
        (identity, abi) for identity in expected_plugins for abi in FLAVOR_ABIS[flavor]
    }:
        raise SystemExit("Standalone plugin package set is incomplete or unexpected")
    if any(path.stem != f"{path.parent.parent.name}-{path.parent.name}" for path in plugin_paths):
        raise SystemExit("Each standalone plugin must live in its own named directory")
    dist = Path(os.environ.get("RELEASE_OUTPUT_DIR", "dist"))
    dist.mkdir(parents=True, exist_ok=True)
    filename = f"Koreplay-{client}-{flavor}-{tag}.apk"
    destination = dist / filename
    shutil.copyfile(apk, destination)
    digest = hashlib.sha256(destination.read_bytes()).hexdigest()
    plugin_reports = []
    for plugin_path in plugin_paths:
        plugin = _protection_module.verify_plugin_package(plugin_path, signing_certificate_sha256)
        if plugin["pluginId"] in protection["pluginSystem"]["apis"]:
            _protection_module.match_plugin_catalog(plugin, protection)
        else:
            # Extensions are deliberately absent from the host catalog; check their contract instead.
            if plugin.get("kind") != "extension":
                raise SystemExit(f"Plugin {plugin['pluginId']} is neither built in nor an extension")
            _protection_module.check_plugin_compatibility(plugin, protection)
        if plugin["applicationId"] != expected_id or plugin["variant"] != flavor:
            raise SystemExit("Standalone plugin does not match the APK flavor")
        if int(plugin.get("builtWithHostVersion", plugin.get("hostVersionCode"))) != int(elements[0]["versionCode"]):
            raise SystemExit("Standalone plugin does not match the APK version")
        plugin_abis = plugin.get("abis", [])
        if plugin_abis and not set(plugin_abis) <= FLAVOR_ABIS[flavor]:
            raise SystemExit("Standalone plugin contains an ABI outside the APK ABI set")
        abi = plugin_abis[0]
        if (plugin["pluginId"], abi) != (plugin_path.parent.parent.name, plugin_path.parent.name):
            raise SystemExit("Plugin directory does not match its signed identity")
        plugin_destination = dist / "plugins" / plugin["pluginId"] / abi / plugin_path.name
        plugin_destination.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(plugin_path, plugin_destination)
        plugin_reports.append({"file": plugin_destination.relative_to(dist / "plugins").as_posix(),
                               "sha256": hashlib.sha256(plugin_destination.read_bytes()).hexdigest()})
    report = {"file": filename, "application_id": expected_id, "version_name": package.group(3), "version_code": int(package.group(2)), "flavor": flavor, "commit": os.environ["GITHUB_SHA"], "sha256": digest, "abis": abis, "signing_certificate_sha256": signing_certificate_sha256, "protected_capabilities": protection["capabilities"], "plugin_packages": [item["file"] for item in plugin_reports], "plugin_checksums": plugin_reports}
    (dist / f"{filename}.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8") as summary:
        summary.write(f"### {client} · {flavor}\n\nSigned APK: `{filename}`\n\nPackage: `{expected_id}` · version {package.group(3)} ({package.group(2)})\n\nABI: `{', '.join(abis)}`\n\nSigning certificate SHA-256: `{signing_certificate_sha256}`\n\nSHA-256: `{digest}`\n\n")
    print(f"Verified {filename} ({destination.stat().st_size:,} bytes)")


if __name__ == "__main__":
    main()
