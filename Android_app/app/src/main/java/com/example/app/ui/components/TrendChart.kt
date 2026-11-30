package com.example.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.app.data.analysis.Curves
import com.example.app.ui.theme.Teal
import java.util.Locale

private val TrendTickWidth = 34.dp
private val TrendTickGap = 6.dp

/**
 * One measure over time: a value per session (or per week with [bars]), oldest on the left and
 * evenly spaced. A null value is a session that has nothing to compute the measure from; the line
 * passes over it. The axis starts at 0 and ends at [axisMax], or at the next round value above
 * the largest one. [suffix] is appended to values ("%", "°/s"); [firstLabel] and [lastLabel] name
 * the two ends of the time axis. Draws nothing when every value is null.
 */
@Composable
fun TrendChart(
    title: String,
    suffix: String,
    values: List<Double?>,
    firstLabel: String,
    lastLabel: String,
    modifier: Modifier = Modifier,
    axisMax: Double? = null,
    bars: Boolean = false,
    decimals: Int = 0,
) {
    val known = values.filterNotNull()
    if (known.isEmpty()) return
    val top = axisMax ?: Curves.axisMax(known.max())
    val latest = known.last()
    fun text(value: Double) = String.format(Locale.getDefault(), "%.${decimals}f", value) + suffix
    val summary = "$title. ${known.size} " + (if (known.size == 1) "value" else "values") +
        " from $firstLabel to $lastLabel: first ${text(known.first())}, latest ${text(latest)}, " +
        "lowest ${text(known.min())}, highest ${text(known.max())}."

    val labelStyle = MaterialTheme.typography.labelSmall
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val gridColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.15f)

    Column(
        modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = summary },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text("Latest ${text(latest)}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        }
        Row(Modifier.fillMaxWidth().height(110.dp)) {
            Column(
                Modifier.width(TrendTickWidth).fillMaxHeight().padding(end = TrendTickGap),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End,
            ) {
                Text(trendTick(top), style = labelStyle, color = labelColor)
                Text("0", style = labelStyle, color = labelColor)
            }
            Canvas(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            ) {
                val inset = 8.dp.toPx()
                val plotHeight = size.height - 2 * inset
                fun y(value: Double) = inset + plotHeight * (1f - (value / top).coerceIn(0.0, 1.0).toFloat())
                for (fraction in listOf(0f, 0.5f, 1f)) {
                    val gridY = inset + plotHeight * fraction
                    drawLine(gridColor, Offset(0f, gridY), Offset(size.width, gridY), strokeWidth = 1.dp.toPx())
                }
                if (bars) {
                    val slot = size.width / values.size
                    val barWidth = slot * 0.6f
                    values.forEachIndexed { i, value ->
                        if (value != null && value > 0.0) {
                            val barTop = y(value)
                            drawRect(Teal, Offset(slot * i + (slot - barWidth) / 2, barTop), Size(barWidth, y(0.0) - barTop))
                        }
                    }
                } else {
                    fun x(i: Int) = if (values.size == 1) size.width / 2 else inset + (size.width - 2 * inset) * i / (values.size - 1)
                    val line = Path()
                    var started = false
                    values.forEachIndexed { i, value ->
                        if (value != null) {
                            if (started) line.lineTo(x(i), y(value)) else line.moveTo(x(i), y(value))
                            started = true
                        }
                    }
                    drawPath(line, Teal, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                    values.forEachIndexed { i, value ->
                        if (value != null) drawCircle(Teal, radius = 3.5.dp.toPx(), center = Offset(x(i), y(value)))
                    }
                }
            }
        }
        Box(Modifier.fillMaxWidth().padding(start = TrendTickWidth)) {
            Text(firstLabel, Modifier.align(Alignment.CenterStart), style = labelStyle, color = labelColor)
            if (values.size > 1) Text(lastLabel, Modifier.align(Alignment.CenterEnd), style = labelStyle, color = labelColor)
        }
    }
}

private fun trendTick(value: Double): String =
    if (value % 1.0 == 0.0) String.format(Locale.getDefault(), "%.0f", value) else String.format(Locale.getDefault(), "%.1f", value)
