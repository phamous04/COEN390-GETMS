package com.example.app.ui.exercise

import com.example.app.ble.DeviceState

/** Exercising-arm sets per session, unless a clinician's plan says how many reps to do. */
const val SETS_PLANNED = 2

/** Set length of a planned session on a wearable without a target of its own. */
private const val DEFAULT_SET_REPS = INTRO_REPS_PER_SET

/** Rest between two sets, in seconds. There is none between the reps of a set or after the last set. */
const val REST_SECONDS = 10

/** What the flow does once the device has reported STOPPED for a set. */
enum class AfterSet {
    /** Rest, then START the next set. */
    REST,
    /** Stop was pressed before the set's target: ask "Continue to set N" / "End session". */
    CONFIRM_NEXT_SET,
    /** That was the last planned set: save the session. */
    FINISH,
}

/**
 * Set bookkeeping of one session. The firmware restarts rep_index, rep_count and clean_count at
 * every START, so the per-set numbers are added up here. Pure (no Android, no BLE), so the set
 * transitions are unit-tested without a wearable.
 */
data class SetProgress(
    val setsPlanned: Int = SETS_PLANNED,
    /** The set being prepared or recorded, 1-based. Reps are stored under this index. */
    val currentSet: Int = 1,
    /** Sets the device ended in STOPPED with at least one counted rep. */
    val setsCompleted: Int = 0,
    /** Device rep_count / clean_count summed over the sets that ended. */
    val repCount: Int = 0,
    val cleanCount: Int = 0,
    /** Reps per session of the clinician's plan; null without one. */
    val plannedReps: Int? = null,
) {
    val hasNextSet: Boolean get() = currentSet < setsPlanned

    /**
     * Reps of [currentSet]; 0 = unlimited. The wearable ends a set by itself at [deviceTarget] and
     * cannot be told another number. With a plan, the last set may be shorter: the app then stops
     * it. Reps missed in an earlier set are not added to a later one.
     */
    fun setTarget(deviceTarget: Int): Int {
        val planned = plannedReps ?: return deviceTarget
        val length = setLength(deviceTarget)
        return (planned - (currentSet - 1) * length).coerceIn(1, length)
    }

    /**
     * The device reported STOPPED for [currentSet] with [reps] counted ([clean] of them clean):
     * its target was reached, or Stop was pressed ([stoppedByUser]). [targetReps] 0 = unlimited.
     */
    fun setStopped(reps: Int, clean: Int, targetReps: Int, stoppedByUser: Boolean): Pair<SetProgress, AfterSet> {
        val closed = copy(
            setsCompleted = setsCompleted + if (reps > 0) 1 else 0,
            repCount = repCount + reps,
            cleanCount = cleanCount + clean,
        )
        if (!hasNextSet) return closed to AfterSet.FINISH
        val after = if (stoppedByUser && targetReps > 0 && reps < targetReps) AfterSet.CONFIRM_NEXT_SET else AfterSet.REST
        return closed.copy(currentSet = currentSet + 1) to after
    }

    /** [currentSet] ended without the device reaching STOPPED: its reps count, the set does not. */
    fun setInterrupted(reps: Int, clean: Int): SetProgress =
        copy(repCount = repCount + reps, cleanCount = cleanCount + clean)

    companion object {
        private fun setLength(deviceTarget: Int) = if (deviceTarget > 0) deviceTarget else DEFAULT_SET_REPS

        /** The sets it takes to do [plannedReps]; the usual session without a plan. */
        fun forPlan(plannedReps: Int?, deviceTarget: Int): SetProgress {
            if (plannedReps == null) return SetProgress()
            val length = setLength(deviceTarget)
            return SetProgress(setsPlanned = (plannedReps + length - 1) / length, plannedReps = plannedReps)
        }

        /** The rep the patient is doing, 1-based, when [reps] are counted. [targetReps] 0 = unlimited. */
        fun currentRep(reps: Int, targetReps: Int): Int =
            if (targetReps > 0) (reps + 1).coerceAtMost(targetReps) else reps + 1

        /**
         * START is accepted from READY and STOPPED while the device is still calibrated
         * (BLE_PROTOCOL.md), so the next set needs no recalibration. In any other state the
         * exercising arm is calibrated again first.
         */
        fun canStartWithoutCalibration(state: DeviceState?): Boolean =
            state == DeviceState.READY || state == DeviceState.STOPPED
    }
}
