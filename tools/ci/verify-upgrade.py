"""Release gate for independently compiled SDK plugins and pre-2.0 installations."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import runpy
import tempfile
import urllib.request

release = runpy.run_path(str(Path(__file__).with_name("mobile-release.py")))
market = release["load_tool"]("market-compatibility")
restore = release["load_tool"]("restore-release-baseline")
verify = market.verifier()
SDK_SHA256 = "1247acf1710eb9276589a4c89362a3b04ebddd9fecf1a852ab761329eb8e0bc1"
MARKET = ("https://raw.githubusercontent.com/ingriddaleusag-dotcom/Koreplay-site/"
          "587e80514affb32dafbfb655ab265774b99e2989/market/")


def providers(stage, published, plan):
    # Rebuilt copies can export more than the original package users actually keep.
    selected = {}
    certificate = market.release_certificate()
    host = verify.verify_protection(stage / plan["apk"], certificate)
    for key, entry in plan["plugins"].items():
        identity, abi = key.split("/")
        path = stage / entry["path"]
        if key not in plan["changedPlugins"]:
            version = release["component_versions"](plan["versions"], identity)[abi]
            path = published / release["plugin_filename"](identity, abi, version)
        selected[key] = verify.verify_plugin_package(path, certificate)
    return host, selected


def check_sdk(folder, host, selected):
    snapshot = (folder / "contracts.json").read_bytes()
    if hashlib.sha256(snapshot).hexdigest() != SDK_SHA256:
        raise ValueError("Unexpected SDK contract snapshot")
    sdk = json.loads(snapshot)
    system = host["pluginSystem"]
    if (host["applicationId"] != sdk["host"]["applicationId"] or
            any(system[key] != sdk["host"][key] for key in ("hostApi", "extensionApi"))):
        raise ValueError("Public SDK host identity or API changed")
    public = {s for s in verify.interface_symbols(sdk["providers"]["host"])
              if s.startswith(("C|Lcom/github/tvbox/osc/mobile/extension/",
                               "M|Lcom/github/tvbox/osc/mobile/extension/",
                               "F|Lcom/github/tvbox/osc/mobile/extension/"))}
    missing = public - verify.interface_symbols(system["exports"])
    if not public or missing:
        raise ValueError(f"Public SDK symbols missing: {sorted(missing)[:10]}")
    samples = {p.stem: json.loads(p.read_bytes()) for p in folder.glob("*.json") if p.stem != "contracts"}
    if not {"demo", "ssh", "webpages"} <= samples.keys():
        raise ValueError("Missing public SDK sample contracts")
    for identity, imports in samples.items():
        if not imports.get("host"):
            raise ValueError(f"Empty SDK host imports: {identity}")
        for provider, required in imports.items():
            for abi in host["abis"]:
                offered = system if provider == "host" else selected[f"{provider}/{abi}"]["compatibility"]
                missing = verify.missing_symbols(required, offered["exports"])
                if missing:
                    raise ValueError(f"SDK {identity} -> {provider}/{abi}: {sorted(missing)[:10]}")
    print(f"Checked {len(public)} SDK symbols and DEX imports for {sorted(samples)}")


def archived_plugins(client, folder):
    # Freeze the pre-upgrade catalog independently of later market rotations.
    def fetch(url):
        def read():
            with urllib.request.urlopen(url, timeout=60) as response:
                return response.read()
        return client.retry(read, url)

    catalog = json.loads(fetch(MARKET + "catalog.json"))
    for entry in catalog["entries"]:
        if entry["id"] not in {"ui", "zhuiju", "nodeprojects", "python", "webpages", "ssh"}:
            continue
        for row in entry["versions"]:
            name = release["plugin_filename"](entry["id"], row["abi"], row["version"])
            path = folder / name
            if not path.exists() or market.sha256(path) != row["sha256"]:
                data = fetch(MARKET + row["url"].removeprefix("./"))
                if hashlib.sha256(data).hexdigest() != row["sha256"]:
                    raise ValueError(f"Archived package hash mismatch: {name}")
                path.write_bytes(data)
            yield path
    # Python 1.0.1 is still installed but no longer listed in the market.
    for asset_id in (775935814, 775935819):
        asset = client.get(f"/repos/{client.repository}/releases/assets/{asset_id}")
        name = asset["name"]
        if name not in {release["plugin_filename"]("python", abi, "1.0.1") for abi in release["ABIS"]}:
            raise ValueError("Unexpected archived Python package")
        path = folder / name
        if not path.exists() or market.sha256(path) != restore.asset_digest(asset):
            client.download(asset, path)
        yield path


def check_installed(plugin, host, selected):
    verify.check_plugin_compatibility(plugin, host)
    abi = plugin["abis"][0]
    for dependency in plugin["compatibility"]["imports"]:
        if dependency != "host":
            verify.check_plugin_pair(plugin, selected[f"{dependency}/{abi}"])


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--published", type=Path, required=True)
    args = parser.parse_args()
    plan = release["read_json"](Path("build/mobile-release-plan.json"))
    host, selected = providers(Path(os.environ["RELEASE_OUTPUT_DIR"]), args.published, plan)
    check_sdk(Path("build/sdk-check"), host, selected)
    client = restore.GitHub(os.environ["GITHUB_REPOSITORY"], os.environ["GH_TOKEN"])
    with tempfile.TemporaryDirectory() as temporary:
        checked = set()
        for path in archived_plugins(client, Path(temporary)):
            plugin = verify.verify_plugin_package(path, market.release_certificate())
            try:
                check_installed(plugin, host, selected)
            except ValueError as error:
                raise ValueError(f"Upgrade breaks {path.name}: {error}") from error
            checked.add(path.name)
        if len(checked) != 46:
            raise ValueError(f"Incomplete upgrade inventory: {len(checked)}/46 packages")
        print(f"Verified {len(checked)} archived plugins against selected release packages")


if __name__ == "__main__":
    main()
