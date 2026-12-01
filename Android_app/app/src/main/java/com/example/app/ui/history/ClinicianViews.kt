package com.example.app.ui.history

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.app.data.ClinicianMetrics
import com.example.app.data.RawEmgLoader
import com.example.app.data.SessionCsv
import com.example.app.data.SessionMetrics
import com.example.app.data.SessionMetrics.MetricUnit
import com.example.app.data.SessionRecording
import com.example.app.data.local.HealthyArmEntity
import com.example.app.data.local.SessionWithReps
import com.example.app.ui.components.RawEmgChart
import com.example.app.ui.components.ReBandCard
import com.example.app.ui.components.ReBandIcons
import com.example.app.ui.components.TrendChart
import com.example.app.ui.pairing.LoadingBlock
import com.example.app.ui.pairing.MessageBanner
import com.example.app.ui.pairing.OutlineAction
import com.example.app.ui.pairing.RawEmgState
import com.example.app.ui.theme.Orange
import com.example.app.ui.theme.Teal
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.WeekFields
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// --- Trends across sessions (clinician's patient page) -----------------------------------------

/**
 * How an assigned patient's sessions developed: one point per session that has stored reps, and
 * the completed sessions of the last weeks. Shows nothing for a patient without any of either.
 */
@Composable
fun PatientTrends(sessions: List<SessionWithReps>) {
    val locale = LocalConfiguration.current.locales[0]
    val points = remember(sessions) { ClinicianMetrics.trend(sessions) }
    val weeks = remember(sessions, locale) {
        val zone = ZoneId.systemDefault()
        ClinicianMetrics.sessionsPerWeek(sessions, LocalDate.now(zone), zone, WeekFields.of(locale).firstDayOfWeek)
    }
    if (points.isEmpty() && weeks.all { it.sessions == 0 }) return
    ReBandCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Trends across sessions", style = MaterialTheme.typography.titleMedium)
            Text(
                "One point per session with recorded reps, oldest on the left: the mean over all counted reps of the " +
                    "exercising arm. Measurements only, not a recovery score or a diagnosis.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (points.isNotEmpty()) {
                val first = formatSessionDate(points.first().startedAtMillis)
                val last = formatSessionDate(points.last().startedAtMillis)
                TrendChart("Squeeze force (muscle signal), share of the healthy arm", "%", points.map { it.forcePercentOfHealthy }, first, last)
                TrendChart("Range of motion, share of the healthy arm", "%", points.map { it.romPercentOfHealthy }, first, last)
                TrendChart("Mean muscle activation", "% MVC", points.map { it.meanActivationPct }, first, last)
                TrendChart("Mean angular velocity", "°/s", points.map { it.meanVelocityDegPerS }, first, last)
                TrendChart("Stability score", " of 100", points.map { it.stability }, first, last, axisMax = 100.0)
                TrendChart("Clean reps", "%", points.map { it.cleanPercent }, first, last, axisMax = 100.0)
            }
            val day = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
            TrendChart(
                "Completed sessions per week",
                "",
                weeks.map { it.sessions.toDouble() },
                "Week of ${weeks.first().weekStart.format(day)}",
                "This week",
                bars = true,
            )
        }
    }
}

/**
 * The patient's healthy-arm reference, from the latest session that has a complete one: since it
 * is measured once, every later session carries the same values.
 */
@Composable
fun HealthyArmReferenceCard(sessions: List<SessionWithReps>) {
    val reference = remember(sessions) { HealthyArmEntity.fromHistory(sessions) } ?: return
    ReBandCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Healthy-arm reference", style = MaterialTheme.typography.titleMedium)
            InfoRow("Arm", armLabel(reference.arm))
            InfoRow("Measured", formatSessionDate(reference.capturedAtMillis))
            InfoRow("Reference force (squeeze − rest)", SessionMetrics.format((reference.mvcMv - reference.baselineMv).toDouble(), MetricUnit.MILLIVOLTS))
            InfoRow("Maximum squeeze / resting signal", "${reference.mvcMv} mV / ${reference.baselineMv} mV")
            InfoRow("Calibrated curl", SessionMetrics.format(reference.romRefX10 / 10.0, MetricUnit.DEGREES))
            InfoRow("Reference curl, range", SessionMetrics.format(reference.curlRomX10 / 10.0, MetricUnit.DEGREES))
            InfoRow("Reference curl, duration", SessionMetrics.format(reference.curlDurationMs / 1000.0, MetricUnit.SECONDS))
            Text(
                "Force is the muscle signal measured during the calibration squeeze; the wearable has no force sensor.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// --- Per-set table (session details) -----------------------------------------------------------

private const val SETS_PER_TABLE = 4

/** Every set of the exercising arm in numbers, side by side, with set 2 − set 1. Nothing without stored reps. */
@Composable
fun SetTableCard(data: SessionWithReps) {
    val locale = LocalConfiguration.current.locales[0]
    val columns = remember(data) {
        (1..maxOf(data.session.setsPlanned, data.exerciseSets.keys.maxOrNull() ?: 0)).toList()
    }
    val rows = remember(data, locale) {
        val stats = data.exerciseSets
            .mapNotNull { (set, reps) -> ClinicianMetrics.setStats(reps)?.let { set to it } }
            .toMap()
        if (stats.isEmpty()) emptyList() else ClinicianMetrics.setTable(stats, columns)
    }
    if (rows.isEmpty()) return
    val showChange = rows.any { it.change != null }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    ReBandCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Exercising arm, set by set", style = MaterialTheme.typography.titleMedium)
            Text(
                "Means over each set's counted reps; ± is the standard deviation across them. Form rows are the mean " +
                    "compensation as a share of the wearable's form limit." + if (showChange) " Change = set 2 − set 1." else "",
                style = MaterialTheme.typography.bodySmall,
                color = muted,
            )
            // A plan can have more sets than fit side by side.
            columns.indices.chunked(SETS_PER_TABLE).forEach { shown ->
                val withChange = showChange && 0 in shown
                Row {
                    Text("Measure", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1.5f))
                    shown.map { columns[it] }.forEach { Text("Set $it", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f)) }
                    if (withChange) Text("Change", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(0.9f))
                }
                HorizontalDivider()
                rows.forEach { row ->
                    val spoken = row.label + ": " + shown.joinToString(", ") { i ->
                        "set ${columns[i]} ${row.cells[i].value}" + (row.cells[i].spread?.let { " $it" } ?: "")
                    } + (row.change?.takeIf { withChange }?.let { ", change $it" } ?: "")
                    Row(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spoken }) {
                        Text(row.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1.5f))
                        shown.map { row.cells[it] }.forEach { cell ->
                            Column(Modifier.weight(1f)) {
                                Text(cell.value, style = MaterialTheme.typography.bodyMedium)
                                cell.spread?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = muted) }
                            }
                        }
                        if (withChange) Text(row.change ?: "—", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(0.9f))
                    }
                }
            }
        }
    }
}

