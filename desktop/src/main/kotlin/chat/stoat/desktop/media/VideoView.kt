package chat.stoat.desktop.media

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.rememberWindowState
import chat.stoat.composables.media.LoopingVideos
import chat.stoat.composables.media.formatPlaybackTime
import chat.stoat.core.designsystem.components.ControlledSlider
import chat.stoat.core.designsystem.icons.StoatIcons
import chat.stoat.core.designsystem.icons.painter
import chat.stoat.desktop.voice.Picture
import chat.stoat.shared.resources.Res
import chat.stoat.shared.resources.media_viewer_close
import chat.stoat.shared.resources.media_viewer_fullscreen
import chat.stoat.shared.resources.media_viewer_open_in_browser
import chat.stoat.shared.resources.media_viewer_pause
import chat.stoat.shared.resources.media_viewer_play
import chat.stoat.shared.resources.media_viewer_playback_error
import chat.stoat.shared.resources.media_viewer_volume
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

/** One picture of a video, call or camera, turned the right way up. */
@Composable
internal fun PictureView(picture: Picture?, modifier: Modifier = Modifier, contentScale: ContentScale = ContentScale.Fit) {
    val bitmap = remember(picture) { picture?.toBitmap()?.asComposeImageBitmap() }
    Canvas(modifier) {
        if (picture == null || bitmap == null) return@Canvas
        val isOnItsSide = picture.rotation % 180 != 0
        val width = picture.width * picture.stretch
        val height = picture.height.toFloat()
        val (seenWidth, seenHeight) = if (isOnItsSide) height to width else width to height
        val factor = contentScale.computeScaleFactor(androidx.compose.ui.geometry.Size(seenWidth, seenHeight), size).scaleX
        val drawn = IntSize((width * factor).roundToInt(), (height * factor).roundToInt())
        rotate(picture.rotation.toFloat()) {
            drawImage(
                bitmap,
                dstOffset = IntOffset(((size.width - drawn.width) / 2).roundToInt(), ((size.height - drawn.height) / 2).roundToInt()),
                dstSize = drawn,
                filterQuality = FilterQuality.Medium,
            )
        }
    }
}

/** A moving picture without controls. Shows nothing of its own before it has loaded. */
object DesktopLoopingVideos : LoopingVideos {
    @Composable
    override fun Show(url: String, modifier: Modifier, contentScale: ContentScale) {
        val player = remember(url) { VideoPlayer(url, { null }, isLoop = true) }
        DisposableEffect(player) {
        player.start()
        onDispose(player::close)
    }
        val picture by player.picture.collectAsState()
        PictureView(
            picture,
            // A little larger, for when its edges are cut off to fill the space
            modifier.clipToBounds().onSizeChanged { player.shownWidth = it.width * 2; player.shownHeight = it.height * 2 },
            contentScale,
        )
    }
}

