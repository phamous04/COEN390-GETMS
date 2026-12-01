package com.example.app.navigation

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.navArgument
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.app.data.RestoreState
import com.example.app.data.remote.AccountInfo
import com.example.app.data.remote.AccountRole
import com.example.app.ui.components.ReBandIcons
import com.example.app.ui.pairing.AccountLoadErrorScreen
import com.example.app.ui.pairing.AccountState
import com.example.app.ui.pairing.AccountViewModel
import com.example.app.ui.pairing.ClinicianAccountScreen
import com.example.app.ui.pairing.ClinicianCodeScreen
import com.example.app.ui.pairing.ClinicianDashboardScreen
import com.example.app.ui.pairing.ClinicianHistoryViewModel
import com.example.app.ui.pairing.ClinicianPatientHistory
import com.example.app.ui.pairing.ClinicianSessionDetail
import com.example.app.ui.pairing.ClinicianViewModel
import com.example.app.ui.pairing.ConfirmClinicianScreen
import com.example.app.ui.pairing.ConnectedPatientsScreen
import com.example.app.ui.pairing.EditNameDialog
import com.example.app.ui.pairing.EnterClinicianCodeScreen
import com.example.app.ui.pairing.MyClinicianScreen
import com.example.app.ui.pairing.PatientClinicianViewModel
import com.example.app.ui.pairing.PatientProgressScreen
import com.example.app.ui.pairing.PendingVerificationScreen
import com.example.app.ui.pairing.ReconnectionRequestsScreen
import com.example.app.ui.pairing.RehabPlanSection
import com.example.app.ui.onboarding.OnboardingScreen
import com.example.app.ui.onboarding.OnboardingState
import com.example.app.ui.onboarding.OnboardingViewModel
import com.example.app.ui.onboarding.WearableGuideScreen
import com.example.app.ui.screens.AuthState
import com.example.app.ui.screens.AuthViewModel
import com.example.app.ui.BleSensorScreen
import com.example.app.ui.screens.DeviceScanScreen
import com.example.app.ui.screens.ExercisesScreen
import com.example.app.ui.screens.HistoryViewModel
import com.example.app.ui.exercise.ExerciseFlowScreen
import com.example.app.ui.exercise.ExerciseViewModel
import com.example.app.ui.exercise.HealthyArmState
import com.example.app.ui.exercise.INTRO_REPS_PER_SET
import com.example.app.ui.history.PatientHistoryScreen
import com.example.app.ui.history.PatientSessionReviewScreen
import com.example.app.ui.screens.HomeScreen
import com.example.app.ui.screens.LoadingScreen
import com.example.app.ui.screens.LoginRole
import com.example.app.ui.screens.LoginScreen
import com.example.app.ui.screens.SettingsScreen
import com.example.app.ui.screens.SignUpScreen
import com.example.app.ui.screens.WearableViewModel
import com.example.app.ui.theme.Teal
import com.example.app.ui.theme.TealLight

object Routes {
    const val LOGIN = "login"
    const val SIGNUP = "signup"
    const val HOME = "home"
    const val EXERCISES = "exercises"
    const val HISTORY = "history"
    const val SETTINGS = "settings"
    const val DEVICES = "devices"
    // Teammates' developer sensor screen (no longer linked from Home).
    const val SENSOR = "sensor"
    // Bicep Curl workflow: reference, calibration, recording, patient review.
    const val EXERCISE_FLOW = "exercise/bicep-curl"
    // First-run walkthrough, and its wearable pages again from Settings.
    const val ONBOARDING = "onboarding"
    const val WEARABLE_GUIDE = "wearable-guide"
    const val SESSION = "history/session/{sessionId}"
    fun session(sessionId: String) = "history/session/$sessionId"

    // Patient: clinician pairing
    const val MY_CLINICIAN = "patient/clinician"
    const val ENTER_CLINICIAN_CODE = "patient/clinician/code"
    const val CONFIRM_CLINICIAN = "patient/clinician/confirm"

