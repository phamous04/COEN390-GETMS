package com.example.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.app.ui.theme.Orange
import com.example.app.ui.theme.StatusGrey
import com.example.app.ui.theme.Teal
import com.example.app.ui.theme.TealLight
import com.example.app.ble.DeviceState
import com.example.app.ble.DeviceStatus
import com.example.app.ble.SignalQuality
import com.example.app.ui.screens.WearableStatus
import com.example.app.ui.screens.WearableUiState

@Composable
fun ReBandLogo(modifier: Modifier = Modifier, large: Boolean = false) {
    val badge = if (large) 48.dp else 34.dp
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(badge).clip(RoundedCornerShape(if (large) 14.dp else 10.dp)).background(Teal),
            contentAlignment = Alignment.Center,
        ) {
            Text("R", color = Color.White, fontWeight = FontWeight.Bold, fontSize = if (large) 26.sp else 19.sp)
        }
        Spacer(Modifier.width(10.dp))
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(color = Teal)) { append("Re") }
                withStyle(SpanStyle(color = Orange)) { append("Band") }
            },
            style = if (large) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    height: Dp = 56.dp,
) {
    Button(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().height(height),
        enabled = enabled && !loading,
        shape = RoundedCornerShape(16.dp),
    ) {
        if (loading) {
            CircularProgressIndicator(Modifier.size(22.dp), color = Color.White, strokeWidth = 2.dp)
        } else {
            Text(text, style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
fun ReBandCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) { content() }
}

@Composable
fun IconBadge(icon: ImageVector, size: Dp = 48.dp) {
    Box(
        Modifier.size(size).clip(CircleShape).background(TealLight),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = Teal, modifier = Modifier.size(size / 2))
    }
}

/**
 * Wearable connection status from the shared BLE connection. [actions] holds the buttons the
 * hosting screen offers (connect, disconnect, ...).
 */
@Composable
fun WearableStatusCard(
    state: WearableUiState,
    modifier: Modifier = Modifier,
    // simple = true (patient screens): "ReBand connected" and problems only, no device name or firmware state.
    simple: Boolean = false,
    actions: @Composable () -> Unit = {},
) {
    val (fullTitle, fullSubtitle) = when (state.status) {
        WearableStatus.BluetoothOff -> "Bluetooth Off" to "Turn on Bluetooth to connect your wearable."
        WearableStatus.NotConnected -> "Not Connected" to "Connect your ReBand wearable to start exercising."
        WearableStatus.Scanning -> "Searching…" to "Looking for nearby ReBand wearables."
        WearableStatus.Connecting -> "Connecting…" to (state.deviceName ?: "Setting up your wearable.")
        WearableStatus.Connected -> "Connected" to (state.deviceName ?: "ReBand wearable")
        WearableStatus.Failed -> "Connection Failed" to (state.error ?: "Please try again.")
        WearableStatus.Lost -> "Disconnected Unexpectedly" to (state.error ?: "Please reconnect.")
    }
    val title = when {
        !simple -> "Wearable: $fullTitle"
        state.status == WearableStatus.Connected -> "ReBand connected"
        state.status == WearableStatus.NotConnected -> "ReBand not connected"
        else -> fullTitle
    }
    val subtitle = fullSubtitle.takeUnless {
        simple && (state.status == WearableStatus.NotConnected || state.status == WearableStatus.Connected)
    }
    val accent = when (state.status) {
        WearableStatus.Connected -> Teal
        WearableStatus.Connecting, WearableStatus.Scanning -> Orange
        WearableStatus.Failed, WearableStatus.Lost -> MaterialTheme.colorScheme.error
        else -> StatusGrey
    }
    val titleColor = if (accent == StatusGrey || accent == Orange) MaterialTheme.colorScheme.onSurface else accent
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        border = if (state.status == WearableStatus.Connected) BorderStroke(1.5.dp, Teal) else null,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBadge(ReBandIcons.Bluetooth)
                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, color = titleColor)
                    subtitle?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (state.status == WearableStatus.Connecting || state.status == WearableStatus.Scanning) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = Orange, strokeWidth = 2.dp)
                } else {
                    Box(Modifier.size(12.dp).clip(CircleShape).background(accent))
                }
            }
            if (state.status == WearableStatus.Connected) WearableReadings(state)
            state.deviceStatus
                ?.takeIf { !simple || it.hasError || it.imuMissing }
                ?.let { DeviceStatusLine(it, problemsOnly = simple) }
            actions()
        }
    }
}