/** Space plays and pauses, the arrows jump and change the volume, F or a double click fills the screen. */
@Composable
fun VideoScreen(url: String, name: String?, speaker: () -> String?, onOpenInBrowser: () -> Unit, onClose: () -> Unit) {
    val player = remember(url) { VideoPlayer(url, speaker) }
    DisposableEffect(player) {
        player.start()
        onDispose(player::close)
    }
    var isFullscreen by remember { mutableStateOf(false) }

    if (isFullscreen) {
        Window(
            onCloseRequest = { isFullscreen = false },
            state = rememberWindowState(placement = WindowPlacement.Fullscreen),
            title = name.orEmpty(),
            undecorated = true,
        ) {
            VideoWithControls(player, name, onFullscreen = { isFullscreen = false }, onOpenInBrowser = null, onClose = { isFullscreen = false })
        }
    } else {
        VideoWithControls(player, name, onFullscreen = { isFullscreen = true }, onOpenInBrowser, onClose)
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun VideoWithControls(
    player: VideoPlayer,
    name: String?,
    onFullscreen: () -> Unit,
    onOpenInBrowser: (() -> Unit)?,
    onClose: () -> Unit,
) {
    val picture by player.picture.collectAsState()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    // The controls get out of the way while nothing moves
    var moves by remember { mutableIntStateOf(0) }
    var showsControls by remember { mutableStateOf(true) }
    LaunchedEffect(moves, player.isPlaying) {
        showsControls = true
        if (player.isPlaying) {
            delay(CONTROLS_MILLIS)
            showsControls = false
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onPointerEvent(PointerEventType.Move) { moves++ }
            .onPreviewKeyEvent { event ->
                val act: () -> Unit = when (event.key) {
                    Key.Spacebar, Key.K -> player::togglePlayback
                    Key.DirectionLeft -> ({ player.seekTo(player.currentTimeMillis - JUMP_MILLIS) })
                    Key.DirectionRight -> ({ player.seekTo((player.currentTimeMillis + JUMP_MILLIS).coerceAtMost(player.durationMillis.coerceAtLeast(0))) })
                    Key.DirectionUp -> ({ player.volume = (player.volume + 0.1f).coerceAtMost(1f) })
                    Key.DirectionDown -> ({ player.volume = (player.volume - 0.1f).coerceAtLeast(0f) })
                    Key.M -> ({ player.volume = if (player.volume > 0f) 0f else 1f })
                    Key.F -> onFullscreen
                    Key.Escape -> onClose
                    else -> return@onPreviewKeyEvent false
                }
                if (event.type == KeyEventType.KeyDown) {
                    moves++
                    act()
                }
                true
            }
            .focusRequester(focus)
            .focusable()
            .combinedClickable(
                interactionSource = null,
                indication = null,
                onDoubleClick = onFullscreen,
                onClick = player::togglePlayback,
            ),
    ) {
        PictureView(
            picture,
            Modifier.fillMaxSize().onSizeChanged { player.shownWidth = it.width; player.shownHeight = it.height },
        )
        if (player.hasFailed) {
            Text(stringResource(Res.string.media_viewer_playback_error), color = Color.White, modifier = Modifier.align(Alignment.Center))
        } else if (player.isBuffering) {
            CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
        }
        if (showsControls || player.hasFailed) {
            TitleRow(name, onOpenInBrowser, onClose)
            if (!player.hasFailed) Controls(player, onFullscreen)
        }
    }
}

@Composable
private fun BoxScope.TitleRow(name: String?, onOpenInBrowser: (() -> Unit)?, onClose: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .align(Alignment.TopCenter)
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.7f), Color.Transparent)))
            .padding(start = 16.dp, top = 8.dp, end = 8.dp),
    ) {
        Text(name.orEmpty(), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        onOpenInBrowser?.let { TextButton(onClick = it) { Text(stringResource(Res.string.media_viewer_open_in_browser)) } }
        IconButton(onClick = onClose) {
            Icon(StoatIcons.CancelEditing.painter(), stringResource(Res.string.media_viewer_close), tint = Color.White)
        }
    }
}

@Composable
private fun BoxScope.Controls(player: VideoPlayer, onFullscreen: () -> Unit) {
    // While it's dragged, the video may not pull it back
    var dragged by remember { mutableFloatStateOf(-1f) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f))))
            // A click beside a button isn't meant for the video
            .combinedClickable(interactionSource = null, indication = null, onClick = {})
            .padding(horizontal = 8.dp, vertical = 8.dp),
    ) {
        IconButton(onClick = player::togglePlayback) {
            Icon(
                (if (player.isPlaying) StoatIcons.Pause else StoatIcons.Play).painter(),
                stringResource(if (player.isPlaying) Res.string.media_viewer_pause else Res.string.media_viewer_play),
                tint = Color.White,
            )
        }
        val length = player.durationMillis.coerceAtLeast(0)
        val position = if (dragged >= 0) dragged.toLong() else player.currentTimeMillis
        Text(
            formatPlaybackTime(position) + if (length > 0) " / " + formatPlaybackTime(length) else "",
            color = Color.White,
            modifier = Modifier.padding(horizontal = 8.dp),
        )
        ControlledSlider(
            value = position.toFloat().coerceIn(0f, length.toFloat().coerceAtLeast(1f)),
            onValueChange = { dragged = it },
            onValueChangeFinished = {
                if (dragged >= 0) player.seekTo(dragged.toLong())
                dragged = -1f
            },
            valueRange = 0f..length.toFloat().coerceAtLeast(1f),
            enabled = length > 0,
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
        )
        if (player.hasSound) {
            IconButton(onClick = { player.volume = if (player.volume > 0f) 0f else 1f }) {
                Icon(
                    (if (player.volume > 0f) StoatIcons.AudioOutput else StoatIcons.AudioMuted).painter(),
                    stringResource(Res.string.media_viewer_volume),
                    tint = Color.White,
                )
            }
            ControlledSlider(
                value = player.volume,
                onValueChange = { player.volume = it },
                onValueChangeFinished = {},
                valueRange = 0f..1f,
                enabled = true,
                modifier = Modifier.width(96.dp),
            )
        }
        IconButton(onClick = onFullscreen) {
            Icon(StoatIcons.EnterFullscreen.painter(), stringResource(Res.string.media_viewer_fullscreen), tint = Color.White)
        }
    }
}

private const val JUMP_MILLIS = 5_000L
private const val CONTROLS_MILLIS = 2_500L
