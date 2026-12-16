package com.fityatra.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

data class ChartPoint(val label: String, val value: Float)

/** Simple line chart with min/max labels; good enough for trends on a phone. */
@Composable
fun LineChart(
    points: List<ChartPoint>,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    valueSuffix: String = "",
    fixedRange: ClosedFloatingPointRange<Float>? = null
) {
    if (points.size < 2) {
        EmptyState("Not enough data for a chart yet (need 2+ entries).")
        return
    }
    val min = fixedRange?.start ?: points.minOf { it.value }
    val max = fixedRange?.endInclusive ?: points.maxOf { it.value }
    val span = (max - min).takeIf { it > 0f } ?: 1f
    val grid = MaterialTheme.colorScheme.outlineVariant
    Column(modifier) {
        Row(Modifier.fillMaxWidth()) {
            Text("${fmt(max)}$valueSuffix", style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
            Text("latest ${fmt(points.last().value)}$valueSuffix", style = MaterialTheme.typography.labelSmall, color = color)
        }
        Canvas(Modifier.fillMaxWidth().height(140.dp).padding(vertical = 6.dp)) {
            val w = size.width
            val h = size.height
            for (i in 0..2) {
                val y = h * i / 2f
                drawLine(grid, Offset(0f, y), Offset(w, y), strokeWidth = 1f)
            }
            val step = w / (points.size - 1)
            val path = Path()
            points.forEachIndexed { i, p ->
                val x = i * step
                val y = h - (p.value - min) / span * h
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, color, style = Stroke(width = 5f))
            points.forEachIndexed { i, p ->
                drawCircle(color, radius = 7f, center = Offset(i * step, h - (p.value - min) / span * h))
            }
        }
        Row(Modifier.fillMaxWidth()) {
            Text(points.first().label, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
            Text("${fmt(min)}$valueSuffix", style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
            Text(points.last().label, style = MaterialTheme.typography.labelSmall)
        }
    }
}

private fun fmt(v: Float): String { val r = Math.round(v * 10) / 10f; return if (r == r.toInt().toFloat()) r.toInt().toString() else String.format("%.1f", r) }
