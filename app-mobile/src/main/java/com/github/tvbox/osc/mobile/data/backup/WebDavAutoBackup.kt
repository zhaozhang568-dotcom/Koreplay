package com.github.tvbox.osc.mobile.data.backup

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.PersistableBundle
import androidx.annotation.Keep
import com.github.tvbox.osc.mobile.bootstrap.WebDavBackupJobService
import com.github.tvbox.osc.mobile.ui.settings.BackupSyncStatus
import com.orhanobut.hawk.Hawk
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class AutoBackupStatus(
    val lastAttemptAt: Long? = null,
    val lastSuccessAt: Long? = null,
    val lastError: String? = null,
)

/** The platform scheduler owns the timer, so it survives leaving the app and rebooting. */
internal object WebDavAutoBackup {
    const val MIN_INTERVAL_MINUTES = 15L
    const val MAX_INTERVAL_MINUTES = 365L * 24 * 60
    private const val DEFAULT_INTERVAL_MINUTES = 24L * 60
    private const val JOB_ID = 0x4b504201
    private const val CATCH_UP_JOB_ID = 0x4b504202
    private const val KEY_ENABLED = "webdav_auto_backup_enabled"
    private const val KEY_INTERVAL = "webdav_auto_backup_interval_minutes"
    private const val KEY_GENERATION = "webdav_auto_backup_generation"
    private const val KEY_ATTEMPT = "webdav_auto_backup_last_attempt_at"
    private const val KEY_SUCCESS = "webdav_auto_backup_last_success_at"
    private const val KEY_ERROR = "webdav_auto_backup_last_error"
    private const val KEY_FAILURES = "webdav_auto_backup_consecutive_failures"
    private const val EXTRA_GENERATION = "generation"
    private const val EXTRA_KIND = "kind"
    private const val KIND_PERIODIC = "periodic"
    private const val KIND_CATCH_UP = "catch_up"
    private const val MAX_RETRIES = 6
    private val configurationLock = Any()

    val enabled: Boolean get() = Hawk.get(KEY_ENABLED, false)
    val intervalMinutes: Long get() = Hawk.get(KEY_INTERVAL, DEFAULT_INTERVAL_MINUTES)
        .coerceIn(MIN_INTERVAL_MINUTES, MAX_INTERVAL_MINUTES)

    private val _status = MutableStateFlow(readStatus())
    val status: StateFlow<AutoBackupStatus> = _status.asStateFlow()

    /** Validate and schedule before reporting the setting as enabled. */
    fun configure(context: Context, enabled: Boolean, intervalMinutes: Long) = synchronized(configurationLock) {
        configureLocked(context, enabled, intervalMinutes)
    }

    /** Replacing an account also stops any upload that still belongs to the old account. */
    fun saveConnection(context: Context, connection: WebDavBackupClient.Connection) = synchronized(configurationLock) {
        if (sameConnection(connection)) return@synchronized
        val oldAddress = Hawk.get("webdav_backup_directory", "")
        val oldUsername = Hawk.get("webdav_backup_username", "")
        val oldPassword = Hawk.get("webdav_backup_password", "")
        try {
            check(Hawk.put("webdav_backup_directory", connection.directory.toString()) &&
                Hawk.put("webdav_backup_username", connection.username) && Hawk.put("webdav_backup_password", connection.password)) {
                "无法保存 WebDAV 设置"
            }
            if (enabled) configureLocked(context, enabled = true, intervalMinutes = intervalMinutes, forceNewGeneration = true)
            clearStatus()
            BackupSyncStatus.setWebDavAddress(connection.directory.toString())
        } catch (failure: Exception) {
            Hawk.put("webdav_backup_directory", oldAddress)
            Hawk.put("webdav_backup_username", oldUsername)
            Hawk.put("webdav_backup_password", oldPassword)
            throw failure
        }
    }

    private fun configureLocked(context: Context, enabled: Boolean, intervalMinutes: Long, forceNewGeneration: Boolean = false) {
        require(intervalMinutes in MIN_INTERVAL_MINUTES..MAX_INTERVAL_MINUTES) {
            "自动备份间隔须为 15 分钟至 365 天"
        }
        if (enabled) savedConnection()
        val scheduler = scheduler(context)
        val previousJob = scheduler.getPendingJob(JOB_ID)
        val previousEnabled = this.enabled
        val previousInterval = this.intervalMinutes
        val previousGeneration = Hawk.get(KEY_GENERATION, "")
        val generation = previousGeneration.takeIf {
            !forceNewGeneration && it.isNotEmpty() && previousEnabled == enabled && previousInterval == intervalMinutes
        } ?: UUID.randomUUID().toString()
        val job = if (enabled) jobInfo(context, intervalMinutes, generation) else null
        if (job != null && !sameSchedule(previousJob, job)) {
            check(scheduler.schedule(job) == JobScheduler.RESULT_SUCCESS) { "系统未能安排自动备份，请稍后重试" }
        }
        try {
            check(Hawk.put(KEY_INTERVAL, intervalMinutes) && Hawk.put(KEY_GENERATION, generation) && Hawk.put(KEY_ENABLED, enabled)) {
                "无法保存自动备份设置"
            }
        } catch (failure: Exception) {
            Hawk.put(KEY_ENABLED, previousEnabled)
            Hawk.put(KEY_INTERVAL, previousInterval)
            Hawk.put(KEY_GENERATION, previousGeneration)
            scheduler.cancel(JOB_ID)
            if (previousJob != null) scheduler.schedule(previousJob)
            throw failure
        }
        if (!enabled) {
            scheduler.cancel(JOB_ID)
            scheduler.cancel(CATCH_UP_JOB_ID)
        } else {
            maybeCatchUpLocked(context, generation)
        }
    }

