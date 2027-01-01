package chat.stoat.desktop

import androidx.compose.ui.graphics.Color
import chat.stoat.core.designsystem.theme.SystemAccent
import chat.stoat.desktop.voice.Portal
import co.touchlab.kermit.Logger
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Finds out which colour the desktop uses, for the theme that follows it. */
internal fun readSystemAccent() {
    thread(name = "system colour", isDaemon = true) {
        runCatching {
            if (System.getProperty("os.name").startsWith("Windows")) windowsAccent()
            else Portal().use { it.accentColour() }?.let { (red, green, blue) -> Color(red, green, blue) }
        }
            .onFailure { Logger.withTag("SystemColour").i { "Not known: ${it.message}" } }
            .getOrNull()
            ?.let { SystemAccent.colour = it }
    }
}

private fun windowsAccent(): Color? {
    val query = ProcessBuilder("reg", "query", "HKCU\\Software\\Microsoft\\Windows\\DWM", "/v", "AccentColor")
        .redirectErrorStream(true).start()
    val answer = query.inputStream.bufferedReader().readText()
    query.waitFor(5, TimeUnit.SECONDS)
    return windowsColour(answer)
}

/** Windows keeps it as a number with blue, green and red, in that order. */
internal fun windowsColour(answer: String): Color? {
    val number = Regex("0x([0-9a-fA-F]{1,8})\\b").find(answer)?.groupValues?.get(1)?.toLong(16) ?: return null
    return Color(red = (number and 0xff).toInt(), green = (number shr 8 and 0xff).toInt(), blue = (number shr 16 and 0xff).toInt())
}
