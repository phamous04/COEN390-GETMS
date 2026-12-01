package com.example.app.ui.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.app.ui.components.IconBadge
import com.example.app.ui.components.PrimaryButton
import com.example.app.ui.components.ReBandCard
import com.example.app.ui.components.ReBandIcons
import com.example.app.ui.components.ReBandLogo
import com.example.app.ui.components.WearableStatusCard
import com.example.app.ui.exercise.Arm
import com.example.app.ui.exercise.ArmArt
import com.example.app.ui.exercise.CurlAnimation
import com.example.app.ui.exercise.PageDots
import com.example.app.ui.exercise.PlacementPages
import com.example.app.ui.pairing.OutlineAction
import com.example.app.ui.screens.WearableStatus
import com.example.app.ui.screens.WearableUiState
import com.example.app.ui.theme.Orange
import com.example.app.ui.theme.Teal
import kotlinx.coroutines.launch

/** The pages in order. [inGuide]: also part of the wearable guide in Settings. */
internal enum class GuidePage(val title: String, val inGuide: Boolean) {
    WELCOME("Welcome to ReBand", false),
    WEAR("Put on your ReBand", true),
    CONNECT("Connect it", true),
    SIGNAL("Check the signal", true),
    HEALTHY_ARM("Measure your healthy arm", true),
    START("Your first session", false),
}

internal val WalkthroughPages = GuidePage.entries.toList()
internal val WearableGuidePages = GuidePage.entries.filter { it.inGuide }

/**
 * The first-run walkthrough. It only explains: the healthy arm is still measured once, by the
 * exercise flow. [startPage] is where the patient left off.
 */
@Composable
fun OnboardingScreen(
    startPage: Int,
    wearable: WearableUiState,
    healthyArmSaved: Boolean,
    onPageChange: (Int) -> Unit,
    onConnectWearable: () -> Unit,
    onStartExercise: () -> Unit,
    /** "Skip" or "Later": the walkthrough is over. */
    onFinish: () -> Unit,
    onExit: () -> Unit,
) {
    val pager = rememberPagerState(startPage.coerceIn(WalkthroughPages.indices)) { WalkthroughPages.size }
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.collect(onPageChange) }
    GuidePager(
        pages = WalkthroughPages,
        pager = pager,
        wearable = wearable,
        healthyArmSaved = healthyArmSaved,
        onConnectWearable = onConnectWearable,
        onExit = onExit,
        header = {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                TextButton(onClick = onFinish, modifier = Modifier.height(48.dp)) {
                    Text("Skip", style = MaterialTheme.typography.titleMedium, color = Teal)
                }
            }
        },
        lastPageActions = {
            if (wearable.canStartExercise) {
                PrimaryButton("Start exercise", onClick = onStartExercise, height = 64.dp)
            } else {
                PrimaryButton("Connect ReBand", onClick = onConnectWearable, height = 64.dp)
            }
            OutlineAction("Later", Teal, onFinish, Modifier.fillMaxWidth())
        },
    )
}

/** The wearable pages again, from Settings. It does not change the walkthrough. */
@Composable
fun WearableGuideScreen(
    wearable: WearableUiState,
    healthyArmSaved: Boolean,
    onConnectWearable: () -> Unit,
    onExit: () -> Unit,
) {
    val pager = rememberPagerState { WearableGuidePages.size }
    GuidePager(
        pages = WearableGuidePages,
        pager = pager,
        wearable = wearable,
        healthyArmSaved = healthyArmSaved,
        onConnectWearable = onConnectWearable,
        onExit = onExit,
        header = {
            IconButton(onClick = onExit, modifier = Modifier.size(48.dp)) {
                Icon(ReBandIcons.Back, contentDescription = "Back", tint = Teal)
            }
        },
        lastPageActions = { PrimaryButton("Done", onClick = onExit, height = 64.dp) },
    )
}

