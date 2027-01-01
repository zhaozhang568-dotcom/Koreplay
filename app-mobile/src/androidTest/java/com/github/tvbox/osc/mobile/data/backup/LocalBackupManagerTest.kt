package com.github.tvbox.osc.mobile.data.backup

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.github.tvbox.osc.data.AppDataBase
import com.github.tvbox.osc.mobile.ui.theme.NavGlass
import com.github.tvbox.osc.mobile.ui.theme.NavLabels
import com.github.tvbox.osc.mobile.ui.theme.NavLayout
import com.github.tvbox.osc.mobile.ui.theme.NavMaterial
import com.github.tvbox.osc.mobile.ui.theme.NavigationConfig
import com.github.tvbox.osc.mobile.ui.theme.SavedNavigationPreset
import com.github.tvbox.osc.mobile.ui.theme.ThemeCodec
import com.github.tvbox.osc.mobile.ui.theme.ThemeConfig
import com.orhanobut.hawk.DefaultHawkFacade
import com.orhanobut.hawk.HawkBuilder
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 每个用例使用独立 Room 库、偏好名称空间和文件目录，不替换应用的真实数据。 */
class LocalBackupManagerTest {
    private val target = InstrumentationRegistry.getInstrumentation().targetContext
    private val namespace = "backup-test-${UUID.randomUUID()}"
    private val preferences = linkedMapOf<String, SharedPreferences>()
    private lateinit var root: File
    private lateinit var isolated: Context
    private lateinit var database: AppDataBase
    private lateinit var store: BackupStore
    private var failCommitOnce = false

    @Before fun setUp() {
        root = File(target.cacheDir, namespace).apply { mkdirs() }
        isolated = object : ContextWrapper(target) {
            override fun getApplicationContext(): Context = this
            override fun getCacheDir() = File(root, "cache").apply { mkdirs() }
            override fun getFilesDir() = File(root, "files").apply { mkdirs() }
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = preference(name)
        }
        database = Room.inMemoryDatabaseBuilder(isolated, AppDataBase::class.java).allowMainThreadQueries().build()
        store = BackupStore(isolated, database, { preferences.keys.toSet() }, ::preference, isolated.filesDir, File(root, "scripts"))
        seed("original", 1)
    }

    @After fun tearDown() {
        database.close()
        preferences.keys.toList().forEach { target.deleteSharedPreferences("$namespace-$it") }
        root.deleteRecursively()
    }

    @Test fun realDatabasePreferencesHawkAndFilesRoundTrip() {
        val hawk = DefaultHawkFacade(HawkBuilder(isolated))
        assertTrue(hawk.put("wallpaperLocalPath", File(store.filesDir, "wallpaper_cache/local.jpg").absolutePath))
        assertTrue(hawk.put("api_url", "https://example.test/source.json"))
        preference("settings").edit().putBoolean("boolean", true).putInt("integer", Int.MIN_VALUE)
            .putLong("long", Long.MAX_VALUE).putFloat("float", Float.fromBits(0x3f800001))
            .putStringSet("set", setOf("a", "中文")).commit()
        val archive = archive()
        val exported = LocalBackupManager.exportToFile(store, archive)
        assertEquals(1, exported.records)
        assertEquals(1, exported.collections)
        assertEquals(1, exported.cacheEntries)
        assertEquals(3, exported.files)
        assertEquals(exported, LocalBackupManager.inspectFile(store, archive))

        preference("settings").edit().clear().commit()
        preference("Hawk2").edit().clear().commit()
        preference("crypto.KEY_256").edit().clear().commit()
        seed("changed", 2)
        assertTrue(DefaultHawkFacade(HawkBuilder(isolated)).put("api_url", "https://changed.test/"))
        File(store.filesDir, "wallpaper_cache/extra.jpg").writeText("extra")
        LocalBackupManager.restoreFile(store, archive)
        assertSeed("original", 1)
        assertFalse(File(store.filesDir, "wallpaper_cache/extra.jpg").exists())
        val settings = preference("settings")
        assertTrue(settings.getBoolean("boolean", false))
        assertEquals(Int.MIN_VALUE, settings.getInt("integer", 0))
        assertEquals(Long.MAX_VALUE, settings.getLong("long", 0))
        assertEquals(0x3f800001, settings.getFloat("float", 0f).toRawBits())
        assertEquals(setOf("a", "中文"), settings.getStringSet("set", emptySet()))
        assertEquals("https://example.test/source.json", DefaultHawkFacade(HawkBuilder(isolated)).get<String>("api_url"))
    }

