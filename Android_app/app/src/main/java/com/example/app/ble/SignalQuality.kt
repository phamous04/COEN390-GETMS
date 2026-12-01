package com.example.app.ble

/**
 * How usable the muscle (EMG) signal is. This says nothing about the Bluetooth link: a wearable
 * can be well connected and still measure badly.
 *
 * The firmware only measures during a calibration or a recording, and it has no electrode-contact
 * check. So this is the result of the last calibration and recording, from the firmware's own
 * rules. It can't notice a band that was moved or taken off since.
 */
enum class SignalQuality(val label: String) {
    /** Calibrated (the squeeze was clearly above the resting signal), and no clipping since. */
    GOOD("Good"),
    /** The calibration failed because the squeeze hardly rose above the resting signal. */
    WEAK("Weak"),
    /** The signal reached the sensor's upper limit, so its real height is not known. */
    CHECK_PLACEMENT("Check band placement"),
    /** Not calibrated since it was switched on, or firmware that does not report it. */
    UNAVAILABLE("Unavailable");

    companion object {
        /** EMG_SATURATION_MV in reband_config.h: a sample at or above it counts as clipped. */
        const val SATURATION_MV = 3200

        /** GETMS_ERROR_CAL_MVC_TOO_LOW. */
        private const val ERROR_SQUEEZE_TOO_LOW = 8

        /** [clipped]: a sample of the latest recording reached [SATURATION_MV] ([BleManager.emgClipped]). */
        fun of(status: DeviceStatus?, clipped: Boolean): SignalQuality = when {
            status == null || !status.extended -> UNAVAILABLE
            status.errorCode == ERROR_SQUEEZE_TOO_LOW -> WEAK
            status.calDone != GattConstants.CAL_STEP_MVC || status.mvcMv <= status.baselineMv -> UNAVAILABLE
            clipped -> CHECK_PLACEMENT
            else -> GOOD
        }
    }
}
