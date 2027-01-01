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
import chat.stoat.persistence.KVStorage
import chat.stoat.platform.UpdateState
import kotlinx.coroutines.ensureActive
import java.io.File
import kotlin.coroutines.coroutineContext

/**
 * Updates from the GitHub releases of the repository that built this app. Android only accepts an
 * update signed with the same key as the installed app, whatever the release contains.
 */
class ReleaseUpdates(
    private val context: Context,
    storage: KVStorage,
) : GitHubUpdates(
    storage = storage,
    feed = BuildConfig.UPDATE_FEED,
    currentVersionCode = BuildConfig.VERSION_CODE,
    allowHttp = BuildConfig.ALLOW_HTTP,
    downloads = File(context.cacheDir, "updates"),
    checkOnStart = false,
) {
    override fun assetOf(release: Release) = release.apkFor(Build.SUPPORTED_ABIS.toList())

    override suspend fun install(release: Release) {
        val apk = checkNotNull(assetOf(release))
        val file = download(release, apk)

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
                file.inputStream().use { input ->
                    session.openWrite("update", 0, apk.size).use { output ->
                        val buffer = ByteArray(128 * 1024)
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                        }
                        session.fsync(output)
                    }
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
}
