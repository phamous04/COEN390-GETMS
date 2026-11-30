package com.example.app.ui.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.app.data.SessionMetrics
import com.example.app.data.SessionMetrics.MetricUnit
import com.example.app.data.analysis.AnalysisJson
import com.example.app.data.analysis.Change
import com.example.app.data.analysis.Fatigue
import com.example.app.data.analysis.FatigueHint
import com.example.app.data.analysis.SetAnalysis
import com.example.app.data.analysis.Stability
import com.example.app.data.local.SessionWithReps
import com.example.app.data.local.SetType
import com.example.app.data.local.toMeasure
import com.example.app.ui.components.ChartCurve
import com.example.app.ui.components.ComparisonChart
import com.example.app.ui.components.ReBandCard
import java.util.Locale
import kotlin.math.roundToInt

/**
 * The stored analysis of a session: one card per exercising-arm set against the healthy arm's
 * reference curl, then set 2 against set 1. Shows nothing for sessions saved before the analysis
 * existed.
 */
@Composable
fun AnalysisSections(data: SessionWithReps) {
    val reference = remember(data) { data.analysis(SetType.REFERENCE) }
    val sets = remember(data) {
        data.analyses.filter { it.setType == SetType.EXERCISE }.sortedBy { it.setIndex }
            .mapNotNull { row -> AnalysisJson.decode(row.json)?.let { row.setIndex to it } }
    }
    if (reference == null && sets.isEmpty()) return
    val s = data.session
    if (sets.isEmpty()) {
        SetAnalysisCard("Healthy-arm reference curl", s.exercisingArm, s.referenceArm, set = null, reference = reference)
    }
    sets.forEach { (index, analysis) ->
        val title = if (s.setsPlanned > 1 || sets.size > 1) "Set $index against the healthy arm" else "Exercising arm against the healthy arm"
        SetAnalysisCard(title, s.exercisingArm, s.referenceArm, set = analysis, reference = reference)
    }
    val hint = remember(data) {
        val bySet = data.exerciseSets
        Fatigue.between(bySet[1].orEmpty().map { it.toMeasure() }, bySet[2].orEmpty().map { it.toMeasure() })
    }
    hint?.let { FatigueCard(it) }
}

/**
 * One set of the exercising arm ([set]) against the healthy arm's reference curl ([reference]):
 * the activation chart, then the stability score with what it is made of, and the velocity.
 * [exercisingArm] and [referenceArm] are "left" / "right". Either analysis may be missing.
 */
@Composable
fun SetAnalysisCard(
    title: String,
    exercisingArm: String,
    referenceArm: String,
    set: SetAnalysis?,
    reference: SetAnalysis?,
    modifier: Modifier = Modifier,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    ReBandCard(modifier) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            val curve = set?.activation
            val healthy = reference?.activation
            if (curve != null || healthy != null) {
                ComparisonChart(
                    primary = curve?.let { ChartCurve("${armLabel(exercisingArm)} (today)", it.mean, it.sd) },
                    reference = healthy?.let { ChartCurve("${armLabel(referenceArm)} (healthy)", it.mean) },
                )
            }
            Text(
                listOfNotNull(
                    curve?.let { if (it.count == 1) "Line: the one rep with complete EMG." else "Line: mean of ${it.count} reps; band: ± 1 SD." },
                    if (set != null && curve == null) "The EMG received for this set was not complete enough to draw its curve." else null,
                    healthy?.let { "Healthy arm: the single reference curl." },
                    if (curve != null || healthy != null) "Each arm is scaled to its own maximum squeeze." else null,
                ).joinToString(" "),
                style = MaterialTheme.typography.bodySmall,
                color = muted,
            )
            set?.stability?.let { StabilityRows(it) }
            (set ?: reference)?.velocity?.let { own ->
                val other = if (set != null) reference?.velocity else null
                InfoRow(
                    "Mean angular velocity",
                    SessionMetrics.format(own.meanDegPerS, MetricUnit.DEGREES_PER_SECOND) +
                        (other?.let { " (healthy ${SessionMetrics.format(it.meanDegPerS, MetricUnit.DEGREES_PER_SECOND)})" } ?: ""),
                )
                InfoRow(
                    "Tempo (time per rep)",
                    SessionMetrics.format(own.tempoS, MetricUnit.SECONDS) +
                        (other?.let { " (healthy ${SessionMetrics.format(it.tempoS, MetricUnit.SECONDS)})" } ?: ""),
                )
            }
        }
    }
}

@Composable
private fun StabilityRows(stability: Stability) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    InfoRow("Stability score", "${stability.score.roundToInt()} of 100")
    Text(
        "Form: forearm twist ${percent(stability.twistPenalty)}, upper-arm swing ${percent(stability.swingPenalty)}, " +
            "out of plane ${percent(stability.planePenalty)} of the wearable's form limits.",
        style = MaterialTheme.typography.bodySmall,
        color = muted,
    )
    val romCv = stability.romCv
    val durationCv = stability.durationCv
    if (romCv != null && durationCv != null) {
        Text(
            "Consistency: range of motion varies by ${percent(romCv, decimals = 1)} and rep duration by ${percent(durationCv, decimals = 1)} " +
                "from rep to rep." + (stability.cleanRatio?.let { " Clean reps: ${percent(it)}." } ?: ""),
            style = MaterialTheme.typography.bodySmall,
            color = muted,
        )
    }
    Text(
        "The score sums up form and consistency from the wearable's measurements. It is not a recovery score or a diagnosis.",
        style = MaterialTheme.typography.bodySmall,
        color = muted,
    )
}

/** Set 2 against set 1. */
@Composable
fun FatigueCard(hint: FatigueHint) {
    ReBandCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Set 2 compared with set 1", style = MaterialTheme.typography.titleMedium)
            InfoRow("Mean range of motion", change(hint.rom, MetricUnit.DEGREES))
            InfoRow("Mean rep duration", change(hint.durationS, MetricUnit.SECONDS))
            InfoRow("Mean activation", change(hint.activation, MetricUnit.PERCENT_MVC))
            val signs = hint.signs
            Text(
                (
                    if (signs.isEmpty()) "No change of ${Fatigue.THRESHOLD_PERCENT.roundToInt()}% or more that usually comes with fatigue."
                    else "Changes that can come with fatigue: ${signs.joinToString(", ")}."
                    ) + " A hint only, not a diagnosis.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun change(change: Change, unit: MetricUnit): String =
    "${SessionMetrics.format(change.first, unit)} → ${SessionMetrics.format(change.later, unit)}" +
        (change.percent?.let { " (${String.format(Locale.getDefault(), "%+.0f", it)}%)" } ?: "")

/** A 0–1 share as a percentage. */
private fun percent(share: Double, decimals: Int = 0): String =
    String.format(Locale.getDefault(), "%.${decimals}f%%", share * 100.0)
