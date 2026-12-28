import base64
import copy
import gzip
import importlib.util
from pathlib import Path
import unittest


def tool(name):
    spec = importlib.util.spec_from_file_location(name.replace("-", "_"), Path(__file__).with_name(name + ".py"))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


reuse = tool("plugin-reuse")
verify = tool("verify-protection")
release = tool("mobile-release")


def symbols(*values):
    return base64.b64encode(gzip.compress("\n".join(values).encode(), mtime=0)).decode()


class PluginReuseTests(unittest.TestCase):
    def setUp(self):
        self.catalog = {
            "applicationId": "com.koreplay.mobile", "signerSha256": "a" * 64,
            "variant": "universalRelease", "abis": ["arm64-v8a", "armeabi-v7a"],
            "pluginSystem": {"schema": 2, "hostApi": 1, "apis": {"media3": 1, "ijk": 1, "ui": 1},
                             "keyId": "b" * 64, "exports": symbols("host-call"), "imports": {}, "resources": symbols()},
        }
        self.candidates = {f"{identity}/{abi}": self.plugin(identity, abi)
                           for identity in ("media3", "ijk", "ui") for abi in self.catalog["abis"]}
        self.old = copy.deepcopy(self.candidates)
        self.eligible = {key for key in self.candidates if not key.startswith("ui/")}

    def plugin(self, identity, abi):
        return {"schema": 2, "pluginId": identity, "abis": [abi], "variant": "universal",
                "applicationId": self.catalog["applicationId"], "signerSha256": self.catalog["signerSha256"],
                "compatibility": {"hostApiMin": 1, "hostApiMax": 1, "pluginApi": 1, "keyId": "b" * 64,
                                  "exports": symbols(identity + "-call"), "imports": {"host": symbols("host-call")},
                                  "resources": symbols()}}

    def choose(self):
        return reuse.select_plugins(self.catalog, self.candidates, self.old, self.eligible, verify)

    def test_ui_or_build_drift_keeps_all_unchanged_players(self):
        self.candidates["media3/arm64-v8a"]["contentSha256"] = "new compiler layout"
        self.candidates["ijk/armeabi-v7a"]["contentSha256"] = "new synthetic/debug metadata"
        reused, _ = self.choose()
        self.assertEqual(reused, sorted(self.eligible))

    def test_real_source_or_dependency_change_is_not_reused(self):
        self.eligible.remove("media3/arm64-v8a")
        reused, _ = self.choose()
        self.assertNotIn("media3/arm64-v8a", reused)
        self.assertIn("media3/armeabi-v7a", reused)

    def test_same_git_inputs_with_changed_native_dependency_update_one_abi(self):
        key = "ijk/arm64-v8a"
        self.old[key]["files"] = [{"path": "lib/arm64-v8a/libijkplayer.so", "size": 100, "sha256": "a" * 64}]
        self.candidates[key]["files"] = [{"path": "lib/arm64-v8a/libijkplayer.so", "size": 100, "sha256": "b" * 64}]
        reused, decisions = self.choose()
        self.assertNotIn(key, reused)
        self.assertIn("ijk/armeabi-v7a", reused)
        self.assertEqual(decisions[key], "native-or-asset-content-changed")

    def test_signed_guard_change_preserves_package_only_on_capable_host(self):
        market = tool("market-compatibility")
        key = "ijk/arm64-v8a"
        self.old[key]["guardSha256"] = "a" * 64
        self.candidates[key]["guardSha256"] = "b" * 64
        self.catalog["files"] = [{"path": "lib/arm64-v8a/libmobile_guard.so", "sha256": "a" * 64}]
        self.assertEqual(market.host_result(verify, self.candidates[key], self.catalog), "incompatible")
        self.catalog["pluginSystem"]["acceptsSignedGuardChanges"] = True
        self.catalog["files"][0]["sha256"] = "b" * 64
        self.assertEqual(market.host_result(verify, self.old[key], self.catalog), "passed")
        self.assertIn(key, self.choose()[0])
        self.old[key]["compatibility"]["keyId"] = "c" * 64
        self.assertNotIn(key, self.choose()[0])

    def test_legacy_guard_change_reseals_even_when_content_digest_is_identical(self):
        key = "ijk/arm64-v8a"
        self.old[key]["guardSha256"] = "a" * 64
        self.candidates[key]["guardSha256"] = "b" * 64
        reused, decisions = self.choose()
        self.assertNotIn(key, reused)
        self.assertIn("ijk/armeabi-v7a", reused)
        self.assertEqual(decisions[key], "guard-library-changed")
        current = {"hostVersion": "1.0.0", "plugins": {"ijk": {"versions": {"arm64-v8a": "1.0.0"}}}}
        candidates = {key: {"fingerprint": "same-content"}}
        baseline = {"hostFingerprint": "host", "plugins": copy.deepcopy(candidates)}
        plan = release.calculate_plan(current, baseline, "host", candidates, "host.apk", required_plugins=[key])
        self.assertEqual(plan["changedPlugins"], [key])
        self.assertEqual(plan["versions"]["plugins"]["ijk"]["versions"]["arm64-v8a"], "1.0.1")

    def test_new_host_requirement_updates_provider_without_blocking(self):
        self.catalog["pluginSystem"]["imports"]["media3"] = symbols("new-media3-call")
        for abi in self.catalog["abis"]:
            self.candidates[f"media3/{abi}"]["compatibility"]["exports"] = symbols("media3-call", "new-media3-call")
        reused, decisions = self.choose()
        self.assertEqual(reused, ["ijk/arm64-v8a", "ijk/armeabi-v7a"])
        self.assertTrue(decisions["media3/arm64-v8a"].startswith("host-contract-changed"))

    def test_new_ui_import_updates_only_required_provider_abi(self):
        self.candidates["ui/arm64-v8a"]["compatibility"]["imports"]["media3"] = symbols("new-media3-call")
        self.candidates["media3/arm64-v8a"]["compatibility"]["exports"] = symbols("media3-call", "new-media3-call")
        reused, _ = self.choose()
        self.assertNotIn("media3/arm64-v8a", reused)
        self.assertIn("media3/armeabi-v7a", reused)
        self.assertIn("ijk/arm64-v8a", reused)

    def test_changed_provider_updates_old_consumer_when_needed(self):
        self.eligible.remove("media3/arm64-v8a")
        self.old["ijk/arm64-v8a"]["compatibility"]["imports"]["media3"] = symbols("removed-call")
        self.candidates["ijk/arm64-v8a"]["compatibility"]["imports"]["media3"] = symbols("media3-call")
        reused, _ = self.choose()
        self.assertNotIn("ijk/arm64-v8a", reused)
        self.assertIn("ijk/armeabi-v7a", reused)

    def test_removed_provider_refreshes_old_consumer_only_for_affected_abi(self):
        key = "ijk/arm64-v8a"
        self.old[key]["compatibility"]["imports"]["removed"] = symbols("old-call")
        reused, decisions = self.choose()
        self.assertEqual(reused, sorted(self.eligible - {key}))
        self.assertEqual(decisions[key], "plugin-contract-changed: ijk/arm64-v8a -> removed/arm64-v8a")

    def test_rebuilt_consumer_with_missing_provider_still_fails(self):
        key = "ijk/arm64-v8a"
        self.old[key]["compatibility"]["imports"]["removed"] = symbols("old-call")
        self.candidates[key]["compatibility"]["imports"]["removed"] = symbols("old-call")
        with self.assertRaisesRegex(ValueError, "Plugin ijk/arm64-v8a requires missing provider removed/arm64-v8a"):
            self.choose()

    def test_new_resources_and_key_use_new_build_normally(self):
        for mutation in ("resources", "keyId"):
            with self.subTest(mutation=mutation):
                self.setUp()
                self.old["ijk/arm64-v8a"]["compatibility"][mutation] = symbols("removed-resource") if mutation == "resources" else "c" * 64
                reused, _ = self.choose()
                self.assertNotIn("ijk/arm64-v8a", reused)

    def test_first_release_uses_new_packages(self):
        self.eligible.clear()
        self.old.clear()
        self.assertEqual(self.choose()[0], [])

    def test_ui_must_keep_apis_used_by_installed_zhuiju(self):
        extension = self.plugin("zhuiju", "arm64-v8a")
        extension["pluginVersion"] = "1.0.12"
        extension["compatibility"]["imports"]["ui"] = symbols("ui-call")
        ui = self.candidates["ui/arm64-v8a"]
        ui["pluginVersion"] = "1.0.23"
        old = {"zhuiju/arm64-v8a": extension}
        new = {"ui/arm64-v8a": ui}
        reuse.check_rolling_upgrade(old, new, verify)
        ui["compatibility"]["exports"] = symbols("other")
        for before, after in ((old, new), (new, old)):
            with self.assertRaisesRegex(ValueError, "zhuiju/arm64-v8a 1.0.12 -> ui .*ui-call"):
                reuse.check_rolling_upgrade(before, after, verify)

    def test_actual_broken_new_package_still_fails(self):
        self.candidates["ui/arm64-v8a"]["compatibility"]["imports"]["media3"] = symbols("nonexistent-call")
        with self.assertRaisesRegex(ValueError, "Incompatible built plugins"):
            self.choose()

    def test_actual_missing_dependency_still_fails(self):
        self.candidates["ui/arm64-v8a"]["compatibility"]["imports"]["missing"] = symbols("missing-call")
        with self.assertRaisesRegex(ValueError, "missing provider"):
            self.choose()

    def test_real_plugin_change_and_host_release_continue_with_drifted_player(self):
        current = {"hostVersion": "1.0.6", "plugins": {
            identity: {"api": 1, "versions": {abi: "1.0.1" for abi in self.catalog["abis"]}}
            for identity in ("media3", "ijk", "ui")}}
        candidates = {key: {"fingerprint": "new-" + key, "path": key} for key in self.candidates}
        baseline = {"hostFingerprint": "old-host", "plugins": {key: {"fingerprint": "old-" + key} for key in candidates}}
        result = release.calculate_plan(current, baseline, "new-host", candidates, "host.apk", self.eligible)
        self.assertTrue(result["hostChanged"])
        self.assertEqual(result["changedPlugins"], ["ui/arm64-v8a", "ui/armeabi-v7a"])
        self.assertEqual(result["versions"]["plugins"]["media3"], current["plugins"]["media3"])
        self.assertEqual(result["versions"]["plugins"]["ijk"], current["plugins"]["ijk"])


if __name__ == "__main__":
    unittest.main()
