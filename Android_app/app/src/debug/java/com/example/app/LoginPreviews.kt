package com.example.app

/* Previews: login, sign-up, app loading and account error. See ReBandPreviews.kt for how to use these files. */

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.example.app.ui.pairing.AccountLoadErrorScreen
import com.example.app.ui.screens.AuthFormState
import com.example.app.ui.screens.LoadingScreen
import com.example.app.ui.screens.LoginContent
import com.example.app.ui.screens.LoginRole
import com.example.app.ui.screens.SignUpContent

@Composable
internal fun LoginPreview(state: AuthFormState) = Screen { LoginContent(state, {}, { _, _ -> }, {}) }

@Composable
internal fun SignUpPreview(state: AuthFormState) = Screen { SignUpContent(state, {}, { _, _, _, _, _ -> }, {}) }

@Preview(name = "Login – Patient", heightDp = 900)
@Composable fun LoginPatient() = LoginPreview(AuthFormState())

@Preview(name = "Login – Clinician", heightDp = 900)
@Composable fun LoginClinician() = LoginPreview(AuthFormState(role = LoginRole.Clinician))

@Preview(name = "Login – Error", heightDp = 900)
@Composable fun LoginError() = LoginPreview(AuthFormState(error = "Sample error message."))

@Preview(name = "Login – Information message", heightDp = 900)
@Composable fun LoginInfo() = LoginPreview(AuthFormState(info = "Sample information message."))

@Preview(name = "Login – Logging in", heightDp = 900)
@Composable fun LoginBusy() = LoginPreview(AuthFormState(busy = true))

@Preview(name = "Login – App not set up (no Supabase keys)", heightDp = 900)
@Composable fun LoginNotConfigured() = LoginPreview(AuthFormState(configured = false))

@Preview(name = "Sign up – Patient", heightDp = 1100)
@Composable fun SignUpPatient() = SignUpPreview(AuthFormState())

@Preview(name = "Sign up – Clinician", heightDp = 1200)
@Composable fun SignUpClinician() = SignUpPreview(AuthFormState(role = LoginRole.Clinician))

@Preview(name = "App loading", heightDp = 800)
@Composable fun AppLoading() = Screen { LoadingScreen() }

@Preview(name = "Account couldn't be loaded", heightDp = 800)
@Composable fun AccountLoadError() = Screen { AccountLoadErrorScreen(OFFLINE, {}, {}, {}) }
