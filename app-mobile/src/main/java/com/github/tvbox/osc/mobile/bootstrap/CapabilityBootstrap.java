package com.github.tvbox.osc.mobile.bootstrap;

import android.content.Context;
import android.content.res.AssetManager;
import android.os.Build;
import android.os.Process;
import android.util.Base64;

import com.github.tvbox.osc.mobile.BuildConfig;
import com.github.tvbox.osc.mobile.security.NativeIdentity;
import com.github.tvbox.osc.mobile.plugins.PluginPackageInstaller;
import com.github.tvbox.osc.mobile.plugins.manager.PluginCompatibility;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.*;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;
import java.util.zip.Deflater;
import java.util.zip.ZipOutputStream;
import java.security.DigestOutputStream;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import dalvik.system.BaseDexClassLoader;
import dalvik.system.DexClassLoader;

/** Authenticates independently versioned plugins before initializing business code. */
public final class CapabilityBootstrap {
    private static AssetManager assets;
    private static java.util.List<File> pendingAssetPacks = new ArrayList<>();
    private static boolean installed;
    private static int mountedAssetPacks;
    private static File libraries;
    private static final Set<String> installedCapabilities = new HashSet<>();
    private static final Set<String> extensionIds = new HashSet<>();
    private static final Map<String, String> pluginFailures = new LinkedHashMap<>();
    private static final Map<String, String> nativeLoadWarnings = new LinkedHashMap<>();

    private CapabilityBootstrap() {}

    public static AssetManager assets() { return assets; }

    /** 已挂载的插件资源包数量（自检用）。 */
    public static synchronized int mountedAssetPackCount() { return mountedAssetPacks; }

    public static synchronized boolean hasCapability(String id) {
        return BuildConfig.DEBUG || installedCapabilities.contains(id);
    }
    public static synchronized Set<String> installedCapabilities() {
        return new HashSet<>(installedCapabilities);
    }
    /** Loaded extension plugins. The host catalog never names them; they are found by scanning installed files. */
    public static synchronized Set<String> extensionIds() { return new HashSet<>(extensionIds); }
    public static synchronized Map<String, String> pluginFailures() { return new LinkedHashMap<>(pluginFailures); }
    /** Optional native preload failures do not mean the containing plugin was rejected. */
    public static synchronized Map<String, String> nativeLoadWarnings() { return new LinkedHashMap<>(nativeLoadWarnings); }
    public static String libraryPath(String name) {
        File file = libraries == null ? null : new File(libraries, System.mapLibraryName(name));
        return file != null && file.isFile() ? file.getAbsolutePath() : null;
    }

