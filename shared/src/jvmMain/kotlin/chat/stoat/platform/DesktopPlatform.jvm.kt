package chat.stoat.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.UriHandler
import java.awt.Desktop
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.datatransfer.Transferable
import java.net.URI

/** The latest toast, shown by the desktop window until it times out. */
object DesktopToasts {
    var current: Pair<String, ToastDuration>? by mutableStateOf(null)
        internal set

    fun show(message: String, duration: ToastDuration) {
        current = message to duration
    }

    fun dismiss() {
        current = null
    }
}

@Composable
internal actual fun rememberPlatformToaster(): Toaster =
    remember { Toaster { message, duration -> DesktopToasts.show(message, duration) } }

@Composable
internal actual fun rememberPlatformUriHandler(): UriHandler = remember { DesktopUriHandler }

/** People write links with spaces and the like in them, which browsers accept but Java doesn't. What's encoded already stays. */
fun legalUrl(url: String): String = buildString {
    var index = 0
    while (index < url.length) {
        val code = url.codePointAt(index)
        val text = url.substring(index, index + Character.charCount(code))
        val isEncoding = code == '%'.code && Regex("[0-9A-Fa-f]{2}").matchesAt(url, index + 1)
        if (code in 0x21..0x7e && (code != '%'.code || isEncoding) && text !in "\"<>\\^`{|}") append(text)
        else text.encodeToByteArray().forEach { append("%%%02X".format(it)) }
        index += text.length
    }
}

private object DesktopUriHandler : UriHandler {
    override fun openUri(uri: String) {
        val desktop = if (Desktop.isDesktopSupported()) {
            Desktop.getDesktop().takeIf { it.isSupported(Desktop.Action.BROWSE) }
        } else {
            null
        }
        if (desktop != null) {
            desktop.browse(URI(legalUrl(uri)))
        } else {
            ProcessBuilder("xdg-open", legalUrl(uri)).start()
        }
    }
}

@Composable
internal actual fun rememberAppRestarter(): () -> Unit = remember { {} }

@OptIn(ExperimentalComposeUiApi::class)
actual fun plainTextClipEntry(label: String, text: String): ClipEntry =
    ClipEntry(StringSelection(text))

@OptIn(ExperimentalComposeUiApi::class)
@Composable
actual fun rememberClipboardTextReader(): suspend () -> String? {
    val clipboard = LocalClipboard.current
    return remember(clipboard) {
        {
            val transferable = clipboard.getClipEntry()?.nativeClipEntry as? Transferable
            transferable
                ?.takeIf { it.isDataFlavorSupported(DataFlavor.stringFlavor) }
                ?.getTransferData(DataFlavor.stringFlavor) as? String
        }
    }
}

@Composable
actual fun rememberNotificationPermissionRequest(onResult: (granted: Boolean) -> Unit): () -> Unit =
    remember(onResult) { { onResult(false) } }

@Composable
actual fun isTouchExplorationEnabled(): Boolean = false

@Composable
actual fun rememberNotificationSettingsOpener(): () -> Unit = remember { {} }

@Composable
actual fun rememberEmailAppOpener(): () -> Unit = remember { { DesktopUriHandler.openUri("mailto:") } }

@Composable
actual fun rememberStatusBarResetter(): () -> Unit = remember { {} }

actual fun platformDebugInfo(): List<Pair<String, String>> = listOf(
    "OS" to "${System.getProperty("os.name")} ${System.getProperty("os.version")}",
    "Java" to "${System.getProperty("java.vendor")} ${System.getProperty("java.version")}",
)
