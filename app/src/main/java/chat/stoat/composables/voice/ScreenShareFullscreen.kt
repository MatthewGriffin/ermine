package chat.stoat.composables.voice

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.os.Build
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.LifecycleStartEffect
import chat.stoat.composables.media.rememberMediaViewerInsetsController
import chat.stoat.composables.media.rememberMediaViewerWindow
import chat.stoat.core.designsystem.icons.StoatIcons
import chat.stoat.core.designsystem.icons.painter
import chat.stoat.shared.resources.Res
import chat.stoat.shared.resources.media_viewer_exit_fullscreen
import chat.stoat.shared.resources.voice_screen_sharing
import chat.stoat.voice.VoiceCallManager
import io.livekit.android.compose.types.TrackReference
import io.livekit.android.compose.ui.RendererType
import io.livekit.android.compose.ui.ScaleType
import io.livekit.android.compose.ui.VideoTrackView
import io.livekit.android.room.Room
import io.livekit.android.room.track.VideoTrack
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import livekit.org.webrtc.VideoSink
import me.saket.telephoto.zoomable.ZoomSpec
import me.saket.telephoto.zoomable.ZoomableContentLocation
import me.saket.telephoto.zoomable.rememberZoomableState
import me.saket.telephoto.zoomable.zoomable
import org.jetbrains.compose.resources.stringResource

/**
 * Someone else's screen share, filling the display. Turns the phone sideways for wide shares, and
 * keeps the display on while watching.
 */
@Composable
internal fun ScreenShareFullscreen(
    trackRef: TrackReference,
    room: Room,
    name: String,
    onLongClick: () -> Unit,
    onClose: () -> Unit,
) {
    val videoSize = rememberVideoSize(trackRef)
    LandscapeWhile(videoSize.width > videoSize.height)

    LifecycleStartEffect(Unit) {
        VoiceCallManager.setWatchingFullscreen(true)
        onStopOrDispose { VoiceCallManager.setWatchingFullscreen(false) }
    }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        )
    ) {
        ImmersiveWindow()

        var controlsVisible by remember { mutableStateOf(true) }
        LaunchedEffect(controlsVisible) {
            if (controlsVisible) {
                delay(3.seconds)
                controlsVisible = false
            }
        }

        val zoomState = rememberZoomableState(zoomSpec = ZoomSpec(maxZoomFactor = 6f))
        LaunchedEffect(zoomState, videoSize) {
            if (videoSize != IntSize.Zero) {
                zoomState.setContentLocation(
                    ZoomableContentLocation.scaledInsideAndCenterAligned(
                        // Only the shape matters, but small shares must still count as filling the display
                        Size(videoSize.width * 100f, videoSize.height * 100f)
                    )
                )
            }
        }

        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            VideoTrackView(
                trackReference = trackRef,
                room = room,
                scaleType = ScaleType.FitInside,
                rendererType = RendererType.Texture,
                modifier = Modifier
                    .fillMaxSize()
                    .zoomable(
                        state = zoomState,
                        onClick = { controlsVisible = !controlsVisible },
                        onLongClick = { onLongClick() },
                    )
            )

            AnimatedVisibility(
                visible = controlsVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.7f), Color.Transparent)
                            )
                        )
                        .safeDrawingPadding()
                        .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 24.dp)
                ) {
                    Icon(
                        painter = StoatIcons.ScreenSharing.painter(),
                        contentDescription = stringResource(Res.string.voice_screen_sharing),
                        tint = Color.White
                    )
                    Text(
                        text = name,
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onClose) {
                        Icon(
                            painter = StoatIcons.ExitFullscreen.painter(),
                            contentDescription = stringResource(Res.string.media_viewer_exit_fullscreen),
                            tint = Color.White
                        )
                    }
                }
            }
        }
    }
}

/** The size of the frames being received, which changes when someone sharing a phone turns it. */
@Composable
private fun rememberVideoSize(trackRef: TrackReference): IntSize {
    val publication = trackRef.publication
    val track = publication?.track as? VideoTrack
    val size by produceState(
        initialValue = publication?.dimensions?.let { IntSize(it.width, it.height) }
            ?: IntSize.Zero,
        track
    ) {
        if (track == null) return@produceState
        val sink = VideoSink { frame ->
            value = IntSize(frame.rotatedWidth, frame.rotatedHeight)
        }
        track.addRenderer(sink)
        awaitDispose { track.removeRenderer(sink) }
    }
    return size
}

@Composable
private fun LandscapeWhile(wide: Boolean) {
    val activity = LocalContext.current.findActivity() ?: return
    DisposableEffect(activity, wide) {
        val previous = activity.requestedOrientation
        if (wide) {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
        onDispose { activity.requestedOrientation = previous }
    }
}

/** Hides the system bars, draws around the camera cutout, and keeps the display on. */
@Composable
private fun ImmersiveWindow() {
    val view = LocalView.current
    val window = rememberMediaViewerWindow()
    val insetsController = rememberMediaViewerInsetsController()

    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    LaunchedEffect(window, insetsController) {
        if (window != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        insetsController?.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        insetsController?.hide(WindowInsetsCompat.Type.systemBars())
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