/** Swipeable pages with "Next" and "Back"; the system's back button goes one page back, then out. */
@Composable
private fun GuidePager(
    pages: List<GuidePage>,
    pager: PagerState,
    wearable: WearableUiState,
    healthyArmSaved: Boolean,
    onConnectWearable: () -> Unit,
    onExit: () -> Unit,
    header: @Composable () -> Unit,
    lastPageActions: @Composable () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val current = pager.currentPage
    fun goTo(page: Int) {
        scope.launch { pager.animateScrollToPage(page) }
    }
    BackHandler { if (current > 0) goTo(current - 1) else onExit() }

    Column(
        Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        header()
        HorizontalPager(pager, Modifier.fillMaxWidth().weight(1f), pageSpacing = 20.dp) { index ->
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
            ) {
                val page = pages[index]
                if (page == GuidePage.WELCOME) ReBandLogo(large = true)
                Text(
                    page.title,
                    style = MaterialTheme.typography.headlineMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { heading() },
                )
                when (page) {
                    GuidePage.WELCOME -> WelcomePage()
                    GuidePage.WEAR -> WearPage()
                    GuidePage.CONNECT -> ConnectPage(wearable, onConnectWearable)
                    GuidePage.SIGNAL -> SignalPage(wearable)
                    GuidePage.HEALTHY_ARM -> HealthyArmPage(healthyArmSaved)
                    GuidePage.START -> StartPage()
                }
            }
        }
        PageDots(current, pages.size)
        if (current == pages.lastIndex) {
            lastPageActions()
        } else {
            PrimaryButton("Next", onClick = { goTo(current + 1) }, height = 64.dp)
            // The space is kept on the first page, so the pages don't jump.
            Box(Modifier.fillMaxWidth().height(52.dp)) {
                if (current > 0) OutlineAction("Back", Teal, { goTo(current - 1) }, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun Line(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
}

/** An icon with a short title and at most one line under it. */
@Composable
private fun Point(icon: ImageVector, title: String, text: String? = null, tint: Color = Teal) {
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(36.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleLarge)
            text?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun WelcomePage() {
    Line("Exercise your arm at home, with a wearable that counts your curls.")
    Column(Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        Point(ReBandIcons.Exercises, "Exercise")
        Point(ReBandIcons.Streak, "Reach your weekly goal", tint = Orange)
        Point(ReBandIcons.Person, "Share your progress", "Only with a clinician you choose.")
    }
}

/** The pictures and placement of the exercise flow's guide (Android_app/art), all on one page. */
@Composable
private fun WearPage() {
    PlacementPages.forEach { page ->
        Row(
            Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ArmArt(page.art, Arm.RIGHT, contentDescription = page.describe("arm"), Modifier.size(116.dp))
            Column(Modifier.weight(1f)) {
                Text(page.title, style = MaterialTheme.typography.titleMedium)
                Text(page.short, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun ConnectPage(wearable: WearableUiState, onConnect: () -> Unit) {
    IconBadge(ReBandIcons.Bluetooth, size = 120.dp)
    Line("Turn on your ReBand and keep it near your phone.")
    WearableStatusCard(wearable, simple = true)
    if (!wearable.canStartExercise && wearable.status != WearableStatus.Connecting) {
        OutlineAction(if (wearable.needsReconnect) "Reconnect" else "Connect now", Teal, onConnect, Modifier.fillMaxWidth())
    }
}

@Composable
private fun SignalPage(wearable: WearableUiState) {
    Line("Your ReBand checks your muscle signal each time you calibrate.")
    ReBandCard {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Point(ReBandIcons.Bluetooth, "Connected", "Your phone and ReBand are linked.")
            Point(ReBandIcons.MuscleSignal, "Good", "You're ready to exercise.")
            Point(ReBandIcons.Warning, "Weak", "Check the sensor, then calibrate again.", tint = Orange)
            Point(ReBandIcons.Warning, "Check band placement", "Move the sensor, then calibrate again.", tint = Orange)
        }
    }
    if (wearable.canStartExercise) WearableStatusCard(wearable, simple = true)
}

@Composable
private fun HealthyArmPage(saved: Boolean) {
    if (saved) {
        Icon(ReBandIcons.CheckCircle, contentDescription = null, tint = Teal, modifier = Modifier.size(96.dp))
        Line("Your healthy arm is already saved. You don't need to measure it again.")
        return
    }
    Line("You do this once, at the start of your first session. The app guides you.")
    ReBandCard {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Point(ReBandIcons.Person, "Relax", "Let your arm hang down.")
            Point(ReBandIcons.Range, "Curl and hold")
            Point(ReBandIcons.MuscleSignal, "Squeeze", "As hard as you can.")
            Point(ReBandIcons.Exercises, "Do one slow curl")
        }
    }
    Line("Then you move your ReBand to the arm you exercise.")
}

@Composable
private fun StartPage() {
    CurlAnimation(Arm.RIGHT, frame = 220.dp)
    Line("Curl slowly, all the way up and down.")
}
