package chat.stoat.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Text
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import app.cash.sqldelight.db.SqlDriver
import chat.stoat.StoatApp
import chat.stoat.api.StoatAPI
import chat.stoat.api.StoatAPIConfig
import chat.stoat.api.StoatAPIHost
import chat.stoat.api.StoatAPIPlatform
import chat.stoat.api.StoatAPIStorage
import chat.stoat.api.instance.InstanceStore
import chat.stoat.api.settings.SettingsCache
import chat.stoat.composables.chat.AttachmentViewer
import chat.stoat.composables.chat.MessageBoxFocus
import chat.stoat.composables.chat.receiveDroppedFiles
import chat.stoat.composables.markdown.prose.ChatMarkdownActions
import chat.stoat.composables.media.AudioPlaybacks
import chat.stoat.composables.media.LoopingVideos
import chat.stoat.core.designsystem.theme.getDefaultFont
import chat.stoat.core.model.settings.Theme
import chat.stoat.desktop.media.ClipPlayers
import chat.stoat.desktop.media.DesktopLoopingVideos
import chat.stoat.desktop.media.DesktopVoiceRecorder
import chat.stoat.desktop.media.VideoPreviews
import chat.stoat.desktop.voice.DesktopVoiceCalls
import chat.stoat.di.sharedViewModelModule
import chat.stoat.media.VoiceRecorder
import chat.stoat.persistence.KVStorage
import chat.stoat.persistence.createDatabaseDriver
import chat.stoat.composables.chat.ProvideTextMenu
import chat.stoat.platform.AppLanguages
import chat.stoat.platform.AppUpdates
import chat.stoat.platform.DebugTools
import chat.stoat.platform.DesktopToasts
import chat.stoat.platform.ErrorReporter
import chat.stoat.platform.InviteLinks
import chat.stoat.platform.NetworkStatus
import chat.stoat.platform.PushNotifications
import chat.stoat.platform.StoatAppTheme
import chat.stoat.platform.ToastDuration
import chat.stoat.screens.about.AttributionSource
import chat.stoat.shared.resources.Res
import chat.stoat.shared.resources.reload_failed
import chat.stoat.shared.resources.reload_in_call
import chat.stoat.shared.resources.tray_open
import chat.stoat.shared.resources.tray_quit
import chat.stoat.shared.resources.tray_still_running
import chat.stoat.shared.resources.tray_still_running_hint
import chat.stoat.voice.VoiceCalls
import co.touchlab.kermit.Logger
import co.touchlab.kermit.Severity
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache
import io.github.vinceglb.filekit.FileKit
import io.github.vinceglb.filekit.cacheDir
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import java.awt.Dimension
import java.awt.EventQueue
import java.awt.GraphicsEnvironment
import java.io.File
import java.io.IOException
import kotlin.concurrent.thread
import kotlin.system.exitProcess
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getString
import org.koin.core.context.startKoin
import org.koin.dsl.module

private const val APP_ID = "io.github.erminechat.desktop"

/** Set by the installed app. Without it this is a test run, which may use servers without HTTPS. */
private val appVersion: String? = System.getProperty("ermine.version")

private val dataDirectory: File by lazy {
    val home = System.getProperty("user.home")
    val os = System.getProperty("os.name").lowercase()
    val base = when {
        os.contains("win") -> System.getenv("APPDATA") ?: "$home/AppData/Roaming"
        os.contains("mac") -> "$home/Library/Application Support"
        else -> System.getenv("XDG_DATA_HOME") ?: "$home/.local/share"
    }
    // The name from before 1.2.0. With another one everybody would be logged out.
    File(base, "Ermine").apply { mkdirs() }
}

private val instance by lazy { SingleInstance(dataDirectory) }

/** Set once someone has been told that closing the window keeps the app running. */
private const val KNOWS_TRAY_KEY = "knows_tray"

private val kvStorage by lazy { KVStorage(File(dataDirectory, "kv.preferences_pb")) }

private val languages by lazy { DesktopLanguages(kvStorage) }

private object DesktopAPIStorage : StoatAPIStorage {
    override val sqlDriver: SqlDriver by lazy { createDatabaseDriver(File(dataDirectory, "ermine.db")) }
    override val kvStorage: KVStorage get() = chat.stoat.desktop.kvStorage
}

