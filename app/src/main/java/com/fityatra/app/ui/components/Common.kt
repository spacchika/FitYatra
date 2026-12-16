package com.fityatra.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

@Composable
fun SectionCard(
    title: String? = null,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (title != null || action != null) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (title != null) Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    action?.invoke()
                }
            }
            content()
        }
    }
}

@Composable
fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier
            .clip(MaterialTheme.shapes.large)
            .background(Brush.linearGradient(listOf(cs.primaryContainer, cs.tertiaryContainer.copy(alpha = 0.7f))))
            .padding(vertical = 14.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = cs.onPrimaryContainer, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelSmall, color = cs.onPrimaryContainer.copy(alpha = 0.8f), textAlign = TextAlign.Center)
    }
}

fun scoreColor(score: Int): Color = when {
    score >= 75 -> Color(0xFF12B886)
    score >= 55 -> Color(0xFFF2A516)
    score >= 35 -> Color(0xFFF76707)
    else -> Color(0xFFE03131)
}

/** Score in an animated ring, coloured by [scoreColor]. */
@Composable
fun ScoreBadge(score: Int, label: String? = null, size: Int = 56) {
    val color = scoreColor(score)
    val sweep by animateFloatAsState((score.coerceIn(0, 100)) / 100f, tween(800), label = "score")
    val track = MaterialTheme.colorScheme.surfaceVariant
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(size.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val stroke = (size / 9f).dp.toPx()
                drawCircle(color.copy(alpha = 0.10f))
                drawArc(track, 0f, 360f, false, style = Stroke(stroke))
                drawArc(color, -90f, 360f * sweep, false, style = Stroke(stroke, cap = StrokeCap.Round))
            }
            Text("$score", color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
        }
        if (label != null) Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
fun EmptyState(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.fillMaxWidth().padding(24.dp),
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
fun Pill(text: String, color: Color = MaterialTheme.colorScheme.secondaryContainer) {
    Text(
        text,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(color).padding(horizontal = 12.dp, vertical = 5.dp),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Medium
    )
}

/** A row of 1-5 choice chips. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScaleRow(label: String, value: Int, low: String, high: String, onChange: (Int) -> Unit) {
    Column {
        Text("$label  ($low → $high)", style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            (1..5).forEach { n ->
                FilterChip(selected = value == n, onClick = { onChange(n) }, label = { Text("$n") })
            }
        }
    }
}

/** Minus / value / plus control. */
@Composable
fun Stepper(label: String, value: String, onMinus: () -> Unit, onPlus: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.labelSmall)
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilledTonalIconButton(onClick = onMinus, modifier = Modifier.size(36.dp)) { Text("−") }
            Text(value, modifier = Modifier.widthIn(min = 56.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            FilledTonalIconButton(onClick = onPlus, modifier = Modifier.size(36.dp)) { Text("+") }
        }
    }
}

/** Renders the coach's plain-text replies: lines without bullets that are short act as headings. */
@Composable
fun CoachText(text: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        text.lines().forEach { raw ->
            val line = raw.trimEnd().replace("**", "")
            when {
                line.isBlank() -> Spacer(Modifier.height(6.dp))
                line.startsWith("#") -> Text(line.trimStart('#', ' '), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                !line.trimStart().startsWith("-") && !line.trimStart().first().isDigit() && line.length < 40 && !line.endsWith(".") ->
                    Text(line, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                else -> Text(line, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
