package chat.stoat.composables.media

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import chat.stoat.api.routes.microservices.gifbox.GifboxLinks
import chat.stoat.core.designsystem.components.RemoteImage
import org.koin.compose.koinInject

interface ClosableAudioPlayback : AudioPlayback, AutoCloseable

/** Plays audio files. [open] calls `onUnplayable` when someone wants to hear one that can't be played. */
interface AudioPlaybacks {
    fun open(url: String, onUnplayable: () -> Unit): ClosableAudioPlayback
}

@Composable
actual fun rememberAudioPlayback(url: String): AudioPlayback {
    val playbacks = koinInject<AudioPlaybacks>()
    val uriHandler = LocalUriHandler.current
    val playback = remember(url, playbacks) { playbacks.open(url, onUnplayable = { uriHandler.openUri(url) }) }
    DisposableEffect(playback) { onDispose(playback::close) }
    return playback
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

/** Plays videos without sound, over and over. Shows nothing of its own before the first picture. */
interface LoopingVideos {
    @Composable
    fun Show(url: String, modifier: Modifier, contentScale: ContentScale)
}

/** Gifbox has the same ones as moving pictures, which are lighter to show. */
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
        } ?: koinInject<LoopingVideos>().Show(url, Modifier, contentScale)
    }
}
