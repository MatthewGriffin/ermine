package chat.stoat.core.designsystem.components

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import coil3.Canvas
import coil3.Image
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DecodeResult
import coil3.decode.DecodeUtils
import coil3.decode.Decoder
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import coil3.size.pxOrElse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Codec
import org.jetbrains.skia.Data
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import kotlin.math.roundToInt
import org.jetbrains.skia.Image as SkiaImage
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Rect

/**
 * Plays GIFs and moving WebPs, and shrinks pictures smoothly. Outside of Android, Coil only shows the
 * first frame, and leaves jagged edges.
 */
internal class DesktopImageDecoder(
    private val result: SourceFetchResult,
    private val options: Options,
    private val animate: Boolean,
) : Decoder {
    override suspend fun decode(): DecodeResult {
        val bytes = result.source.source().use { it.readByteArray() }
        if (animate) {
            val codec = Codec.makeFromData(Data.makeFromBytes(bytes))
            if (codec.frameCount > 1) return DecodeResult(AnimatedImage(codec, bytes.size), isSampled = false)
        }

        val picture = SkiaImage.makeFromEncoded(bytes)
        val multiplier = DecodeUtils.computeSizeMultiplier(
            srcWidth = picture.width,
            srcHeight = picture.height,
            dstWidth = options.size.width.pxOrElse { picture.width },
            dstHeight = options.size.height.pxOrElse { picture.height },
            scale = options.scale,
        ).coerceAtMost(1.0)
        val width = (picture.width * multiplier).roundToInt().coerceAtLeast(1)
        val height = (picture.height * multiplier).roundToInt().coerceAtLeast(1)
        val bitmap = Bitmap().apply { allocN32Pixels(width, height) }
        // Drawing it would keep the whole original in memory, which is hundreds of megabytes for a large one
        val isScaled = bitmap.peekPixels()?.use { picture.scalePixels(it, SMOOTH, cache = false) } == true
        check(isScaled) { "The picture can't be decoded" }
        bitmap.setImmutable()
        picture.close()
        return DecodeResult(bitmap.asImage(), isSampled = multiplier < 1.0)
    }

    class Factory(private val animate: Boolean) : Decoder.Factory {
        override fun create(result: SourceFetchResult, options: Options, imageLoader: ImageLoader): Decoder =
            DesktopImageDecoder(result, options, animate)
    }
}

private val SMOOTH = FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR)

private class AnimatedImage(private val codec: Codec, private val fileSize: Int) : Image {
    override val width = codec.width
    override val height = codec.height
    override val shareable = true
    override val size get() = fileSize + 4L * width * height

    private val durations = codec.framesInfo.map { if (it.duration < 20) 100 else it.duration }
    private val bitmap = Bitmap().apply { allocPixels(codec.imageInfo) }
    private var index = 0
    private var picture = render(0)
    private var advancing = false

    /** Reading this while drawing is what draws the picture again once it changes. */
    private var shown by mutableIntStateOf(0)

    private fun render(frame: Int): SkiaImage {
        codec.readPixels(bitmap, frame)
        return SkiaImage.makeFromBitmap(bitmap)
    }

    // Only a picture that is being drawn asks for its next frame, so hidden ones stop by themselves.
    override fun draw(canvas: Canvas) {
        shown
        val area = Rect.makeWH(width.toFloat(), height.toFloat())
        canvas.drawImageRect(picture, area, area, SMOOTH, null, true)
        if (advancing) return
        advancing = true
        frames.launch {
            delay(durations[index].toLong())
            val next = (index + 1) % durations.size
            val rendered = withContext(Dispatchers.Default) { render(next) }
            index = next
            picture = rendered
            advancing = false
            shown++
        }
    }

    private companion object {
        val frames = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    }
}