private object DesktopAPIPlatform : StoatAPIPlatform {
    // Not the system's own choice, so that the app looks the same on every computer
    override val defaultTheme get() = Theme.Default
    override val defaultFont get() = getDefaultFont()
    override fun createHttpEngine(): HttpClientEngine = OkHttp.create()
    override fun onRealtimeHydrated() = Unit
}

private val calls by lazy { DesktopVoiceCalls(kvStorage) }

private val desktopModule = module {
    single { kvStorage }
    single<NetworkStatus> { NetworkStatus { true } }
    single<ChatMarkdownActions> { DesktopChatMarkdownActions() }
    single<AttachmentViewer> { DesktopAttachmentViewer(speaker = { calls.speaker }, onVideo = { (get<AudioPlaybacks>() as ClipPlayers).pause() }) }
    factory<VoiceRecorder> { DesktopVoiceRecorder(microphone = { calls.microphone }) }
    single<LoopingVideos> { DesktopLoopingVideos }
    single<VoiceCalls> { calls }
    single<AudioPlaybacks> { ClipPlayers(speaker = { calls.speaker }) }
    single<ErrorReporter> { DesktopErrorReporter() }
    single<InviteLinks> { DesktopInviteLinks() }
    single<PushNotifications> { DesktopPushNotifications() }
    single<DebugTools> { DesktopDebugTools() }
    single<AppLanguages> { languages }
    single<AttributionSource> { DesktopAttributionSource() }
    single<AppUpdates> {
        DesktopUpdates(kvStorage, appVersion, File(dataDirectory, "updates")) {
            calls.leaveNow()
            exitProcess(0)
        }
    }
}

/** Enough for a few screens full of pictures. The rest comes back from the disk. */
private const val IMAGE_CACHE_BYTES = 96L * 1024 * 1024

