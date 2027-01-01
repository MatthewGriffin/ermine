package chat.stoat.update

import chat.stoat.api.StoatJson
import chat.stoat.persistence.KVStorage
import chat.stoat.platform.AppUpdates
import chat.stoat.platform.ManualInstall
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
 * Finds and downloads updates from the GitHub releases of the repository that built this app.
 *
 * @param feed the address of the latest release. Empty if updates aren't published anywhere.
 * @param downloads unfinished and not yet installed updates, named after their checksum
 * @param checkOnStart whether to look every time the app starts, however short ago the last time was
 */
abstract class GitHubUpdates(
    private val storage: KVStorage,
    private val feed: String,
    private val currentVersionCode: Int,
    private val allowHttp: Boolean,
    private val downloads: File,
    private val checkOnStart: Boolean,
) : AppUpdates {
    protected val log = Logger.withTag("Updates")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var found: Release? = null
    private var hasChecked = false
    @Volatile
    private var downloading: HttpURLConnection? = null

    /** The file of [release] for this device. Null if it has none. */
    protected abstract fun assetOf(release: Release): Release.Asset?

    /** Downloads and installs [release]. */
    protected abstract suspend fun install(release: Release)

    /** Set when the person has to install [asset], because this copy can't replace itself. */
    protected open fun manualInstall(asset: Release.Asset): ManualInstall? = null

    override val isSupported = feed.isNotEmpty()
    override val state = MutableStateFlow<UpdateState>(UpdateState.Idle)

    override fun checkQuietly() {
        if (!isSupported || job?.isActive == true || state.value != UpdateState.Idle) return
        job = scope.launch {
            val now = System.currentTimeMillis()
            val isFirst = !hasChecked
            hasChecked = true
            if (!(isFirst && checkOnStart) && isWithin(CHECK_EVERY, storage.get(LAST_CHECK), now)) return@launch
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
        start(UpdateState.Downloading(release.version, 0)) { install(release) }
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
        if (target.protocol != "https" && !allowHttp) throw IOException("Not HTTPS: $url")
        return (target.openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
        }
    }

    private suspend fun findUpdate(): UpdateState.Available? {
        val connection = open(feed)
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
        val isNewer = (release.versionCode ?: 0) > currentVersionCode
        val asset = assetOf(release)
        if (!isNewer || asset == null) {
            downloads.deleteRecursively()
            return null
        }
        found = release
        return UpdateState.Available(release.version, release.page, release.notes, manualInstall(asset))
    }

    /** Fetches [asset] and shows how far it is. The result has the right checksum. */
    protected suspend fun download(release: Release, asset: Release.Asset): File {
        val expected = checkNotNull(asset.sha256) { "The release has no checksum" }
        val file = File(downloads, "$expected.${asset.name.substringAfterLast('.')}")
        downloads.listFiles()?.forEach { if (it != file) it.delete() }
        downloadResuming(file, asset.size, connect = { open(asset.url).also { downloading = it } }) { done ->
            val percent = (done * 100 / asset.size.coerceAtLeast(1)).toInt().coerceIn(0, 100)
            state.value = UpdateState.Downloading(release.version, percent)
        }

        val hash = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(128 * 1024)
            while (true) {
                coroutineContext.ensureActive()
                val read = input.read(buffer)
                if (read < 0) break
                hash.update(buffer, 0, read)
            }
        }
        if (hash.digest().joinToString("") { "%02x".format(it) } != expected) {
            file.delete()
            throw IOException("The download is damaged")
        }
        return file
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
fun isWithin(period: Duration, since: String?, now: Long): Boolean {
    val start = since?.toLongOrNull() ?: return false
    return now - start in 0..<period.inWholeMilliseconds
}
