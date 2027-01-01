package chat.stoat

import android.app.Application
import android.content.Context
import android.os.Build
import android.os.StrictMode
import chat.stoat.api.StoatAPIHost
import chat.stoat.api.instance.InstanceStore
import chat.stoat.api.realtime.RealtimeConnectionMonitor
import chat.stoat.api.settings.SettingsCache
import chat.stoat.di.appModule
import chat.stoat.di.sharedViewModelModule
import chat.stoat.di.viewModelModule
import co.touchlab.kermit.Logger
import co.touchlab.kermit.Severity
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.request.crossfade
import com.google.android.material.color.DynamicColors
import io.livekit.android.LiveKit
import io.livekit.android.util.LoggingLevel
import java.io.File
import kotlinx.coroutines.runBlocking
import org.koin.android.ext.koin.androidContext
import org.koin.android.ext.koin.androidLogger
import org.koin.core.context.startKoin

class StoatApplication : Application(), SingletonImageLoader.Factory {
    companion object {
        lateinit var instance: StoatApplication
    }

    override fun onCreate() {
        super.onCreate()
        Logger.setTag("Stoat")
        if (!BuildConfig.DEBUG) {
            Logger.setLogWriters(emptyList())
            // Also skip building the log messages, not just writing them
            Logger.setMinSeverity(Severity.Assert)
        }

        if (BuildConfig.DEBUG) {
            LiveKit.loggingLevel = LoggingLevel.DEBUG
        }

        // Receivers and share targets can start the process without the main screen, so this cannot
        // wait for it. It reads one small local file.
        runBlocking {
            InstanceStore.restore(StoatAPIHost.storage.kvStorage)
            SettingsCache.restore(StoatAPIHost.storage.kvStorage)
        }

        // Copies of files that were attached the last time
        File(cacheDir, "attachments").deleteRecursively()

        startKoin {
            androidContext(this@StoatApplication)
            androidLogger()
            modules(appModule, sharedViewModelModule, viewModelModule)
        }

        RealtimeConnectionMonitor(this).start()

        if (BuildConfig.DEBUG) {
            // Enable strict mode primarily to catch non-API usage, although we detect all
            // violations for our reference.
            // https://developer.android.com/reference/android/os/StrictMode
            StrictMode.setVmPolicy(
                StrictMode.VmPolicy
                    .Builder()
                    .apply {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                            detectNonSdkApiUsage()
                        }
                        penaltyLog()
                    }
                    .build()
            )
        }
    }

    override fun newImageLoader(context: Context): ImageLoader {
        return ImageLoader.Builder(context)
            .crossfade(true)
            .build()
    }

    init {
        instance = this
        installAppAPIHost(this)
        DynamicColors.applyToActivitiesIfAvailable(this)
    }
}
