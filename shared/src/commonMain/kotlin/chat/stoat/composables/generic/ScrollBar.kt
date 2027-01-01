package chat.stoat.composables.generic

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import chat.stoat.internals.Platform

/** Where the handle is and how long, in pixels from the top. */
internal data class ScrollHandle(val top: Float, val length: Float, private val track: Float, private val hidden: Float) {
    /** How far to scroll down to bring the top of the handle to [target]. */
    fun distanceTo(target: Float): Float =
        if (track <= length) 0f else (target.coerceIn(0f, track - length) - top) / (track - length) * hidden

    companion object {
        /** None if everything fits. */
        fun of(offset: Int, content: Int, viewport: Int, track: Float, shortest: Float): ScrollHandle? {
            // Lists don't know these before they're first laid out
            if (offset == Int.MAX_VALUE || content == Int.MAX_VALUE || viewport <= 0 || content <= viewport) return null
            if (track <= shortest) return null
            val hidden = (content - viewport).toFloat()
            val length = (track * viewport / content).coerceIn(shortest, track)
            val place = (offset / hidden).coerceIn(0f, 1f)
            return ScrollHandle((track - length) * place, length, track, hidden)
        }
    }
}

/**
 * A scroll bar on top of the right edge, where there's a mouse. Put it before what makes this scroll.
 * [fromBottom] is for lists that start at the bottom, such as messages, where scrolling forward goes up.
 */
@Composable
fun Modifier.scrollBar(state: ScrollableState, fromBottom: Boolean = false): Modifier {
    val indicator = state.scrollIndicatorState
    if (!Platform.usesMouseAndKeyboard() || indicator == null) return this

    val colour = MaterialTheme.colorScheme.onSurface
    var isNear by remember { mutableStateOf(false) }
    var isHeld by remember { mutableStateOf(false) }

    fun handle(track: Float, shortest: Float) =
        ScrollHandle.of(indicator.scrollOffset, indicator.contentSize, indicator.viewportSize, track, shortest)

    return this
        .drawWithContent {
            drawContent()
            val handle = handle(size.height, SHORTEST.toPx()) ?: return@drawWithContent
            val isWide = isNear || isHeld
            val width = (if (isWide) 8.dp else 4.dp).toPx()
            drawRoundRect(
                color = colour.copy(alpha = if (isHeld) 0.6f else if (isNear) 0.45f else 0.25f),
                topLeft = Offset(size.width - width - 2.dp.toPx(), handle.top),
                size = Size(width, handle.length),
                cornerRadius = CornerRadius(width / 2),
            )
        }
        .pointerInput(state, fromBottom) {
            awaitPointerEventScope {
                // Where the handle was taken hold of
                var grip = 0f
                while (true) {
                    // Before the content gets it, so that a click on the bar isn't one on what's behind it
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull() ?: continue
                    if (change.type != PointerType.Mouse) continue
                    val handle = handle(size.height.toFloat(), SHORTEST.toPx())
                    isNear = handle != null && event.type != PointerEventType.Exit &&
                        change.position.x in size.width - REACH.toPx()..size.width.toFloat()
                    when {
                        handle == null || !change.pressed -> {
                            if (isHeld) change.consume()
                            isHeld = false
                        }

                        event.type == PointerEventType.Press && isNear && !change.isConsumed -> {
                            val y = change.position.y
                            val isOnHandle = y in handle.top..handle.top + handle.length
                            grip = if (isOnHandle) y - handle.top else handle.length / 2
                            isHeld = true
                        }
                    }
                    if (isHeld && handle != null) {
                        change.consume()
                        val down = handle.distanceTo(change.position.y - grip)
                        state.dispatchRawDelta(if (fromBottom) -down else down)
                    }
                }
            }
        }
}

/** [verticalScroll] with a scroll bar. */
@Composable
fun Modifier.verticalScrollWithBar(state: ScrollState = rememberScrollState()): Modifier =
    scrollBar(state).verticalScroll(state)

/** [LazyColumn] with a scroll bar. */
@Composable
fun ScrollingColumn(
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    reverseLayout: Boolean = false,
    verticalArrangement: Arrangement.Vertical = if (reverseLayout) Arrangement.Bottom else Arrangement.Top,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    flingBehavior: FlingBehavior = ScrollableDefaults.flingBehavior(),
    userScrollEnabled: Boolean = true,
    content: LazyListScope.() -> Unit,
) = LazyColumn(
    modifier = modifier.scrollBar(state, fromBottom = reverseLayout),
    state = state,
    contentPadding = contentPadding,
    reverseLayout = reverseLayout,
    verticalArrangement = verticalArrangement,
    horizontalAlignment = horizontalAlignment,
    flingBehavior = flingBehavior,
    userScrollEnabled = userScrollEnabled,
    content = content,
)

/** [LazyVerticalGrid] with a scroll bar. */
@Composable
fun ScrollingGrid(
    columns: GridCells,
    modifier: Modifier = Modifier,
    state: LazyGridState = rememberLazyGridState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    horizontalArrangement: Arrangement.Horizontal = Arrangement.Start,
    content: LazyGridScope.() -> Unit,
) = LazyVerticalGrid(
    columns = columns,
    modifier = modifier.scrollBar(state),
    state = state,
    contentPadding = contentPadding,
    verticalArrangement = verticalArrangement,
    horizontalArrangement = horizontalArrangement,
    content = content,
)

private val SHORTEST = 32.dp

/** The outer 8 of these resize the window. */
private val REACH = 18.dp
