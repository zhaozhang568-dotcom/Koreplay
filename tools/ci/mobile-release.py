#!/usr/bin/env python3
"""Version changed mobile components and publish only their release artifacts."""
import argparse
import hashlib
import json
import shutil
import subprocess
from datetime import datetime
from pathlib import Path


ABIS = ("arm64-v8a", "armeabi-v7a")


def load_tool(name):
    import importlib.util
    spec = importlib.util.spec_from_file_location(name.replace("-", "_"), Path(__file__).with_name(name + ".py"))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def host_filename(version):
    return f"Koreplay-mobile-universal-v{version}.apk"


def plugin_filename(identity, abi, version):
    return f"{identity}-{abi}-v{version}.koreplugin"


def read_json(path):
    return json.loads(path.read_text(encoding="utf-8"))


def write_json(path, value):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def digest(value):
    encoded = json.dumps(value, sort_keys=True, separators=(",", ":"), ensure_ascii=False).encode()
    return hashlib.sha256(encoded).hexdigest()


def bump(version):
    """No version number may contain the digit 4; such values are skipped (1.0.4 -> 1.0.5, 1.4.0 -> 1.5.0)."""
    major, minor, patch = map(int, version.split("."))
    patch += 1
    while "4" in f"{major}.{minor}.{patch}":
        if "4" in str(major):
            major, minor, patch = major + 1, 0, 0
        elif "4" in str(minor):
            major, minor, patch = major, minor + 1, 0
        else:
            patch += 1
    return f"{major}.{minor}.{patch}"


def host_fingerprint(protection):
    """Fingerprint only APK content owned by the host capability."""
    host_files = sorted(
        ({key: item[key] for key in ("path", "size", "sha256")} for item in protection["files"]
         if item.get("capability", "host") == "host"),
        key=lambda item: item["path"],
    )
    return digest({
        "files": host_files,
        "hostApi": protection["pluginSystem"]["hostApi"],
        "exports": protection["pluginSystem"]["exports"],
        "imports": protection["pluginSystem"]["imports"],
        "resources": protection["pluginSystem"]["resources"],
    })


def fingerprints(stage):
    apks = sorted(stage.glob("*.apk"))
    if len(apks) != 1:
        raise ValueError(f"Expected one staged APK, found {len(apks)}")
    apk = apks[0]
    import sys
    sys.path.insert(0, str(Path(__file__).parent))
    import importlib.util
    spec = importlib.util.spec_from_file_location("verify_protection", Path(__file__).with_name("verify-protection.py"))
    verifier = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(verifier)
    with __import__("zipfile").ZipFile(apk) as archive:
        protection = json.loads(archive.read("assets/koreplay/protection.json"))
    host_fp = host_fingerprint(protection)
    plugins = {}
    paths = sorted((stage / "plugins").glob("*/*/*.koreplugin"))
    builtin = {(identity, abi) for identity in protection["pluginSystem"]["apis"] for abi in ABIS}
    found = {(path.parent.parent.name, path.parent.name) for path in paths}
    # Extensions are not named in the host catalog; each one must still ship for every ABI.
    extension_ids = {identity for identity, _ in found} - set(protection["pluginSystem"]["apis"])
    expected = builtin | {(identity, abi) for identity in extension_ids for abi in ABIS}
    if found != expected:
        raise ValueError(f"Staged plugin inventory mismatch: expected {sorted(expected)}, got {sorted(found)}")
    for path in paths:
        plugin = verifier.verify_plugin_package(path, protection["signerSha256"])
        if plugin["pluginId"] in extension_ids:
            if plugin.get("kind") != "extension":
                raise ValueError(f"Plugin {plugin['pluginId']} is not in the host catalog and is not an extension")
            verifier.check_plugin_compatibility(plugin, protection)
        else:
            verifier.match_plugin_catalog(plugin, protection)
        key = f"{plugin['pluginId']}/{plugin['abis'][0]}"
        content = plugin.get("contentSha256")
        if not isinstance(content, str) or len(content) != 64:
            raise ValueError(f"Plugin {key} has no content digest; rebuild with the current sealing task")
        plugins[key] = {
            # DEX layout and generated class names vary with unrelated code; compare what the plugin runs.
            "fingerprint": digest({"content": content, "compatibility": plugin["compatibility"]}),
            "path": path.relative_to(stage).as_posix(),
        }
    return apk.name, protection, host_fp, plugins


