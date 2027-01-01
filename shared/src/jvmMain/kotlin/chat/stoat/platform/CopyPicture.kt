package chat.stoat.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import chat.stoat.api.StoatHttp
import chat.stoat.shared.resources.Res
import chat.stoat.shared.resources.copy_image_done
import chat.stoat.shared.resources.copy_image_failed
import co.touchlab.kermit.Logger
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsBytes
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.awt.datatransfer.UnsupportedFlavorException
import java.awt.image.BufferedImage

/** Puts the picture at an address on the clipboard, and says whether that worked. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun rememberPictureCopier(): (String) -> Unit {
    val clipboard = LocalClipboard.current
    val toaster = LocalToaster.current
    val scope = rememberCoroutineScope()
    val done = stringResource(Res.string.copy_image_done)
    val failed = stringResource(Res.string.copy_image_failed)
    return { url ->
        scope.launch {
            try {
                val picture = withContext(Dispatchers.IO) {
                    val response = StoatHttp.get(legalUrl(url))
                    check(response.status.isSuccess()) { "HTTP ${response.status.value}" }
                    pictureForClipboard(response.bodyAsBytes())
                }
                clipboard.setClipEntry(ClipEntry(PictureTransferable(picture)))
                toaster.show(done)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.withTag("CopyPicture").e("Couldn't copy $url", e)
                toaster.show(failed)
            }
        }
    }
}

/** Without an unused alpha channel, as some programs show such pictures on black. */
internal fun pictureForClipboard(bytes: ByteArray): BufferedImage {
    val decoded = org.jetbrains.skia.Image.makeFromEncoded(bytes)
    val picture = decoded.toComposeImageBitmap().toAwtImage()
    if (!decoded.imageInfo.isOpaque) return picture
    return BufferedImage(picture.width, picture.height, BufferedImage.TYPE_INT_RGB).apply {
        createGraphics().run {
            drawImage(picture, 0, 0, null)
            dispose()
        }
    }
}

private class PictureTransferable(private val picture: BufferedImage) : Transferable {
    override fun getTransferDataFlavors() = arrayOf(DataFlavor.imageFlavor)
    override fun isDataFlavorSupported(flavor: DataFlavor) = flavor == DataFlavor.imageFlavor
    override fun getTransferData(flavor: DataFlavor): Any =
        if (isDataFlavorSupported(flavor)) picture else throw UnsupportedFlavorException(flavor)
}