    public static synchronized void install(Context context) throws Exception {
        if (installed) return;
        if (BuildConfig.DEBUG) { installUnsignedExtensions(context); installed = true; return; }
        long started = android.os.SystemClock.elapsedRealtime();
        if (!NativeIdentity.INSTANCE.verify(context)) throw new SecurityException("Invalid release issuer");
        byte[] identifier = NativeIdentity.INSTANCE.keyId(context);
        if (identifier == null || identifier.length != 32) throw new SecurityException("Capability key unavailable");
        List<File> packages = new ArrayList<>();
        List<File> assetPacks = new ArrayList<>();
        File root;
        File nativeDir;
        int cacheHits = 0;
        int cacheBuilds = 0;
        List<Staged> allStaged = new ArrayList<>();
        try (ZipFile apk = new ZipFile(context.getApplicationInfo().sourceDir)) {
            byte[] payload = read(apk, "assets/koreplay/protection.json");
            JSONObject manifest = new JSONObject(new String(payload, StandardCharsets.UTF_8));
            byte[] encodedCertificate = Base64.decode(manifest.getString("signingCertificate"), Base64.DEFAULT);
            if (!hex(sha(encodedCertificate)).equals(BuildConfig.RELEASE_CERTIFICATE_SHA256)) throw new SecurityException("Wrong capability issuer");
            X509Certificate certificate = (X509Certificate) CertificateFactory.getInstance("X.509")
                    .generateCertificate(new ByteArrayInputStream(encodedCertificate));
            Signature verifier = Signature.getInstance(certificate.getPublicKey().getAlgorithm().equals("EC") ? "SHA256withECDSA" : "SHA256withRSA");
            verifier.initVerify(certificate);
            verifier.update(payload);
            byte[] signatureBytes = read(apk, "assets/koreplay/protection.sig");
            if (!verifier.verify(signatureBytes)) throw new SecurityException("Invalid capability signature");
            if (manifest.getInt("schema") != 1 || !manifest.getString("applicationId").equals(context.getPackageName()) ||
                    manifest.getLong("versionCode") != BuildConfig.VERSION_CODE) throw new SecurityException("Wrong capability version");
            installedCapabilities.clear();
            extensionIds.clear();
            pluginFailures.clear();
            installedCapabilities.add("host");
            JSONObject system = manifest.getJSONObject("pluginSystem");
            if (!hex(identifier).equals(system.getString("keyId"))) throw new SecurityException("Plugin key version unavailable");
            root = new File(context.getNoBackupFilesDir(), "capabilities/plugin-v2");
            nativeDir = new File(root, "lib");
            final File cacheRoot = new File(root, "cache");
            if (!nativeDir.isDirectory() && !nativeDir.mkdirs()) throw new IOException("Cannot create capability storage");
            if (!cacheRoot.isDirectory() && !cacheRoot.mkdirs()) throw new IOException("Cannot create capability storage");
            // Two processes of this app may start together; only one of them may rebuild the cache.
            try (RandomAccessFile lockFile = new RandomAccessFile(new File(root, ".lock"), "rw");
                 java.nio.channels.FileLock ignoredLock = lockFile.getChannel().lock()) {
            // Older builds kept decrypted packs and dexopt output here; neither belongs on the device now.
            File[] stalePacks = root.listFiles((directory, name) -> name.endsWith(".apk") && !name.endsWith("-assets.apk"));
            if (stalePacks != null) for (File file : stalePacks) file.delete();
            deleteTree(new File(root, "oat"));
            // Builds before the launch cache staged into code/ and wiped it after every launch.
            deleteTree(new File(root, "code"));
            final String keyId = system.getString("keyId");
            // The cache is only trusted for the exact APK that built it: an update changes path, size or mtime.
            File apkFile = new File(context.getApplicationInfo().sourceDir);
            final String apkIdentity = apkFile.getAbsolutePath() + ":" + apkFile.length() + ":" + apkFile.lastModified()
                    + ":" + BuildConfig.VERSION_CODE + ":" + BuildConfig.HOST_COMPONENT_VERSION;
            final Set<String> activeCaches = new HashSet<>();
            // Every host class the bootstrap does not need lives in this sealed payload; its key only
            // exists when the manifest above verified against the pinned release key.
            JSONObject corePayload = manifest.optJSONObject("corePayload");
            if (corePayload != null) {
                File coreCache = new File(cacheRoot, "core");
                activeCaches.add(coreCache.getName());
                // No apkIdentity: the payload hashes already pin the content, so a host update that
                // ships the same core reuses the cache instead of decrypting it all over again.
                String coreFingerprint = "core|" + corePayload.getString("plainSha256") + "|" + corePayload.getString("sha256")
                        + "|" + keyId;
                Staged core = loadCache(context, coreCache, "core", "core", coreFingerprint, nativeDir);
                if (core == null) {
                    byte[] coreKey = NativeIdentity.INSTANCE.pluginKey(context, "core", "core-payload",
                            corePayload.getString("plainSha256"), payload, signatureBytes);
                    if (coreKey == null) throw new SecurityException("Core payload key unavailable");
                    byte[] sealed = read(apk, corePayload.getString("path"));
                    if (sealed.length != corePayload.getLong("size") || !hex(sha(sealed)).equals(corePayload.getString("sha256"))) {
                        throw new SecurityException("Modified core payload");
                    }
                    Cipher coreCipher = Cipher.getInstance("AES/GCM/NoPadding");
                    coreCipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(coreKey, "AES"),
                            new GCMParameterSpec(128, Base64.decode(corePayload.getString("iv"), Base64.DEFAULT)));
                    coreCipher.updateAAD((context.getPackageName() + "|plugin-v2|core|core-payload|" + keyId)
                            .getBytes(StandardCharsets.UTF_8));
                    byte[] corePlain = coreCipher.doFinal(sealed);
                    Arrays.fill(coreKey, (byte) 0);
                    if (!hex(sha(corePlain)).equals(corePayload.getString("plainSha256"))) throw new SecurityException("Invalid core payload");
                    File work = freshDirectory(cacheRoot, coreCache.getName());
                    File coreDex = new File(work, "classes.dex");
                    atomicWrite(coreDex, new ByteArrayInputStream(corePlain));
                    Arrays.fill(corePlain, (byte) 0);
                    core = commitCache(context, work, coreCache, "core", "core", coreFingerprint,
                            metaLine("code", coreDex, corePayload.getString("plainSha256")), nativeDir);
                    cacheBuilds++;
                } else {
                    cacheHits++;
                }
                packages.addAll(core.code);
                allStaged.add(core);
            }
            JSONArray abis = manifest.getJSONArray("abis");
            Set<String> provided = new HashSet<>();
            for (int i = 0; i < abis.length(); i++) provided.add(abis.getString(i));
            String abi = null;
            for (String supported : Process.is64Bit() ? Build.SUPPORTED_64_BIT_ABIS : Build.SUPPORTED_32_BIT_ABIS) {
                if (provided.contains(supported)) { abi = supported; break; }
            }
            if (abi == null) throw new SecurityException("Unsupported capability ABI");
            extractBuiltinPlugins(context, apk, abi, apkIdentity);
            Map<String, JSONObject> candidates = new LinkedHashMap<>();
            Map<String, byte[]> pluginKeys = new LinkedHashMap<>();
            Map<String, byte[]> pluginManifests = new LinkedHashMap<>();
            Map<String, byte[]> pluginSignatures = new LinkedHashMap<>();
            Map<String, File> pluginFiles = new LinkedHashMap<>();
            Iterator<String> supportedIds = system.getJSONObject("apis").keys();
            while (supportedIds.hasNext()) {
                String id = supportedIds.next();
                if (!id.matches("[a-z][a-z0-9-]{0,39}")) throw new SecurityException("Invalid capability ID");
                File installedPlugin = new File(context.getNoBackupFilesDir(), "plugins/" + id + "-" + abi + ".koreplugin");
                if (installedPlugin.isFile()) {
                    try {
                        PluginPackageInstaller.Validated external = PluginPackageInstaller.validate(context, installedPlugin);
                        if (!id.equals(external.getManifest().getString("pluginId")) || !abi.equals(external.getManifest().getJSONArray("abis").getString(0))) {
                            throw new SecurityException("Installed plugin identity mismatch");
                        }
                        candidates.put(id, external.getManifest());
                        pluginKeys.put(id, external.getPayloadKey());
                        pluginManifests.put(id, external.getManifestBytes());
                        pluginSignatures.put(id, external.getSignature());
                        pluginFiles.put(id, installedPlugin);
                    } catch (Exception invalidPlugin) {
                        android.util.Log.e("CapabilityBootstrap", "Rejected installed plugin " + id, invalidPlugin);
                        pluginFailures.put(id, invalidPlugin.getMessage() == null ? "插件无法验证，请更新此插件。" : invalidPlugin.getMessage());
                    }
                }
            }
            // Extension plugins: any other installed file for this ABI whose signed manifest says it is one.
            Set<String> extensions = new HashSet<>();
            JSONObject builtinIds = system.getJSONObject("apis");
            String suffix = "-" + abi + ".koreplugin";
            File[] installedFiles = new File(context.getNoBackupFilesDir(), "plugins").listFiles();
            if (installedFiles != null) {
                Arrays.sort(installedFiles);
                for (File file : installedFiles) {
                    String name = file.getName();
                    if (!file.isFile() || !name.endsWith(suffix)) continue;
                    String id = name.substring(0, name.length() - suffix.length());
                    if (builtinIds.has(id) || !id.matches("[a-z][a-z0-9]{0,39}")) continue;
                    try {
                        PluginPackageInstaller.Validated external = PluginPackageInstaller.validate(context, file);
                        if (!"extension".equals(external.getManifest().optString("kind")) || !id.equals(external.getManifest().getString("pluginId")) ||
                                !abi.equals(external.getManifest().getJSONArray("abis").getString(0))) {
                            throw new SecurityException("Installed plugin identity mismatch");
                        }
                        candidates.put(id, external.getManifest());
                        pluginKeys.put(id, external.getPayloadKey());
                        pluginManifests.put(id, external.getManifestBytes());
                        pluginSignatures.put(id, external.getSignature());
                        pluginFiles.put(id, file);
                        extensions.add(id);
                    } catch (Exception invalidPlugin) {
                        android.util.Log.e("CapabilityBootstrap", "Rejected installed extension " + id, invalidPlugin);
                        pluginFailures.put(id, invalidPlugin.getMessage() == null ? "插件无法验证，请更新此插件。" : invalidPlugin.getMessage());
                    }
                }
            }
            long validated = android.os.SystemClock.elapsedRealtime();
            Set<String> incompatible = new HashSet<>();
            for (Map.Entry<String, JSONObject> consumer : candidates.entrySet()) {
                for (Map.Entry<String, JSONObject> provider : candidates.entrySet()) {
                    if (consumer.getKey().equals(provider.getKey())) continue;
                    try { PluginCompatibility.checkPair(consumer.getValue(), provider.getValue()); }
                    catch (Exception error) {
                        incompatible.add(consumer.getKey());
                        pluginFailures.put(consumer.getKey(), error.getMessage());
                    }
                }
            }
            for (String id : incompatible) candidates.remove(id);
            // An extension calls into the plugins it was built against (usually the UI); without them it cannot run.
            dropMissingExtensions(candidates, extensions);
            android.util.Log.i("CapabilityBootstrap", "Validated " + candidates.size() + " plugins in "
                    + (validated - started) + " ms, pair checks " + (android.os.SystemClock.elapsedRealtime() - validated) + " ms");
            // A cache hit costs a stamp check; a miss (first launch, plugin or host update) decrypts and
            // splits the plugin once. Both are independent per plugin, so they run in parallel, while the
            // attach step below stays sequential: the class loader is only touched from the main thread.
            final String stagedAbi = abi;
            Map<String, java.util.concurrent.Future<Staged>> stagingTasks = new LinkedHashMap<>();
            java.util.concurrent.ExecutorService stagingPool = java.util.concurrent.Executors.newFixedThreadPool(
                    Math.max(1, Math.min(Math.min(6, Runtime.getRuntime().availableProcessors()), candidates.size())));
            try {
                for (Map.Entry<String, JSONObject> candidate : candidates.entrySet()) {
                    final String id = candidate.getKey();
                    final JSONObject pluginManifest = candidate.getValue();
                    final File pluginFile = pluginFiles.get(id);
                    final byte[] manifestBytes = pluginManifests.get(id);
                    final byte[] pluginSignature = pluginSignatures.get(id);
                    final File cacheDir = new File(cacheRoot, id + "-" + stagedAbi);
                    activeCaches.add(cacheDir.getName());
                    stagingTasks.put(id, stagingPool.submit(() -> {
                        long stageStarted = android.os.SystemClock.elapsedRealtime();
                        JSONObject plugin = pluginManifest.getJSONObject("payload");
                        String plainHash = plugin.getString("plainSha256");
                        if (!plainHash.matches("[0-9a-f]{64}")) throw new SecurityException("Invalid plugin digest");
                        // No apkIdentity: plainHash + manifest hash pin the plugin content, so updating the
                        // host no longer rebuilds every plugin cache on the first launch after install.
                        String fingerprint = id + "|" + stagedAbi + "|" + plainHash + "|" + hex(sha(manifestBytes)) + "|"
                                + pluginFile.length() + ":" + pluginFile.lastModified() + "|" + keyId;
                        Staged staged = loadCache(context, cacheDir, id, stagedAbi, fingerprint, nativeDir);
                        if (staged == null) {
                            staged = buildPluginCache(context, cacheRoot, cacheDir, nativeDir, id, stagedAbi, keyId, fingerprint,
                                    pluginFile, plugin, pluginManifest, manifestBytes, pluginSignature);
                        }
                        android.util.Log.i("CapabilityBootstrap", (staged.cached ? "cache hit " : "staged ") + id + " in "
                                + (android.os.SystemClock.elapsedRealtime() - stageStarted) + " ms");
                        return staged;
                    }));
                }
            } finally {
                stagingPool.shutdown();
            }
            Exception stagingFailure = null;
            Map<String, Staged> stagedPlugins = new LinkedHashMap<>();
            for (Map.Entry<String, java.util.concurrent.Future<Staged>> task : stagingTasks.entrySet()) {
                try {
                    stagedPlugins.put(task.getKey(), task.getValue().get());
                } catch (java.util.concurrent.ExecutionException error) {
                    Throwable cause = error.getCause();
                    String id = task.getKey();
                    if (rejectOptionalPlayer(id, cause)) {
                        candidates.remove(id);
                        activeCaches.remove(id + "-" + stagedAbi);
                        continue;
                    }
                    if (cause instanceof Error) throw (Error) cause;
                    if (stagingFailure == null) stagingFailure = new IOException("准备插件 " + id + " (" + stagedAbi + ") 失败", cause);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw interrupted;
                }
            }
            if (stagingFailure != null) throw stagingFailure;
            dropMissingExtensions(candidates, extensions);
            stagedPlugins.keySet().retainAll(candidates.keySet());
            // Assemble in catalog order so the dex path is the same on every launch.
            Set<String> nativeNames = new HashSet<>();
            for (Map.Entry<String, Staged> entry : stagedPlugins.entrySet()) {
                Staged staged = entry.getValue();
                for (String name : staged.natives) {
                    if (!nativeNames.add(name)) throw new SecurityException("Invalid native dependency");
                }
                packages.addAll(staged.code);
                if (staged.assets != null) assetPacks.add(staged.assets);
                if (staged.cached) cacheHits++; else cacheBuilds++;
                allStaged.add(staged);
                installedCapabilities.add(entry.getKey());
                if (extensions.contains(entry.getKey())) extensionIds.add(entry.getKey());
            }
            // A removed plugin must not leave loadable native libraries behind.
            File[] cachedLibraries = nativeDir.listFiles();
            if (cachedLibraries != null) for (File file : cachedLibraries) {
                if (!nativeNames.contains(file.getName()) && !file.delete()) throw new IOException("Cannot remove stale native library");
            }
            // Nor cached code: drop caches of removed plugins and unfinished builds.
            File[] caches = cacheRoot.listFiles();
            if (caches != null) for (File cache : caches) {
                if (!activeCaches.contains(cache.getName())) deleteTree(cache);
            }
            }
        } finally { Arrays.fill(identifier, (byte) 0); }
        ClassLoader host = context.getClassLoader();
        long attachStarted = android.os.SystemClock.elapsedRealtime();
        if (!packages.isEmpty()) {
            StringBuilder paths = new StringBuilder();
            for (File pack : packages) {
                if (paths.length() > 0) paths.append(File.pathSeparator);
                paths.append(pack.getAbsolutePath());
            }
            // ART keeps one defining class loader, preserving existing JNI/Compose/CatVod type identity.
            Field pathList = BaseDexClassLoader.class.getDeclaredField("pathList");
            pathList.setAccessible(true);
            Object hostPaths = pathList.get(host);
            if (addDexPath(hostPaths, paths.toString())) {
                append(hostPaths, nativeElements(hostPaths, nativeDir), "nativeLibraryPathElements");
            } else {
                // Only for ROMs without DexPathList.addDexPath.
                android.util.Log.w("CapabilityBootstrap", "No DexPathList.addDexPath, attaching packs through a temporary loader");
                DexClassLoader plugins = new DexClassLoader(paths.toString(), context.getCodeCacheDir().getAbsolutePath(), nativeDir.getAbsolutePath(), host);
                Object pluginPaths = pathList.get(plugins);
                append(hostPaths, elementsOf(pluginPaths, "dexElements"), "dexElements");
                append(hostPaths, elementsOf(pluginPaths, "nativeLibraryPathElements"), "nativeLibraryPathElements");
            }
        }
        libraries = nativeDir;
        // Preload shared dependencies by absolute path. Their callers can remain lazy.
        // The app's linker namespace already exists because the identity guard was loaded first.
        for (String name : new String[]{"crypto_python", "ssl_python", "sqlite3_python",
                "crypto_chaquopy", "ssl_chaquopy", "sqlite3_chaquopy"}) {
            String path = libraryPath(name);
            if (path != null) System.load(path);
        }
        nativeLoadWarnings.clear();
        OptionalFfmpegPreloader.load(CapabilityBootstrap::libraryPath, System::load, (name, error) -> {
            nativeLoadWarnings.put(name, error.toString());
            android.util.Log.w("CapabilityBootstrap", "Optional FFmpeg dependency preload failed: " + name, error);
        });
        pendingAssetPacks = new ArrayList<>(assetPacks);
        android.util.Log.i("CapabilityBootstrap", "attached code+assets in "
                + (android.os.SystemClock.elapsedRealtime() - attachStarted) + " ms");
        // The cached packs stay on disk: the next launch maps them directly instead of decrypting again,
        // and ART can keep what it verified or compiled for them.
        installed = true;
        long hashedBytes = 0;
        long checkMillis = 0;
        List<Entry> deferred = new ArrayList<>();
        for (Staged staged : allStaged) {
            hashedBytes += staged.hashedBytes;
            checkMillis += staged.checkMillis;
            deferred.addAll(staged.deferred);
        }
        scheduleDeferredChecks(deferred);
        android.util.Log.i("CapabilityBootstrap", "Loaded " + installedCapabilities + " in "
                + (android.os.SystemClock.elapsedRealtime() - started) + " ms (cache hits " + cacheHits
                + ", rebuilt " + cacheBuilds + "; integrity: hashed "
                + (hashedBytes >> 20) + " MB, deferred " + deferred.size() + ", " + checkMillis + " ms)");
    }

    static boolean rejectOptionalPlayer(String id, Throwable cause) {
        if (!"ijk".equals(id) || !(cause instanceof IOException || cause instanceof SecurityException || cause instanceof LinkageError)) return false;
        String detail = cause.getMessage();
        pluginFailures.put(id, "IJK 准备失败：" + cause.getClass().getSimpleName() + (detail == null ? "" : "：" + detail));
        android.util.Log.e("CapabilityBootstrap", "Rejected IJK during startup", cause);
        return true;
    }


    /**
     * 未签直装（自编 debug 版）：扫描 plugins/*.unsigned.zip，明文 dex 直接挂到宿主
     * class loader，extension id 登记供 MobileExtensions 发现。签发包路径不受影响。
     */
    private static void installUnsignedExtensions(Context context) {
        File dir = new File(context.getNoBackupFilesDir(), "plugins");
        File[] files = dir.listFiles((d, name) -> name.endsWith(".unsigned.zip"));
        if (files == null || files.length == 0) return;
        Arrays.sort(files);
        List<File> dexFiles = new ArrayList<>();
        List<String> ids = new ArrayList<>();
        for (File file : files) {
            try {
                String id = null;
                List<String> dexNames = new ArrayList<>();
                try (ZipFile zip = new ZipFile(file)) {
                    ZipEntry requestEntry = zip.getEntry("plugin-request.json");
                    if (requestEntry == null) continue;
                    JSONObject request = new JSONObject(new String(readAll(zip.getInputStream(requestEntry)), StandardCharsets.UTF_8));
                    id = request.getString("pluginId");
                    Enumeration<? extends ZipEntry> entries = zip.entries();
                    while (entries.hasMoreElements()) {
                        String name = entries.nextElement().getName();
                        if (dexEntry(name)) dexNames.add(name);
                    }
                }
                if (id == null || !id.matches("[a-z][a-z0-9-]{0,39}") || dexNames.isEmpty()) continue;
                Collections.sort(dexNames, Comparator.comparingInt(CapabilityBootstrap::dexIndex));
                // 目录名带包哈希，换包自动换目录，不吃旧 dex。
                String stamp = hex(sha(readFile(file))).substring(0, 16);
                File stage = new File(context.getNoBackupFilesDir(), "capabilities/unsigned/" + id + "-" + stamp);
                if (!stage.isDirectory() && !stage.mkdirs()) throw new IOException("Cannot stage unsigned plugin");
                try (ZipFile zip = new ZipFile(file)) {
                    for (String name : dexNames) {
                        File dex = new File(stage, name);
                        if (!dex.isFile() || dex.length() != zip.getEntry(name).getSize()) {
                            atomicWrite(dex, zip.getInputStream(zip.getEntry(name)));
                        }
                        dex.setReadOnly();
                        dexFiles.add(dex);
                    }
                }
                ids.add(id);
            } catch (Exception error) {
                android.util.Log.e("CapabilityBootstrap", "Unsigned plugin failed: " + file.getName(), error);
            }
        }
        if (dexFiles.isEmpty()) return;
        try {
            StringBuilder paths = new StringBuilder();
            for (File dex : dexFiles) {
                if (paths.length() > 0) paths.append(File.pathSeparator);
                paths.append(dex.getAbsolutePath());
            }
            ClassLoader host = context.getClassLoader();
            Field pathList = BaseDexClassLoader.class.getDeclaredField("pathList");
            pathList.setAccessible(true);
            Object hostPaths = pathList.get(host);
            if (!addDexPath(hostPaths, paths.toString())) {
                DexClassLoader plugins = new DexClassLoader(paths.toString(),
                        context.getCodeCacheDir().getAbsolutePath(), null, host);
                append(hostPaths, elementsOf(pathList.get(plugins), "dexElements"), "dexElements");
            }
            for (String id : ids) {
                extensionIds.add(id);
                installedCapabilities.add(id);
            }
            android.util.Log.i("CapabilityBootstrap", "Unsigned extensions loaded: " + ids);
        } catch (Exception error) {
            android.util.Log.e("CapabilityBootstrap", "Unsigned extensions attach failed", error);
        }
    }

    private static void dropMissingExtensions(Map<String, JSONObject> candidates, Set<String> extensions) throws Exception {
        boolean dropped = true;
        while (dropped) {
            dropped = false;
            for (String id : new ArrayList<>(extensions)) {
                if (!candidates.containsKey(id)) continue;
                JSONArray required = candidates.get(id).optJSONArray("requires");
                if (required != null) {
                    for (int dependency = 0; dependency < required.length(); dependency++) {
                        String provider = required.getString(dependency);
                        if (provider.equals("host") || candidates.containsKey(provider)) continue;
                        candidates.remove(id);
                        pluginFailures.put(id, "需要先安装 " + provider + " 插件");
                        dropped = true;
                        break;
                    }
                    if (!candidates.containsKey(id)) continue;
                }
                JSONObject imports = candidates.get(id).getJSONObject("compatibility").getJSONObject("imports");
                Iterator<String> providers = imports.keys();
                while (providers.hasNext()) {
                    String provider = providers.next();
                    if (provider.equals("host") || imports.optString(provider).isEmpty() || candidates.containsKey(provider)) continue;
                    candidates.remove(id);
                    pluginFailures.put(id, "需要先安装" + ("ui".equals(provider) ? "界面插件" : " " + provider + " 插件"));
                    dropped = true;
                    break;
                }
            }
        }
    }

    /**
     * 挂插件资源包。必须等 WebView provider 初始化之后再调用：动态 addAssetPath 会让
     * WebViewDelegate.getPackageId 找不到 com.google.android.webview，provider 初始化直接抛
     * Package not found；同时必须早于 super.onCreate 里的 node/本机服务初始化，它们要读这些 assets。
     */
    public static synchronized void mountAssets(Context context) {
        if (pendingAssetPacks.isEmpty() || assets != null) return;
        java.util.List<File> packs = pendingAssetPacks;
        pendingAssetPacks = new ArrayList<>();
        mountPluginAssets(context, packs);
    }

    private static void mountPluginAssets(Context context, java.util.List<File> packs) {
        if (packs.isEmpty()) return;
        AssetManager merged = context.getAssets();
        java.lang.reflect.Method addPath;
        try {
            addPath = AssetManager.class.getMethod("addAssetPath", String.class);
        } catch (Throwable error) {
            android.util.Log.w("CapabilityBootstrap", "no addAssetPath", error);
            return;
        }
        int mounted = 0;
        for (File pack : packs) {
            try {
                if (((Integer) addPath.invoke(merged, pack.getAbsolutePath())) == 0) {
                    android.util.Log.w("CapabilityBootstrap", "cannot mount " + pack.getName());
                } else {
                    mounted++;
                }
            } catch (Throwable error) {
                android.util.Log.w("CapabilityBootstrap", "mount failed " + pack.getName(), error);
            }
        }
        assets = merged;
        mountedAssetPacks = mounted;
        android.util.Log.i("CapabilityBootstrap", "mounted " + mounted + "/" + packs.size() + " asset pack(s)");
        // 资源包属于启动缓存，下次启动直接挂载，不再删除
    }

    private static Object pathList(ClassLoader loader) throws Exception {
        Field field = BaseDexClassLoader.class.getDeclaredField("pathList");
        field.setAccessible(true);
        return field.get(loader);
    }

    private static Object elementsOf(Object paths, String name) throws Exception {        Field field = paths.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(paths);
    }

    private static void append(Object target, Object values, String name) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        Object left = field.get(target);
        int first = Array.getLength(left), second = Array.getLength(values);
        Object joined = Array.newInstance(left.getClass().getComponentType(), first + second);
        System.arraycopy(left, 0, joined, 0, first);
        System.arraycopy(values, 0, joined, first, second);
        field.set(target, joined);
    }

    // Registers the packs on the host loader; a temporary DexClassLoader would be a second owner.
    private static boolean addDexPath(Object hostPaths, String paths) throws Exception {
        Method add;
        try {
            add = hostPaths.getClass().getDeclaredMethod("addDexPath", String.class, File.class);
            add.setAccessible(true);
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            return false;
        }
        add.invoke(hostPaths, paths, null);
        return true;
    }

    // Newer ART keeps native library elements in their own type; older releases reuse Element.
    private static Object nativeElements(Object hostPaths, File nativeDir) throws Exception {
        Field field = hostPaths.getClass().getDeclaredField("nativeLibraryPathElements");
        field.setAccessible(true);
        Class<?> element = field.get(hostPaths).getClass().getComponentType();
        boolean directoryOnly = element.getName().endsWith("$NativeLibraryElement");
        Constructor<?> constructor = directoryOnly
                ? element.getDeclaredConstructor(File.class)
                : element.getDeclaredConstructor(File.class, boolean.class, File.class, Class.forName("dalvik.system.DexFile"));
        constructor.setAccessible(true);
        Object elements = Array.newInstance(element, 1);
        Array.set(elements, 0, directoryOnly
                ? constructor.newInstance(nativeDir)
                : constructor.newInstance(nativeDir, true, null, null));
        return elements;
    }

    private static boolean sameFiles(JSONArray left, JSONArray right) throws Exception {
        if (left.length() != right.length()) return false;
        Map<String, String> inventory = new HashMap<>();
        for (int index = 0; index < left.length(); index++) {
            JSONObject file = left.getJSONObject(index);
            String key = file.getString("path");
            if (inventory.put(key, file.getLong("size") + ":" + file.getString("sha256")) != null) return false;
        }
        for (int index = 0; index < right.length(); index++) {
            JSONObject file = right.getJSONObject(index);
            String key = file.getString("path");
            if (!Objects.equals(inventory.get(key), file.getLong("size") + ":" + file.getString("sha256"))) return false;
        }
        return true;
    }

    /** Native decrypts straight to a staged file; Java never sees the payload bytes. */
    private static File decrypt(Context context, File pluginFile, JSONObject plugin, JSONObject manifest, String id,
                               String abi, String keyId, byte[] manifestBytes, byte[] signature, File codeDir) throws Exception {
        byte[] sealed;
        try (ZipFile externalZip = new ZipFile(pluginFile)) { sealed = read(externalZip, "payload.kpg"); }
        // The GCM tag authenticates every sealed byte under a key bound to plainSha256, so hashing the
        // sealed payload as well only repeated that proof.
        if (sealed.length != plugin.getLong("size")) throw new SecurityException("Modified capability pack");
        String guardDigest = manifest.getString("guardSha256");
        if (!guardDigest.matches("[0-9a-f]{64}")) throw new SecurityException("Invalid guard binding");
        String aad = context.getPackageName() + "|plugin-v2|" + id + "|" + abi + "|" + keyId + "|" + guardDigest;
        File staged = new File(codeDir, id + "-" + abi + ".part");
        String written = NativeIdentity.INSTANCE.decryptPayloadToFile(context, id, abi, plugin.getString("plainSha256"),
                Base64.decode(plugin.getString("iv"), Base64.DEFAULT), sealed, aad, staged.getAbsolutePath(),
                manifestBytes, signature);
        if (written == null) throw new SecurityException("Plugin payload verification failed");
        // No second hash of the whole plaintext: the GCM tag verified inside native under a key
        // bound to plainSha256 already proves these bytes, and everything split out of the bundle
        // is checked again (native libraries against the signed manifest, code/assets digests are
        // recorded in the cache meta and re-verified on every later launch). Re-reading tens of
        // megabytes per plugin here was a large slice of first-launch time on TV boxes.
        return staged;
    }

    private static void installNative(File nativeDir, Set<String> nativeNames, Map<String, String> signedDigests, String path, InputStream content) throws Exception {
        String name = path.substring(path.lastIndexOf('/') + 1);
        if (!name.matches("lib[A-Za-z0-9_+.-]+\\.so") || !nativeNames.add(name)) throw new SecurityException("Invalid native dependency");
        String expected = signedDigests.get(path);
        if (expected == null) throw new SecurityException("Unlisted native dependency");
        File target = new File(nativeDir, name);
        boolean intact;
        // An unreadable library is treated like a modified one and rewritten from the plugin.
        try { intact = target.isFile() && hash(target).equals(expected); } catch (IOException unreadable) { intact = false; }
        if (!intact) {
            // Digest is computed while the bytes stream to disk, so the freshly written
            // library does not have to be read back whole just to prove it landed intact.
            if (!atomicWriteDigest(target, content).equals(expected)) {
                target.delete();
                throw new SecurityException("Invalid native dependency");
            }
        }
    }

    private static void deleteTree(File target) {
        File[] children = target.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        target.delete();
    }

    // ---------------------------------------------------------------------------------------------
    // Launch cache: a plugin is decrypted and split once, then later launches map the cached packs.
    // ---------------------------------------------------------------------------------------------

    private static final String CODE_PACK = "code.zip";
    private static final String ASSET_PACK = "assets.zip";
    private static final String CACHE_META = "meta";
    private static final String CACHE_STAMP = "stamp";
    /** Bumped when the meta layout changes, so caches from older builds are rebuilt rather than misread. */
    private static final String CACHE_FORMAT = "kp-cache-3";
    /** Fixed entry time keeps the rebuilt packs byte-identical for the same plugin. */
    private static final long PACK_TIME = 1262304000000L;

    /** What one plugin (or the core payload) contributes to the class loader and AssetManager. */
    private static final class Staged {
        final List<File> code = new ArrayList<>();
        File assets;
        final Set<String> natives = new LinkedHashSet<>();
        /** Every cached file with the digest recorded when it was built; the stamp covers this list. */
        final List<Entry> entries = new ArrayList<>();
        /** Native libraries: hashed right after launch instead of before it. */
        final List<Entry> deferred = new ArrayList<>();
        long hashedBytes;
        long checkMillis;
        boolean cached;
    }

    /** One cached file: what it is, where it lives, and what it must still be. */
    private static final class Entry {
        final String kind;
        final File file;
        final File owner;
        final long size;
        final String sha256;

        Entry(String kind, File file, File owner, long size, String sha256) {
            this.kind = kind;
            this.file = file;
            this.owner = owner;
            this.size = size;
            this.sha256 = sha256;
        }
    }

    /**
     * Returns the cached packs when the stamp proves they were built by this guard for exactly this
     * plugin, APK and key generation, and every listed file is still there with its recorded size.
     */
    private static Staged loadCache(Context context, File dir, String id, String label, String fingerprint, File nativeDir) {
        try {
            File meta = new File(dir, CACHE_META);
            File stamp = new File(dir, CACHE_STAMP);
            if (!meta.isFile() || !stamp.isFile() || meta.length() > 64 * 1024 || stamp.length() > 256) return null;
            String metaText = new String(readFile(meta), StandardCharsets.UTF_8);
            String expected = cacheStamp(context, id, label, fingerprint, metaText);
            if (expected == null || !expected.equals(new String(readFile(stamp), StandardCharsets.UTF_8).trim())) return null;
            Staged staged = parseCache(dir, metaText, nativeDir);
            if (staged == null || !verifyEntries(staged, id)) return null;
            staged.cached = true;
            return staged;
        } catch (Exception unreadable) {
            android.util.Log.w("CapabilityBootstrap", "cache unreadable " + dir.getName(), unreadable);
            return null;
        }
    }

    /**
     * The stamp proves the recorded digests are the ones this guard wrote; this proves the files still
     * match them. Code and assets are hashed before they are used, native libraries right after launch.
     */
    private static boolean verifyEntries(Staged staged, String id) throws Exception {
        long started = android.os.SystemClock.elapsedRealtime();
        for (Entry entry : staged.entries) {
            if ("native".equals(entry.kind)) {
                staged.deferred.add(entry);
            } else {
                if (!hash(entry.file).equals(entry.sha256)) {
                    android.util.Log.w("CapabilityBootstrap", "integrity mismatch " + id + "/" + entry.file.getName());
                    return false;
                }
                staged.hashedBytes += entry.size;
            }
        }
        staged.checkMillis = android.os.SystemClock.elapsedRealtime() - started;
        return true;
    }

    private static Staged parseCache(File dir, String metaText, File nativeDir) {
        Staged staged = new Staged();
        for (String line : metaText.split("\n")) {
            if (line.isEmpty()) continue;
            int equals = line.indexOf('=');
            if (equals <= 0) return null;
            String kind = line.substring(0, equals);
            // kind=name:size:sha256
            String[] parts = line.substring(equals + 1).split(":", -1);
            if (parts.length != 3) return null;
            String name = parts[0];
            long size;
            try { size = Long.parseLong(parts[1]); } catch (NumberFormatException invalid) { return null; }
            String sha256 = parts[2];
            if (!name.matches("[A-Za-z0-9_+.-]+") || !sha256.matches("[0-9a-f]{64}")) return null;
            File file = "native".equals(kind) ? new File(nativeDir, name) : new File(dir, name);
            if (!file.isFile() || file.length() != size) return null;
            switch (kind) {
                case "code": staged.code.add(file); break;
                case "assets": staged.assets = file; break;
                case "native": staged.natives.add(name); break;
                default: return null;
            }
            staged.entries.add(new Entry(kind, file, dir, size, sha256));
        }
        return staged;
    }

    /** Keyed by the guard's master secret, so a stamp cannot be forged without the release guard. */
    private static String cacheStamp(Context context, String id, String label, String fingerprint, String metaText) throws Exception {
        String digest = hex(sha((CACHE_FORMAT + "\n" + fingerprint + "\n" + metaText).getBytes(StandardCharsets.UTF_8)));
        byte[] token = NativeIdentity.INSTANCE.pluginToken(context, id, "cache|" + label, digest);
        if (token == null || token.length != 32) return null;
        String stamp = hex(token);
        Arrays.fill(token, (byte) 0);
        return stamp;
    }

    /** Seals a cached file read-only and returns the meta line recording its size and digest. */
    private static String metaLine(String kind, File file, String sha256) throws IOException {
        if (!file.setReadOnly()) throw new IOException("Cannot seal capability file");
        return kind + "=" + file.getName() + ":" + file.length() + ":" + sha256 + "\n";
    }

    /**
     * Native libraries (about 100 MB) are hashed once the main thread is idle rather than before launch.
     * A mismatch removes the cache and ends the process, so the next launch rebuilds from the sealed plugin.
     */
    private static void scheduleDeferredChecks(List<Entry> entries) {
        if (entries.isEmpty()) return;
        final List<Entry> pending = new ArrayList<>(entries);
        Runnable check = () -> {
            long started = android.os.SystemClock.elapsedRealtime();
            long bytes = 0;
            for (Entry entry : pending) {
                boolean intact;
                try { intact = hash(entry.file).equals(entry.sha256); } catch (Exception unreadable) { intact = false; }
                if (!intact) {
                    android.util.Log.e("CapabilityBootstrap", "integrity mismatch " + entry.file.getName() + ", rebuilding on next launch");
                    entry.file.delete();
                    deleteTree(entry.owner);
                    android.os.Process.killProcess(android.os.Process.myPid());
                    return;
                }
                bytes += entry.size;
            }
            android.util.Log.i("CapabilityBootstrap", "deferred check " + pending.size() + " native libs, "
                    + (bytes >> 20) + " MB in " + (android.os.SystemClock.elapsedRealtime() - started) + " ms");
        };
        Runnable start = () -> {
            Thread thread = new Thread(check, "capability-verify");
            thread.setPriority(Thread.MIN_PRIORITY);
            thread.start();
        };
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            // Hashing ~100 MB competes with the first frames for CPU and I/O, so it waits until the
            // main thread is idle and then a little longer.
            android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
            android.os.Looper.myQueue().addIdleHandler(() -> { main.postDelayed(start, 2000); return false; });
        } else {
            start.run();
        }
    }

    private static File freshDirectory(File cacheRoot, String name) throws IOException {
        File work = new File(cacheRoot, name + ".tmp");
        deleteTree(work);
        if (!work.mkdirs()) throw new IOException("Cannot create capability cache");
        return work;
    }

    /** Seals the work directory with its stamp and swaps it in place of the previous cache. */
    private static Staged commitCache(Context context, File work, File target, String id, String label, String fingerprint,
                                      String metaText, File nativeDir) throws Exception {
        atomicWrite(new File(work, CACHE_META), new ByteArrayInputStream(metaText.getBytes(StandardCharsets.UTF_8)));
        String stamp = cacheStamp(context, id, label, fingerprint, metaText);
        // Without a stamp the packs are still used for this launch, and simply rebuilt next time.
        if (stamp != null) atomicWrite(new File(work, CACHE_STAMP), new ByteArrayInputStream(stamp.getBytes(StandardCharsets.UTF_8)));
        else android.util.Log.w("CapabilityBootstrap", "no cache stamp for " + id + ", it will be rebuilt next launch");
        deleteTree(target);
        if (!work.renameTo(target)) throw new IOException("Cannot commit capability cache");
        Staged staged = parseCache(target, metaText, nativeDir);
        if (staged == null) throw new IOException("Invalid capability cache");
        return staged;
    }

    /**
     * Decrypts one plugin and splits it into what the runtime maps directly: classes*.dex stored
     * uncompressed and 4-byte aligned (ART maps them instead of inflating into memory) plus Java
     * resources in code.zip, the AssetManager content in assets.zip, and native libraries in lib/.
     */
    private static Staged buildPluginCache(Context context, File cacheRoot, File target, File nativeDir, String id, String abi,
                                           String keyId, String fingerprint, File pluginFile, JSONObject plugin,
                                           JSONObject manifest, byte[] manifestBytes, byte[] signature) throws Exception {
        // The signed manifest lists every bundle file's digest, and the payload is matched to
        // plainSha256, so libraries need not be decompressed only to learn what they should hash to.
        Map<String, String> signedDigests = new HashMap<>();
        JSONArray signedFiles = manifest.getJSONArray("files");
        for (int index = 0; index < signedFiles.length(); index++) {
            JSONObject file = signedFiles.getJSONObject(index);
            signedDigests.put(file.getString("path"), file.getString("sha256"));
        }
        File work = freshDirectory(cacheRoot, target.getName());
        File plainFile = decrypt(context, pluginFile, plugin, manifest, id, abi, keyId, manifestBytes, signature, work);
        Set<String> natives = new LinkedHashSet<>();
        File codePack = new File(work, CODE_PACK);
        File assetPack = new File(work, ASSET_PACK);
        boolean hasCode;
        boolean hasAssets;
        PackWriter code = new PackWriter(codePack);
        PackWriter assets = new PackWriter(assetPack);
        try (ZipFile bundle = new ZipFile(plainFile)) {
            List<ZipEntry> entries = new ArrayList<>();
            Enumeration<? extends ZipEntry> all = bundle.entries();
            while (all.hasMoreElements()) {
                ZipEntry entry = all.nextElement();
                if (!entry.isDirectory()) entries.add(entry);
            }
            // classes.dex, classes2.dex, ... first and in order, so the dex layout matches the bundle.
            Collections.sort(entries, (left, right) -> {
                boolean leftDex = dexEntry(left.getName()), rightDex = dexEntry(right.getName());
                if (leftDex != rightDex) return leftDex ? -1 : 1;
                if (leftDex) return Integer.compare(dexIndex(left.getName()), dexIndex(right.getName()));
                return 0;
            });
            for (ZipEntry entry : entries) {
                String name = entry.getName();
                if (name.startsWith("lib/" + abi + "/")) {
                    try (InputStream stream = bundle.getInputStream(entry)) {
                        installNative(nativeDir, natives, signedDigests, name, stream);
                    }
                    continue;
                }
                byte[] content = readAll(bundle.getInputStream(entry));
                try {
                    if (dexEntry(name)) {
                        code.stored(name, content);
                    } else if (!name.startsWith("classes")) {
                        // 资源单独打一个只含 assets 的包：带 classes.dex 的伪 APK 挂到系统 AssetManager 上，
                        // 会让 WebView provider 的包查询失效（报 Package not found: com.google.android.webview）
                        assets.deflated(name, content);
                        // Java resources (META-INF/services, library data files) are found through the class loader.
                        if (javaResource(name)) code.deflated(name, content);
                    } else {
                        code.deflated(name, content);
                    }
                } finally {
                    Arrays.fill(content, (byte) 0);
                }
            }
            hasCode = code.commit();
            hasAssets = assets.commit();
        } finally {
            code.close();
            assets.close();
            plainFile.delete();
        }
        StringBuilder meta = new StringBuilder();
        long hashStarted = android.os.SystemClock.elapsedRealtime();
        long hashedBytes = 0;
        // Pack digests were computed while writing (see PackWriter), so the packs are not
        // read back whole here; later launches still re-verify them against this meta.
        if (hasCode) {
            hashedBytes += codePack.length();
            meta.append(metaLine("code", codePack, code.sha256()));
        } else {
            codePack.delete();
        }
        if (hasAssets) {
            hashedBytes += assetPack.length();
            meta.append(metaLine("assets", assetPack, assets.sha256()));
        } else {
            assetPack.delete();
        }
        for (String name : natives) {
            // Native digests come from the signed manifest and were checked while installing.
            meta.append(metaLine("native", new File(nativeDir, name), signedDigests.get("lib/" + abi + "/" + name)));
        }
        android.util.Log.i("CapabilityBootstrap", "sealed " + id + ": hashed " + (hashedBytes >> 20) + " MB, total "
                + (android.os.SystemClock.elapsedRealtime() - hashStarted) + " ms");
        return commitCache(context, work, target, id, abi, fingerprint, meta.toString(), nativeDir);
    }

    private static boolean dexEntry(String name) {
        return name.matches("classes[0-9]*\\.dex");
    }

    private static int dexIndex(String name) {
        String number = name.substring("classes".length(), name.length() - ".dex".length());
        return number.isEmpty() ? 1 : Integer.parseInt(number);
    }

    private static boolean javaResource(String name) {
        return !name.startsWith("assets/") && !name.startsWith("lib/") && !name.startsWith("res/")
                && !name.equals("resources.arsc") && !name.equals("AndroidManifest.xml");
    }

    private static byte[] readFile(File file) throws IOException {
        try (InputStream stream = new FileInputStream(file)) { return readAll(stream); }
    }

    /** Counts what the zip writer emits so a stored entry's data can be placed on a 4-byte boundary. */
    private static final class CountingStream extends FilterOutputStream {
        long count;

        CountingStream(OutputStream out) { super(out); }

        @Override public void write(int value) throws IOException { out.write(value); count++; }

        @Override public void write(byte[] buffer, int offset, int length) throws IOException {
            out.write(buffer, offset, length);
            count += length;
        }
    }

    /** Opens the zip lazily: a pack that receives no entry is never written. */
    private static final class PackWriter implements Closeable {
        private final File target;
        private FileOutputStream file;
        private CountingStream counter;
        private MessageDigest digest;
        private ZipOutputStream zip;
        private int entries;

        PackWriter(File target) { this.target = target; }

        private ZipOutputStream open() throws IOException {
            if (zip == null) {
                file = new FileOutputStream(target);
                try {
                    digest = MessageDigest.getInstance("SHA-256");
                } catch (Exception unavailable) {
                    throw new IOException("SHA-256 unavailable", unavailable);
                }
                // Digest sits under the zip writer so the finished pack's hash is known the
                // moment it is written, without reading it back from slow TV storage.
                counter = new CountingStream(new DigestOutputStream(
                        new BufferedOutputStream(file, 1 << 18), digest));
                zip = new ZipOutputStream(counter);
                // Assets/resources only need to be packed, not squeezed: fastest deflate keeps
                // first-launch cache building off the critical path on weak TV CPUs. Stored
                // dex entries are unaffected.
                zip.setLevel(Deflater.BEST_SPEED);
            }
            return zip;
        }

        /** Digest of everything written; only valid after {@link #commit()}. */
        String sha256() { return hex(digest.digest()); }

        void stored(String name, byte[] content) throws IOException {
            ZipOutputStream output = open();
            byte[] nameBytes = name.getBytes(StandardCharsets.UTF_8);
            // Local header (30 bytes) + name + extra precede the data; zipalign's 0xD935 extra field pads it.
            long dataStart = counter.count + 30 + nameBytes.length + 4;
            int padding = (int) ((4 - (dataStart % 4)) % 4);
            byte[] extra = new byte[4 + padding];
            extra[0] = 0x35;
            extra[1] = (byte) 0xd9;
            extra[2] = (byte) padding;
            ZipEntry entry = new ZipEntry(name);
            entry.setMethod(ZipEntry.STORED);
            entry.setTime(PACK_TIME);
            entry.setSize(content.length);
            entry.setCompressedSize(content.length);
            java.util.zip.CRC32 crc = new java.util.zip.CRC32();
            crc.update(content, 0, content.length);
            entry.setCrc(crc.getValue());
            entry.setExtra(extra);
            output.putNextEntry(entry);
            output.write(content);
            output.closeEntry();
            entries++;
        }

        void deflated(String name, byte[] content) throws IOException {
            ZipOutputStream output = open();
            ZipEntry entry = new ZipEntry(name);
            entry.setTime(PACK_TIME);
            output.putNextEntry(entry);
            output.write(content);
            output.closeEntry();
            entries++;
        }

        /** Finishes the pack; returns whether it holds anything. */
        boolean commit() throws IOException {
            if (zip == null) return false;
            zip.finish();
            zip.flush();
            // No fsync: the cache stamp + per-file digests are re-verified on the next launch,
            // so a torn write after power loss is detected and rebuilt instead of trusted.
            // Syncing every pack on TV eMMC was seconds of first-launch time.
            return entries > 0;
        }

        @Override public void close() throws IOException {
            if (zip != null) zip.close();
        }
    }

    private static byte[] readAll(InputStream stream) throws IOException {        ByteArrayOutputStream result = new ByteArrayOutputStream();
        byte[] buffer = new byte[65536];
        int count;
        while ((count = stream.read(buffer)) != -1) result.write(buffer, 0, count);
        return result.toByteArray();
    }

    /** Self-contained release: builtin plugin packages embedded in the APK are installed on
     *  first launch and refreshed whenever the embedded copy changes (host update).
     *  A plugin the user explicitly uninstalled stays uninstalled: it is not extracted again
     *  on restart (and therefore never reappears in plugin management or update prompts)
     *  until the user reinstalls it from the market or a local file. */
    private static void extractBuiltinPlugins(Context context, ZipFile apk, String abi, String apkIdentity) throws Exception {
        String prefix = "assets/koreplay/builtin/";
        String suffix = "-" + abi + ".koreplugin";
        File dir = new File(context.getNoBackupFilesDir(), "plugins");
        Set<String> removed = PluginPackageInstaller.removedPluginIds(context);
        // Hash-comparing every embedded plugin against the installed copy on every launch reads
        // and SHA-256s ~100 MB twice before the first frame. Once a given APK's embedded copies
        // have been verified/extracted, remember that APK identity and only re-check file sizes;
        // a host update changes the identity and gets one full comparison again. A swapped plugin
        // file still faces signature validation and the payload digest on cache rebuild.
        File stampFile = new File(dir, ".builtin-" + abi + ".stamp");
        boolean stampTrusted = false;
        try {
            stampTrusted = stampFile.isFile()
                    && apkIdentity.equals(new String(readFile(stampFile), StandardCharsets.UTF_8).trim());
        } catch (Exception unreadable) { stampTrusted = false; }
        Enumeration<? extends ZipEntry> entries = apk.entries();
        while (entries.hasMoreElements()) {
            ZipEntry entry = entries.nextElement();
            String name = entry.getName();
            if (entry.isDirectory() || !name.startsWith(prefix) || !name.endsWith(suffix)) continue;
            String fileName = name.substring(prefix.length());
            if (fileName.contains("/")) continue;
            String id = fileName.substring(0, fileName.length() - suffix.length());
            if (removed.contains(id)) continue;
            if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Cannot create plugin storage");
            // An unsigned package the user installed for the same id wins over the embedded copy.
            File[] unsigned = dir.listFiles((directory, fileName2) ->
                    fileName2.startsWith(id + "-") && fileName2.endsWith(".unsigned.zip"));
            if (unsigned != null && unsigned.length > 0) continue;
            File target = new File(dir, fileName);
            if (stampTrusted && target.isFile() && entry.getSize() >= 0 && target.length() == entry.getSize()) continue;
            if (target.isFile()) {
                // Stream both sides: holding a whole plugin (tens of MB for node/python) in
                // memory just to compare or copy it churned the small TV heap on first launch.
                if (entry.getSize() >= 0 && target.length() == entry.getSize()) {
                    String embeddedHash;
                    try (InputStream stream = apk.getInputStream(entry)) { embeddedHash = digest(stream); }
                    if (hash(target).equals(embeddedHash)) continue;
                }
                // Never downgrade a newer package the user installed from the market back to the
                // embedded copy; that would resurrect the "upgrade available" prompt every launch.
                int[] installedVersion = pluginVersion(target);
                int[] embeddedVersion;
                try (InputStream stream = apk.getInputStream(entry)) { embeddedVersion = pluginVersion(stream); }
                if (installedVersion != null && embeddedVersion != null
                        && compareVersions(installedVersion, embeddedVersion) > 0) continue;
            }
            try (InputStream stream = apk.getInputStream(entry)) { atomicWrite(target, stream); }
        }
        if (!stampTrusted && (dir.isDirectory() || dir.mkdirs())) {
            try { atomicWrite(stampFile, new ByteArrayInputStream(apkIdentity.getBytes(StandardCharsets.UTF_8))); }
            catch (Exception stampFailed) { android.util.Log.w("CapabilityBootstrap", "builtin stamp not written", stampFailed); }
        }
    }

    /** pluginVersion from a package's plugin.json, or null when unreadable. */
    private static int[] pluginVersion(File packageFile) {
        try (ZipFile zip = new ZipFile(packageFile)) {
            ZipEntry manifest = zip.getEntry("plugin.json");
            if (manifest == null) return null;
            try (InputStream stream = zip.getInputStream(manifest)) {
                return parseVersion(new JSONObject(new String(readAll(stream), StandardCharsets.UTF_8))
                        .optString("pluginVersion"));
            }
        } catch (Exception unreadable) {
            return null;
        }
    }

    private static int[] pluginVersion(InputStream packageStream) {
        try (ZipInputStream zip = new ZipInputStream(packageStream)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if ("plugin.json".equals(entry.getName())) {
                    return parseVersion(new JSONObject(new String(readAll(zip), StandardCharsets.UTF_8))
                            .optString("pluginVersion"));
                }
            }
        } catch (Exception unreadable) {
            return null;
        }
        return null;
    }

    private static int[] parseVersion(String version) {
        if (version == null || !version.matches("[0-9]+(\\.[0-9]+){0,3}")) return null;
        String[] parts = version.split("\\.");
        int[] parsed = new int[parts.length];
        for (int i = 0; i < parts.length; i++) parsed[i] = Integer.parseInt(parts[i]);
        return parsed;
    }

    private static int compareVersions(int[] left, int[] right) {
        for (int i = 0; i < Math.max(left.length, right.length); i++) {
            int a = i < left.length ? left[i] : 0;
            int b = i < right.length ? right[i] : 0;
            if (a != b) return Integer.compare(a, b);
        }
        return 0;
    }
    private static void atomicWrite(File target, InputStream stream) throws IOException {
        atomicWriteDigest(target, stream);
    }

    /**
     * Writes via a temp file + rename and returns the SHA-256 of what was written, computed
     * while streaming so callers need not read the file back to verify it. Deliberately no
     * fsync: every file written through here is integrity-checked before it is trusted
     * (embedded plugins are hash-compared, native libraries checked against the signed
     * manifest, cache packs against the stamped meta), so a torn write after power loss is
     * detected and rebuilt on the next launch. Syncing each of the dozens of first-launch
     * files on TV eMMC cost seconds before the first frame.
     */
    private static String atomicWriteDigest(File target, InputStream stream) throws IOException {
        File temporary = File.createTempFile("install-", ".tmp", target.getParentFile());
        try {
            MessageDigest digest;
            try {
                digest = MessageDigest.getInstance("SHA-256");
            } catch (Exception unavailable) {
                throw new IOException("SHA-256 unavailable", unavailable);
            }
            try (OutputStream output = new DigestOutputStream(
                    new BufferedOutputStream(new FileOutputStream(temporary), 1 << 18), digest)) {
                byte[] buffer = new byte[1 << 18];
                int count;
                while ((count = stream.read(buffer)) != -1) output.write(buffer, 0, count);
            }
            if (!temporary.setReadOnly()) throw new IOException("Cannot seal capability file");
            if (!temporary.renameTo(target)) throw new IOException("Cannot commit capability file");
            return hex(digest.digest());
        } finally { if (temporary.exists()) temporary.delete(); }
    }

    private static byte[] read(ZipFile zip, String path) throws IOException {
        ZipEntry entry = zip.getEntry(path);
        if (entry == null || entry.getSize() < 0 || entry.getSize() > 256L * 1024 * 1024) throw new IOException("Missing or oversized capability payload");
        try (InputStream stream = zip.getInputStream(entry); ByteArrayOutputStream result = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[65536]; int count;
            while ((count = stream.read(buffer)) != -1) result.write(buffer, 0, count);
            return result.toByteArray();
        }
    }
    private static byte[] sha(byte[] data) throws Exception { return MessageDigest.getInstance("SHA-256").digest(data); }
    private static String hash(File file) throws Exception { try (InputStream stream = new FileInputStream(file)) { return digest(stream); } }
    private static String digest(InputStream stream) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] buffer = new byte[1 << 18]; int count;
        while ((count = stream.read(buffer)) != -1) digest.update(buffer, 0, count);
        return hex(digest.digest());
    }
    private static String hex(byte[] data) {
        StringBuilder result = new StringBuilder(data.length * 2);
        for (byte value : data) result.append(String.format(Locale.ROOT, "%02x", value & 255));
        return result.toString();
    }
}