def component_versions(versions, identity):
    """Built-in plugins and extensions are versioned in separate tables of versions.json."""
    if identity in versions["plugins"]:
        return versions["plugins"][identity]["versions"]
    return versions.setdefault("extensions", {})[identity]["versions"]


def with_new_extensions(current, plugins):
    """A newly added extension starts at 1.0.0 without a migration; built-in plugins still need one."""
    versions = json.loads(json.dumps(current))
    new = [key.split("/") for key in plugins if key.split("/")[0] not in versions["plugins"]]
    if not new:
        return versions
    extensions = versions.setdefault("extensions", {})
    versions.setdefault("extensionApi", 1)
    for identity, abi in new:
        extensions.setdefault(identity, {"versions": {}})["versions"].setdefault(abi, "1.0.0")
    return versions


def calculate_plan(current, baseline, host_fp, plugins, apk_name, reused_plugins=(), required_plugins=()):
    current = with_new_extensions(current, plugins)
    versions = json.loads(json.dumps(current))
    changed_plugins = []
    host_changed = baseline is None or baseline["hostFingerprint"] != host_fp
    if host_changed and baseline is not None:
        versions["hostVersion"] = bump(current["hostVersion"])
    for key, candidate in plugins.items():
        old = baseline["plugins"].get(key) if baseline else None
        if key not in reused_plugins and (key in required_plugins or old is None or old["fingerprint"] != candidate["fingerprint"]):
            identity, abi = key.split("/")
            if old is not None:
                component_versions(versions, identity)[abi] = bump(component_versions(current, identity)[abi])
            changed_plugins.append(key)
    if baseline:
        builtin = lambda keys: {key for key in keys if key.split("/")[0] in current["plugins"]}
        if builtin(plugins) != builtin(baseline["plugins"]):
            raise ValueError("Plugin inventory changed; add/remove components through an explicit migration")
    return {
        "apk": apk_name,
        "hostFingerprint": host_fp,
        "hostChanged": host_changed,
        "plugins": plugins,
        "changedPlugins": changed_plugins,
        "reusedPlugins": sorted(reused_plugins),
        "versions": versions,
        "requiresRebuild": versions != current,
        "initialized": baseline is None,
    }


def check_installed_ui(verifier, ui, host, *, pinned=False):
    """A host-only upgrade must still load the signed UI users already have."""
    system = host["pluginSystem"]
    contract = ui["compatibility"]
    if not pinned and system["apis"]["ui"] > contract["pluginApi"]:
        return  # An explicit UI protocol migration can require updating both.
    abi = ui["abis"][0]
    try:
        verifier.check_plugin_compatibility(ui, host)
        # The signed manifest authenticates guardSha256 and GCM authenticates it as AAD.
        # A newer guard can therefore decrypt an older package while retaining its original AAD.
    except ValueError as error:
        details = []
        for label, needed, offered in (
            ("UI -> host", contract["imports"].get("host"), system["exports"]),
            ("host -> UI", system["imports"].get("ui"), contract["exports"]),
            ("UI resources", contract.get("resources"), system.get("resources")),
        ):
            if needed:
                missing = verifier.missing_symbols(needed, offered)
                if missing:
                    details.append(f"{label}: {len(missing)} missing; " + ", ".join(sorted(missing)[:3]))
        raise ValueError(f"Host upgrade breaks released UI {ui['pluginVersion']} ({abi}): {error}. "
                         + "; ".join(details)) from error


