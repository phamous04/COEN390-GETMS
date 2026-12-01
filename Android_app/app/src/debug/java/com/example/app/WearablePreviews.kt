package com.example.app

/* Previews: finding a wearable, and the wearable status card. See ReBandPreviews.kt for how to use these files. */

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.example.app.ble.BleDevice
import com.example.app.ui.components.WearableStatusCard
import com.example.app.ui.screens.DeviceScanContent
import com.example.app.ui.screens.WearableStatus
import com.example.app.ui.screens.WearableUiState
import com.example.app.ui.theme.AppTheme

internal val nearbyDevices = listOf(
    BleDevice("ReBand-Demo", "00:00:00:00:00:01", rssi = -55, isGetms = true),
    BleDevice("ReBand-2", "00:00:00:00:00:02", rssi = -85, isGetms = true),
    BleDevice("Headphones", "00:00:00:00:00:03", rssi = -70),
)

@Composable
internal fun ScanPreview(
    state: WearableUiState,
    hasScanned: Boolean = false,
    supported: Boolean = true,
    permissionDenied: Boolean = false,
) = Screen {
    DeviceScanContent(
        state, bluetoothSupported = supported, permissionDenied = permissionDenied, hasScanned = hasScanned,
        onBack = {}, onScan = {}, onStopScan = {}, onGrantPermission = {}, onEnableBluetooth = {}, onConnect = {},
    )
}

@Preview(name = "Scan – Before scanning", heightDp = 800)
@Composable fun ScanStart() = ScanPreview(notConnected)

@Preview(name = "Scan – Scanning, devices found", heightDp = 800)
@Composable fun ScanFound() =
    ScanPreview(WearableUiState(WearableStatus.Scanning, devices = nearbyDevices, isScanning = true), hasScanned = true)

@Preview(name = "Scan – Nothing found", heightDp = 800)
@Composable fun ScanNothingFound() = ScanPreview(notConnected, hasScanned = true)

@Preview(name = "Scan – Connecting", heightDp = 800)
@Composable fun ScanConnecting() =
    ScanPreview(WearableUiState(WearableStatus.Connecting, deviceName = "ReBand-Demo", devices = nearbyDevices), hasScanned = true)

@Preview(name = "Scan – Bluetooth off", heightDp = 800)
@Composable fun ScanBluetoothOff() = ScanPreview(WearableUiState(WearableStatus.BluetoothOff))

@Preview(name = "Scan – Permission denied", heightDp = 800)
@Composable fun ScanPermissionDenied() = ScanPreview(notConnected, permissionDenied = true)

@Preview(name = "Scan – Phone without Bluetooth", heightDp = 800)
@Composable fun ScanUnsupported() = ScanPreview(notConnected, supported = false)

@Composable
internal fun CardPreview(state: WearableUiState) = AppTheme { WearableStatusCard(state, simple = true) }

@Preview(name = "Card – Not connected", showBackground = true)
@Composable fun CardNotConnected() = CardPreview(notConnected)

@Preview(name = "Card – Searching", showBackground = true)
@Composable fun CardSearching() = CardPreview(WearableUiState(WearableStatus.Scanning))

@Preview(name = "Card – Connecting", showBackground = true)
@Composable fun CardConnecting() = CardPreview(WearableUiState(WearableStatus.Connecting, deviceName = "ReBand-Demo"))

@Preview(name = "Card – Ready", showBackground = true)
@Composable fun CardReady() = CardPreview(wearableReady)

@Preview(name = "Card – Failed", showBackground = true)
@Composable fun CardFailed() = CardPreview(WearableUiState(WearableStatus.Failed, error = "Sample error message."))

@Preview(name = "Card – Connection lost", showBackground = true)
@Composable fun CardLost() = CardPreview(WearableUiState(WearableStatus.Lost, deviceName = "ReBand-Demo"))

@Preview(name = "Card – Bluetooth off", showBackground = true)
@Composable fun CardBluetoothOff() = CardPreview(WearableUiState(WearableStatus.BluetoothOff))
