package cloud.baes.ultrabar.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class Glyph { PLAY, PAUSE, NEXT, PREV }

/** Tiny drawn media glyphs, so no icon font or icon library is needed. */
@Composable
fun MediaGlyph(g: Glyph, color: Color, size: Dp = 18.dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        fun tri(x0: Float, x1: Float, pointRight: Boolean) {
            val p = Path()
            if (pointRight) { p.moveTo(x0, 0f); p.lineTo(x1, h / 2); p.lineTo(x0, h) } else { p.moveTo(x1, 0f); p.lineTo(x0, h / 2); p.lineTo(x1, h) }
            p.close()
            drawPath(p, color)
        }
        when (g) {
            Glyph.PLAY -> tri(w * 0.18f, w * 0.92f, true)
            Glyph.PAUSE -> {
                drawRoundRect(color, Offset(w * 0.18f, 0f), Size(w * 0.22f, h), CornerRadius(2f))
                drawRoundRect(color, Offset(w * 0.60f, 0f), Size(w * 0.22f, h), CornerRadius(2f))
            }
            Glyph.NEXT -> { tri(0f, w * 0.45f, true); tri(w * 0.42f, w * 0.87f, true); drawRect(color, Offset(w * 0.86f, 0f), Size(w * 0.14f, h)) }
            Glyph.PREV -> { drawRect(color, Offset(0f, 0f), Size(w * 0.14f, h)); tri(w * 0.13f, w * 0.58f, false); tri(w * 0.55f, w, false) }
        }
    }
}

/** A drawn microphone: capsule, cradle and stand. */
@Composable
fun MicGlyph(color: Color, size: Dp = 18.dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        drawRoundRect(color, Offset(w * 0.34f, 0f), Size(w * 0.32f, h * 0.62f), CornerRadius(w * 0.16f))
        val stroke = androidx.compose.ui.graphics.drawscope.Stroke(width = w * 0.09f)
        drawArc(color, 0f, 180f, false, Offset(w * 0.18f, h * 0.22f), Size(w * 0.64f, h * 0.56f), style = stroke)
        drawRect(color, Offset(w * 0.455f, h * 0.78f), Size(w * 0.09f, h * 0.14f))
        drawRect(color, Offset(w * 0.28f, h * 0.9f), Size(w * 0.44f, h * 0.09f))
    }
}