def reuse_context(root, stage, published, baseline, current, protection, plugins, dist):
    inputs = load_tool("plugin-inputs")
    source_inputs = inputs.fingerprint_plugins(root)
    prior_inputs = {}
    if baseline:
        if baseline.get("sourceFingerprintScheme") == inputs.INPUT_SCHEME:
            prior_inputs = {key: value.get("sourceFingerprint") for key, value in baseline["plugins"].items()}
        elif baseline.get("sourceCommit"):
            # Bootstrap from the source of the actual published release, never
            # from today's checkout: migration itself must not bump versions.
            prior_inputs = inputs.fingerprint_plugins(root, baseline["sourceCommit"])
        else:
            raise ValueError("Published baseline has no source commit; restore it from its release tag")
    eligible = {key for key in plugins if key in source_inputs and source_inputs[key] == prior_inputs.get(key)}
    if baseline:
        # Check the real packages users will keep for every unchanged component,
        # including their guard binding and dependencies on reused players.
        eligible.update(key for key, item in plugins.items()
                        if baseline["plugins"].get(key, {}).get("fingerprint") == item["fingerprint"])
    verifier = load_tool("verify-protection")
    for path in load_tool("restore-release-baseline").supported_ui(root, dist, published):
        ui = verifier.verify_plugin_package(path, protection["signerSha256"])
        check_installed_ui(verifier, ui, protection, pinned=True)
    candidates = {key: verifier.verify_plugin_package(stage / item["path"], protection["signerSha256"])
                  for key, item in plugins.items()}
    old = {}
    # Users upgrade the APK before updating any installed plugins.
    for key in sorted((baseline or {}).get("plugins", {})):
        identity, abi = key.split("/")
        version = component_versions(current, identity)[abi]
        path = published / plugin_filename(identity, abi, version)
        manifest = verifier.verify_plugin_package(path, protection["signerSha256"])
        if (manifest["pluginId"], manifest["abis"], manifest["pluginVersion"]) != (identity, [abi], version):
            raise ValueError(f"Published package does not match baseline: {key}/{version}")
        # The state describes the package we keep, not an unpublished rebuild.
        content = manifest.get("contentSha256")
        if not content:
            # Old signed packages cannot be rewritten to add a field. Use the
            # content report computed from their decrypted payload in migration.
            report = read_json(published / "content-digests.json")
            if report.get("signerSha256") != protection["signerSha256"]:
                raise ValueError("Published content digest report has a different signer")
            content = report["plugins"][key]
        fingerprint = digest({"content": content, "compatibility": manifest["compatibility"]})
        if fingerprint != baseline["plugins"][key]["fingerprint"]:
            raise ValueError(f"Published package fingerprint disagrees with baseline: {key}")
        old[key] = manifest
        if identity == "ui":
            check_installed_ui(verifier, manifest, protection, pinned=True)
        else:
            try:
                verifier.check_plugin_compatibility(manifest, protection)
            except ValueError as error:
                raise ValueError(f"Host upgrade breaks installed {key} {version}: {error}") from error
    reuse = load_tool("plugin-reuse")
    reused, decisions = reuse.select_plugins(protection, candidates, old, eligible, verifier)
    selected = {key: old[key] if key in reused else candidate for key, candidate in candidates.items()}
    reuse.check_rolling_upgrade(old, selected, verifier)
    for key in source_inputs.keys() & plugins.keys():
        decisions.setdefault(key, "initial-release" if not baseline else "plugin-inputs-changed")
    source_commit = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=root, text=True).strip()
    return {"sourceFingerprintScheme": inputs.INPUT_SCHEME, "sourceInputs": source_inputs,
            "sourceCommit": source_commit, "reusedPlugins": reused, "pluginDecisions": decisions,
            "requiredPluginUpdates": sorted(eligible - set(reused)),
            "ignoredBuildDrift": [key for key in reused if plugins[key]["fingerprint"] != baseline["plugins"][key]["fingerprint"]]}


