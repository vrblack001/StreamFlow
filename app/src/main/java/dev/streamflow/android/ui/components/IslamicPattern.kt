package dev.streamflow.android.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import dev.streamflow.android.ui.theme.IslamicGold

/**
 * Lightweight vector geometric border (Rub el Hizb inspired octagon lattice)
 * kept at <= 0.06 alpha for headers only so video playback remains distraction-free.
 */
@Composable
fun IslamicGeometricHeaderAccent(
    modifier: Modifier = Modifier,
    color: Color = IslamicGold.copy(alpha = 0.06f)
) {
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(28.dp)
    ) {
        val step = 48f
        val cols = (size.width / step).toInt() + 1
        val cy = size.height / 2f
        val r = 10f
        for (i in 0..cols) {
            val cx = i * step + step / 2f
            drawCircle(
                color = color,
                radius = r,
                center = Offset(cx, cy),
                style = Stroke(width = 1.2f)
            )
            drawLine(
                color = color,
                start = Offset(cx - r * 1.4f, cy),
                end = Offset(cx + r * 1.4f, cy),
                strokeWidth = 1f
            )
        }
    }
}