    // Verified clinician
    const val CLINICIAN_DASHBOARD = "clinician/dashboard"
    const val CLINICIAN_PATIENTS = "clinician/patients"
    const val CLINICIAN_CODE = "clinician/code"
    const val CLINICIAN_ACCOUNT = "clinician/account"
    const val CLINICIAN_REQUESTS = "clinician/requests"
    const val CLINICIAN_PATIENT = "clinician/patient/{patientId}"
    fun clinicianPatient(patientId: String) = "clinician/patient/$patientId"
    const val CLINICIAN_SESSION = "clinician/patient/{patientId}/session/{sessionId}"
    fun clinicianSession(patientId: String, sessionId: String) = "clinician/patient/$patientId/session/$sessionId"
}

/**
 * Back from a screen's own buttons. A second quick tap still reaches the screen that is closing;
 * popping the start screen as well would leave the app blank.
 */
private fun NavController.goBack() {
    if (previousBackStackEntry != null) popBackStack()
}

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab(Routes.HOME, "Home", ReBandIcons.Home),
    Tab(Routes.EXERCISES, "Exercises", ReBandIcons.Exercises),
    Tab(Routes.HISTORY, "History", ReBandIcons.History),
    Tab(Routes.SETTINGS, "Settings", ReBandIcons.Settings),
)

private val clinicianTabs = listOf(
    Tab(Routes.CLINICIAN_DASHBOARD, "Dashboard", ReBandIcons.Dashboard),
    Tab(Routes.CLINICIAN_PATIENTS, "Patients", ReBandIcons.People),
    Tab(Routes.CLINICIAN_CODE, "My code", ReBandIcons.Key),
    Tab(Routes.CLINICIAN_ACCOUNT, "Account", ReBandIcons.Person),
)

/** Shows the login flow or the main app depending on the Supabase session. */
@Composable
fun AppNavHost(authViewModel: AuthViewModel = viewModel()) {
    val state by authViewModel.state.collectAsState()
    when (val current = state) {
        AuthState.Loading -> LoadingScreen()
        AuthState.SignedOut -> AuthNavHost(authViewModel)
        is AuthState.SignedIn -> SignedInRoot(current.email, current.userId, current.authenticated, authViewModel)
    }
}

/**
 * Picks patient or clinician screens from the backend-verified account type. Clinician screens
 * are shown only for a verified clinician; if the type can't be loaded (e.g. offline), the user
 * may continue with the patient experience, which grants no clinician access.
 */
@Composable
private fun SignedInRoot(email: String?, userId: String?, authenticated: Boolean, authViewModel: AuthViewModel) {
    val accountViewModel: AccountViewModel = viewModel(key = "account-$email")
    val accountState by accountViewModel.state.collectAsState()
    val busy by authViewModel.busy.collectAsState()
    val logoutError by authViewModel.error.collectAsState()
    val savingName by accountViewModel.savingName.collectAsState()
    val nameError by accountViewModel.nameError.collectAsState()
    val expectedRole by authViewModel.expectedRole.collectAsState()
    var continueWithoutAccount by rememberSaveable(email) { mutableStateOf(false) }
    var editingName by remember { mutableStateOf(false) }
    val onEditName = { editingName = true }

    // Signed in from the saved session before it could be refreshed (offline or slow start-up),
    // the account lookup fails. Repeat it once when the session is live again, unless the patient
    // already chose "Continue to exercises", where a reload would interrupt them.
    var retryWhenLive by remember { mutableStateOf(!authenticated) }
    LaunchedEffect(authenticated, accountState) {
        if (!authenticated) {
            retryWhenLive = true
        } else if (retryWhenLive && accountState is AccountState.Failed && !continueWithoutAccount) {
            retryWhenLive = false
            accountViewModel.load()
        }
    }

    when (val state = accountState) {
        AccountState.Loading -> LoadingScreen()
        is AccountState.Failed ->
            if (continueWithoutAccount) {
                MainNavHost(email, userId, authViewModel, account = null, onEditName = onEditName)
            } else {
                AccountLoadErrorScreen(
                    state.message,
                    onRetry = accountViewModel::load,
                    onContinue = { continueWithoutAccount = true },
                    onLogout = authViewModel::signOut,
                    logoutError = logoutError,
                )
            }
        is AccountState.Ready -> {
            // A fresh login must match the Patient/Clinician toggle; restored sessions skip this.
            val actual = if (state.account.role == AccountRole.Patient) LoginRole.Patient else LoginRole.Clinician
            when (expectedRole) {
                null -> SignedInContent(state, email, userId, authViewModel, accountViewModel, busy, onEditName)
                actual -> {
                    LaunchedEffect(Unit) { authViewModel.confirmRole() }
                    SignedInContent(state, email, userId, authViewModel, accountViewModel, busy, onEditName)
                }
                else -> {
                    LaunchedEffect(Unit) { authViewModel.rejectRole(actual) }
                    LoadingScreen()
                }
            }
        }
    }

    if (editingName) {
        EditNameDialog(
            current = (accountState as? AccountState.Ready)?.account?.fullName,
            saving = savingName,
            error = nameError,
            onSave = { name -> accountViewModel.saveName(name) { editingName = false } },
            onDismiss = {
                editingName = false
                accountViewModel.clearNameError()
            },
        )
    }
}

