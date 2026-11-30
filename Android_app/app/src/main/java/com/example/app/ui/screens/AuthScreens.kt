package com.example.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.app.ui.components.PrimaryButton
import com.example.app.ui.components.ReBandLogo
import com.example.app.ui.theme.Orange
import com.example.app.ui.theme.Teal
import com.example.app.ui.theme.TealLight

@Composable
fun LoginScreen(viewModel: AuthViewModel, onCreateAccount: () -> Unit) {
    LoginContent(
        state = viewModel.formState(),
        onSelectRole = viewModel::selectRole,
        onLogin = viewModel::signIn,
        onCreateAccount = {
            viewModel.clearMessages()
            onCreateAccount()
        },
    )
}

/** What login and sign-up show. The app fills it from [AuthViewModel]; previews fill it with sample values. */
internal data class AuthFormState(
    val role: LoginRole = LoginRole.Patient,
    val busy: Boolean = false,
    val error: String? = null,
    val info: String? = null,
    val configured: Boolean = true,
)

@Composable
private fun AuthViewModel.formState(): AuthFormState {
    val role by role.collectAsState()
    val busy by busy.collectAsState()
    val error by error.collectAsState()
    val info by info.collectAsState()
    return AuthFormState(role, busy, error, info, configured)
}

/** Draws the login screen; no ViewModel needed (used by previews). */
@Composable
internal fun LoginContent(
    state: AuthFormState,
    onSelectRole: (LoginRole) -> Unit,
    onLogin: (String, String) -> Unit,
    onCreateAccount: () -> Unit,
) {
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }

    AuthLayout(
        state = state,
        title = { if (it == LoginRole.Clinician) "Clinician login" else "Patient login" },
        subtitle = {
            if (it == LoginRole.Clinician) "Log in as a clinician"
            else "Log in as a patient"
        },
        onSelectRole = onSelectRole,
    ) {
        EmailField(email) { email = it }
        PasswordField(password, label = "Password", imeAction = ImeAction.Done) { password = it }
        Spacer(Modifier.height(4.dp))
        PrimaryButton(
            "Log in",
            onClick = { onLogin(email, password) },
            enabled = state.configured,
            loading = state.busy,
        )
        SwitchAuthLink("No account?", "Create an account", onCreateAccount)
    }
}

@Composable
fun SignUpScreen(viewModel: AuthViewModel, onBackToLogin: () -> Unit) {
    SignUpContent(
        state = viewModel.formState(),
        onSelectRole = viewModel::selectRole,
        onSignUp = viewModel::signUp,
        onBackToLogin = {
            viewModel.clearMessages()
            onBackToLogin()
        },
    )
}

