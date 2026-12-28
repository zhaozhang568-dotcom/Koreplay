package com.github.tvbox.osc.mobile.plugins.market

/** Public JSON format. URLs and optional mirror prefixes always come from the user or their catalog. */
internal data class MarketCatalog(
    val name: String,
    val description: String = "",
    val updatedAt: String = "",
    val mirrors: List<MarketMirror> = emptyList(),
    val entries: List<MarketEntry> = emptyList(),
)

internal data class MarketMirror(val name: String, val prefix: String)

internal data class MarketEntry(
    val id: String,
    val name: String,
    val kind: String,
    val description: String = "",
    val versions: List<MarketVersion> = emptyList(),
    val icon: String = "",
)

internal data class MarketVersion(
    val version: String,
    val abi: String,
    val url: String,
    val size: Long,
    val sha256: String,
    val notes: String = "",
    val publishedAt: String = "",
    val versionCode: Long? = null,
    val minHostVersion: String? = null,
    val maxHostVersion: String? = null,
    val minSdk: Int = 26,
    val minHostApi: Int? = null,
    val maxHostApi: Int? = null,
    val guardSha256: String? = null,
    val incompatibleHostVersions: List<String> = emptyList(),
)

internal fun hostApkDowngradeReason(installedCode: Long, candidateCode: Long?): String? =
    if (installedCode > 0 && candidateCode != null && candidateCode < installedCode) {
        "此 APK 的 Android 安装版本码低于当前本体，无法覆盖安装。请选择已重新打包的历史版本；如必须卸载后安装，请先备份数据。"
    } else null

internal enum class MarketOperation { IDLE, DOWNLOADING, VERIFYING, INSTALLING }

internal enum class MarketResultStatus { SUCCESS, ERROR, CANCELLED, APK_LAUNCHED, APK_PERMISSION }

internal data class MarketInstallResult(
    val id: Long,
    val entryId: String,
    val entryName: String,
    val kind: String,
    val version: String,
    val status: MarketResultStatus,
    val message: String,
    val restartRequired: Boolean = false,
)

internal data class MarketProgress(
    val entryId: String,
    val version: String,
    val received: Long,
    val total: Long?,
)

internal data class MarketUpdate(
    val entryId: String,
    val name: String,
    val installedVersion: String,
    val latestVersion: String,
)

internal data class PluginMarketState(
    val catalog: MarketCatalog? = null,
    val sourceUrl: String = "",
    val proxyPrefix: String = "",
    val installedVersions: Map<String, String> = emptyMap(),
    val hostVersion: String = "",
    val hostVersionCode: Long = 0,
    val hostApi: Int? = null,
    val supportedAbis: List<String> = emptyList(),
    val deviceAbis: List<String> = emptyList(),
    val sdkInt: Int = 26,
    val guardDigests: Map<String, String> = emptyMap(),
    val acceptsSignedGuardChanges: Boolean = false,
    val loading: Boolean = false,
    val operation: MarketOperation = MarketOperation.IDLE,
    val progress: MarketProgress? = null,
    val installResult: MarketInstallResult? = null,
    val message: String? = null,
    val error: Boolean = false,
    val restartRequired: Boolean = false,
    val pendingApk: Boolean = false,
    val cached: Boolean = false,
    val hostVersionKnown: Boolean = true,
    val hostVersionLabel: String = "",
    val releaseInstallSupported: Boolean = true,
    val installationUnsupportedReason: String? = null,
    val homeUpdateNoticesEnabled: Boolean = true,
    val homeUpdatesDismissed: Boolean = false,
    val ignoredHomeUpdates: Map<String, String> = emptyMap(),
) {
    val busy: Boolean get() = operation != MarketOperation.IDLE
    fun installedVersion(entry: MarketEntry): String? =
        if (entry.kind == "host") hostVersion.takeIf { hostVersionKnown && it.isNotBlank() } else installedVersions[entry.id]

    /** APKs may contain both ABIs; plugins must match the running process, not just the device. */
    fun compatibility(version: MarketVersion): String? {
        if (!releaseInstallSupported) return installationUnsupportedReason ?: "当前本体无法安装发行包，请使用正式发行版"
        val host = catalog?.entries?.any { it.kind == "host" && version in it.versions } == true
        val abis = if (host) deviceAbis else supportedAbis
        if (version.abi !in setOf("all", "any", "universal") && version.abi !in abis) return "与当前设备架构不匹配"
        if (version.minSdk > sdkInt) return "需要 Android API ${version.minSdk} 或更高版本"
        if (host) return hostApkDowngradeReason(hostVersionCode, version.versionCode)
        if (version.minHostVersion != null && compareMarketVersions(hostVersion, version.minHostVersion) < 0)
            return "需要本体 ${version.minHostVersion} 或更高版本"
        if (version.maxHostVersion != null && compareMarketVersions(hostVersion, version.maxHostVersion) > 0)
            return "需要本体 ${version.maxHostVersion} 或更早版本"
        if (hostApi != null && (version.minHostApi?.let { hostApi < it } == true ||
                    version.maxHostApi?.let { hostApi > it } == true)) return "插件接口与当前本体不兼容，请选择配套本体"
        if (hostVersionKnown && hostVersion.removePrefix("v") in version.incompatibleHostVersions)
            return "插件与当前本体版本不兼容，请先更新本体"
        if (!acceptsSignedGuardChanges && version.guardSha256 != null && guardDigests[version.abi]?.let { it != version.guardSha256 } == true)
            return "需要同一发布中的配套本体"
        return null
    }

    val updates: List<MarketUpdate> get() = catalog?.entries.orEmpty().mapNotNull { entry ->
        if (entry.kind == "host" && !releaseInstallSupported) return@mapNotNull null
        val installed = installedVersion(entry) ?: return@mapNotNull null
        val candidates = entry.versions.filter { compatibility(it) == null }
        val latest = candidates.maxWithOrNull { a, b ->
            compareMarketVersions(a.version, b.version).takeIf { it != 0 }
                ?: if (entry.kind == "host") (a.versionCode ?: 0L).compareTo(b.versionCode ?: 0L) else 0
        }
        latest ?: return@mapNotNull null
        val versionDiff = compareMarketVersions(latest.version, installed)
        val newer = versionDiff > 0 || (entry.kind == "host" && versionDiff == 0 && latest.versionCode != null && latest.versionCode > hostVersionCode)
        if (newer) MarketUpdate(entry.id, entry.name, installed, latest.version) else null
    }
    fun updateFor(entry: MarketEntry): MarketUpdate? = updates.firstOrNull { it.entryId == entry.id }

    /** Home preferences never change the full market/manager update list. */
    val homeUpdates: List<MarketUpdate> get() = if (!homeUpdateNoticesEnabled || homeUpdatesDismissed) emptyList()
        else updates.filter { ignoredHomeUpdates[it.entryId] != it.latestVersion }
}

