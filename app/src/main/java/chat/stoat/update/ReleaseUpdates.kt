package chat.stoat.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import chat.stoat.BuildConfig
import chat.stoat.api.StoatJson
import chat.stoat.persistence.KVStorage
import chat.stoat.platform.AppUpdates
import chat.stoat.platform.UpdateState
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours

/**
 * Updates from the GitHub releases of the repository that built this app. Android only accepts an
 * update signed with the same key as the installed app, whatever the release contains.
 */
class ReleaseUpdates(
    private val context: Context,
    private val storage: KVStorage,
) : AppUpdates {
    private val log = Logger.withTag("Updates")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var found: Release? = null
    @Volatile
    private var downloading: HttpURLConnection? = null

    /** Unfinished and not yet installed updates, named after their checksum. */
    private val downloads = File(context.cacheDir, "updates")

    override val isSupported = BuildConfig.UPDATE_FEED.isNotEmpty()
    override val state = MutableStateFlow<UpdateState>(UpdateState.Idle)

    override fun checkQuietly() {
        if (!isSupported || job?.isActive == true || state.value != UpdateState.Idle) return
        job = scope.launch {
            val now = System.currentTimeMillis()
            if (isWithin(CHECK_EVERY, storage.get(LAST_CHECK), now)) return@launch
            try {
                val update = findUpdate() ?: return@launch
                val putOff = storage.get(LATER_VERSION) == update.version &&
                    isWithin(LATER_FOR, storage.get(LATER_SINCE), now)
                if (!putOff) state.value = update
            } catch (e: IOException) {
                log.i { "Could not check for updates: ${e.message}" }
            } catch (e: IllegalArgumentException) {
                log.w(e) { "Unreadable release" }
            }
        }
    }

    override fun check() {
        if (state.value == UpdateState.Checking) return
        start(UpdateState.Checking) { state.value = findUpdate() ?: UpdateState.UpToDate }
    }

    override fun install() {
        val release = found ?: return
        start(UpdateState.Downloading(release.version, 0)) { download(release) }
    }

    override fun acknowledge(result: UpdateState) = state.compareAndSet(result, UpdateState.Idle)

    override fun later() {
        val version = (state.value as? UpdateState.Available)?.version ?: return
        state.value = UpdateState.Idle
        scope.launch {
            storage.set(LATER_SINCE, System.currentTimeMillis().toString())
            storage.set(LATER_VERSION, version)
        }
    }

    override fun dismiss() {
        stop()
        state.value = UpdateState.Idle
    }

    private fun stop() {
        job?.cancel()
        // Otherwise it could wait for data for half a minute before it notices.
        downloading?.let { scope.launch { it.disconnect() } }
    }

    private fun start(initial: UpdateState, block: suspend () -> Unit) {
        val previous = job
        stop()
        state.value = initial
        job = scope.launch {
            // Two downloads must never write to the same file.
            previous?.join()
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive() // Stopping a download also ends up here.
                log.w(e) { "Update failed" }
                state.value = UpdateState.Failed
            }
        }
    }

    private fun open(url: String): HttpURLConnection {
        val target = URL(url)
        if (target.protocol != "https" && !BuildConfig.ALLOW_HTTP) throw IOException("Not HTTPS: $url")
        return (target.openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
        }
    }

    private suspend fun findUpdate(): UpdateState.Available? {
        val connection = open(BuildConfig.UPDATE_FEED)
        val body = try {
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            when (val status = connection.responseCode) {
                200 -> connection.inputStream.bufferedReader().readText()
                404 -> null // Nothing has been released yet.
                else -> throw IOException("Status $status")
            }
        } finally {
            connection.disconnect()
        }
        storage.set(LAST_CHECK, System.currentTimeMillis().toString())

        val release = body?.let { StoatJson.decodeFromString(Release.serializer(), it) } ?: return null
        val isNewer = (release.versionCode ?: 0) > BuildConfig.VERSION_CODE
        if (!isNewer || release.apkFor(Build.SUPPORTED_ABIS.toList()) == null) {
            downloads.deleteRecursively()
            return null
        }
        found = release
        return UpdateState.Available(release.version, release.page, release.notes)
    }

    private suspend fun download(release: Release) {
        val apk = checkNotNull(release.apkFor(Build.SUPPORTED_ABIS.toList()))
        val expected = checkNotNull(apk.sha256) { "The release has no checksum" }
        val file = File(downloads, "$expected.apk")
        downloads.listFiles()?.forEach { if (it != file) it.delete() }
        downloadResuming(file, apk.size, connect = { open(apk.url).also { downloading = it } }) { done ->
            val percent = (done * 100 / apk.size.coerceAtLeast(1)).toInt().coerceIn(0, 100)
            state.value = UpdateState.Downloading(release.version, percent)
        }

        val installer = context.packageManager.packageInstaller
        installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }

        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.size)
            // Android still asks the first time, and whenever it did not install the app this way.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                val hash = MessageDigest.getInstance("SHA-256")
                file.inputStream().use { input ->
                    session.openWrite("update", 0, apk.size).use { output ->
                        val buffer = ByteArray(128 * 1024)
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            hash.update(buffer, 0, read)
                        }
                        session.fsync(output)
                    }
                }
                val actual = hash.digest().joinToString("") { "%02x".format(it) }
                if (actual != expected) {
                    file.delete()
                    throw IOException("The download is damaged")
                }
                coroutineContext.ensureActive()
                session.commit(resultSender(id, release))
            }
        } catch (e: Throwable) {
            runCatching { installer.abandonSession(id) }
            throw e
        }
    }

    /** Receives what the system installer decided. On success the app has already been replaced. */
    private fun resultSender(id: Int, release: Release) = Intent("${context.packageName}.UPDATE_RESULT.$id")
        .setPackage(context.packageName)
        .let { intent ->
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, result: Intent) {
                    when (result.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                        PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                            state.value = UpdateState.Idle
                            IntentCompat.getParcelableExtra(result, Intent.EXTRA_INTENT, Intent::class.java)
                                ?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                            return
                        }

                        PackageInstaller.STATUS_SUCCESS -> state.value = UpdateState.Idle

                        // They changed their mind, so offer it again rather than report a problem.
                        PackageInstaller.STATUS_FAILURE_ABORTED ->
                            state.value = UpdateState.Available(release.version, release.page, release.notes)

                        else -> {
                            log.w { "Not installed: ${result.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}" }
                            state.value = UpdateState.Failed
                        }
                    }
                    context.unregisterReceiver(this)
                }
            }
            ContextCompat.registerReceiver(
                context, receiver, IntentFilter(intent.action), ContextCompat.RECEIVER_NOT_EXPORTED
            )
            val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            PendingIntent.getBroadcast(
                context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or mutable
            ).intentSender
        }

    private companion object {
        const val LAST_CHECK = "lastUpdateCheck"
        const val LATER_VERSION = "updateLaterVersion"
        const val LATER_SINCE = "updateLaterSince"
        val CHECK_EVERY = 1.hours
        val LATER_FOR = 24.hours
    }
}

/** False if [since] is in the future, as a clock that was set back would otherwise stop the checks. */
internal fun isWithin(period: Duration, since: String?, now: Long): Boolean {
    val start = since?.toLongOrNull() ?: return false
    return now - start in 0..<period.inWholeMilliseconds
}