def plan(args):
    root = args.root.resolve()
    dist = args.dist.resolve()
    stage = args.stage.resolve()
    seed = read_json(root / "tools/plugin-api/versions.json")
    current_path = dist / "versions.json"
    current = read_json(current_path) if current_path.exists() else seed
    baseline_path = dist / "baseline/state.json"
    baseline = read_json(baseline_path) if baseline_path.exists() else None
    apk_name, protection, host_fp, plugins = fingerprints(stage)
    context = reuse_context(root, stage, args.published.resolve(), baseline, current, protection, plugins, dist) if args.published else {}
    plan_data = calculate_plan(current, baseline, host_fp, plugins, apk_name,
                               context.get("reusedPlugins", ()), context.get("requiredPluginUpdates", ()))
    plan_data.update(context)
    write_json(root / "build/mobile-release-plan.json", plan_data)
    write_json(root / "build/mobile-release-versions.json", plan_data["versions"])
    print(json.dumps({key: plan_data[key] for key in ("hostChanged", "changedPlugins", "reusedPlugins", "requiresRebuild", "initialized", "versions")}, ensure_ascii=False))
    for key, decision in plan_data.get("pluginDecisions", {}).items():
        print(f"PLUGIN_DECISION {key}: {decision}")


def restore_state(args):
    root, dist = args.root.resolve(), args.dist.resolve()
    state_path = args.state_file.resolve() if args.state_file else root / "tools/plugin-api/release-baseline.json"
    if not state_path.is_file():
        raise ValueError(f"Release baseline is missing: {state_path}")
    payload = read_json(state_path)
    if "baseline" in payload and "versions" in payload:
        baseline, versions = payload["baseline"], payload["versions"]
    else:
        baseline = payload
        versions = read_json(root / "tools/plugin-api/versions.json")
    write_json(dist / "versions.json", versions)
    write_json(dist / "baseline/state.json", baseline)
    print(f"Restored release baseline from {state_path}")


def initialize_state(args):
    root, dist = args.root.resolve(), args.dist.resolve()
    versions = read_json(root / "tools/plugin-api/versions.json")
    write_json(dist / "versions.json", versions)
    baseline_state = dist / "baseline/state.json"
    if baseline_state.exists():
        baseline_state.unlink()
    print("Initialized fresh component versions without a prior fingerprint baseline")


