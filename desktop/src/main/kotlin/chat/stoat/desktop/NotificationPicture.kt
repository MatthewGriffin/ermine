package chat.stoat.desktop

import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.toBitmap
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.withTimeoutOrNull
import org.freedesktop.dbus.Struct
import org.freedesktop.dbus.annotations.Position
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Paint
import org.jetbrains.skia.RRect
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Surface

/** A picture the way Linux desktops take it beside a notification, as red, green, blue and alpha. */
@Suppress("unused")
internal class NotificationPicture(
    @field:Position(0) val width: Int,
    @field:Position(1) val height: Int,
    @field:Position(2) val bytesInRow: Int,
    @field:Position(3) val hasAlpha: Boolean,
    @field:Position(4) val bitsPerSample: Int,
    @field:Position(5) val channels: Int,
    @field:Position(6) val pixels: ByteArray,
) : Struct()

private const val PICTURE_SIZE = 128

/** Someone's picture from [url], or null if it can't be had soon, as the notification waits for it. */
internal suspend fun notificationPicture(url: String): NotificationPicture? = withTimeoutOrNull(2.seconds) {
    val context = PlatformContext.INSTANCE
    val request = ImageRequest.Builder(context).data(url).size(PICTURE_SIZE).build()
    (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap()?.let(::roundPicture)
}

/** Cuts a circle out of the middle of [bitmap]. */
internal fun roundPicture(bitmap: Bitmap): NotificationPicture {
    val size = PICTURE_SIZE
    val side = minOf(bitmap.width, bitmap.height).toFloat()
    val info = ImageInfo(size, size, ColorType.RGBA_8888, ColorAlphaType.UNPREMUL)
    val pixels = Surface.makeRasterN32Premul(size, size).use { surface ->
        val whole = Rect.makeWH(size.toFloat(), size.toFloat())
        surface.canvas.clipRRect(RRect.makeOvalLTRB(0f, 0f, size.toFloat(), size.toFloat()), true)
        Image.makeFromBitmap(bitmap).use { image ->
            val middle = Rect.makeXYWH((bitmap.width - side) / 2, (bitmap.height - side) / 2, side, side)
            surface.canvas.drawImageRect(image, middle, whole, SamplingMode.MITCHELL, Paint(), true)
        }
        Bitmap().use { result ->
            result.allocPixels(info)
            surface.readPixels(result, 0, 0)
            checkNotNull(result.readPixels(info, info.minRowBytes, 0, 0))
        }
    }
    return NotificationPicture(size, size, info.minRowBytes, true, 8, 4, pixels)
}
