package chat.stoat.desktop.media

import chat.stoat.desktop.voice.Picture
import chat.stoat.platform.legalUrl
import coil3.ImageLoader
import coil3.Uri
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.request.Options
import coil3.size.pxOrElse
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Rect

internal fun Picture.toBitmap(): Bitmap = Bitmap().also {
    it.installPixels(ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.OPAQUE), pixels, width * 4)
    it.setImmutable()
}

/** The way it's meant to be seen: turned, and with its pixels stretched. */
internal fun Picture.upright(): Bitmap {
    val plain = toBitmap()
    if (rotation == 0 && stretch == 1f) return plain
    val realWidth = (width * stretch).roundToInt().coerceAtLeast(1)
    val (seenWidth, seenHeight) = if (rotation % 180 != 0) height to realWidth else realWidth to height
    val result = Bitmap().apply { allocN32Pixels(seenWidth, seenHeight, true) }
    Canvas(result).apply {
        translate(seenWidth / 2f, seenHeight / 2f)
        rotate(rotation.toFloat())
        drawImageRect(
            Image.makeFromBitmap(plain),
            Rect.makeWH(width.toFloat(), height.toFloat()),
            Rect.makeXYWH(-realWidth / 2f, -height / 2f, realWidth.toFloat(), height.toFloat()),
            FilterMipmap(FilterMode.LINEAR), null, true,
        )
    }
    return result.apply { setImmutable() }
}

/** Shows the first picture of a video wherever a picture is expected. Only loads the part of the file that has it. */
internal class VideoPreviews(private val url: String, private val options: Options) : Fetcher {
    override suspend fun fetch(): FetchResult = few.withPermit {
        val picture = runInterruptible(Dispatchers.IO) {
            firstPicture(
                HttpSource(legalUrl(url)),
                options.size.width.pxOrElse { LARGEST }.coerceIn(16, LARGEST),
                options.size.height.pxOrElse { LARGEST }.coerceIn(16, LARGEST),
            )
        }
        ImageFetchResult(picture.upright().asImage(), isSampled = true, dataSource = DataSource.NETWORK)
    }

    class Factory : Fetcher.Factory<Uri> {
        override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
            val ending = data.path?.substringAfterLast('.', "")?.lowercase()
            return if (data.scheme?.startsWith("http") == true && ending in endings) VideoPreviews(data.toString(), options) else null
        }
    }

    private companion object {
        const val LARGEST = 1280
        val endings = setOf("mp4", "m4v", "webm", "mov", "mkv", "avi", "3gp", "3g2", "ts", "mpg", "mpeg", "ogv", "flv", "wmv")
        val few = Semaphore(3)
    }
}