def publish(args):
    root, dist, stage = args.root.resolve(), args.dist.resolve(), args.stage.resolve()
    plan_data = read_json(root / "build/mobile-release-plan.json")
    apk_name, protection, host_fp, plugins = fingerprints(stage)
    if apk_name != plan_data["apk"] or host_fp != plan_data["hostFingerprint"] or plugins != plan_data["plugins"]:
        raise ValueError("Staged artifacts changed after version planning; rebuild and plan again")
    baseline_path = dist / "baseline/state.json"
    previous = read_json(baseline_path) if baseline_path.exists() else None
    if "sourceInputs" in plan_data:
        if not args.published:
            raise ValueError("Publishing this plan requires its verified published plugin inventory")
        current = read_json(dist / "versions.json")
        context = reuse_context(root, stage, args.published.resolve(), previous, current, protection, plugins, dist)
        if any(context[key] != plan_data[key] for key in context):
            raise ValueError("Plugin inputs or reuse selection changed after planning")
    versions = plan_data["versions"]
    if protection.get("releaseVersion") != versions["hostVersion"]:
        raise ValueError("APK host version does not match release plan")
    for path in (stage / "plugins").glob("*/*/*.koreplugin"):
        import sys
        sys.path.insert(0, str(Path(__file__).parent))
        import importlib.util
        spec = importlib.util.spec_from_file_location("verify_protection", Path(__file__).with_name("verify-protection.py"))
        verifier = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(verifier)
        plugin = verifier.verify_plugin_package(path, protection["signerSha256"])
        identity, abi = plugin["pluginId"], plugin["abis"][0]
        if plugin["pluginVersion"] != component_versions(versions, identity)[abi]:
            raise ValueError(f"Plugin version mismatch: {identity}/{abi}")

    market_report = None
    if getattr(args, "published", None):
        # Only report on artifacts users actually have or will receive. Rebuilt
        # copies of reused components must not stand in for the published bytes.
        published = args.published.resolve()
        market = load_tool("market-compatibility")
        hosts = [stage / apk_name] if plan_data["hostChanged"] else []
        packages = [stage / plugins[key]["path"] for key in plan_data["changedPlugins"]]
        if previous:
            name = host_filename(previous["hostVersion"])
            old_apk = published / name
            if not old_apk.is_file():
                old_apk = dist / "baseline" / name
            if not old_apk.is_file():
                raise ValueError(f"Compatibility report needs the original baseline APK: {name}")
            old_host = market.verifier().verify_protection(old_apk, market.release_certificate())
            if old_host["releaseVersion"] != previous["hostVersion"] or host_fingerprint(old_host) != previous["hostFingerprint"]:
                raise ValueError(f"Baseline APK differs from the recorded release: {name}")
            hosts.append(old_apk)
            packages.extend(published / plugin_filename(*key.split("/"), entry["version"])
                            for key, entry in previous["plugins"].items())
        packages.extend(load_tool("restore-release-baseline").supported_ui(root, dist, published))
        market_report = market.make_report(hosts, packages)

    stamp = datetime.now().strftime("%Y%m%d-%H%M%S")
    release = dist / "releases" / stamp
    release.mkdir(parents=True, exist_ok=False)
    baseline_dir = dist / "baseline"
    baseline_dir.mkdir(parents=True, exist_ok=True)
    copied = []
    if plan_data["hostChanged"]:
        target_apk = host_filename(versions["hostVersion"])
        shutil.copy2(stage / apk_name, release / target_apk)
        for old_apk in baseline_dir.glob("Koreplay-mobile-universal-v*.apk"):
            if old_apk.name != target_apk:
                old_apk.unlink()
        shutil.copy2(stage / apk_name, baseline_dir / target_apk)
        copied.append(target_apk)
    for key in plan_data["changedPlugins"]:
        plugin = plugins[key]
        source = stage / plugin["path"]
        identity, abi = key.split("/")
        version = component_versions(versions, identity)[abi]
        destination = release / "plugins" / identity / abi / plugin_filename(identity, abi, version)
        destination.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(source, destination)
        baseline_plugin = baseline_dir / "plugins" / identity / abi / plugin_filename(identity, abi, version)
        baseline_plugin.parent.mkdir(parents=True, exist_ok=True)
        for old_plugin in baseline_plugin.parent.glob(f"{identity}-{abi}-v*.koreplugin"):
            if old_plugin.name != baseline_plugin.name:
                old_plugin.unlink()
        shutil.copy2(source, baseline_plugin)
        copied.append(destination.relative_to(release).as_posix())
    write_json(dist / "versions.json", versions)
    state = {
        "fingerprintScheme": "content-v1",
        "hostFingerprintScheme": "host-content-v1",
        "hostFingerprint": host_fp,
        "hostVersion": versions["hostVersion"],
        "plugins": {key: {"fingerprint": item["fingerprint"], "version": component_versions(versions, key.split("/")[0])[key.split("/")[1]]} for key, item in plugins.items()},
    }
    for key in plan_data.get("reusedPlugins", []):
        # Never replace a released fingerprint with bytes we did not publish.
        state["plugins"][key] = dict(previous["plugins"][key])
    if "sourceInputs" in plan_data:
        state["sourceCommit"] = plan_data["sourceCommit"]
        state["sourceFingerprintScheme"] = plan_data["sourceFingerprintScheme"]
        for key, fingerprint in plan_data["sourceInputs"].items():
            if key in state["plugins"]:
                state["plugins"][key]["sourceFingerprint"] = fingerprint
    write_json(baseline_dir / "state.json", state)
    state_asset = release / "mobile-release-state.json"
    write_json(state_asset, {"versions": versions, "baseline": state})
    release_meta = {
        "releaseVersion": versions["hostVersion"],
        "changedHostContent": plan_data["hostChanged"],
        "changedPlugins": [{"id": key.split("/")[0], "abi": key.split("/")[1],
                             "version": component_versions(versions, key.split("/")[0])[key.split("/")[1]]} for key in plan_data["changedPlugins"]],
        "files": copied,
        "reusedPlugins": plan_data.get("reusedPlugins", []),
        "pluginDecisions": plan_data.get("pluginDecisions", {}),
        "ignoredBuildDrift": plan_data.get("ignoredBuildDrift", []),
    }
    if market_report is not None:
        release_meta["compatibilityReport"] = "market-compatibility.json"
        write_json(release / release_meta["compatibilityReport"], market_report)
    write_json(release / "release.json", release_meta)
    checksums = []
    for relative in copied:
        path = release / relative
        checksums.append(f"{hashlib.sha256(path.read_bytes()).hexdigest()}  {relative}")
    checksums.append(f"{hashlib.sha256(state_asset.read_bytes()).hexdigest()}  {state_asset.name}")
    if market_report is not None:
        name = release_meta["compatibilityReport"]
        checksums.append(f"{market.sha256(release / name)}  {name}")
    (release / "SHA256SUMS").write_text("\n".join(checksums) + ("\n" if checksums else ""), encoding="utf-8")
    print(f"RELEASE_DIR={release}")
    print(f"FILES_CHANGED={len(copied)}")