internal data class MarketHostIdentity(
    val version: String = "",
    val versionCode: Long = 0,
    val label: String,
    val installSupported: Boolean,
    val unsupportedReason: String? = null,
) {
    val versionKnown: Boolean get() = version.isNotBlank() && versionCode > 0
}

internal const val MARKET_SUCCESS_REFRESH_MS = 6L * 60 * 60 * 1000
internal const val MARKET_FAILED_RETRY_MS = 60L * 1000

internal fun shouldRefreshMarket(now: Long, lastSuccess: Long, lastAttempt: Long, failed: Boolean): Boolean {
    val due = failed || lastSuccess == 0L || now < lastSuccess || now - lastSuccess >= MARKET_SUCCESS_REFRESH_MS
    return due && (lastAttempt == 0L || now < lastAttempt || now - lastAttempt >= MARKET_FAILED_RETRY_MS)
}

/** Numeric components and prerelease identifiers follow SemVer ordering; build metadata is ignored. */
internal fun compareMarketVersions(left: String, right: String): Int {
    fun split(value: String): Pair<List<String>, List<String>?> {
        val clean = value.trim().removePrefix("v").substringBefore('+')
        val parts = clean.split('-', limit = 2)
        return parts[0].split('.') to parts.getOrNull(1)?.split('.')
    }
    fun number(a: String, b: String): Int {
        val x = a.trimStart('0').ifEmpty { "0" }; val y = b.trimStart('0').ifEmpty { "0" }
        return x.length.compareTo(y.length).takeIf { it != 0 } ?: x.compareTo(y)
    }
    val (a, ap) = split(left); val (b, bp) = split(right)
    for (index in 0 until maxOf(a.size, b.size)) {
        val result = number(a.getOrElse(index) { "0" }, b.getOrElse(index) { "0" })
        if (result != 0) return result
    }
    if (ap == null || bp == null) return if (ap == bp) 0 else if (ap == null) 1 else -1
    for (index in 0 until minOf(ap.size, bp.size)) {
        val x = ap[index]; val y = bp[index]
        val xn = x.all(Char::isDigit); val yn = y.all(Char::isDigit)
        val result = if (xn && yn) number(x, y) else if (xn != yn) { if (xn) -1 else 1 } else x.compareTo(y)
        if (result != 0) return result
    }
    return ap.size.compareTo(bp.size)
}
