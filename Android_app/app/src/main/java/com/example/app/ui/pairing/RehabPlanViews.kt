package com.example.app.ui.pairing

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.app.data.GoalProgress
import com.example.app.data.PlanLimits
import com.example.app.data.WeekProgress
import com.example.app.data.local.RehabPlanEntity
import com.example.app.ui.components.PrimaryButton
import com.example.app.ui.components.ReBandCard
import com.example.app.ui.history.InfoRow
import com.example.app.ui.history.formatSessionDate
import com.example.app.ui.theme.Teal
import com.example.app.ui.theme.TealLight
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.WeekFields

/** How many finished weeks the clinician sees under the current one. */
private const val EARLIER_WEEKS = 4

/** The clinician's section for one connected patient: the plan, and how the patient follows it. */
@Composable
fun RehabPlanSection(viewModel: ClinicianHistoryViewModel, patientId: String) {
    val plan by viewModel.plan.collectAsState()
    val sessions by viewModel.sessions.collectAsState()
    RehabPlanContent(
        // Never another patient's plan, e.g. while the next patient's is still loading.
        state = if (plan.patientId == patientId) plan else PatientPlanState(patientId),
        sessions = sessions,
        onSave = viewModel::savePlan,
        onRetry = { viewModel.loadPatient(patientId) },
    )
}

/** Draws the section from [state]; no ViewModel needed (used by previews). */
@Composable
internal fun RehabPlanContent(
    state: PatientPlanState,
    sessions: PatientSessionsState,
    onSave: (patientId: String, sessionsPerWeek: Int, repsPerSession: Int, onSaved: () -> Unit) -> Unit,
    onRetry: () -> Unit,
    startEditing: Boolean = false,
) {
    val plans = state.plans
    var editing by rememberSaveable(state.patientId) { mutableStateOf(startEditing) }
    ReBandCard {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Rehabilitation Plan", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            if (plans == null) {
                if (state.error != null) ErrorBlock(state.error, onRetry) else LoadingBlock("Loading plan…")
                return@Column
            }
            val active = GoalProgress.activePlan(plans)
            if (editing) {
                PlanForm(
                    active,
                    state,
                    onSave = { perWeek, perSession -> onSave(state.patientId, perWeek, perSession) { editing = false } },
                    onCancel = { editing = false },
                )
            } else if (active == null) {
                Text(
                    "No plan yet. Until you create one, the patient sees a default activity goal.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                PrimaryButton("Create plan", onClick = { editing = true })
            } else {
                InfoRow("Sessions per week", "${active.sessionsPerWeek}")
                InfoRow("Repetitions per session", "${active.repsPerSession}")
                InfoRow("Weekly repetition target", "${active.repsPerWeek}")
                InfoRow("In effect since", formatSessionDate(active.effectiveFromMillis))
                OutlineAction("Edit plan", Teal, { editing = true }, Modifier.fillMaxWidth())
            }
            if (active != null) PlanProgress(plans, sessions)
        }
    }
}

/** A number in [range], or null. */
private fun parse(text: String, range: IntRange): Int? = text.toIntOrNull()?.takeIf { it in range }

@Composable
private fun PlanForm(
    active: RehabPlanEntity?,
    state: PatientPlanState,
    onSave: (sessionsPerWeek: Int, repsPerSession: Int) -> Unit,
    onCancel: () -> Unit,
) {
    val sessionRange = 1..PlanLimits.MAX_SESSIONS
    val repRange = 1..PlanLimits.MAX_REPS
    var sessionText by rememberSaveable(state.patientId) { mutableStateOf(active?.sessionsPerWeek?.toString().orEmpty()) }
    var repText by rememberSaveable(state.patientId) { mutableStateOf(active?.repsPerSession?.toString().orEmpty()) }
    val perWeek = parse(sessionText, sessionRange)
    val perSession = parse(repText, repRange)

    NumberField("Sessions per week", sessionText, sessionRange, enabled = !state.saving) { sessionText = it }
    NumberField("Repetitions per session", repText, repRange, enabled = !state.saving) { repText = it }
    InfoRow("Weekly repetition target", if (perWeek != null && perSession != null) "${perWeek * perSession}" else "—")
    Text(
        "Applies to the current week and later. Finished weeks keep the goal they had.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    state.error?.let { MessageBanner(it, isError = true) }
    PrimaryButton(
        "Save plan",
        onClick = { if (perWeek != null && perSession != null) onSave(perWeek, perSession) },
        enabled = perWeek != null && perSession != null,
        loading = state.saving,
    )
    OutlineAction("Cancel", Teal, onCancel, Modifier.fillMaxWidth(), enabled = !state.saving)
}

@Composable
private fun NumberField(label: String, value: String, range: IntRange, enabled: Boolean, onChange: (String) -> Unit) {
    val invalid = value.isNotEmpty() && parse(value, range) == null
    OutlinedTextField(
        value = value,
        // Digits only, so a sign or a decimal point can't be typed or pasted.
        onValueChange = { text -> onChange(text.filter { it in '0'..'9' }.take(3)) },
        label = { Text(label) },
        supportingText = { Text("${range.first} to ${range.last}") },
        isError = invalid,
        enabled = enabled,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        shape = RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Teal, focusedLabelColor = Teal, cursorColor = Teal),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** This week against the plan, and the finished weeks that had one. */
@Composable
private fun PlanProgress(plans: List<RehabPlanEntity>, sessions: PatientSessionsState) {
    val locale = LocalConfiguration.current.locales[0]
    // Loading, errors and "no access" are already shown by the exercise history below.
    val saved = (sessions as? PatientSessionsState.Ok)?.takeIf { it.patientId == plans.first().patientId } ?: return
    val progress = remember(plans, saved, locale) {
        val zone = ZoneId.systemDefault()
        GoalProgress.compute(saved.sessions, plans, LocalDate.now(zone), zone, WeekFields.of(locale).firstDayOfWeek)
    }
    val week = progress.week
    HorizontalDivider()
    Text("This week", style = MaterialTheme.typography.titleMedium)
    InfoRow("Sessions completed", "${week.totals.completedSessions} of ${week.goal.sessions}")
    InfoRow("Repetitions completed", "${week.totals.reps} of ${week.goal.reps}")
    InfoRow("Weekly goal", "${week.percent}%" + if (week.achieved) " · Achieved" else "")
    LinearProgressIndicator(
        progress = { week.fraction },
        modifier = Modifier.fillMaxWidth().height(10.dp),
        color = Teal,
        trackColor = TealLight,
        gapSize = 0.dp,
        drawStopIndicator = {},
    )
    InfoRow("Weeks in a row with the goal achieved", "${progress.streakWeeks}")

    // A week on the default goal says nothing about how the plan was followed.
    val earlier = progress.earlier.filter { it.goal.prescribed }.take(EARLIER_WEEKS)
    if (earlier.isNotEmpty()) {
        HorizontalDivider()
        Text("Earlier weeks on a plan", style = MaterialTheme.typography.titleMedium)
        val day = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
        earlier.forEach { EarlierWeek(it, "Week of ${it.weekStart.format(day)}") }
    }
    Text(
        "Sessions count once the patient's phone has uploaded them. Repetitions include those of interrupted sessions. " +
            "Sessions and repetitions each make up half of the weekly percentage.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun EarlierWeek(week: WeekProgress, title: String) {
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        InfoRow(title, if (week.achieved) "Achieved" else "${week.percent}%")
        Text(
            "${week.totals.completedSessions} of ${week.goal.sessions} sessions · ${week.totals.reps} of ${week.goal.reps} repetitions",
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}
