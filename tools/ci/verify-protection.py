#!/usr/bin/env python3
"""Verify sealed capability manifests independently of the Android client."""
import argparse
import base64
import hashlib
import json
import re
import zipfile
import gzip

from cryptography import x509
from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.asymmetric import ec, padding, rsa


MANIFEST = "assets/koreplay/protection.json"
SIGNATURE = "assets/koreplay/protection.sig"
ARM_ABIS = {"armeabi-v7a", "arm64-v8a"}


def verify_file_abis(files, abi):
    paths = set()
    for file in files:
        path = file["path"]
        if not isinstance(path, str) or path.startswith("/") or ".." in path.split("/") or path in paths:
            raise ValueError("Invalid plugin file path")
        paths.add(path)
        architecture = re.search(r"(?:^|[/-])(armeabi-v7a|arm64-v8a)(?:/|\.imy$)", path)
        if architecture and architecture[1] != abi:
            raise ValueError("Plugin contains files for a different ABI")
        if file["size"] < 0 or not re.fullmatch(r"[0-9a-f]{64}", file["sha256"]):
            raise ValueError("Invalid plugin file digest")
    if not paths:
        raise ValueError("Empty plugin file inventory")


def match_plugin_catalog(plugin, catalog):
    """Release packaging checks that the freshly built artifact set is complete.

    Runtime compatibility deliberately does not require matching payload bytes.
    """
    abi = plugin["abis"][0]
    matches = [item for item in catalog["plugins"] if (item["id"], item["abi"]) == (plugin["pluginId"], abi)]
    if len(matches) != 1:
        raise ValueError("Plugin is not in the host catalog")
    descriptor = matches[0]
    if any(plugin["payload"][field] != descriptor[field] for field in ("size", "sha256", "plainSha256", "iv")):
        raise ValueError("Plugin payload does not match the host catalog")
    if sorted(plugin["files"], key=lambda item: item["path"]) != sorted(descriptor["files"], key=lambda item: item["path"]):
        raise ValueError("Plugin files do not match the host catalog")
    if plugin.get("builtWithHostVersion", plugin.get("hostVersionCode")) != catalog["versionCode"] or plugin["variant"] + "Release" != catalog["variant"]:
        raise ValueError("Plugin is for another host release")
    if plugin["schema"] == 2:
        check_plugin_compatibility(plugin, catalog)


def interface_symbols(encoded):
    if not encoded or len(encoded) > 8 * 1024 * 1024:
        raise ValueError("Invalid binary interface data")
    import io
    with gzip.GzipFile(fileobj=io.BytesIO(base64.b64decode(encoded, validate=True))) as stream:
        data = stream.read(64 * 1024 * 1024 + 1)
    if len(data) > 64 * 1024 * 1024:
        raise ValueError("Oversized binary interface data")
    return {canonical_symbol(line) for line in data.decode("utf-8").splitlines() if line}


def canonical_symbol(symbol):
    if not symbol.startswith("M|"):
        return symbol
    last_sep = symbol.rfind("|")
    if last_sep <= 1:
        return symbol
    try:
        flags = int(symbol[last_sep + 1:])
    except ValueError:
        return symbol
    if flags & 0x08 == 0 or flags & 0x10 == 0:
        return symbol
    return symbol[:last_sep + 1] + str(flags & ~0x10)


def missing_symbols(required, provided):
    required_symbols = interface_symbols(required) if required else set()
    provided_symbols = interface_symbols(provided) if provided else set()
    missing = set()
    for symbol in required_symbols - provided_symbols:
        if symbol.startswith("C|"):
            parts = symbol.split("|", 4)
            if len(parts) == 5:
                name, flags, superclass, interfaces = parts[1:]
                for candidate in provided_symbols:
                    offered = candidate.split("|", 4)
                    if (len(offered) == 5 and offered[0] == "C" and offered[1] == name
                            and offered[2] == flags and offered[3] == superclass):
                        needed_interfaces = set(filter(None, interfaces.split(",")))
                        offered_interfaces = set(filter(None, offered[4].split(",")))
                        if needed_interfaces <= offered_interfaces:
                            break
                else:
                    missing.add(symbol)
                continue
        missing.add(symbol)
    return missing


def require_symbols(required, provided):
    if missing_symbols(required, provided):
        raise ValueError("Missing required binary interface")


