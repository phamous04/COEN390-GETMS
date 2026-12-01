package com.example.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.example.app.ui.theme.Teal
import com.example.app.ui.theme.TextMuted
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

private const val REFERENCE_PERCENT = 100.0

/**
 * The exercising arm over the sessions (teal line with dots) against the healthy arm, which is
 * always 100% (grey dashed line). [percents] is one value per session, oldest first; values above
 * 100 raise the axis. [firstDate] and [lastDate] name the two ends of the time axis.
 */
@Composable
fun ForceProgressChart(
    percents: List<Double>,
    armName: String,
    firstDate: String,
    lastDate: String,
    modifier: Modifier = Modifier,
) {
    if (percents.isEmpty()) return
    val highest = max(percents.max(), REFERENCE_PERCENT)
    val top = (ceil((highest + 10.0) / 25.0) * 25.0)
    // 100 always has its own tick, whatever the scale.
    val step = if (top <= 200.0) 50.0 else REFERENCE_PERCENT * ceil(top / 400.0)
    val ticks = (generateSequence(0.0) { it + step }.takeWhile { it <= top } + REFERENCE_PERCENT).distinct().toList()
    val summary = "Force compared with your healthy arm, which is 100%. $armName: " +
        if (percents.size == 1) "${percents.first().roundToInt()}% on $lastDate."
        else "${percents.first().roundToInt()}% on $firstDate, ${percents.last().roundToInt()}% on $lastDate, ${percents.size} sessions."

    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val grid = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
    val surface = MaterialTheme.colorScheme.surface

    Column(
        modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = summary },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
            LegendItem("Healthy arm", dashed = true)
            LegendItem(armName, dashed = false)
        }
        Canvas(Modifier.fillMaxWidth().height(200.dp).padding(top = 8.dp)) {
            val labels = ticks.map { measurer.measure("${it.roundToInt()}%", labelStyle) }
            val left = labels.maxOf { it.size.width } + 10.dp.toPx()
            val half = labels.first().size.height / 2f
            val plotHeight = size.height - 2 * half
            val edge = 8.dp.toPx()
            fun y(percent: Double) = half + plotHeight * (1f - (percent / top).toFloat())
            fun x(i: Int) = if (percents.size == 1) (left + size.width) / 2
            else left + edge + (size.width - left - 2 * edge) * i / (percents.size - 1)

            ticks.forEachIndexed { i, tick ->
                drawText(labels[i], topLeft = Offset(left - 10.dp.toPx() - labels[i].size.width, y(tick) - half))
                if (tick != REFERENCE_PERCENT) {
                    drawLine(grid, Offset(left, y(tick)), Offset(size.width, y(tick)), strokeWidth = 1.dp.toPx())
                }
            }
            referenceLine(Offset(left, y(REFERENCE_PERCENT)), Offset(size.width, y(REFERENCE_PERCENT)))

            val line = Path()
            percents.forEachIndexed { i, value -> if (i == 0) line.moveTo(x(i), y(value)) else line.lineTo(x(i), y(value)) }
            drawPath(line, Teal, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            percents.forEachIndexed { i, value ->
                drawCircle(surface, radius = 7.dp.toPx(), center = Offset(x(i), y(value)))
                drawCircle(Teal, radius = 5.dp.toPx(), center = Offset(x(i), y(value)))
            }
        }
        Row(Modifier.fillMaxWidth()) {
            Text(firstDate, style = labelStyle, modifier = Modifier.weight(1f))
            if (percents.size > 1 && lastDate != firstDate) Text(lastDate, style = labelStyle)
        }
    }
}

@Composable
private fun LegendItem(label: String, dashed: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.width(26.dp).height(10.dp)) {
            val from = Offset(0f, size.height / 2)
            val to = Offset(size.width, size.height / 2)
            if (dashed) {
                referenceLine(from, to)
            } else {
                drawLine(Teal, from, to, strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
                drawCircle(Teal, radius = 5.dp.toPx(), center = center)
            }
        }
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 8.dp))
    }
}

private fun DrawScope.referenceLine(from: Offset, to: Offset) = drawLine(
    TextMuted, from, to,
    strokeWidth = 2.dp.toPx(),
    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())),
)