@OptIn(ExperimentalMaterial3WindowSizeClassApi::class, ExperimentalMaterial3Api::class)
fun main() {
    val reloadedWindow = System.getenv(RELOADED_WINDOW)
    if (!instance.claim(takesOver = reloadedWindow != null)) return
    val launcher = System.getProperty("jpackage.app-path")
    if (launcher != null && System.getProperty("os.name").startsWith("Windows")) {
        thread(isDaemon = true) { restoreLibraryDates(File(File(launcher).parentFile, "app")) }
    }
    FileKit.init(appId = APP_ID)
    // Copies of files that were attached the last time, which older versions never deleted
    for (name in listOf("attachments", "pasted")) File(FileKit.cacheDir.file, name).deleteRecursively()
    SingletonImageLoader.setSafe { context -> 
        ImageLoader.Builder(context)
            .components { add(VideoPreviews.Factory()) }
            .memoryCache { MemoryCache.Builder().maxSizeBytes(IMAGE_CACHE_BYTES).build() }
            .build()
    }
    readSystemAccent()
    // Where FFmpeg's libraries are unpacked. Otherwise it makes a folder of its own in the home folder.
    System.setProperty("org.bytedeco.javacpp.cachedir", File(dataDirectory, "libraries").path)
    StoatAPIHost.install(
        config = StoatAPIConfig(
            versionName = appVersion ?: "desktop-dev",
            applicationId = APP_ID,
            isDebug = appVersion == null,
            flavourId = "desktop",
            allowHttp = appVersion == null,
            offersServerGifs = true,
        ),
        storage = DesktopAPIStorage,
        platform = DesktopAPIPlatform,
    )
    if (appVersion != null) {
        Logger.setLogWriters(emptyList())
        Logger.setMinSeverity(Severity.Assert)
    }
    // Before anything connects. The login belongs to this server, and must not be sent to another.
    runBlocking {
        InstanceStore.restore(kvStorage)
        SettingsCache.restore(kvStorage)
        languages.restore()
    }
    startKoin { modules(desktopModule, sharedViewModelModule) }
    StoatAPI.hydrateFromPersistentCache()
    val notifications = MessageNotifications(kvStorage, File(dataDirectory, "icon.png")).apply { start() }

    application {
        var isShown by remember { mutableStateOf(true) }
        var tray by remember { mutableStateOf<Tray?>(null) }
        val taskbarCount = remember { TaskbarCount() }
        // Nothing waits after logging out, as that empties the list
        val waiting by remember {
            derivedStateOf {
                StoatAPI.unreads.totalMentionCount().takeIf { it > 0 }
                    ?: if (StoatAPI.unreads.hasAnyUnread()) ONLY_UNREAD else 0
            }
        }
        LaunchedEffect(waiting, tray) {
            withContext(Dispatchers.IO) {
                tray?.setCount(waiting)
                taskbarCount.show(waiting.coerceAtLeast(0))
            }
        }
        val scope = rememberCoroutineScope()
        val quit = {
            calls.leaveNow()
            tray?.remove()
            taskbarCount.remove()
            exitApplication()
        }
        val close = {
            val icon = tray
            scope.launch {
                // Without the icon there'd be no way back to the window
                if (icon == null || !withContext(Dispatchers.IO) { icon.isVisible() }) return@launch quit()
                isShown = false
                if (kvStorage.getBoolean(KNOWS_TRAY_KEY) != true) {
                    kvStorage.set(KNOWS_TRAY_KEY, true)
                    notifications.tell(getString(Res.string.tray_still_running), getString(Res.string.tray_still_running_hint))
                }
            }
            Unit
        }
        // Every time the window should come to the front
        val shown = remember { MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST) }
        // Without the taskbar, as laptops can have less room than this
        val room = remember { GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds }
        val windowState = rememberWindowState(
            position = WindowPosition(Alignment.Center),
            size = DpSize(minOf(1200, room.width).dp, minOf(800, room.height).dp),
        )
        remember { reloadedWindow?.let { restoreWindow(it, windowState) } }
        var isReloading by remember { mutableStateOf(false) }
        val reload = {
            if (!isReloading) {
                isReloading = true
                scope.launch {
                    try {
                        if (calls.activeChannelId != null) {
                            DesktopToasts.show(getString(Res.string.reload_in_call), ToastDuration.Long)
                        } else {
                            val window = describeWindow(windowState)
                            withContext(Dispatchers.IO) { openInstalledVersion(instance, window) }
                            quit()
                        }
                    } catch (e: IOException) {
                        Logger.withTag("Reload").w("Couldn't reload", e)
                        DesktopToasts.show(getString(Res.string.reload_failed), ToastDuration.Long)
                    } finally {
                        isReloading = false
                    }
                }
            }
        }
        val show = {
            isShown = true
            windowState.isMinimized = false
            shown.tryEmit(Unit)
        }
        LaunchedEffect(Unit) {
            instance.onStartedAgain { EventQueue.invokeLater { show() } }
            val actions = TrayActions(getString(Res.string.tray_open), getString(Res.string.tray_quit), { show() }, quit)
            tray = withContext(Dispatchers.IO) { showTray(actions) }
            notifications.opened.collect {
                show()
                MessageBoxFocus.request()
            }
        }
        Window(
            onCloseRequest = close,
            visible = isShown,
            state = windowState,
            title = "Stoatmeal",
            // Some taskbars on Linux have no numbers of their own, and show this
            icon = remember(waiting) {
                if (waiting != 0 && !hasNativeFrame) BitmapPainter(appPicture(256, waiting).toComposeImageBitmap()) else appIcon
            },
            undecorated = !hasNativeFrame,
            onPreviewKeyEvent = {
                val isReload = it.key == Key.R && it.isCtrlPressed && !it.isShiftPressed && !it.isAltPressed && !it.isMetaPressed
                if (isReload && it.type == KeyEventType.KeyDown) reload()
                isReload
            },
        ) {
            LaunchedEffect(Unit) { if (reloadedWindow != null) window.activate() }
            LaunchedEffect(waiting, isShown) { if (isShown) taskbarCount.showOn(window, waiting) }
            LaunchedEffect(Unit) { window.minimumSize = Dimension(420, 480) }
            LaunchedEffect(Unit) {
                shown.collect { window.activate() }
            }
            UseBundledEmoji()
            languages.Provide { StoatAppTheme { ProvideTextMenu {
                Column(Modifier.fillMaxSize().receiveDroppedFiles().background(MaterialTheme.colorScheme.background)) {
                    TitleBar(windowState, onClose = close)
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        languages.ProvideDirection {
                            StoatApp(WindowSizeClass.calculateFromSize(DpSize(maxWidth, maxHeight)))
                        }
                        DesktopSnackbar()
                    }
                }
            } } }
        }
    }
}

@Composable
private fun BoxScope.DesktopSnackbar() {
    val (message, duration) = DesktopToasts.current ?: return
    LaunchedEffect(message) {
        delay(if (duration == ToastDuration.Long) 4.seconds else 2.seconds)
        DesktopToasts.dismiss()
    }
    Snackbar(Modifier.align(Alignment.BottomCenter).padding(16.dp)) { Text(message) }
}