def write_notes(args):
    release = args.release.resolve()
    metadata = read_json(release / "release.json")
    lines = [f"Mobile release `{args.tag}`.\n\n", "Changed installable packages:\n"]
    if metadata["changedHostContent"]:
        lines.append(f"- Host APK: `Koreplay-mobile-universal-v{metadata['releaseVersion']}.apk`\n")
    for plugin in metadata["changedPlugins"]:
        filename = plugin_filename(plugin["id"], plugin["abi"], plugin["version"])
        lines.append(f"- `{plugin['id']}` ({plugin['abi']}): `{filename}`\n")
    if not metadata["changedHostContent"] and not metadata["changedPlugins"]:
        lines.append("- No host or plugin binaries changed.\n")
    lines.extend(["\n`mobile-release-state.json` records the fingerprints and versions used as the next build baseline.\n"])
    (release / "release-notes.md").write_text("".join(lines), encoding="utf-8")


def migrate_names(args):
    dist = args.dist.resolve()
    versions = read_json(dist / "versions.json")
    baseline = dist / "baseline"
    old_host = baseline / "host.apk"
    new_host = baseline / host_filename(versions["hostVersion"])
    if old_host.exists():
        old_host.replace(new_host)
    for identity, info in versions["plugins"].items():
        for abi, version in info["versions"].items():
            folder = baseline / "plugins" / identity / abi
            old_plugin = folder / f"{identity}-{abi}.koreplugin"
            new_plugin = folder / plugin_filename(identity, abi, version)
            if old_plugin.exists():
                old_plugin.replace(new_plugin)
    for release in (dist / "releases").iterdir():
        if not release.is_dir():
            continue
        meta_path = release / "release.json"
        if not meta_path.is_file():
            continue
        meta = read_json(meta_path)
        old_files = meta.get("files", [])
        new_files = []
        for relative in old_files:
            old_path = release / relative
            if relative.endswith(".apk") and "-stage-" in relative:
                target_name = host_filename(meta["releaseVersion"])
                new_path = old_path.with_name(target_name)
            elif relative.endswith(".koreplugin"):
                parts = Path(relative).parts
                identity, abi = parts[-3], parts[-2]
                version = versions["plugins"][identity]["versions"][abi]
                expected_name = plugin_filename(identity, abi, version)
                if old_path.name != expected_name:
                    new_path = old_path.with_name(expected_name)
                else:
                    new_path = old_path
            else:
                new_path = old_path
            if old_path.exists() and new_path != old_path:
                old_path.replace(new_path)
            new_files.append(new_path.relative_to(release).as_posix())
        meta["files"] = new_files
        write_json(meta_path, meta)
        (release / "SHA256SUMS").write_text("".join(
            f"{hashlib.sha256((release / name).read_bytes()).hexdigest()}  {name}\n" for name in new_files
        ), encoding="utf-8")
    print(f"Versioned artifact names applied using {dist / 'versions.json'}")