@Composable
private fun SignedInContent(
    state: AccountState.Ready,
    email: String?,
    userId: String?,
    authViewModel: AuthViewModel,
    accountViewModel: AccountViewModel,
    busy: Boolean,
    onEditName: () -> Unit,
) {
    val logoutError by authViewModel.error.collectAsState()
    when (state.account.role) {
        AccountRole.Patient -> MainNavHost(email, userId, authViewModel, state.account, onEditName)
        AccountRole.VerifiedClinician -> ClinicianNavHost(state.account, authViewModel, onEditName)
        AccountRole.PendingClinician -> PendingVerificationScreen(
            state.account,
            busy = busy,
            onRefresh = accountViewModel::load,
            onEditName = onEditName,
            onLogout = authViewModel::signOut,
            error = logoutError,
        )
    }
}

@Composable
private fun AuthNavHost(authViewModel: AuthViewModel) {
    val nav = rememberNavController()
    NavHost(navController = nav, startDestination = Routes.LOGIN) {
        composable(Routes.LOGIN) {
            LoginScreen(authViewModel, onCreateAccount = { nav.navigate(Routes.SIGNUP) })
        }
        composable(Routes.SIGNUP) {
            SignUpScreen(authViewModel, onBackToLogin = { nav.goBack() })
        }
    }
}

