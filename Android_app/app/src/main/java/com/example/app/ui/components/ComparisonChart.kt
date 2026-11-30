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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.app.data.analysis.Curves
import com.example.app.ui.theme.Teal
import java.util.Locale

/** One line of a [ComparisonChart]: [values] at evenly spaced points from 0 to 100 % of the movement, and optionally their ± SD. */
data class ChartCurve(val label: String, val values: List<Double>, val sd: List<Double>? = null)

private val TickWidth = 34.dp
private val TickGap = 6.dp

/**
 * The exercising arm against the healthy reference, both over 0–100 % of the movement.
 * The reference is quiet: a grey line on the grey plot area, drawn first. The exercising arm is
 * the main color, on top: its ± SD band, then its line. Either curve may be absent.
 *
 * Not tied to muscle activation: any two curves in the same unit can be drawn with it
 * ([yLabel] is that unit, [title] what is measured, both used for the spoken summary).
 */
@Composable
fun ComparisonChart(
    primary: ChartCurve?,
    reference: ChartCurve?,
    modifier: Modifier = Modifier,
    title: String = "Muscle activation",
    xLabel: String = "% of movement",
    yLabel: String = "% MVC",
) {
    val main = primary?.takeIf { it.values.size >= 2 }
    val quiet = reference?.takeIf { it.values.size >= 2 }
    if (main == null && quiet == null) return
    val band = main?.sd?.takeIf { it.size == main.values.size }

    val highest = maxOf(
        main?.let { curve -> curve.values.indices.maxOf { curve.values[it] + (band?.get(it) ?: 0.0) } } ?: 0.0,
        quiet?.values?.max() ?: 0.0,
    )
    val top = Curves.axisMax(highest)
    val summary = listOfNotNull(
        "$title over the movement",
        main?.let { Curves.describe(it.label, it.values, yLabel) },
        quiet?.let { Curves.describe(it.label, it.values, yLabel) },
    ).joinToString(". ") + "."

    val labelStyle = MaterialTheme.typography.labelSmall
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val referenceColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
    val gridColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.15f)

    Column(
        modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = summary },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(yLabel, style = labelStyle, color = labelColor)
        Row(Modifier.fillMaxWidth().height(180.dp)) {
            Column(
                Modifier.width(TickWidth).fillMaxHeight().padding(end = TickGap),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End,
            ) {
                Text(tick(top), style = labelStyle, color = labelColor)
                Text(tick(top / 2), style = labelStyle, color = labelColor)
                Text("0", style = labelStyle, color = labelColor)
            }
            Canvas(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            ) {
                // Room above and below, so a line at 0 or at the top of the axis is not cut in half.
                val inset = 6.dp.toPx()
                val plotHeight = size.height - 2 * inset
                fun y(value: Double) = inset + plotHeight * (1f - (value / top).coerceIn(0.0, 1.0).toFloat())
                fun line(values: List<Double>, offset: (Int) -> Double = { 0.0 }) = Path().apply {
                    values.forEachIndexed { i, v ->
                        val x = size.width * i / (values.size - 1)
                        if (i == 0) moveTo(x, y(v + offset(i))) else lineTo(x, y(v + offset(i)))
                    }
                }

                for (fraction in listOf(0f, 0.5f, 1f)) {
                    val gridY = inset + plotHeight * fraction
                    drawLine(gridColor, Offset(0f, gridY), Offset(size.width, gridY), strokeWidth = 1.dp.toPx())
                }
                drawLine(gridColor, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), strokeWidth = 1.dp.toPx())

                if (quiet != null) {
                    drawPath(
                        line(quiet.values),
                        referenceColor,
                        style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                }
                if (main != null) {
                    if (band != null) {
                        val area = line(main.values) { band[it] }
                        for (i in main.values.indices.reversed()) {
                            area.lineTo(size.width * i / (main.values.size - 1), y(main.values[i] - band[i]))
                        }
                        area.close()
                        drawPath(area, Teal.copy(alpha = 0.15f))
                    }
                    drawPath(
                        line(main.values),
                        Teal,
                        style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                }
            }
        }
        Box(Modifier.fillMaxWidth().padding(start = TickWidth)) {
            Text("0", Modifier.align(Alignment.CenterStart), style = labelStyle, color = labelColor)
            Text("50", Modifier.align(Alignment.Center), style = labelStyle, color = labelColor)
            Text("100", Modifier.align(Alignment.CenterEnd), style = labelStyle, color = labelColor)
        }
        Text(
            xLabel,
            style = labelStyle,
            color = labelColor,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(start = TickWidth),
        )
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            if (main != null) LegendEntry(Teal, main.label)
            if (quiet != null) LegendEntry(referenceColor, quiet.label)
        }
    }
}

@Composable
private fun LegendEntry(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(width = 18.dp, height = 3.dp).clip(CircleShape).background(color))
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun tick(value: Double): String =
    if (value % 1.0 == 0.0) String.format(Locale.getDefault(), "%.0f", value) else String.format(Locale.getDefault(), "%.1f", value)