def check_plugin_compatibility(plugin, catalog):
    if plugin["schema"] != 2 or catalog["pluginSystem"]["schema"] != 2:
        raise ValueError("Independent updates require plugin protocol 2")
    system, compatibility = catalog["pluginSystem"], plugin["compatibility"]
    if plugin["applicationId"] != catalog["applicationId"] or plugin["signerSha256"] != catalog["signerSha256"]:
        raise ValueError("Plugin identity mismatch")
    if plugin["variant"] + "Release" != catalog["variant"] or plugin["abis"][0] not in catalog["abis"]:
        raise ValueError("Plugin platform mismatch")
    if not 0 < compatibility["hostApiMin"] <= system["hostApi"] <= compatibility["hostApiMax"]:
        raise ValueError("Incompatible host API")
    if plugin.get("kind") == "extension":
        # Extensions are found by scanning installed files, never listed in the host catalog.
        if plugin["pluginId"] in system["apis"] or not re.fullmatch(r"[a-z][a-z0-9]{0,39}", plugin["pluginId"]):
            raise ValueError("Invalid extension plugin ID")
        if system.get("extensionApi") != compatibility["pluginApi"]:
            raise ValueError("Incompatible extension API")
    elif system["apis"].get(plugin["pluginId"]) != compatibility["pluginApi"]:
        raise ValueError("Incompatible plugin API")
    if system["keyId"] != compatibility["keyId"]:
        raise ValueError("Incompatible plugin key version")
    require_symbols(compatibility["imports"].get("host"), system["exports"])
    require_symbols(system["imports"].get(plugin["pluginId"]), compatibility["exports"])
    require_symbols(compatibility.get("resources"), system.get("resources"))


def check_plugin_pair(consumer, provider):
    require_symbols(consumer["compatibility"]["imports"].get(provider["pluginId"]), provider["compatibility"]["exports"])


def signature_entry(path):
    return path == "META-INF/MANIFEST.MF" or (
        path.startswith("META-INF/") and re.fullmatch(r".*\.(SF|RSA|DSA|EC)", path, re.I)
    )


def verify_protection(apk, expected_certificate):
    """expected_certificate must come from apksigner/trusted issuance, not the manifest."""
    with zipfile.ZipFile(apk) as archive:
        names = [entry.filename for entry in archive.infolist() if not entry.is_dir()]
        if len(names) != len(set(names)):
            raise ValueError("Duplicate APK entries")
        payload = archive.read(MANIFEST)
        if len(payload) > 4 * 1024 * 1024:
            raise ValueError("Oversized capability manifest")
        manifest = json.loads(payload)
        if manifest["schema"] != 1 or manifest["applicationId"] != "com.koreplay.mobile":
            raise ValueError("Wrong capability protocol or application")
        if manifest["signerSha256"] != expected_certificate.lower():
            raise ValueError("Wrong release issuer")
        encoded = base64.b64decode(manifest["signingCertificate"], validate=True)
        if hashlib.sha256(encoded).hexdigest() != expected_certificate.lower():
            raise ValueError("Untrusted capability certificate")
        key = x509.load_der_x509_certificate(encoded).public_key()
        signature = archive.read(SIGNATURE)
        if isinstance(key, rsa.RSAPublicKey):
            key.verify(signature, payload, padding.PKCS1v15(), hashes.SHA256())
        elif isinstance(key, ec.EllipticCurvePublicKey):
            key.verify(signature, payload, ec.ECDSA(hashes.SHA256()))
        else:
            raise ValueError("Unsupported capability signing key")
        if "pluginSystem" in manifest:
            system = manifest["pluginSystem"]
            if system["schema"] != 2 or system["hostApi"] < 1 or not re.fullmatch(r"[0-9a-f]{64}", system["keyId"]):
                raise ValueError("Invalid plugin compatibility system")
            if not system["apis"] or any(value < 1 for value in system["apis"].values()):
                raise ValueError("Invalid plugin API versions")
            interface_symbols(system["exports"])
            interface_symbols(system["resources"])
            for encoded in system["imports"].values():
                interface_symbols(encoded)
        files = manifest["files"]
        paths = [file["path"] for file in files]
        actual = {name for name in names if name not in {MANIFEST, SIGNATURE} and not signature_entry(name)}
        if len(paths) != len(set(paths)) or set(paths) != actual:
            raise ValueError("APK file inventory changed")
        capabilities = set(manifest["capabilities"])
        if "host" not in capabilities:
            raise ValueError("Missing host capability")
        for file in files:
            info = archive.getinfo(file["path"])
            digest = hashlib.sha256()
            with archive.open(info) as stream:
                for block in iter(lambda: stream.read(65536), b""):
                    digest.update(block)
            if info.file_size != file["size"] or digest.hexdigest() != file["sha256"]:
                raise ValueError("Modified capability file: " + file["path"])
            if file["capability"] not in capabilities:
                raise ValueError("File belongs to an undeclared capability")
        plugin_ids = set()
        for plugin in manifest.get("plugins", []):
            identity = plugin["id"]
            abi = plugin["abi"]
            if (identity, abi) in plugin_ids or not re.fullmatch(r"[a-z][a-z0-9-]{0,39}", identity):
                raise ValueError("Duplicate or invalid plugin ID")
            if abi not in ARM_ABIS or abi not in manifest["abis"]:
                raise ValueError("Invalid plugin ABI")
            plugin_ids.add((identity, abi))
            if plugin["path"] != f"assets/koreplay/plugins/{identity}-{abi}.kpg":
                raise ValueError("Invalid capability pack path")
            if len(base64.b64decode(plugin["iv"], validate=True)) != 12:
                raise ValueError("Invalid capability nonce")
            if plugin["size"] < 1 or not re.fullmatch(r"[0-9a-f]{64}", plugin["sha256"]):
                raise ValueError("Invalid external plugin payload descriptor")
            verify_file_abis(plugin["files"], abi)
    return manifest