/** Draws the sign-up screen; no ViewModel needed (used by previews). */
@Composable
internal fun SignUpContent(
    state: AuthFormState,
    onSelectRole: (LoginRole) -> Unit,
    onSignUp: (email: String, password: String, confirm: String, fullName: String, clinician: Boolean) -> Unit,
    onBackToLogin: () -> Unit,
) {
    val clinician = state.role == LoginRole.Clinician
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var confirm by rememberSaveable { mutableStateOf("") }
    var fullName by rememberSaveable { mutableStateOf("") }

    AuthLayout(
        state = state,
        title = { if (it == LoginRole.Clinician) "Create a clinician account" else "Create your account" },
        subtitle = {
            if (it == LoginRole.Clinician) "Invite your patients and follow their progress once they agree to share it."
            else "Sign up to start your guided rehabilitation."
        },
        onSelectRole = onSelectRole,
    ) {
        AnimatedVisibility(visible = clinician, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            Banner(
                "Once your account is created, open the \"My code\" tab to create your clinician code.",
                isError = false,
            )
        }
        OutlinedTextField(
            value = fullName,
            onValueChange = { fullName = it },
            label = { Text("Full Name") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
            shape = RoundedCornerShape(14.dp),
            colors = fieldColors(),
            modifier = Modifier.fillMaxWidth(),
        )
        EmailField(email) { email = it }
        PasswordField(password, label = "Password", imeAction = ImeAction.Next, hint = "At least 8 characters") {
            password = it
        }
        PasswordField(confirm, label = "Confirm password", imeAction = ImeAction.Done) { confirm = it }
        Spacer(Modifier.height(4.dp))
        PrimaryButton(
            if (clinician) "Create clinician account" else "Create user account",
            onClick = { onSignUp(email, password, confirm, fullName, clinician) },
            enabled = state.configured,
            loading = state.busy,
        )
        SwitchAuthLink("Have an account?", "Log in", onBackToLogin)
    }
}

/** Sliding Patient / Clinician switch shared by login and sign-up. */
@Composable
private fun RoleToggle(selected: LoginRole, onSelect: (LoginRole) -> Unit) {
    val options = LoginRole.entries
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .height(64.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(TealLight)
            .padding(5.dp)
            .selectableGroup(),
    ) {
        val segment = maxWidth / options.size
        val indicatorOffset by animateDpAsState(
            targetValue = segment * options.indexOf(selected),
            animationSpec = spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow),
            label = "roleIndicator",
        )
        Box(
            Modifier
                .offset { IntOffset(indicatorOffset.roundToPx(), 0) }
                .width(segment)
                .fillMaxHeight()
                .shadow(6.dp, RoundedCornerShape(16.dp))
                .clip(RoundedCornerShape(16.dp))
                .background(Teal),
        )
        Row(Modifier.fillMaxSize()) {
            options.forEach { option ->
                val isSelected = option == selected
                val color by animateColorAsState(if (isSelected) Color.White else Teal, label = "roleLabel")
                Row(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(16.dp))
                        .selectable(selected = isSelected, onClick = { onSelect(option) }, role = Role.Tab),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (option == LoginRole.Clinician) "Clinician" else "Patient",
                        style = MaterialTheme.typography.titleMedium,
                        color = color,
                    )
                }
            }
        }
    }
}

@Composable
private fun AuthLayout(
    state: AuthFormState,
    title: (LoginRole) -> String,
    subtitle: (LoginRole) -> String,
    onSelectRole: (LoginRole) -> Unit,
    content: @Composable () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ReBandLogo(large = true)
        Spacer(Modifier.height(12.dp))
        RoleToggle(state.role, onSelectRole)
        Spacer(Modifier.height(4.dp))
        Crossfade(targetState = state.role, label = "authHeader") { shown ->
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(title(shown), style = MaterialTheme.typography.headlineMedium)
                val sub = subtitle(shown)
                if (sub.isNotEmpty()) {
                    Text(sub, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        if (!state.configured) {
            Banner("Supabase is not configured. Add SUPABASE_URL and SUPABASE_PUBLISHABLE_KEY to local.properties, then rebuild.", isError = true)
        }
        state.error?.let { Banner(it, isError = true) }
        state.info?.let { Banner(it, isError = false) }
        content()
    }
}

@Composable
private fun Banner(message: String, isError: Boolean) {
    val color = if (isError) MaterialTheme.colorScheme.error else Teal
    Text(
        message,
        style = MaterialTheme.typography.bodyMedium,
        color = color,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(color.copy(alpha = 0.10f))
            .padding(14.dp),
    )
}

@Composable
private fun EmailField(value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text("Email") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
        shape = RoundedCornerShape(14.dp),
        colors = fieldColors(),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun PasswordField(
    value: String,
    label: String,
    imeAction: ImeAction,
    hint: String? = null,
    onChange: (String) -> Unit,
) {
    var visible by rememberSaveable { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        supportingText = hint?.let { { Text(it) } },
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = imeAction),
        trailingIcon = {
            TextButton(onClick = { visible = !visible }) { Text(if (visible) "Hide" else "Show", color = Teal) }
        },
        shape = RoundedCornerShape(14.dp),
        colors = fieldColors(),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun SwitchAuthLink(prompt: String?, action: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        prompt?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        TextButton(onClick = onClick) { Text(action, color = Orange, style = MaterialTheme.typography.titleMedium) }
    }
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Teal,
    focusedLabelColor = Teal,
    cursorColor = Teal,
    focusedContainerColor = MaterialTheme.colorScheme.surface,
    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
)