def migrate_fingerprints(args):
    """Rewrite a restored baseline from file-level to content-level plugin fingerprints.

    Baselines published before content digests existed compared raw DEX files. The digests passed in
    come from the published packages themselves (pluginContentDigests), so versions stay as released
    and only plugins whose content really differs from the baseline get a new version.
    """
    dist = args.dist.resolve()
    state_path = dist / "baseline/state.json"
    if not state_path.is_file():
        print("No restored baseline; nothing to migrate")
        return
    state = read_json(state_path)
    if state.get("fingerprintScheme") == "content-v1":
        print("Baseline already uses content fingerprints")
        return
    # Written by pluginContentDigests, which decrypts each payload with the release key; the signer it
    # reports comes from the local keystore, not from the packages being checked.
    report = read_json(args.digests.resolve())
    contents, signer = report["plugins"], report["signerSha256"].lower()
    published = args.published.resolve()
    import importlib.util
    spec = importlib.util.spec_from_file_location("verify_protection", Path(__file__).with_name("verify-protection.py"))
    verifier = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(verifier)
    seen = set()
    for path in sorted(published.glob("*.koreplugin")):
        plugin = verifier.verify_plugin_package(path, signer)
        key = f"{plugin['pluginId']}/{plugin['abis'][0]}"
        entry = state["plugins"].get(key)
        if entry is None or plugin["pluginVersion"] != entry["version"]:
            raise ValueError(f"Published {path.name} does not match the baseline entry for {key}")
        if key not in contents:
            raise ValueError(f"No content digest supplied for {key}")
        entry["fingerprint"] = digest({"content": contents[key], "compatibility": plugin["compatibility"]})
        seen.add(key)
    if seen != set(state["plugins"]):
        raise ValueError(f"Published plugins do not cover the baseline: missing {sorted(set(state['plugins']) - seen)}")
    state["fingerprintScheme"] = "content-v1"
    write_json(state_path, state)
    print(f"Migrated {len(seen)} plugin fingerprints to content digests")


def migrate_host_fingerprint(args):
    """Rebase legacy host fingerprints against the signed APK without changing versions."""
    state_path = args.dist.resolve() / "baseline/state.json"
    state = read_json(state_path)
    if state.get("hostFingerprintScheme") == "host-content-v1":
        print("Baseline already uses host content fingerprints")
        return
    import sys
    import zipfile
    sys.path.insert(0, str(Path(__file__).parent))
    import importlib.util
    spec = importlib.util.spec_from_file_location("verify_protection", Path(__file__).with_name("verify-protection.py"))
    verifier = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(verifier)
    apk = args.apk.resolve()
    with zipfile.ZipFile(apk) as archive:
        raw = json.loads(archive.read("assets/koreplay/protection.json"))
    signer = raw.get("signerSha256", "")
    protection = verifier.verify_protection(apk, signer)
    if protection["releaseVersion"] != state["hostVersion"]:
        raise ValueError("Host APK version does not match the restored component baseline")
    state["hostFingerprint"] = host_fingerprint(protection)
    state["hostFingerprintScheme"] = "host-content-v1"
    write_json(state_path, state)
    print(f"Migrated host fingerprint from {apk.name} without changing component versions")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("command", choices=("plan", "publish", "restore-state", "initialize-state", "write-notes", "migrate-names", "migrate-fingerprints", "migrate-host-fingerprint"))
    parser.add_argument("--root", type=Path, default=Path(__file__).resolve().parents[2])
    parser.add_argument("--dist", type=Path, default=Path("dist"))
    parser.add_argument("--stage", type=Path, default=Path("build/mobile-release-stage"))
    parser.add_argument("--state-file", type=Path)
    parser.add_argument("--release", type=Path)
    parser.add_argument("--tag", default="")
    parser.add_argument("--digests", type=Path)
    parser.add_argument("--published", type=Path)
    parser.add_argument("--apk", type=Path)
    arguments = parser.parse_args()
    if arguments.command == "plan":
        plan(arguments)
    elif arguments.command == "publish":
        publish(arguments)
    elif arguments.command == "restore-state":
        restore_state(arguments)
    elif arguments.command == "initialize-state":
        initialize_state(arguments)
    elif arguments.command == "write-notes":
        write_notes(arguments)
    elif arguments.command == "migrate-fingerprints":
        migrate_fingerprints(arguments)
    elif arguments.command == "migrate-host-fingerprint":
        migrate_host_fingerprint(arguments)
    else:
        migrate_names(arguments)


if __name__ == "__main__":
    main()