def verify_plugin_package(package, expected_certificate, expected_application="com.koreplay.mobile"):
    """Verify one independently distributed, issuer-signed plugin archive."""
    with zipfile.ZipFile(package) as archive:
        entries = [entry for entry in archive.infolist() if not entry.is_dir()]
        names = [entry.filename for entry in entries]
        if len(names) != len(set(names)) or set(names) != {"plugin.json", "plugin.sig", "payload.kpg"}:
            raise ValueError("Invalid plugin package inventory")
        payload = archive.read("plugin.json")
        if len(payload) > 8 * 1024 * 1024:
            raise ValueError("Oversized plugin manifest")
        manifest = json.loads(payload)
        if manifest["schema"] not in (1, 2) or manifest["applicationId"] != expected_application:
            raise ValueError("Wrong plugin protocol or application")
        if not re.fullmatch(r"[a-z][a-z0-9-]{0,39}", manifest["pluginId"]):
            raise ValueError("Invalid plugin ID")
        if manifest["schema"] == 1 and (not isinstance(manifest["hostVersionCode"], int) or manifest["hostVersionCode"] < 1):
            raise ValueError("Invalid compatible host version")
        if manifest["signerSha256"] != expected_certificate.lower():
            raise ValueError("Wrong plugin issuer")
        encoded = base64.b64decode(manifest["signingCertificate"], validate=True)
        if hashlib.sha256(encoded).hexdigest() != expected_certificate.lower():
            raise ValueError("Untrusted plugin certificate")
        key = x509.load_der_x509_certificate(encoded).public_key()
        signature = archive.read("plugin.sig")
        if isinstance(key, rsa.RSAPublicKey):
            key.verify(signature, payload, padding.PKCS1v15(), hashes.SHA256())
        elif isinstance(key, ec.EllipticCurvePublicKey):
            key.verify(signature, payload, ec.ECDSA(hashes.SHA256()))
        else:
            raise ValueError("Unsupported plugin signing key")
        if manifest["schema"] == 2:
            compatibility = manifest["compatibility"]
            if not 0 < compatibility["hostApiMin"] <= compatibility["hostApiMax"] or compatibility["pluginApi"] < 1:
                raise ValueError("Invalid plugin compatibility version")
            if not re.fullmatch(r"[0-9a-f]{64}", compatibility["keyId"]):
                raise ValueError("Invalid plugin key version")
            interface_symbols(compatibility["exports"])
            interface_symbols(compatibility["resources"])
            for encoded in compatibility["imports"].values():
                interface_symbols(encoded)
        descriptor = manifest["payload"]
        content = archive.read("payload.kpg")
        if descriptor["path"] != "payload.kpg" or len(content) != descriptor["size"]:
            raise ValueError("Invalid encrypted plugin payload")
        if hashlib.sha256(content).hexdigest() != descriptor["sha256"]:
            raise ValueError("Modified encrypted plugin payload")
        if len(base64.b64decode(descriptor["iv"], validate=True)) != 12:
            raise ValueError("Invalid plugin nonce")
        abis = manifest["abis"]
        if len(abis) != 1 or abis[0] not in ARM_ABIS:
            raise ValueError("Each plugin must contain exactly one supported ABI")
        verify_file_abis(manifest["files"], abis[0])
    return manifest


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("apk")
    parser.add_argument("--certificate-sha256", required=True)
    args = parser.parse_args()
    result = verify_protection(args.apk, args.certificate_sha256)
    print("Verified signed capabilities: " + ", ".join(result["capabilities"]))
