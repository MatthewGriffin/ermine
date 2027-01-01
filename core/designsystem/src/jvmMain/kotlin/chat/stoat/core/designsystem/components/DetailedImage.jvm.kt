package chat.stoat.core.designsystem.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.size.Precision
import kotlin.math.sqrt

/** About 100 MB once decoded. Photos from most phones and cameras stay below it. */
private const val MAX_PIXELS = 24_000_000.0

/**
 * A picture with all its detail, for zooming in, where [RemoteImage] has just enough for its size
 * on the screen. [width] and [height] are the picture's own, if known.
 */
@Composable
fun DetailedImage(url: String, width: Long?, height: Long?, modifier: Modifier = Modifier) {
    val w = width?.takeIf { it > 0 }?.toDouble() ?: sqrt(MAX_PIXELS)
    val h = height?.takeIf { it > 0 }?.toDouble() ?: sqrt(MAX_PIXELS)
    val scale = sqrt(MAX_PIXELS / (w * h)).coerceAtMost(1.0)
    AsyncImage(
        model = ImageRequest.Builder(LocalPlatformContext.current)
            .data(url)
            .size((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1))
            .precision(Precision.EXACT)
            .decoderFactory(DesktopImageDecoder.Factory(animate = true))
            // It would push out every other picture
            .memoryCachePolicy(CachePolicy.DISABLED)
            .build(),
        contentDescription = null,
        contentScale = ContentScale.Fit,
        filterQuality = FilterQuality.Medium,
        modifier = modifier,
    )
}
