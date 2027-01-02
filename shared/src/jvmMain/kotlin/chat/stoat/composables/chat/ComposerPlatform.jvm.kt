package chat.stoat.composables.chat

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import chat.stoat.media.VoiceRecorder
import io.github.vinceglb.filekit.FileKit
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.cacheDir
import java.awt.Image
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import org.koin.compose.koinInject

@Composable
actual fun rememberVoiceRecorder(): VoiceRecorder = koinInject()

@Composable
actual fun rememberMicrophonePermission(onDenied: () -> Unit): MicrophonePermission = AlwaysAllowed

/** Programs needn't ask. If the system forbids it anyway, recording fails or is silent, and the user is told. */
private object AlwaysAllowed : MicrophonePermission {
    override fun isGranted() = true
    override fun request() = Unit
}

/** Attaches files and images pasted with Ctrl+V/Cmd+V. */
actual fun Modifier.receiveCommittedFiles(onFile: (PlatformFile) -> Unit): Modifier =
    onPreviewKeyEvent { event ->
        val shortcut = if (isMacOS) event.isMetaPressed else event.isCtrlPressed
        if (event.type != KeyEventType.KeyDown || event.key != Key.V || !shortcut || event.isAltPressed) {
            return@onPreviewKeyEvent false
        }
        val files = pastedFiles()
        files.forEach { onFile(PlatformFile(it)) }
        files.isNotEmpty()
    }

private val isMacOS = System.getProperty("os.name").orEmpty().lowercase().contains("mac")

private fun clipboardContents(): Transferable? =
    runCatching { Toolkit.getDefaultToolkit().systemClipboard.getContents(null) }.getOrNull()

/** Whether [pastedFiles] may have something, without reading it. */
internal fun canPasteFiles(): Boolean =
    clipboardContents()?.let { it.hasFiles() || it.isDataFlavorSupported(DataFlavor.imageFlavor) } == true

/** The copied files, or the copied picture as one. */
internal fun pastedFiles(): List<File> {
    val contents = clipboardContents() ?: return emptyList()

    if (contents.hasFiles()) return contents.readableFiles()

    if (contents.isDataFlavorSupported(DataFlavor.imageFlavor)) {
        val image = runCatching { contents.getTransferData(DataFlavor.imageFlavor) as? Image }
            .getOrNull() ?: return emptyList()
        return listOfNotNull(writePastedImage(image))
    }

    return emptyList()
}

private fun writePastedImage(image: Image): File? {
    val width = image.getWidth(null)
    val height = image.getHeight(null)
    if (width <= 0 || height <= 0) return null

    val buffered = image as? BufferedImage
        ?: BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB).also {
            it.createGraphics().apply {
                drawImage(image, 0, 0, null)
                dispose()
            }
        }

    // Outside the cache root, which the composer copies attachments into
    val directory = File(FileKit.cacheDir.file, "pasted").apply { mkdirs() }
    val file = File(directory, "pasted-${System.currentTimeMillis()}.png")
    return runCatching { ImageIO.write(buffered, "png", file) }.getOrNull()?.takeIf { it }
        ?.let { file }
}
