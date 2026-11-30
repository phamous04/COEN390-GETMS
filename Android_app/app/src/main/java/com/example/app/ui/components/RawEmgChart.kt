package com.example.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.example.app.data.analysis.Curves
import com.example.app.data.analysis.RawTimeline
import com.example.app.data.local.SetType
import com.example.app.ui.pairing.OutlineAction
import com.example.app.ui.theme.Teal
import java.util.Locale
import kotlin.math.abs

private val RawTickWidth = 34.dp
private val RawTickGap = 6.dp

/** The shortest stretch of time the chart zooms in to, in seconds. */
private const val MIN_SPAN_S = 0.5
private const val ZOOM_STEP = 2.0
private const val PAN_STEP = 0.5

/**
 * The raw muscle signal of a whole session over time: the envelope as one line per START, a
 * shaded span for every counted rep (its start and end as the wearable reported them) and a
 * separator with a label where a new START begins. Pinch to zoom the time axis and drag sideways
 * to move along it; the buttons do the same for anyone who cannot use the gestures. Vertical
 * drags are left to the page, so it still scrolls with a finger on the chart.
 */
@Composable
fun RawEmgChart(timeline: RawTimeline, modifier: Modifier = Modifier) {
    val total = timeline.durationS
    if (!(total > 0.0)) return
    val minSpan = minOf(MIN_SPAN_S, total)
    var from by remember(timeline) { mutableDoubleStateOf(0.0) }
    var span by remember(timeline) { mutableDoubleStateOf(total) }

    fun show(newFrom: Double, newSpan: Double) {
        val clamped = newSpan.coerceIn(minSpan, total)
        span = clamped
        from = newFrom.coerceIn(0.0, total - clamped)
    }

    /** [focus] is where on the chart (0–1 from the left) the zoom is centred; [pan] a move of that share of the chart. */
    fun transform(focus: Double, zoom: Double, pan: Double) {
        val newSpan = (span / zoom).coerceIn(minSpan, total)
        val focusTime = from + focus * span
        show(focusTime - focus * newSpan - pan * newSpan, newSpan)
    }

    val top = Curves.axisMax(timeline.peak)
    val labelStyle = MaterialTheme.typography.labelSmall
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val gridColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.15f)
    val separatorColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
    val repFill = Teal.copy(alpha = 0.10f)
    val repEdge = Teal.copy(alpha = 0.45f)
    val textMeasurer = rememberTextMeasurer()
    val canvasLabel = labelStyle.copy(color = labelColor)

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(timeline.unit, style = labelStyle, color = labelColor)
        Row(Modifier.fillMaxWidth().height(220.dp)) {
            Column(
                Modifier.width(RawTickWidth).fillMaxHeight().padding(end = RawTickGap),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End,
            ) {
                Text(rawTick(top), style = labelStyle, color = labelColor)
                Text(rawTick(top / 2), style = labelStyle, color = labelColor)
                Text("0", style = labelStyle, color = labelColor)
            }
            Canvas(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .semantics { contentDescription = timeline.describe() }
                    .pointerInput(timeline) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            var panning = false
                            var draggedX = 0f
                            var draggedY = 0f
                            do {
                                val event = awaitPointerEvent()
                                val pressed = event.changes.count { it.pressed }
                                val width = size.width.toFloat().coerceAtLeast(1f)
                                if (pressed >= 2) {
                                    val zoom = event.calculateZoom()
                                    val pan = event.calculatePan()
                                    val centroid = event.calculateCentroid(useCurrent = true)
                                    if (zoom != 1f || pan.x != 0f) {
                                        transform((centroid.x / width).toDouble().coerceIn(0.0, 1.0), zoom.toDouble(), (pan.x / width).toDouble())
                                    }
                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                } else if (pressed == 1) {
                                    val pan = event.calculatePan()
                                    if (!panning) {
                                        draggedX += pan.x
                                        draggedY += pan.y
                                        val slop = viewConfiguration.touchSlop
                                        // Only a zoomed-in chart has anywhere to move to.
                                        if (abs(draggedX) > slop && abs(draggedX) > abs(draggedY) && span < total) panning = true
                                    }
                                    if (panning) {
                                        transform(0.5, 1.0, (pan.x / width).toDouble())
                                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                                    }
                                }
                            } while (event.changes.any { it.pressed })
                        }
                    },
            ) {
                val to = from + span
                val labelBand = 18.dp.toPx()
                val inset = 6.dp.toPx()
                val plotTop = labelBand + inset
                val plotHeight = size.height - plotTop - inset
                fun x(timeS: Double) = ((timeS - from) / span * size.width).toFloat()
                fun y(value: Double) = plotTop + plotHeight * (1f - (value / top).coerceIn(0.0, 1.0).toFloat())

                for (fraction in listOf(0f, 0.5f, 1f)) {
                    val gridY = plotTop + plotHeight * fraction
                    drawLine(gridColor, Offset(0f, gridY), Offset(size.width, gridY), strokeWidth = 1.dp.toPx())
                }

                // Counted reps: start to end, numbered when there is room.
                timeline.segments.forEach { segment ->
                    segment.reps.forEach { rep ->
                        if (rep.endS >= from && rep.startS <= to) {
                            val left = x(rep.startS)
                            val right = x(rep.endS)
                            val shownLeft = left.coerceIn(0f, size.width)
                            val shownRight = right.coerceIn(0f, size.width)
                            drawRect(repFill, Offset(shownLeft, plotTop), Size(shownRight - shownLeft, plotHeight + inset))
                            for (edge in listOf(left, right)) {
                                if (edge in 0f..size.width) {
                                    drawLine(repEdge, Offset(edge, plotTop), Offset(edge, size.height), strokeWidth = 1.dp.toPx())
                                }
                            }
                            val number = textMeasurer.measure("${rep.repIndex}", canvasLabel)
                            if (number.size.width + 6.dp.toPx() <= shownRight - shownLeft) {
                                drawText(number, topLeft = Offset(shownLeft + 3.dp.toPx(), plotTop + 1.dp.toPx()))
                            }
                        }
                    }
                }

                // The envelope, one value per dp of width.
                val columns = (size.width / 1.dp.toPx()).toInt().coerceAtLeast(2)
                timeline.segments.forEach { segment ->
                    if (segment.endS >= from && segment.startS <= to) {
                        val line = Path()
                        var started = false
                        for (column in 0..columns) {
                            val timeS = from + span * column / columns
                            if (timeS >= segment.startS && timeS <= segment.endS) {
                                val pointX = size.width * column / columns
                                val pointY = y(segment.valueAt(timeS))
                                if (started) line.lineTo(pointX, pointY) else line.moveTo(pointX, pointY)
                                started = true
                            }
                        }
                        if (started) {
                            drawPath(line, Teal, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                        }
                    }
                }

                // Where each START begins, with its name above the plot.
                timeline.segments.forEach { segment ->
                    if (segment.endS >= from && segment.startS <= to) {
                        val startX = x(segment.startS)
                        if (segment.startS > 0.0 && startX in 0f..size.width) {
                            drawLine(separatorColor, Offset(startX, 0f), Offset(startX, size.height), strokeWidth = 1.5.dp.toPx())
                        }
                        val name = textMeasurer.measure(segmentName(segment.setType, segment.setIndex), canvasLabel)
                        val nameX = startX.coerceAtLeast(0f) + 4.dp.toPx()
                        if (nameX + name.size.width <= minOf(x(segment.endS), size.width)) {
                            drawText(name, topLeft = Offset(nameX, 2.dp.toPx()))
                        }
                    }
                }
            }
        }
        Box(Modifier.fillMaxWidth().padding(start = RawTickWidth)) {
            Text(seconds(from), Modifier.align(Alignment.CenterStart), style = labelStyle, color = labelColor)
            Text("time", Modifier.align(Alignment.Center), style = labelStyle, color = labelColor)
            Text(seconds(from + span), Modifier.align(Alignment.CenterEnd), style = labelStyle, color = labelColor)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlineAction("Zoom in", Teal, { transform(0.5, ZOOM_STEP, 0.0) }, Modifier.weight(1f), enabled = span > minSpan)
            OutlineAction("Zoom out", Teal, { transform(0.5, 1.0 / ZOOM_STEP, 0.0) }, Modifier.weight(1f), enabled = span < total)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlineAction("Earlier", Teal, { transform(0.5, 1.0, PAN_STEP) }, Modifier.weight(1f), enabled = from > 0.0)
            OutlineAction("Later", Teal, { transform(0.5, 1.0, -PAN_STEP) }, Modifier.weight(1f), enabled = from + span < total)
        }
        OutlineAction("Show all", Teal, { show(0.0, total) }, Modifier.fillMaxWidth(), enabled = span < total)
    }
}

private fun segmentName(setType: String, setIndex: Int): String =
    if (setType == SetType.REFERENCE) "Reference curl" else "Set $setIndex"

private fun seconds(value: Double): String = String.format(Locale.getDefault(), "%.1f s", value)

private fun rawTick(value: Double): String =
    if (value % 1.0 == 0.0) String.format(Locale.getDefault(), "%.0f", value) else String.format(Locale.getDefault(), "%.1f", value)
