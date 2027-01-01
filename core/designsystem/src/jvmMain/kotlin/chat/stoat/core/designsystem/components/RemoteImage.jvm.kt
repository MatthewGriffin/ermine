package chat.stoat.core.designsystem.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.crossfade
import java.io.File
import java.net.URI

@Composable
internal actual fun PlatformRemoteImage(
    url: String,
    description: String?,
    modifier: Modifier,
    contentScale: ContentScale,
    allowAnimation: Boolean,
    blurred: Boolean,
    onError: (() -> Unit)?,
) {
    AsyncImage(
        model = ImageRequest.Builder(LocalPlatformContext.current)
            // As a file, since an address with a space or an accent in it isn't found
            .data(if (url.startsWith("file:")) File(URI(url)) else url)
            .crossfade(!blurred && allowAnimation)
            .decoderFactory(DesktopImageDecoder.Factory(animate = allowAnimation && !blurred))
            .memoryCacheKeyExtra("animated", (allowAnimation && !blurred).toString())
            .apply { if (blurred) size(SPOILER_DECODE_SIZE_PX) }
            .build(),
        contentDescription = description,
        contentScale = contentScale,
        // The default leaves jagged edges on pictures that are shown much smaller than they are
        filterQuality = FilterQuality.Medium,
        modifier = modifier,
        onError = onError?.let { { _ -> it() } },
    )
}

private const val SPOILER_DECODE_SIZE_PX = 128