    /**
     * Periodic jobs alone are not reliable: Doze, standby buckets and OEM
     * battery managers can defer them for days, and a freshly (re)scheduled
     * periodic job first runs a full interval later. Whenever the app runs
     * (startup, enabling, saving) and the last success is already older than
     * the interval, queue a one-off job so the backup catches up promptly.
     */
    private fun maybeCatchUpLocked(context: Context, generation: String) {
        val now = System.currentTimeMillis()
        val status = readStatus()
        val intervalMillis = TimeUnit.MINUTES.toMillis(intervalMinutes)
        val overdue = status.lastSuccessAt == null || now - status.lastSuccessAt >= intervalMillis
        if (!overdue) return
        // A very recent failed attempt is already covered by its retry job;
        // do not queue another upload on every launch.
        val lastAttempt = status.lastAttemptAt
        if (lastAttempt != null && now - lastAttempt < TimeUnit.MINUTES.toMillis(30) &&
            (status.lastSuccessAt == null || lastAttempt > status.lastSuccessAt)
        ) return
        val scheduler = scheduler(context)
        runCatching { savedConnection() }.getOrElse { return }
        // Replace any deferred one-off job: the app is running now, so this
        // is the best moment for the system to let the backup through.
        if (scheduler.getPendingJob(CATCH_UP_JOB_ID) != null) scheduler.cancel(CATCH_UP_JOB_ID)
        scheduler.schedule(oneOffJobInfo(context, generation, KIND_CATCH_UP, latencyMillis = 0))
    }

    private fun scheduleRetryLocked(context: Context, generation: String, failures: Int) {
        if (failures > MAX_RETRIES) return
        val latencyMinutes = minOf(15L shl (failures - 1).coerceAtLeast(0), 6L * 60)
        scheduler(context).schedule(
            oneOffJobInfo(context, generation, KIND_CATCH_UP, TimeUnit.MINUTES.toMillis(latencyMinutes))
        )
    }

