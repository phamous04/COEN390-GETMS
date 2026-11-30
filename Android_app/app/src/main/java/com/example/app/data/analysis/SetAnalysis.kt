package com.example.app.data.analysis

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlin.math.pow
import kotlin.math.roundToLong

/** What the analysis adds to one rep's Rep Event. */
data class RepAnalysis(
    val repIndex: Int,
    /** [StabilityScore.ofRep], 0–100. */
    val stability: Double,
    val meanVelocityDegPerS: Double?,
    val tempoS: Double,
    /** Peak and mean of the rep's activation curve, % MVC; null when its EMG was incomplete. */
    val peakActivationPct: Double? = null,
    val meanActivationPct: Double? = null,
)

/**
 * Analysis of one set: every exercising-arm set, and the healthy arm's reference curl as a set of
 * one rep. Stored as JSON with the session ([AnalysisJson]), because the curves cannot be
 * recomputed later without the raw EMG file.
 */
data class SetAnalysis(
    val repCount: Int,
    /** Activation over 0–100 % of the movement, in % MVC: mean ± SD of the reps with complete EMG. */
    val activation: EnsembleCurve?,
    val stability: Stability?,
    val velocity: Velocity?,
    val reps: List<RepAnalysis>,
)

/** Pure and synchronous; run it on Dispatchers.Default (a set is up to 600 000 EMG samples). */
object SetAnalyzer {
    /**
     * [reps] are the Rep Events of one START, [emg] the envelope streamed since that START and
     * [calibration] the calibration of the arm that did it. Without usable EMG or calibration
     * the analysis has no curve, but still the stability and velocity from the Rep Events.
     */
    fun analyze(reps: List<RepMeasure>, emg: SampleBuffer?, calibration: ArmCalibration?): SetAnalysis {
        val series = if (emg != null && calibration != null) Activation.series(emg, calibration) else null
        val curves = reps.map { series?.repCurve(it.startMs, it.durationMs) }
        return SetAnalysis(
            repCount = reps.size,
            activation = Curves.ensemble(curves.filterNotNull()),
            stability = StabilityScore.ofSet(reps),
            velocity = VelocityMetrics.ofSet(reps),
            reps = reps.mapIndexed { i, rep ->
                RepAnalysis(
                    repIndex = rep.repIndex,
                    stability = StabilityScore.ofRep(rep).score,
                    meanVelocityDegPerS = VelocityMetrics.ofRep(rep)?.meanDegPerS,
                    tempoS = rep.durationMs / 1000.0,
                    peakActivationPct = curves[i]?.max(),
                    meanActivationPct = curves[i]?.average(),
                )
            },
        )
    }
}

/**
 * The stored form of a [SetAnalysis]: the `json` column of `exercise_set_analysis` in Room and the
 * `analysis` jsonb on the server. Curves and scores are rounded to one decimal, penalties and CVs
 * to three. [VERSION] is written as `v`; a reader ignores keys it does not know.
 */
object AnalysisJson {
    const val VERSION = 1

    fun encode(analysis: SetAnalysis): String = toJson(analysis).toString()

    /** Null for text that is not a stored analysis. */
    fun decode(text: String): SetAnalysis? = runCatching { fromJson(Json.parseToJsonElement(text)) }.getOrNull()

    fun toJson(a: SetAnalysis): JsonObject = buildJsonObject {
        put("v", VERSION)
        put("rep_count", a.repCount)
        put(
            "activation",
            a.activation?.let { curve ->
                buildJsonObject {
                    put("reps", curve.count)
                    put("mean", numbers(curve.mean))
                    put("sd", numbers(curve.sd))
                }
            } ?: JsonNull,
        )
        put(
            "stability",
            a.stability?.let { s ->
                buildJsonObject {
                    put("score", s.score.rounded(1))
                    put("twist_penalty", s.twistPenalty.rounded(3))
                    put("swing_penalty", s.swingPenalty.rounded(3))
                    put("plane_penalty", s.planePenalty.rounded(3))
                    put("rom_cv", s.romCv?.rounded(3))
                    put("duration_cv", s.durationCv?.rounded(3))
                    put("clean_ratio", s.cleanRatio?.rounded(3))
                }
            } ?: JsonNull,
        )
        put(
            "velocity",
            a.velocity?.let { v ->
                buildJsonObject {
                    put("mean_deg_per_s", v.meanDegPerS.rounded(1))
                    put("tempo_s", v.tempoS.rounded(3))
                }
            } ?: JsonNull,
        )
        put(
            "reps",
            JsonArray(
                a.reps.map { r ->
                    buildJsonObject {
                        put("rep_index", r.repIndex)
                        put("stability", r.stability.rounded(1))
                        put("mean_velocity_deg_per_s", r.meanVelocityDegPerS?.rounded(1))
                        put("tempo_s", r.tempoS.rounded(3))
                        put("peak_activation_pct_mvc", r.peakActivationPct?.rounded(1))
                        put("mean_activation_pct_mvc", r.meanActivationPct?.rounded(1))
                    }
                },
            ),
        )
    }

    fun fromJson(json: JsonElement): SetAnalysis? {
        val o = json as? JsonObject ?: return null
        if (o.int("v") == null) return null
        return SetAnalysis(
            repCount = o.int("rep_count") ?: 0,
            activation = (o["activation"] as? JsonObject)?.let { c ->
                val mean = c.numbers("mean")
                val sd = c.numbers("sd")
                if (mean.isEmpty() || sd.size != mean.size) null else EnsembleCurve(mean, sd, c.int("reps") ?: 0)
            },
            stability = (o["stability"] as? JsonObject)?.let { s ->
                Stability(
                    score = s.double("score") ?: return@let null,
                    twistPenalty = s.double("twist_penalty") ?: 0.0,
                    swingPenalty = s.double("swing_penalty") ?: 0.0,
                    planePenalty = s.double("plane_penalty") ?: 0.0,
                    romCv = s.double("rom_cv"),
                    durationCv = s.double("duration_cv"),
                    cleanRatio = s.double("clean_ratio"),
                )
            },
            velocity = (o["velocity"] as? JsonObject)?.let { v ->
                Velocity(v.double("mean_deg_per_s") ?: return@let null, v.double("tempo_s") ?: return@let null)
            },
            reps = (o["reps"] as? JsonArray).orEmpty().mapNotNull { item ->
                val r = item as? JsonObject ?: return@mapNotNull null
                RepAnalysis(
                    repIndex = r.int("rep_index") ?: return@mapNotNull null,
                    stability = r.double("stability") ?: return@mapNotNull null,
                    meanVelocityDegPerS = r.double("mean_velocity_deg_per_s"),
                    tempoS = r.double("tempo_s") ?: 0.0,
                    peakActivationPct = r.double("peak_activation_pct_mvc"),
                    meanActivationPct = r.double("mean_activation_pct_mvc"),
                )
            },
        )
    }

    private fun numbers(values: List<Double>) = JsonArray(values.map { JsonPrimitive(it.rounded(1) ?: 0.0) })

    /** Null for NaN and infinities, which are not JSON numbers. */
    private fun Double.rounded(decimals: Int): Double? {
        if (!isFinite()) return null
        val scale = 10.0.pow(decimals)
        return (this * scale).roundToLong() / scale
    }

    private fun JsonObject.primitive(key: String): JsonPrimitive? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }
    private fun JsonObject.double(key: String): Double? = primitive(key)?.doubleOrNull
    private fun JsonObject.int(key: String): Int? = primitive(key)?.intOrNull
    private fun JsonObject.numbers(key: String): List<Double> =
        (this[key] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.doubleOrNull }
}
