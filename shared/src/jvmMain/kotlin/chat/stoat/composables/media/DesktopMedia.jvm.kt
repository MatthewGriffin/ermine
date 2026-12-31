package chat.stoat.composables.media

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import chat.stoat.api.routes.microservices.gifbox.GifboxLinks
import chat.stoat.core.designsystem.components.RemoteImage

/** No playback on desktop yet: the duration stays unknown and play opens the file in the browser. */
@Composable
actual fun rememberAudioPlayback(url: String): AudioPlayback {
    val uriHandler = LocalUriHandler.current
    return remember(url, uriHandler) {
        object : AudioPlayback {
            override val currentTimeMillis = 0L
            override val durationMillis = -1L
            override val isPlaying = false
            override val isBuffering = false
            override fun seekTo(positionMillis: Long) = Unit
            override fun togglePlayback() = uriHandler.openUri(url)
        }
    }
}

@Composable
actual fun rememberAudioFileActions(
    url: String,
    filename: String,
    contentType: String,
): AudioFileActions {
    val uriHandler = LocalUriHandler.current
    return remember(url, uriHandler) {
        object : AudioFileActions {
            override fun save() = uriHandler.openUri(url)
            override fun shareUrl() = uriHandler.openUri(url)
        }
    }
}

/** Videos can't be played on desktop yet, but Gifbox has the same ones as moving pictures. */
@Composable
actual fun LoopingVideo(
    url: String,
    posterUrl: String?,
    modifier: Modifier,
    contentScale: ContentScale,
) {
    val pictures = remember(url) { GifboxLinks.animatedPictures(url) }
    var tried by remember(url) { mutableIntStateOf(0) }
    Box(modifier, propagateMinConstraints = true) {
        // Seen until the moving one has loaded
        (posterUrl ?: GifboxLinks.posterUrl(url))?.let {
            RemoteImage(url = it, description = null, contentScale = contentScale)
        }
        pictures.getOrNull(tried)?.let {
            RemoteImage(url = it, description = null, contentScale = contentScale, onError = { tried++ })
        }
    }
}
