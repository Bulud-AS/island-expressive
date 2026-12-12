package jp.bulud.island

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private const val ReleasePage = "https://github.com/Bulud-AS/island-expressive/releases/tag/"
private const val LatestReleaseApi = "https://api.github.com/repos/Bulud-AS/island-expressive/releases/latest"
private const val ReleaseChannel = "release_updates"
private const val ReleaseNotification = 7312
private const val PeriodicJob = 7313
private const val ForegroundJob = 7314
private const val CheckIntervalMs = 24L * 60L * 60L * 1000L
private const val MinimumAttemptIntervalMs = 12L * 60L * 60L * 1000L
private val StableTag = Regex("""v?([0-9]{1,9})\.([0-9]{1,9})(?:\.([0-9]{1,9}))?""")
private val InstalledName = Regex("""(v?[0-9]{1,9}\.[0-9]{1,9}(?:\.[0-9]{1,9})?)(-[0-9A-Za-z.-]+)?(?:\+[0-9A-Za-z.-]+)?""")

internal data class ReleaseVersion(val major: Int, val minor: Int, val patch: Int) : Comparable<ReleaseVersion> {
    override fun compareTo(other: ReleaseVersion): Int =
        compareValuesBy(this, other, { it.major }, { it.minor }, { it.patch })
}

private fun releaseVersion(tag: String): ReleaseVersion? {
    val match = StableTag.matchEntire(tag) ?: return null
    return ReleaseVersion(match.groupValues[1].toInt(), match.groupValues[2].toInt(), match.groupValues[3].toIntOrNull() ?: 0)
}

internal fun shouldNotifyRelease(installed: String, latestTag: String, lastNotified: String?): Boolean {
    val match = InstalledName.matchEntire(installed) ?: return false
    val current = releaseVersion(match.groupValues[1]) ?: return false
    val latest = releaseVersion(latestTag) ?: return false
    val previous = lastNotified?.let(::releaseVersion)
    return (latest > current || (latest == current && match.groupValues[2].isNotEmpty())) &&
        (previous == null || latest > previous)
}

internal fun officialReleaseUrl(tag: String): String? = releaseVersion(tag)?.let { ReleasePage + tag }

internal fun isReleaseCheckDue(now: Long, lastAttempt: Long, interval: Long): Boolean =
    lastAttempt <= 0L || now < lastAttempt || now - lastAttempt >= interval

internal object ReleaseUpdates {
    private const val Enabled = "release_update_notifications"
    private const val LastAttempt = "last_release_check_attempt"
    private const val LastNotified = "last_notified_release"
    private const val ETag = "release_etag"

    private fun settings(context: Context) = context.getSharedPreferences("island", Context.MODE_PRIVATE)
    private fun history(context: Context) = context.getSharedPreferences("release_updates", Context.MODE_PRIVATE)
    fun isEnabled(context: Context) = settings(context).getBoolean(Enabled, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        settings(context).edit().putBoolean(Enabled, enabled).apply()
        if (enabled) {
            schedule(context)
        } else {
            context.getSystemService(JobScheduler::class.java)?.let {
                it.cancel(PeriodicJob)
                it.cancel(ForegroundJob)
            }
            context.getSystemService(NotificationManager::class.java)?.cancel(ReleaseNotification)
        }
    }

    fun schedule(context: Context) {
        if (!isEnabled(context) || !canNotify(context)) return
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
        val service = ComponentName(context, ReleaseUpdateJobService::class.java)
        runCatching {
            if (scheduler.getPendingJob(PeriodicJob) == null) {
                scheduler.schedule(JobInfo.Builder(PeriodicJob, service)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(CheckIntervalMs)
                    .setPersisted(true)
                    .build())
            }
            if (isReleaseCheckDue(System.currentTimeMillis(), history(context).getLong(LastAttempt, 0L), CheckIntervalMs) &&
                scheduler.getPendingJob(ForegroundJob) == null
            ) {
                scheduler.schedule(JobInfo.Builder(ForegroundJob, service)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .build())
            }
        }
    }

    fun beginAttempt(context: Context): Boolean {
        if (!isEnabled(context) || !canNotify(context)) return false
        val prefs = history(context)
        val now = System.currentTimeMillis()
        if (!isReleaseCheckDue(now, prefs.getLong(LastAttempt, 0L), MinimumAttemptIntervalMs)) return false
        prefs.edit().putLong(LastAttempt, now).apply()
        return true
    }

    private fun canNotify(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        return manager.areNotificationsEnabled() &&
            manager.getNotificationChannel(ReleaseChannel)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    data class Latest(val tag: String, val etag: String?)

    fun fetchLatest(context: Context): Latest? = runCatching {
        val conn = URL(LatestReleaseApi).openConnection() as HttpURLConnection
        try {
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 5_000
            conn.readTimeout = 5_000
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.setRequestProperty("User-Agent", "Island-Expressive")
            history(context).getString(ETag, null)?.let { conn.setRequestProperty("If-None-Match", it) }
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            val payload = conn.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                val chars = CharArray(4096)
                val result = StringBuilder()
                while (true) {
                    val read = reader.read(chars)
                    if (read < 0) break
                    if (result.length + read > 256_000) return null
                    result.append(chars, 0, read)
                }
                result.toString()
            }
            val json = JSONObject(payload)
            val tag = json.optString("tag_name")
            if (json.optBoolean("draft", true) || json.optBoolean("prerelease", true) || officialReleaseUrl(tag) == null) return null
            Latest(tag, conn.getHeaderField("ETag")?.takeIf { it.length <= 200 })
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    @SuppressLint("MissingPermission") // Permission and channel visibility are rechecked before posting.
    @Suppress("DEPRECATION")
    fun handleLatest(context: Context, latest: Latest) {
        if (!isEnabled(context) || !canNotify(context)) return
        val url = officialReleaseUrl(latest.tag) ?: return
        val installed = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
            .getOrNull() ?: return
        val prefs = history(context)
        val changed = prefs.edit()
        if (shouldNotifyRelease(installed, latest.tag, prefs.getString(LastNotified, null))) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                ReleaseChannel,
                IslandLanguage.text(context, R.string.release_update_notifications),
                NotificationManager.IMPORTANCE_DEFAULT,
            )
            manager.createNotificationChannel(channel)
            val open = PendingIntent.getActivity(
                context, ReleaseNotification,
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val notice = Notification.Builder(context, ReleaseChannel)
                .setSmallIcon(R.drawable.ic_notification_island)
                .setContentTitle(IslandLanguage.text(context, R.string.release_update_available))
                .setContentText(IslandLanguage.text(context, R.string.release_update_open, latest.tag))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
            if (runCatching { manager.notify(ReleaseNotification, notice) }.isFailure) return
            changed.putString(LastNotified, latest.tag)
        }
        changed.putString(ETag, latest.etag).apply()
    }
}

class ReleaseUpdateJobService : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val running = mutableMapOf<Int, Job>()

    override fun onStartJob(params: JobParameters): Boolean {
        if (!ReleaseUpdates.beginAttempt(this)) return false
        running[params.jobId] = scope.launch {
            try {
                val release = withContext(Dispatchers.IO) { ReleaseUpdates.fetchLatest(applicationContext) }
                if (release != null) ReleaseUpdates.handleLatest(this@ReleaseUpdateJobService, release)
            } finally {
                if (running.remove(params.jobId) != null) jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running.remove(params.jobId)?.cancel()
        return false
    }

    override fun onDestroy() {
        running.clear()
        scope.cancel()
        super.onDestroy()
    }
}