    private fun oneOffJobInfo(context: Context, generation: String, kind: String, latencyMillis: Long): JobInfo =
        JobInfo.Builder(CATCH_UP_JOB_ID, ComponentName(context, WebDavBackupJobService::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPersisted(true)
            .setMinimumLatency(latencyMillis)
            .setBackoffCriteria(TimeUnit.MINUTES.toMillis(15), JobInfo.BACKOFF_POLICY_EXPONENTIAL)
            .setExtras(PersistableBundle().apply {
                putString(EXTRA_GENERATION, generation)
                putString(EXTRA_KIND, kind)
            })
            .build()

    /** Called through the host bridge after preferences and the database are initialized. */
    @Keep
    @JvmStatic
    fun reschedule(context: Context) = synchronized(configurationLock) {
        if (!enabled) {
            scheduler(context).cancel(JOB_ID)
            scheduler(context).cancel(CATCH_UP_JOB_ID)
            return@synchronized
        }
        configure(context, enabled = true, intervalMinutes = intervalMinutes)
    }

    /** A restored snapshot must never opt a different device into overwriting cloud backups. */
    fun onBackupRestored(context: Context) = synchronized(configurationLock) {
        Hawk.put(KEY_ENABLED, false)
        Hawk.put(KEY_GENERATION, UUID.randomUUID().toString())
        clearStatus()
        scheduler(context).cancel(JOB_ID)
        scheduler(context).cancel(CATCH_UP_JOB_ID)
    }

    private fun clearStatus() {
        Hawk.delete(KEY_ATTEMPT)
        Hawk.delete(KEY_SUCCESS)
        Hawk.delete(KEY_ERROR)
        Hawk.delete(KEY_FAILURES)
        _status.value = readStatus()
    }

    /** A stale or cancelled job must not publish failure over a newer configuration. */
    @Keep
    @JvmStatic
    suspend fun runScheduled(context: Context, generation: String, kind: String = KIND_PERIODIC): Boolean {
        if (!isCurrent(generation)) return false
        val connection = try {
            savedConnection()
        } catch (failure: IllegalArgumentException) {
            recordFailure(generation, "自动备份的目录或账号设置无效，请重新保存 WebDAV 设置")
            return false
        }
        fun validate() {
            if (!isCurrent(generation) || !sameConnection(connection)) throw ObsoleteBackup()
        }
        return try {
            synchronized(configurationLock) {
                validate()
                Hawk.put(KEY_ATTEMPT, System.currentTimeMillis())
                _status.value = readStatus()
            }
            WebDavBackupRunner.upload(context, connection, ::validate)
            synchronized(configurationLock) {
                validate()
                Hawk.put(KEY_SUCCESS, System.currentTimeMillis())
                Hawk.delete(KEY_ERROR)
                Hawk.delete(KEY_FAILURES)
                _status.value = readStatus()
            }
            false
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: ObsoleteBackup) {
            false
        } catch (_: Exception) {
            if (isCurrent(generation) && sameConnection(connection)) {
                // Backoff/wantsReschedule do not apply to periodic jobs, so a
                // failure would otherwise wait a whole extra interval in
                // silence. Queue our own one-off retry with growing delay.
                val failures = synchronized(configurationLock) {
                    val count = Hawk.get(KEY_FAILURES, 0) + 1
                    Hawk.put(KEY_FAILURES, count)
                    scheduleRetryLocked(context, generation, count)
                    count
                }
                recordFailure(
                    generation,
                    if (failures <= MAX_RETRIES) {
                        "自动备份失败，请检查网络、目录权限和 WebDAV 账号；稍后会自动重试"
                    } else {
                        "自动备份多次失败，请检查网络、目录权限和 WebDAV 账号；下次打开应用会再试"
                    },
                )
            }
            false
        }
    }

    private fun isCurrent(generation: String): Boolean = enabled &&
        generation.isNotEmpty() && Hawk.get(KEY_GENERATION, "") == generation

    private fun savedConnection() = WebDavBackupClient.Connection(
        Hawk.get("webdav_backup_directory", ""),
        Hawk.get("webdav_backup_username", ""),
        Hawk.get("webdav_backup_password", ""),
    )

    private fun sameConnection(connection: WebDavBackupClient.Connection): Boolean =
        runCatching {
            val current = savedConnection()
            current.directory == connection.directory && current.username == connection.username && current.password == connection.password
        }.getOrDefault(false)

    private fun recordFailure(generation: String, message: String) = synchronized(configurationLock) {
        if (!isCurrent(generation)) return@synchronized
        Hawk.put(KEY_ATTEMPT, System.currentTimeMillis())
        Hawk.put(KEY_ERROR, message)
        _status.value = readStatus()
    }

    private fun readStatus() = AutoBackupStatus(
        Hawk.get(KEY_ATTEMPT, 0L).takeIf { it > 0 },
        Hawk.get(KEY_SUCCESS, 0L).takeIf { it > 0 },
        Hawk.get(KEY_ERROR, "").takeIf { it.isNotBlank() },
    )

    private fun scheduler(context: Context): JobScheduler =
        context.getSystemService(JobScheduler::class.java) ?: throw IOException("此设备无法安排后台备份")

    private fun jobInfo(context: Context, minutes: Long, generation: String): JobInfo {
        val interval = TimeUnit.MINUTES.toMillis(minutes)
        val flex = (interval / 5).coerceIn(TimeUnit.MINUTES.toMillis(5), TimeUnit.MINUTES.toMillis(30))
        return JobInfo.Builder(JOB_ID, ComponentName(context, WebDavBackupJobService::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPersisted(true)
            .setPeriodic(interval, flex)
            .setBackoffCriteria(TimeUnit.MINUTES.toMillis(15), JobInfo.BACKOFF_POLICY_EXPONENTIAL)
            .setExtras(PersistableBundle().apply {
                putString(EXTRA_GENERATION, generation)
                putString(EXTRA_KIND, KIND_PERIODIC)
            })
            .build()
    }

    private fun sameSchedule(existing: JobInfo?, desired: JobInfo): Boolean = existing != null &&
        existing.service == desired.service && existing.isPeriodic && existing.isPersisted &&
        existing.intervalMillis == desired.intervalMillis && existing.flexMillis == desired.flexMillis &&
        existing.networkType == desired.networkType &&
        existing.extras.getString(EXTRA_GENERATION) == desired.extras.getString(EXTRA_GENERATION) &&
        existing.extras.getString(EXTRA_KIND) == desired.extras.getString(EXTRA_KIND)

    private class ObsoleteBackup : Exception()
}

/** Manual and scheduled uploads share one lock and always remove their temporary archive. */
internal object WebDavBackupRunner {
    private val uploadLock = Mutex()
    private val client = WebDavBackupClient()

    suspend fun upload(
        context: Context,
        connection: WebDavBackupClient.Connection,
        validate: () -> Unit = {},
    ): BackupSummary = withContext(Dispatchers.IO) {
        uploadLock.withLock {
            currentCoroutineContext().ensureActive()
            validate()
            val archive = File.createTempFile("webdav-upload-", ".yingshichebackup", context.cacheDir)
            try {
                val summary = LocalBackupManager.export(context, Uri.fromFile(archive))
                currentCoroutineContext().ensureActive()
                validate()
                client.upload(connection, archive)
                BackupSyncStatus.recordWebDavSync()
                summary
            } finally {
                archive.delete()
            }
        }
    }
}
