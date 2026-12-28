import base64
import copy
import datetime
import hashlib
import importlib.util
import io
import json
import tempfile
import unittest
import zipfile
import gzip

from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import padding, rsa
from cryptography.x509.oid import NameOID
from pathlib import Path


spec = importlib.util.spec_from_file_location("verify_protection", Path(__file__).with_name("verify-protection.py"))
verification = importlib.util.module_from_spec(spec)
spec.loader.exec_module(verification)


class ProtectionTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
        name = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, "protection test")])
        now = datetime.datetime.now(datetime.timezone.utc)
        certificate = (x509.CertificateBuilder().subject_name(name).issuer_name(name)
                       .public_key(cls.key.public_key()).serial_number(1)
                       .not_valid_before(now - datetime.timedelta(days=1))
                       .not_valid_after(now + datetime.timedelta(days=1)).sign(cls.key, hashes.SHA256()))
        cls.der = certificate.public_bytes(serialization.Encoding.DER)
        cls.pin = hashlib.sha256(cls.der).hexdigest()

    def fixture(self, changes=None, resign_manifest=False, manifest_changes=None):
        entries = {"classes.dex": b"original-dex", "assets/nodejs/worker.cjs": b"official-worker",
                   "assets/chaquopy/build.json": b'{"python_version":"3.10"}'}
        scopes = {"classes.dex": "host", "assets/nodejs/worker.cjs": "node", "assets/chaquopy/build.json": "python"}
        manifest = {"schema": 1, "applicationId": "com.koreplay.mobile", "signerSha256": self.pin,
                    "abis": ["arm64-v8a", "armeabi-v7a"], "versionCode": 10, "variant": "universalRelease",
                    "signingCertificate": base64.b64encode(self.der).decode(),
                    "capabilities": ["host", "ui", "java", "quickjs", "node", "python", "media3", "ijk"],
                    "files": [{"path": path, "size": len(data), "sha256": hashlib.sha256(data).hexdigest(),
                               "capability": scopes[path]} for path, data in entries.items()]}
        if manifest_changes:
            manifest.update(manifest_changes)
        if changes:
            for path, value in changes.items():
                if value is None:
                    entries.pop(path, None)
                else:
                    entries[path] = value
        payload = json.dumps(manifest).encode()
        signature = self.key.sign(payload, padding.PKCS1v15(), hashes.SHA256())
        if resign_manifest:
            manifest["files"][0]["sha256"] = "0" * 64
            payload = json.dumps(manifest).encode()
        entries[verification.MANIFEST] = payload
        entries[verification.SIGNATURE] = signature
        buffer = io.BytesIO()
        with zipfile.ZipFile(buffer, "w") as archive:
            for path, data in entries.items():
                archive.writestr(path, data)
        buffer.seek(0)
        return buffer

    def test_official_inventory_accepted(self):
        verification.verify_protection(self.fixture(), self.pin)

    def test_replaced_ui_code_rejected(self):
        with self.assertRaises(ValueError):
            verification.verify_protection(self.fixture({"classes.dex": b"modified-dex"}), self.pin)

    def test_added_builtin_configuration_rejected(self):
        with self.assertRaises(ValueError):
            verification.verify_protection(self.fixture({"assets/config.json": b'{"url":"injected"}'}), self.pin)

    def test_node_worker_replacement_rejected(self):
        with self.assertRaises(ValueError):
            verification.verify_protection(self.fixture({"assets/nodejs/worker.cjs": b"modified-worker"}), self.pin)

    def test_missing_python_payload_rejected(self):
        with self.assertRaises(ValueError):
            verification.verify_protection(self.fixture({"assets/chaquopy/build.json": None}), self.pin)

    def test_modified_manifest_rejected(self):
        with self.assertRaises(Exception):
            verification.verify_protection(self.fixture(resign_manifest=True), self.pin)

    def test_other_issuer_rejected(self):
        with self.assertRaises(ValueError):
            verification.verify_protection(self.fixture(), "0" * 64)

    def plugin_fixture(self, payload=b"encrypted-capability", archive_payload=None, changes=None):
        manifest = {"schema": 1, "applicationId": "com.koreplay.mobile", "hostVersionCode": 10,
                    "hostVersionName": "1.1.2", "variant": "universal", "pluginId": "python",
                    "pluginVersion": "1.0.0", "signerSha256": self.pin,
                    "signingCertificate": base64.b64encode(self.der).decode(),
                    "payload": {"path": "payload.kpg", "size": len(payload),
                                "sha256": hashlib.sha256(payload).hexdigest(),
                                "plainSha256": "0" * 64, "iv": base64.b64encode(b"0" * 12).decode()},
                    "abis": ["arm64-v8a"],
                    "files": [{"path": "assets/chaquopy/build.json", "size": 20, "sha256": "1" * 64}]}
        if changes:
            manifest.update(changes)
        body = json.dumps(manifest, separators=(",", ":")).encode()
        signature = self.key.sign(body, padding.PKCS1v15(), hashes.SHA256())
        buffer = io.BytesIO()
        with zipfile.ZipFile(buffer, "w") as archive:
            archive.writestr("plugin.json", body)
            archive.writestr("plugin.sig", signature)
            archive.writestr("payload.kpg", payload if archive_payload is None else archive_payload)
        buffer.seek(0)
        return buffer

    def test_independent_plugin_package_accepted(self):
        result = verification.verify_plugin_package(self.plugin_fixture(), self.pin)
        self.assertEqual(result["pluginId"], "python")

    def test_modified_independent_plugin_rejected(self):
        with self.assertRaises(ValueError):
            verification.verify_plugin_package(self.plugin_fixture(archive_payload=b"tampered"), self.pin)

    def test_independent_plugin_wrong_issuer_rejected(self):
        with self.assertRaises(ValueError):
            verification.verify_plugin_package(self.plugin_fixture(), "0" * 64)

    def test_separate_32_bit_plugin_accepted(self):
        result = verification.verify_plugin_package(self.plugin_fixture(changes={"abis": ["armeabi-v7a"]}), self.pin)
        self.assertEqual(result["abis"], ["armeabi-v7a"])

    def test_combined_abi_plugin_rejected(self):
        with self.assertRaises(ValueError):
            verification.verify_plugin_package(self.plugin_fixture(changes={"abis": ["armeabi-v7a", "arm64-v8a"]}), self.pin)

    def test_foreign_abi_runtime_file_rejected(self):
        for path in ("lib/armeabi-v7a/libpython3.10.so", "assets/chaquopy/stdlib-armeabi-v7a.imy"):
            with self.subTest(path=path), self.assertRaises(ValueError):
                verification.verify_plugin_package(self.plugin_fixture(changes={"files": [{"path": path, "size": 1, "sha256": "1" * 64}]}), self.pin)

    def catalog(self):
        plugin = verification.verify_plugin_package(self.plugin_fixture(), self.pin)
        descriptor = dict(plugin["payload"], id="python", abi="arm64-v8a", files=plugin["files"])
        descriptor["path"] = "assets/koreplay/plugins/python-arm64-v8a.kpg"
        other = dict(descriptor, abi="armeabi-v7a", path="assets/koreplay/plugins/python-armeabi-v7a.kpg")
        catalog = verification.verify_protection(self.fixture(manifest_changes={"plugins": [descriptor, other]}), self.pin)
        return plugin, catalog

    def test_same_plugin_with_two_separate_abis_accepted_in_catalog(self):
        plugin, catalog = self.catalog()
        verification.match_plugin_catalog(plugin, catalog)

    def test_duplicate_catalog_abi_rejected(self):
        _, catalog = self.catalog()
        with self.assertRaises(ValueError):
            verification.verify_protection(self.fixture(manifest_changes={"plugins": [catalog["plugins"][0]] * 2}), self.pin)

    def test_wrong_release_payload_rejected(self):
        plugin, catalog = self.catalog()
        plugin["payload"]["sha256"] = "f" * 64
        with self.assertRaises(ValueError):
            verification.match_plugin_catalog(plugin, catalog)

    @staticmethod
    def symbols(*values):
        return base64.b64encode(gzip.compress("\n".join(values).encode())).decode()

    def independent_pair(self):
        compatibility = {"hostApiMin": 1, "hostApiMax": 1, "pluginApi": 1, "keyId": "a" * 64,
                         "exports": self.symbols("M|Python->eval()V|1"),
                         "resources": self.symbols("string/title=0x7f010001"),
                         "imports": {"host": self.symbols("M|Host->request()V|1")}}
        plugin = verification.verify_plugin_package(self.plugin_fixture(changes={
            "schema": 2, "builtWithHostVersion": 10, "pluginVersion": "1.0.0", "compatibility": compatibility}), self.pin)
        catalog = {"schema": 1, "applicationId": "com.koreplay.mobile", "signerSha256": self.pin,
                   "versionCode": 900, "variant": "universalRelease", "abis": ["arm64-v8a"], "plugins": [],
                   "pluginSystem": {"schema": 2, "hostApi": 1, "keyId": "a" * 64,
                                    "apis": {"python": 1}, "exports": self.symbols("M|Host->request()V|1"),
                                    "resources": self.symbols("string/title=0x7f010001"),
                                    "imports": {"python": self.symbols("M|Python->eval()V|1")}}}
        return plugin, catalog

    def test_plugin_survives_host_version_and_catalog_change(self):
        plugin, catalog = self.independent_pair()
        verification.check_plugin_compatibility(plugin, catalog)
        self.assertEqual(plugin["pluginVersion"], "1.0.0")

    def test_added_class_interfaces_are_compatible(self):
        required = self.symbols("C|Lexample/Widget;|1|Lexample/Base;|Lexample/OldInterface;")
        provided = self.symbols("C|Lexample/Widget;|1|Lexample/Base;|Lexample/OldInterface;,Lexample/NewInterface;")
        self.assertEqual(verification.missing_symbols(required, provided), set())

    def test_removed_class_interfaces_are_incompatible(self):
        required = self.symbols("C|Lexample/Widget;|1|Lexample/Base;|Lexample/OldInterface;,Lexample/RequiredInterface;")
        provided = self.symbols("C|Lexample/Widget;|1|Lexample/Base;|Lexample/OldInterface;")
        self.assertEqual(verification.missing_symbols(required, provided), {"C|Lexample/Widget;|1|Lexample/Base;|Lexample/OldInterface;,Lexample/RequiredInterface;"})

    def test_changed_class_superclass_is_incompatible(self):
        required = self.symbols("C|Lexample/Widget;|1|Lexample/Base;|Lexample/OldInterface;")
        provided = self.symbols("C|Lexample/Widget;|1|Lexample/OtherBase;|Lexample/OldInterface;")
        self.assertEqual(verification.missing_symbols(required, provided), {"C|Lexample/Widget;|1|Lexample/Base;|Lexample/OldInterface;"})

    def test_additive_host_interface_change_is_compatible(self):
        plugin, catalog = self.independent_pair()
        catalog["pluginSystem"]["exports"] = self.symbols("M|Host->request()V|1", "M|Host->newSetting()V|1")
        verification.check_plugin_compatibility(plugin, catalog)

    def test_removed_host_interface_is_rejected(self):
        plugin, catalog = self.independent_pair()
        catalog["pluginSystem"]["exports"] = self.symbols("M|Host->different()V|1")
        with self.assertRaises(ValueError):
            verification.check_plugin_compatibility(plugin, catalog)

    def test_changed_resource_id_is_rejected(self):
        plugin, catalog = self.independent_pair()
        catalog["pluginSystem"]["resources"] = self.symbols("string/title=0x7f010002")
        with self.assertRaises(ValueError):
            verification.check_plugin_compatibility(plugin, catalog)

    def test_missing_plugin_interface_is_rejected(self):
        plugin, catalog = self.independent_pair()
        catalog["pluginSystem"]["imports"]["python"] = self.symbols("M|Python->newMethod()V|1")
        with self.assertRaises(ValueError):
            verification.check_plugin_compatibility(plugin, catalog)

    def test_incompatible_host_api_and_plugin_api_and_key_are_rejected(self):
        for field, value in (("hostApi", 2), ("apis", {"python": 2}), ("keyId", "b" * 64)):
            plugin, catalog = self.independent_pair()
            catalog["pluginSystem"][field] = value
            with self.subTest(field=field), self.assertRaises(ValueError):
                verification.check_plugin_compatibility(plugin, catalog)

    def test_plugin_dependencies_allow_independent_updates(self):
        plugin, _ = self.independent_pair()
        consumer = {"compatibility": {"imports": {"python": self.symbols("M|Python->eval()V|1")}}}
        verification.check_plugin_pair(consumer, plugin)
        plugin["pluginVersion"] = "1.0.1"
        verification.check_plugin_pair(consumer, plugin)
        plugin["compatibility"]["exports"] = self.symbols("M|Python->other()V|1")
        with self.assertRaises(ValueError):
            verification.check_plugin_pair(consumer, plugin)

    def test_legacy_plugin_requires_explicit_format_migration(self):
        plugin, catalog = self.independent_pair()
        plugin["schema"] = 1
        with self.assertRaises(ValueError):
            verification.check_plugin_compatibility(plugin, catalog)

    def extension_pair(self):
        plugin, catalog = self.independent_pair()
        plugin["pluginId"] = "zhuiju"
        plugin["kind"] = "extension"
        catalog["pluginSystem"]["extensionApi"] = 1
        return plugin, catalog

    def test_extension_outside_host_catalog_accepted(self):
        plugin, catalog = self.extension_pair()
        verification.check_plugin_compatibility(plugin, catalog)

    def test_extension_needs_matching_extension_api(self):
        for value in (None, 2):
            plugin, catalog = self.extension_pair()
            if value is None:
                del catalog["pluginSystem"]["extensionApi"]
            else:
                catalog["pluginSystem"]["extensionApi"] = value
            with self.subTest(value=value), self.assertRaises(ValueError):
                verification.check_plugin_compatibility(plugin, catalog)

    def test_extension_cannot_take_a_builtin_id(self):
        plugin, catalog = self.extension_pair()
        plugin["pluginId"] = "python"
        with self.assertRaises(ValueError):
            verification.check_plugin_compatibility(plugin, catalog)

    def test_unlisted_plugin_without_extension_kind_rejected(self):
        plugin, catalog = self.extension_pair()
        del plugin["kind"]
        with self.assertRaises(ValueError):
            verification.check_plugin_compatibility(plugin, catalog)


if __name__ == "__main__":
    unittest.main()