    @Test fun historyBackupKeepsInterfaceProgressWhenALocalConfigMoves() {
        val oldRoot = "clan://localhost/old/local_configs"
        val newRoot = "clan://localhost/new/local_configs"
        val remote = "https://example.test/config"
        val db = database.openHelper.writableDatabase
        db.execSQL("UPDATE vodRecord SET apiUrl=?", arrayOf("$oldRoot/source.json"))
        db.execSQL("INSERT INTO vodRecord(vodId,sourceKey,updateTime,apiUrl) VALUES ('original','source',20,?)", arrayOf(remote))
        val schema = readBackupSchema(db)
        val validated = validateDatabase(exportDatabase(db, schema), schema, listOf(oldRoot to newRoot))
        database.runInTransaction { restoreDatabase(db, validated) }
        assertEquals(1, database.vodRecordDao.getCount("$newRoot/source.json"))
        assertEquals(0, database.vodRecordDao.getCount("$oldRoot/source.json"))
        assertEquals(1, database.vodRecordDao.getCount(remote))
        val times = mapOf("watch_time" to mapOf("total_watched_ms:$oldRoot/source.json" to 123L))
        assertEquals(123L, relocatePreferences(isolated, times, emptyMap(), mapOf(oldRoot to newRoot))["watch_time"]?.get("total_watched_ms:$newRoot/source.json"))
    }

    @Test fun inspectDoesNotChangeCurrentDatabasePreferencesOrFiles() {
        val archive = archive()
        LocalBackupManager.exportToFile(store, archive)
        seed("current", 9)
        val before = preferenceSnapshot()
        LocalBackupManager.inspectFile(store, archive)
        assertSeed("current", 9)
        assertEquals(before, preferenceSnapshot())
    }

    @Test fun navigationCustomizationAndSavedPresetsSurviveTheRealEncryptedBackup() {
        val navigation = NavigationConfig(enabled = true, layout = NavLayout.SPLIT,
            glass = NavGlass(refraction = .83f, dispersion = .05f), darkGlass = NavGlass(transmission = .23f),
            order = listOf("home", "ext:zhuiju", "settings"), hidden = setOf("shortDrama"),
            overflow = setOf("settings"), startupKey = "last")
        val theme = ThemeConfig(navigation = navigation,
            navigationPresets = listOf(SavedNavigationPreset("my-glass", "我的夜间玻璃", navigation)))
        val hawk = DefaultHawkFacade(HawkBuilder(isolated))
        assertTrue(hawk.put("themeConfig", ThemeCodec.encode(theme)))
        val archive = archive()
        LocalBackupManager.exportToFile(store, archive)

        assertTrue(hawk.put("themeConfig", ThemeCodec.encode(ThemeConfig())))
        LocalBackupManager.restoreFile(store, archive)

        val restoredCode = DefaultHawkFacade(HawkBuilder(isolated)).get<String>("themeConfig")
        assertEquals(theme, ThemeCodec.decode(restoredCode))
    }

    @Test fun restoringAnOlderThemeBackupPreservesItsOriginalNavigationAppearance() {
        val oldTheme = """{"v":1,"accent":"#B9821A","uiStyle":"CLASSIC","navLabels":false}"""
        val hawk = DefaultHawkFacade(HawkBuilder(isolated))
        assertTrue(hawk.put("themeConfig", oldTheme))
        val archive = archive()
        LocalBackupManager.exportToFile(store, archive)
        assertTrue(hawk.put("themeConfig", ThemeCodec.encode(ThemeConfig(navigation = NavigationConfig(enabled = true)))))

        LocalBackupManager.restoreFile(store, archive)

        val restored = requireNotNull(ThemeCodec.decode(DefaultHawkFacade(HawkBuilder(isolated)).get("themeConfig")))
        assertFalse(restored.navigation.enabled)
        assertEquals(NavLabels.NEVER, restored.navigation.labels)
        assertEquals(NavMaterial.FROSTED, restored.navigation.material)
        assertTrue(restored.navigationPresets.isEmpty())
    }

    @Test fun truncatedZipIsRejectedWithoutOverwritingExistingData() {
        val archive = archive()
        LocalBackupManager.exportToFile(store, archive)
        archive.writeBytes(archive.readBytes().dropLast(24).toByteArray())
        assertRejectedWithoutChanges(archive)
    }

    @Test fun incompatibleFormatVersionIsRejectedWithoutOverwritingExistingData() {
        val archive = archive()
        LocalBackupManager.exportToFile(store, archive)
        rewriteArchive(archive) { manifest, _ -> manifest.put("version", 999) }
        assertRejectedWithoutChanges(archive)
    }