// --- Raw EMG (clinician's session page) --------------------------------------------------------

/**
 * The raw muscle signal of a session, fetched only when the clinician asks for it. [recordings]
 * are the files the server links to the session; [state] is the app's one raw-EMG slot, which may
 * hold another session's data.
 */
@Composable
fun RawEmgCard(data: SessionWithReps, recordings: List<SessionRecording>, state: RawEmgState, onLoad: () -> Unit) {
    val id = data.session.id
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    ReBandCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Raw EMG over time", style = MaterialTheme.typography.titleMedium)
            when {
                recordings.isEmpty() -> Text(
                    "No raw recording is linked to this session. Sessions uploaded before recordings were linked, or " +
                        "recorded while the raw capture could not run, have none.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = muted,
                )
                state is RawEmgState.Loading && state.sessionId == id -> LoadingBlock("Downloading raw EMG…")
                state is RawEmgState.Failed && state.sessionId == id -> {
                    MessageBanner(state.message, isError = true)
                    OutlineAction("Try again", Teal, onLoad, Modifier.fillMaxWidth())
                }
                state is RawEmgState.Ready && state.sessionId == id -> {
                    val timeline = state.timeline
                    if (timeline != null) {
                        RawEmgChart(timeline)
                        Text(
                            "Line: the muscle signal" + (if (timeline.percentMvc) ", as a share of that arm's maximum squeeze" else "") +
                                ". Shaded spans: the counted reps, from start to end. Vertical lines: where a new recording " +
                                "begins. Pinch to zoom, drag sideways to move.",
                            style = MaterialTheme.typography.bodySmall,
                            color = muted,
                        )
                    } else {
                        Text("None of this session's raw recordings can be shown.", style = MaterialTheme.typography.bodyMedium)
                    }
                    state.notes.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = Orange) }
                    OutlineAction("Download again", Teal, onLoad, Modifier.fillMaxWidth())
                }
                else -> {
                    Text(
                        recordings.joinToString(", ") { RawEmgLoader.setName(it) } + ". Downloaded from the server when you " +
                            "ask for it, and not kept on this phone.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = muted,
                    )
                    OutlineAction("Load raw EMG", Teal, onLoad, Modifier.fillMaxWidth())
                }
            }
        }
    }
}

// --- CSV export --------------------------------------------------------------------------------

/** Writes the per-rep CSV of [sessions] to the cache and opens the share sheet for it. */
@Composable
fun ExportCsvAction(label: String, sessions: List<SessionWithReps>, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        error?.let { MessageBanner(it, isError = true, onDismiss = { error = null }) }
        OutlineAction(
            label,
            Teal,
            {
                busy = true
                error = null
                scope.launch {
                    try {
                        val uri = withContext(Dispatchers.IO) {
                            CsvExport.write(context.applicationContext, SessionCsv.fileName(sessions), SessionCsv.of(sessions))
                        }
                        context.startActivity(CsvExport.shareIntent(uri, "ReBand session data"))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        error = "Couldn't export the data. Please try again."
                    } finally {
                        busy = false
                    }
                }
            },
            Modifier.fillMaxWidth(),
            enabled = sessions.any { it.reps.isNotEmpty() },
            loading = busy,
            icon = ReBandIcons.Share,
        )
    }
}

/** CSV files handed to other apps: written to the cache only, and shared through the FileProvider. */
object CsvExport {
    private const val DIRECTORY = "exports"
    private const val KEEP_MILLIS = 60 * 60 * 1000L

    /** Call it on an IO dispatcher. Exports older than an hour are removed first. */
    fun write(context: Context, fileName: String, csv: String): Uri {
        val directory = File(context.cacheDir, DIRECTORY)
        check(directory.isDirectory || directory.mkdirs()) { "Cannot create the export folder" }
        val expired = System.currentTimeMillis() - KEEP_MILLIS
        directory.listFiles()?.filter { it.lastModified() < expired }?.forEach { it.delete() }
        val file = File(directory, fileName)
        file.writeText(csv, Charsets.UTF_8)
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }

    /** The share sheet for [uri], with read access for whichever app is chosen. */
    fun shareIntent(uri: Uri, title: String): Intent {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            clipData = ClipData.newRawUri(title, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, "Export CSV")
    }
}
