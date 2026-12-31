package chat.stoat.desktop

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.PathParser

/** The same burrow as the phone app's icon. */
val appIcon = object : Painter() {
    private val burrow by lazy {
        PathParser().parsePathString(
            "M30,54 A24,24 0 0 1 78,54 V68 A8,8 0 0 1 70,76 H46 L34,86 V76 A4,4 0 0 1 30,72 Z M46,76 V61 A8,8 0 0 1 62,61 V76 Z"
        ).toPath().apply { fillType = PathFillType.EvenOdd }
    }

    override val intrinsicSize = Size(256f, 256f)

    override fun DrawScope.onDraw() {
        drawRoundRect(Color(0xFF1C2127), cornerRadius = CornerRadius(size.width * 0.22f))
        // The phone icon keeps a wide margin for its mask, which isn't needed here
        withTransform({
            scale(size.width / 76f, size.height / 76f, pivot = Offset.Zero)
            translate(-16f, -20f)
        }) { drawPath(burrow, Color(0xFFA6BDD8)) }
    }
}