    @Test fun incompatibleSchemaIsRejectedWithoutOverwritingExistingData() {
        val archive = archive()
        LocalBackupManager.exportToFile(store, archive)
        rewriteArchive(archive) { _, snapshot -> snapshot.getJSONObject("database").put("identity", "incompatible") }
        assertRejectedWithoutChanges(archive)
    }

    @Test fun invalidDatabaseConstraintIsRejectedBeforeWriting() {
        val archive = archive()
        LocalBackupManager.exportToFile(store, archive)
        rewriteArchive(archive) { _, snapshot ->
            val cache = snapshot.getJSONObject("database").getJSONArray("tables").getJSONObject(0)
            cache.getJSONArray("rows").getJSONArray(0).put(0, JSONObject().put("type", "null"))
        }
        assertRejectedWithoutChanges(archive)
    }

    @Test fun preferenceCommitFailureRollsBackRealDatabasePreferencesAndFiles() {
        val archive = archive()
        LocalBackupManager.exportToFile(store, archive)
        seed("current", 9)
        val before = preferenceSnapshot()
        failCommitOnce = true
        expectFailure { LocalBackupManager.restoreFile(store, archive) }
        assertSeed("current", 9)
        assertEquals(before, preferenceSnapshot())
        assertTrue(store.assetRoots().values.flatMap { it.listFiles().orEmpty().toList() }.none { it.name.startsWith(".backup-") })
    }

    @Test fun restoredHawkPathsFollowTheNewAssetDirectories() {
        val hawk = DefaultHawkFacade(HawkBuilder(isolated))
        assertTrue(hawk.put("wallpaperLocalPath", File(store.filesDir, "wallpaper_cache/local.jpg").absolutePath))
        assertTrue(hawk.put("danmu_font", "file:" + File(store.filesDir, "danmaku_fonts/local.ttf").absolutePath))
        assertTrue(hawk.put("koreplay_local_script_sources", "[{\"path\":\"${File(store.scriptsDir, "local.js").absolutePath}\"}]"))
        val archive = archive()
        LocalBackupManager.exportToFile(store, archive)
        val moved = BackupStore(isolated, database, { preferences.keys.toSet() }, ::preference,
            File(root, "new-files"), File(root, "new-scripts"))
        LocalBackupManager.inspectFile(moved, archive)
        LocalBackupManager.restoreFile(moved, archive)
        val restored = DefaultHawkFacade(HawkBuilder(isolated))
        val wallpaper = File(moved.filesDir, "wallpaper_cache/local.jpg")
        assertEquals(wallpaper.absolutePath, restored.get<String>("wallpaperLocalPath"))
        assertTrue(wallpaper.isFile)
        assertEquals("file:" + File(moved.filesDir, "danmaku_fonts/local.ttf").absolutePath, restored.get<String>("danmu_font"))
        assertTrue(restored.get<String>("koreplay_local_script_sources").contains(moved.scriptsDir.absolutePath))
    }

    @Test fun corruptedHawkCipherIsRejectedBeforeWriting() {
        val hawk = DefaultHawkFacade(HawkBuilder(isolated))
        assertTrue(hawk.put("api_url", "https://example.test/source.json"))
        val archive = archive()
        LocalBackupManager.exportToFile(store, archive)
        rewriteArchive(archive) { _, snapshot ->
            snapshot.getJSONObject("preferences").getJSONObject("Hawk2").getJSONObject("api_url")
                .put("value", "java.lang.String##0V@not-valid-cipher")
        }
        assertRejectedWithoutChanges(archive)
    }

    @Test fun exportingCorruptedHawkCipherFailsWithoutChangingCurrentData() {
        val hawk = DefaultHawkFacade(HawkBuilder(isolated))
        assertTrue(hawk.put("api_url", "https://example.test/source.json"))
        assertTrue(preference("Hawk2").edit()
            .putString("api_url", "java.lang.String##0V@not-valid-cipher").commit())
        val before = preferenceSnapshot()

        expectFailure { LocalBackupManager.exportToFile(store, archive()) }

        assertEquals(before, preferenceSnapshot())
        assertSeed("original", 1)
    }