/** Battery and muscle signal. Only what the wearable reports; anything else says so. */
@Composable
private fun WearableReadings(state: WearableUiState) {
    val signal = state.signal
    val problem = signal == SignalQuality.WEAK || signal == SignalQuality.CHECK_PLACEMENT
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Reading(ReBandIcons.Battery, "Battery", state.batteryPercent?.let { "$it%" } ?: "Not available")
        Reading(
            if (problem) ReBandIcons.Warning else ReBandIcons.MuscleSignal,
            "Muscle signal",
            when {
                // The signal is only measured while calibrating or recording.
                signal == SignalQuality.GOOD && state.deviceStatus?.deviceState != DeviceState.RECORDING -> "Good (last check)"
                signal == SignalQuality.UNAVAILABLE && state.deviceStatus?.extended == true -> "Shown after calibration"
                else -> signal.label
            },
            tint = if (problem) Orange else Teal,
        )
    }
}

@Composable
private fun Reading(icon: ImageVector, label: String, value: String, tint: Color = Teal) {
    Row(Modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 10.dp).weight(1f),
        )
        Text(value, style = MaterialTheme.typography.titleMedium)
    }
}

private val DeviceStatus.hasError get() = deviceState == com.example.app.ble.DeviceState.ERROR && errorCode != 0
private val DeviceStatus.imuMissing
    get() = flags and (com.example.app.ble.DeviceErrorFlags.IMU1_MISSING or com.example.app.ble.DeviceErrorFlags.IMU2_MISSING) != 0

/** Firmware-reported state, shown separately from the BLE link (getms_ble_spec.h Status). */
@Composable
private fun DeviceStatusLine(status: DeviceStatus, problemsOnly: Boolean) {
    val state = when (status.deviceState) {
        com.example.app.ble.DeviceState.IDLE -> "Idle"
        com.example.app.ble.DeviceState.CALIBRATING -> "Calibrating"
        com.example.app.ble.DeviceState.READY -> "Ready"
        com.example.app.ble.DeviceState.RECORDING -> "Recording"
        com.example.app.ble.DeviceState.STOPPED -> "Stopped"
        com.example.app.ble.DeviceState.ERROR -> "Error"
        else -> "Unknown"
    }
    val fw = "${status.fwVersion shr 8}.${status.fwVersion and 0xFF}"
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (!problemsOnly) {
            Text(
                "Device state: $state · Firmware $fw",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (status.hasError) {
            Text(
                com.example.app.ble.DeviceErrors.message(status.errorCode),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (status.imuMissing) {
            Text("A motion sensor is not responding. Check the sensor cables.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        }
        if (!problemsOnly && status.errorFlags.toInt() and 0x01 != 0) {
            Text(
                "Sensor calibration data missing on the device: EMG readings are approximate.",
                style = MaterialTheme.typography.bodyMedium,
                color = Orange,
            )
        }
    }
}

@Composable
fun ScreenTitle(title: String, modifier: Modifier = Modifier) {
    Text(title, style = MaterialTheme.typography.headlineSmall, modifier = modifier)
}

@Composable
fun ComingSoon(title: String, icon: ImageVector, message: String, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        IconBadge(icon, size = 96.dp)
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Text(
            "Coming Soon",
            style = MaterialTheme.typography.labelLarge,
            color = Orange,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(Orange.copy(alpha = 0.12f))
                .padding(horizontal = 14.dp, vertical = 6.dp),
        )
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
