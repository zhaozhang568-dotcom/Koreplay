"""Choose a compatible mix of released and newly built runtime plugins."""


def check_rolling_upgrade(published, selected, verifier):
    """Check both installation orders for independently updated plugins."""
    failures = []
    for consumers, providers in ((published, selected), (selected, published)):
        for key, consumer in consumers.items():
            # A first-time extension installation can require the updated UI.
            # It cannot already be present during the upgrade.
            if key not in published and consumer.get("kind") == "extension":
                continue
            identity, abi = key.split("/")
            for dependency, required in consumer["compatibility"]["imports"].items():
                if dependency in ("host", identity):
                    continue
                provider = providers.get(f"{dependency}/{abi}")
                if provider is None:
                    continue
                missing = verifier.missing_symbols(required, provider["compatibility"]["exports"])
                if missing:
                    failures.append(f"{key} {consumer['pluginVersion']} -> {dependency} "
                                    f"{provider['pluginVersion']}: {len(missing)} missing: "
                                    + ", ".join(sorted(missing)[:8]))
    if failures:
        raise ValueError("Incompatible rolling plugin upgrade:\n" + "\n".join(failures))


def select_plugins(catalog, candidates, published, eligible, verifier):
    """Reuse unchanged inputs; real interface changes fall back to the new build.

    Compatibility is checked against the final mix, including imports between
    plugins. A harmless compiler difference is never a reason to fail a release.
    """
    selected = dict(candidates)
    reused = set()
    decisions = {}
    for key in sorted(eligible):
        previous = published[key]
        if (previous.get("guardSha256") != candidates[key].get("guardSha256")
                and catalog["pluginSystem"].get("acceptsSignedGuardChanges") is not True):
            decisions[key] = "guard-library-changed"
            continue
        def non_dex(manifest):
            return sorted((entry["path"], entry["size"], entry["sha256"])
                          for entry in manifest.get("files", []) if not entry["path"].endswith(".dex"))
        if non_dex(previous) != non_dex(candidates[key]):
            # Native libraries/assets are executable inputs too. A changed
            # resolved dependency is a real update, even at the same Git ref.
            decisions[key] = "native-or-asset-content-changed"
            continue
        try:
            verifier.check_plugin_compatibility(previous, catalog)
        except ValueError as error:
            decisions[key] = "host-contract-changed: " + str(error)
        else:
            selected[key] = previous
            reused.add(key)
            decisions[key] = "unchanged-inputs-compatible-published-package"

    # Replacing an old consumer/provider can expose another dependency change.
    # Each pass removes at least one reuse, so this converges in <= N+1 passes.
    while True:
        refresh = set()
        for consumer_key, consumer in sorted(selected.items()):
            identity, abi = consumer_key.split("/")
            for provider_id in consumer["compatibility"]["imports"]:
                if provider_id in ("host", identity):
                    continue
                provider_key = f"{provider_id}/{abi}"
                if provider_key not in selected:
                    if consumer_key in reused:
                        # The rebuilt consumer may no longer need a removed
                        # provider. Check that package before rejecting the mix.
                        refresh.add(consumer_key)
                        decisions[consumer_key] = f"plugin-contract-changed: {consumer_key} -> {provider_key}"
                        continue
                    raise ValueError(f"Plugin {consumer_key} requires missing provider {provider_key}")
                try:
                    verifier.check_plugin_pair(consumer, selected[provider_key])
                except ValueError as error:
                    replacements = {consumer_key, provider_key} & reused
                    if not replacements:
                        raise ValueError(f"Incompatible built plugins {consumer_key} -> {provider_key}: {error}") from error
                    refresh.update(replacements)
                    for key in replacements:
                        decisions[key] = f"plugin-contract-changed: {consumer_key} -> {provider_key}"
        if not refresh:
            break
        for key in refresh:
            selected[key] = candidates[key]
        reused.difference_update(refresh)

    for key, manifest in selected.items():
        try:
            verifier.check_plugin_compatibility(manifest, catalog)
        except ValueError as error:
            raise ValueError(f"No compatible package for {key}: {error}") from error
    return sorted(reused), decisions