    private fun seed(value: String, id: Int) {
        val sql = database.openHelper.writableDatabase
        database.runInTransaction {
            BACKUP_TABLES.forEach { sql.execSQL("DELETE FROM `$it`") }
            sql.execSQL("INSERT INTO cache (`key`,data) VALUES (?,?)", arrayOf<Any>("blob", byteArrayOf(0, id.toByte(), -1)))
            sql.execSQL("INSERT INTO vodRecord (id,vodId,updateTime,sourceKey,dataJson) VALUES (?,?,?,?,?)", arrayOf<Any>(id, value, 1234L, "source", "{}"))
            sql.execSQL("INSERT INTO vodCollect (id,vodId,updateTime,sourceKey,name,pic) VALUES (?,?,?,?,?,?)", arrayOf<Any>(id, value, 1234L, "source", value, ""))
        }
        preference("settings").edit().putString("name", value).commit()
        mapOf("danmaku_fonts/local.ttf" to value, "wallpaper_cache/local.jpg" to value).forEach { (path, content) ->
            File(store.filesDir, path).apply { parentFile?.mkdirs(); writeText(content) }
        }
        File(store.scriptsDir, "local.js").apply { parentFile?.mkdirs(); writeText(value) }
    }

    private fun assertSeed(value: String, id: Int) {
        val sql = database.openHelper.writableDatabase
        sql.query("SELECT vodId FROM vodRecord").use { assertTrue(it.moveToFirst()); assertEquals(value, it.getString(0)) }
        sql.query("SELECT name FROM vodCollect").use { assertTrue(it.moveToFirst()); assertEquals(value, it.getString(0)) }
        sql.query("SELECT data FROM cache WHERE `key`='blob'").use { assertTrue(it.moveToFirst()); assertArrayEquals(byteArrayOf(0, id.toByte(), -1), it.getBlob(0)) }
        assertEquals(value, preference("settings").getString("name", null))
        assertEquals(value, File(store.filesDir, "wallpaper_cache/local.jpg").readText())
        assertEquals(value, File(store.filesDir, "danmaku_fonts/local.ttf").readText())
        assertEquals(value, File(store.scriptsDir, "local.js").readText())
    }

    private fun preference(name: String): SharedPreferences = preferences.getOrPut(name) {
        val real = target.getSharedPreferences("$namespace-$name", Context.MODE_PRIVATE)
        object : SharedPreferences by real {
            override fun edit(): SharedPreferences.Editor {
                val edit = real.edit()
                return object : SharedPreferences.Editor by edit {
                    override fun commit(): Boolean {
                        val committed = edit.commit()
                        if (failCommitOnce && name == "settings") {
                            failCommitOnce = false
                            return false
                        }
                        return committed
                    }
                    override fun clear(): SharedPreferences.Editor { edit.clear(); return this }
                    override fun putString(key: String?, value: String?): SharedPreferences.Editor { edit.putString(key, value); return this }
                    override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor { edit.putBoolean(key, value); return this }
                    override fun putInt(key: String?, value: Int): SharedPreferences.Editor { edit.putInt(key, value); return this }
                    override fun putLong(key: String?, value: Long): SharedPreferences.Editor { edit.putLong(key, value); return this }
                    override fun putFloat(key: String?, value: Float): SharedPreferences.Editor { edit.putFloat(key, value); return this }
                    override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor { edit.putStringSet(key, values); return this }
                }
            }
        }
    }

    private fun preferenceSnapshot() = preferences.mapValues { it.value.all.toMap() }
    private fun archive() = File(root, "snapshot.yingshichebackup")

    private fun assertRejectedWithoutChanges(archive: File) {
        seed("current", 9)
        val before = preferenceSnapshot()
        expectFailure { LocalBackupManager.inspectFile(store, archive) }
        expectFailure { LocalBackupManager.restoreFile(store, archive) }
        assertSeed("current", 9)
        assertEquals(before, preferenceSnapshot())
    }

    private fun expectFailure(action: () -> Unit) {
        try { action() } catch (_: IOException) { return }
        throw AssertionError("Expected backup validation failure")
    }

    private fun rewriteArchive(file: File, transform: (JSONObject, JSONObject) -> Unit) {
        val contents = linkedMapOf<String, ByteArray>()
        ZipFile(file).use { zip -> zip.entries().asSequence().forEach { entry -> contents[entry.name] = zip.getInputStream(entry).use { it.readBytes() } } }
        val manifest = JSONObject(String(contents.getValue("manifest.json"), Charsets.UTF_8))
        val snapshot = JSONObject(String(contents.getValue("snapshot.json"), Charsets.UTF_8))
        transform(manifest, snapshot)
        contents["snapshot.json"] = snapshot.toString().toByteArray(Charsets.UTF_8)
        manifest.put("snapshotSha256", MessageDigest.getInstance("SHA-256").digest(contents.getValue("snapshot.json")).joinToString("") { "%02x".format(it) })
        contents["manifest.json"] = manifest.toString().toByteArray(Charsets.UTF_8)
        ZipOutputStream(file.outputStream()).use { zip ->
            contents.forEach { (name, bytes) -> zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry() }
        }
    }
}
