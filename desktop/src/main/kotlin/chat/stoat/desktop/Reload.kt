package chat.stoat.desktop

import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import java.io.File
import java.io.IOException
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/** Tells a copy of the app that it takes over from a running one, and where its window was. */
internal const val RELOADED_WINDOW = "STOATMEAL_RELOADED_WINDOW"

/** What opens the installed version, which can be a newer one than this, or null in a run from the source code. */
internal fun reloadCommand(isFlatpak: Boolean, appImage: String?, launcher: String?, window: String): List<String>? = when {
    // This sandbox keeps the version it was started with for as long as it runs. "stoatmeal" is the command in package.sh
    isFlatpak -> listOf("flatpak-spawn", "--latest-version", "--env=$RELOADED_WINDOW=$window", "stoatmeal")
    appImage != null -> listOf(appImage)
    launcher != null -> listOf(launcher)
    else -> null
}

/**
 * Opens the installed version and waits until it's ready to take over, as then this one has to end.
 * If it throws, nothing took over and this one can go on.
 */
internal suspend fun openInstalledVersion(instance: SingleInstance, window: String) {
    val isFlatpak = File("/.flatpak-info").exists()
    val command = reloadCommand(
        isFlatpak = isFlatpak,
        appImage = System.getenv("APPIMAGE"),
        launcher = System.getProperty("jpackage.app-path"),
        window = window,
    ) ?: throw IOException("Not installed")
    instance.forgetTakeover()
    val process = ProcessBuilder(command)
        .directory(File(System.getProperty("user.home")))
        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
        .redirectError(ProcessBuilder.Redirect.INHERIT)
        .apply {
            // Left by the launcher of this copy. They stop the launcher of the next one from working.
            environment() -= setOf("_JPACKAGE_LAUNCHER", "LD_LIBRARY_PATH")
            environment()[RELOADED_WINDOW] = window
        }
        .start()
    withTimeoutOrNull(20.seconds) {
        while (!instance.isTakenOver()) {
            if (!process.isAlive && process.exitValue() != 0) throw IOException("It ended with ${process.exitValue()}")
            delay(50.milliseconds)
        }
    } ?: run {
        process.destroy()
        throw IOException("It didn't start in time")
    }
    // flatpak-spawn runs for as long as the new copy, and with it this sandbox would too. The copy isn't its child.
    if (isFlatpak) process.destroyForcibly()
}

/** Where the window is, for [restoreWindow]. */
internal fun describeWindow(state: WindowState): String = listOf(
    state.position.x.value, state.position.y.value, state.size.width.value, state.size.height.value,
).joinToString(",") + if (state.placement == WindowPlacement.Maximized) ",maximised" else ""

internal fun restoreWindow(description: String, state: WindowState) {
    val parts = description.split(",")
    val (x, y, width, height) = parts.take(4).map { it.toFloatOrNull()?.takeIf(Float::isFinite) }.takeIf { it.size == 4 } ?: return
    if (width != null && height != null) state.size = state.size.copy(width.dp, height.dp)
    if (x != null && y != null) state.position = WindowPosition(x.dp, y.dp)
    if (parts.getOrNull(4) == "maximised") state.placement = WindowPlacement.Maximized
}