@Composable
private fun MainNavHost(
    email: String?,
    userId: String?,
    authViewModel: AuthViewModel,
    account: AccountInfo?,
    onEditName: () -> Unit,
) {
    // Sessions are stored per patient; the id comes from the backend account, or from the auth
    // session when the account type could not be loaded (also offline, from the saved session).
    val patientId = account?.userId ?: userId
    // Only for an account known to be a patient's. Decided before Home is drawn, so a new patient
    // doesn't see it flash by first.
    val onboarding: OnboardingViewModel = viewModel(key = "onboarding-$patientId")
    val onboardingCheck by onboarding.state.collectAsState()
    val onboardingState = if (account == null) OnboardingState.Hidden else onboardingCheck
    LaunchedEffect(account?.userId) { account?.let { onboarding.bind(it.userId) } }
    if (onboardingState == OnboardingState.Checking) {
        LoadingScreen()
        return
    }

    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route
    val busy by authViewModel.busy.collectAsState()
    val error by authViewModel.error.collectAsState()
    // Activity-scoped, so Home, Settings and the scanner all read the same wearable state.
    val wearableViewModel: WearableViewModel = viewModel()
    val wearable by wearableViewModel.uiState.collectAsState()
    val fullScreen = currentRoute in setOf(
        Routes.DEVICES, Routes.SENSOR, Routes.EXERCISE_FLOW, Routes.ENTER_CLINICIAN_CODE, Routes.CONFIRM_CLINICIAN,
        Routes.ONBOARDING, Routes.WEARABLE_GUIDE,
    )
    // Activity-scoped so the flow survives a trip to the device scanner (e.g. to reconnect mid-set).
    val exercise: ExerciseViewModel = viewModel(key = "exercise-$patientId")
    val history: HistoryViewModel = viewModel(key = "history-$patientId")
    LaunchedEffect(patientId) {
        if (patientId != null) {
            exercise.bind(patientId)
            history.bind(patientId)
        }
    }
    val historyList by history.history.collectAsState()
    val weekly by history.weekly.collectAsState()
    val goal by history.goal.collectAsState()
    val plannedReps by history.plannedReps.collectAsState()
    val exerciseState by exercise.state.collectAsState()
    val healthyArmSaved = exerciseState.healthyArm is HealthyArmState.Saved
    val sensorRecordings by history.recordings.collectAsState()
    val restoreState by history.restoreState.collectAsState()
    val refreshing by history.refreshing.collectAsState()
    val syncStatus by history.syncStatus.collectAsState()
    val startExercise = { if (wearable.canStartExercise && patientId != null) nav.navigate(Routes.EXERCISE_FLOW) { launchSingleTop = true } }
    val openTab = { route: String ->
        nav.navigate(route) {
            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            this.restoreState = true
        }
    }
    // Once per app start, and never on top of something the patient has already opened.
    var walkthroughOpened by rememberSaveable(patientId) { mutableStateOf(false) }
    LaunchedEffect(onboardingState, currentRoute) {
        if (onboardingState is OnboardingState.Show && !walkthroughOpened && currentRoute == Routes.HOME) {
            walkthroughOpened = true
            nav.navigate(Routes.ONBOARDING) { launchSingleTop = true }
        }
    }
    // Created here, outside the NavHost, so the My Clinician, Enter Code and Confirm screens share
    // one instance. Inside a composable() route, viewModel() would be scoped to that screen alone.
    val pairing: PatientClinicianViewModel = viewModel(key = "patient-clinician-$email")

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (!fullScreen) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    tabs.forEach { tab ->
                        NavigationBarItem(
                            selected = currentRoute == tab.route,
                            onClick = {
                                nav.navigate(tab.route) {
                                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    this.restoreState = true
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { Text(tab.label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Teal,
                                selectedTextColor = Teal,
                                indicatorColor = TealLight,
                            ),
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(navController = nav, startDestination = Routes.HOME, modifier = Modifier.padding(padding)) {
            composable(Routes.HOME) {
                // Also when the app comes back to the front: the clinician may have changed the plan.
                LifecycleResumeEffect(patientId) {
                    history.refreshPlans()
                    onPauseOrDispose {}
                }
                HomeScreen(
                    fullName = account?.fullName,
                    wearable = wearable,
                    history = historyList,
                    restore = restoreState,
                    goal = goal,
                    weekly = weekly,
                    onConnectWearable = { nav.navigate(Routes.DEVICES) },
                    onStartExercise = startExercise,
                    onRetryHistory = history::refresh,
                )
            }
            composable(Routes.EXERCISES) {
                ExercisesScreen(
                    canStart = wearable.canStartExercise && patientId != null,
                    onStartBicepCurl = startExercise,
                    onConnectWearable = { nav.navigate(Routes.DEVICES) },
                    plannedReps = plannedReps,
                    setLength = wearable.deviceStatus?.targetReps ?: INTRO_REPS_PER_SET,
                )
            }
            composable(Routes.HISTORY) {
                PatientHistoryScreen(
                    historyList,
                    recordings = sensorRecordings,
                    restore = restoreState,
                    refreshing = refreshing,
                    onRefresh = history::refresh,
                    onOpenSession = { nav.navigate(Routes.session(it)) },
                    onStartExercise = { openTab(Routes.EXERCISES) },
                )
            }
            composable(
                Routes.SESSION,
                arguments = listOf(navArgument("sessionId") { type = NavType.StringType }),
            ) { entry ->
                val sessionId = entry.arguments?.getString("sessionId").orEmpty()
                val flow = remember(sessionId, patientId) { history.session(sessionId) }
                val previous = remember(sessionId, patientId) { history.previousSession(sessionId) }
                PatientSessionReviewScreen(flow, previous, onBack = { nav.goBack() })
            }
            composable(Routes.EXERCISE_FLOW) {
                ExerciseFlowScreen(
                    viewModel = exercise,
                    savedSession = history::session,
                    previousSession = history::previousSession,
                    onConnectWearable = { nav.navigate(Routes.DEVICES) },
                    onExit = { nav.goBack() },
                )
            }
            composable(Routes.SETTINGS) {
                SettingsScreen(
                    email,
                    busy = busy,
                    error = error,
                    wearable = wearable,
                    fullName = account?.fullName,
                    sessionsWaiting = historyList?.count { !it.session.synced } ?: 0,
                    syncing = refreshing || syncStatus.running,
                    syncError = syncStatus.lastError ?: (restoreState as? RestoreState.Failed)?.message,
                    onSyncNow = history::refresh,
                    onEditName = onEditName,
                    onOpenMyClinician = { nav.navigate(Routes.MY_CLINICIAN) },
                    onConnectWearable = { nav.navigate(Routes.DEVICES) },
                    onDisconnectWearable = wearableViewModel::disconnect,
                    onOpenWearableGuide = { nav.navigate(Routes.WEARABLE_GUIDE) },
                    onLogout = {
                        wearableViewModel.disconnect()
                        authViewModel.signOut()
                    },
                )
            }
            composable(Routes.ONBOARDING) {
                // Where the patient left off when it opens; afterwards the screen keeps its own page.
                val startPage = remember { (onboardingState as? OnboardingState.Show)?.page ?: 0 }
                OnboardingScreen(
                    startPage = startPage,
                    wearable = wearable,
                    healthyArmSaved = healthyArmSaved,
                    onPageChange = onboarding::savePage,
                    onConnectWearable = { nav.navigate(Routes.DEVICES) },
                    onStartExercise = {
                        onboarding.complete()
                        nav.navigate(Routes.EXERCISE_FLOW) { popUpTo(Routes.ONBOARDING) { inclusive = true } }
                    },
                    onFinish = {
                        onboarding.complete()
                        nav.goBack()
                    },
                    onExit = { nav.goBack() },
                )
            }
            composable(Routes.WEARABLE_GUIDE) {
                WearableGuideScreen(
                    wearable = wearable,
                    healthyArmSaved = healthyArmSaved,
                    onConnectWearable = { nav.navigate(Routes.DEVICES) },
                    onExit = { nav.goBack() },
                )
            }
            composable(Routes.DEVICES) { DeviceScanScreen(wearableViewModel, onBack = { nav.goBack() }) }
            composable(Routes.SENSOR) { BleSensorScreen(onBack = { nav.goBack() }) }
            composable(Routes.MY_CLINICIAN) {
                LaunchedEffect(Unit) { pairing.refresh() }
                MyClinicianScreen(
                    pairing,
                    onBack = { nav.goBack() },
                    onLinkClinician = {
                        pairing.startLinking()
                        nav.navigate(Routes.ENTER_CLINICIAN_CODE)
                    },
                )
            }
            composable(Routes.ENTER_CLINICIAN_CODE) {
                EnterClinicianCodeScreen(
                    pairing,
                    onBack = { nav.goBack() },
                    onFound = { nav.navigate(Routes.CONFIRM_CLINICIAN) },
                )
            }
            composable(Routes.CONFIRM_CLINICIAN) {
                ConfirmClinicianScreen(
                    pairing,
                    onCancel = { nav.goBack() },
                    onDone = { nav.popBackStack(Routes.MY_CLINICIAN, inclusive = false) },
                )
            }
        }
    }
}

/** Screens for a backend-verified clinician. Every list is re-read from the server on open. */
@Composable
private fun ClinicianNavHost(account: AccountInfo, authViewModel: AuthViewModel, onEditName: () -> Unit) {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route
    val busy by authViewModel.busy.collectAsState()
    val clinician: ClinicianViewModel = viewModel(key = "clinician-${account.userId}")
    val clinicianHistory: ClinicianHistoryViewModel = viewModel(key = "clinician-history-${account.userId}")
    val activity by clinicianHistory.activity.collectAsState()
    val openPatient = { patientId: String -> nav.navigate(Routes.clinicianPatient(patientId)) }
    val openTab = { route: String ->
        nav.navigate(route) {
            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            this.restoreState = true
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (currentRoute != Routes.CLINICIAN_PATIENT && currentRoute != Routes.CLINICIAN_SESSION) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    clinicianTabs.forEach { tab ->
                        NavigationBarItem(
                            selected = currentRoute == tab.route,
                            onClick = { openTab(tab.route) },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { Text(tab.label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Teal,
                                selectedTextColor = Teal,
                                indicatorColor = TealLight,
                            ),
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(navController = nav, startDestination = Routes.CLINICIAN_DASHBOARD, modifier = Modifier.padding(padding)) {
            composable(Routes.CLINICIAN_DASHBOARD) {
                LaunchedEffect(Unit) {
                    clinician.refresh()
                    clinicianHistory.refreshActivity()
                }
                ClinicianDashboardScreen(
                    account,
                    clinician,
                    onOpenCode = { openTab(Routes.CLINICIAN_CODE) },
                    onOpenPatients = { openTab(Routes.CLINICIAN_PATIENTS) },
                    onOpenRequests = { nav.navigate(Routes.CLINICIAN_REQUESTS) },
                    onOpenPatient = openPatient,
                    onEditName = onEditName,
                    activity = activity,
                )
            }
            composable(Routes.CLINICIAN_PATIENTS) {
                LaunchedEffect(Unit) {
                    clinician.refresh()
                    clinicianHistory.refreshActivity()
                }
                ConnectedPatientsScreen(clinician, onOpenPatient = openPatient, onOpenCode = { openTab(Routes.CLINICIAN_CODE) }, activity = activity)
            }
            composable(Routes.CLINICIAN_CODE) {
                LaunchedEffect(Unit) { clinician.refresh() }
                ClinicianCodeScreen(clinician, onBack = null)
            }
            composable(Routes.CLINICIAN_ACCOUNT) {
                val logoutError by authViewModel.error.collectAsState()
                ClinicianAccountScreen(account, busy = busy, onEditName = onEditName, onLogout = authViewModel::signOut, error = logoutError)
            }
            composable(Routes.CLINICIAN_REQUESTS) {
                LaunchedEffect(Unit) { clinician.refresh() }
                ReconnectionRequestsScreen(clinician, onBack = { nav.goBack() })
            }
            composable(
                Routes.CLINICIAN_PATIENT,
                arguments = listOf(navArgument("patientId") { type = NavType.StringType }),
            ) { entry ->
                val patientId = entry.arguments?.getString("patientId").orEmpty()
                LaunchedEffect(patientId) { clinicianHistory.loadPatient(patientId) }
                PatientProgressScreen(
                    patientId = patientId,
                    viewModel = clinician,
                    onBack = { nav.goBack() },
                    plan = { RehabPlanSection(clinicianHistory, patientId) },
                    history = {
                        ClinicianPatientHistory(
                            clinicianHistory,
                            onOpenSession = { nav.navigate(Routes.clinicianSession(patientId, it)) },
                            onRetry = { clinicianHistory.loadPatient(patientId) },
                        )
                    },
                    onRemoved = clinicianHistory::forget,
                )
            }
            composable(
                Routes.CLINICIAN_SESSION,
                arguments = listOf(
                    navArgument("patientId") { type = NavType.StringType },
                    navArgument("sessionId") { type = NavType.StringType },
                ),
            ) { entry ->
                val patientId = entry.arguments?.getString("patientId").orEmpty()
                val sessionId = entry.arguments?.getString("sessionId").orEmpty()
                // Re-checked with the server on open, so revoked access shows nothing.
                LaunchedEffect(patientId, sessionId) { clinicianHistory.loadPatient(patientId) }
                ClinicianSessionDetail(clinicianHistory, patientId, sessionId, onBack = { nav.goBack() })
            }
        }
    }
}
