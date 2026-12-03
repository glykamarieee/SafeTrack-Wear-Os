package com.safetrack.watch.services.location

import com.google.android.gms.location.DetectedActivity

/**
 * How the child is moving: GPS speed, refined by Android Activity Recognition
 * when it is allowed and recent. Same speed bands as the phone app
 * (safe-track/lib/travelMode.ts). GPS cannot tell a car from a jeep or a
 * motorcycle, so any vehicle is "vehicle"; "boat" is decided by the guardian
 * app from the map (water). There is no bike mode (removed 2026-11-08): a
 * watch cannot tell a fast run from a slow bike reliably, so faster than a
 * child can run, or a bicycle detected by Activity Recognition, is "vehicle".
 * Values must match location_logs_travel_mode_check.
 */
object TravelMode {
    const val STILL = "still"
    const val WALKING = "walking"
    const val RUNNING = "running"
    const val VEHICLE = "vehicle"
    const val UNKNOWN = "unknown"

    const val STILL_BELOW_MPS = 0.6f
    const val WALKING_BELOW_MPS = 2.2f
    /** ~18 km/h, a child's sprint; faster is a vehicle. */
    const val RUNNING_BELOW_MPS = 5f
    /** Below this a run is certain; a sprint above it less so. */
    private const val SURE_RUN_BELOW_MPS = 3.5f

    /** Activity Recognition older than this is ignored. */
    const val ACTIVITY_MAX_AGE_MS = 2 * 60_000L

    data class Estimate(val mode: String, val confidence: Float)

    const val POOR_SPEED_ACCURACY_M = 50f

    fun fromSpeed(speedMps: Float?, accuracyMeters: Float?): Estimate {
        if (speedMps == null || speedMps.isNaN() || speedMps < 0f) return Estimate(UNKNOWN, 0f)
        // A Wi-Fi/cell fix (worse than 50 m) jumps between nearby spots; its "speed"
        // is that jumping, not movement (seen indoors: 9-12 m/s while sitting still).
        if (accuracyMeters != null && accuracyMeters > POOR_SPEED_ACCURACY_M) return Estimate(UNKNOWN, 0f)
        val quality = when {
            accuracyMeters == null -> 0.8f
            accuracyMeters <= 20f -> 1f
            accuracyMeters <= 50f -> 0.7f
            else -> 0.4f
        }
        return when {
            speedMps < STILL_BELOW_MPS -> Estimate(STILL, 0.9f * quality)
            speedMps < WALKING_BELOW_MPS -> Estimate(WALKING, 0.8f * quality)
            speedMps < RUNNING_BELOW_MPS -> Estimate(RUNNING, (if (speedMps < SURE_RUN_BELOW_MPS) 0.75f else 0.55f) * quality)
            else -> Estimate(VEHICLE, (if (speedMps < 7f) 0.55f else 0.8f) * quality)
        }
    }

    /** Looks back this far to see whether the watch really moved. */
    const val JITTER_WINDOW_MIN_MS = 20_000L
    const val JITTER_WINDOW_MAX_MS = 40_000L

    /**
     * The speed to trust (2026-12-03). Indoors, a watch lying still gets fixes
     * that wobble 15-35 m around one spot with good accuracy (12-25 m), and
     * Android reports a "speed" of 1-4.6 m/s for each wobble, so it showed
     * walking or running. If, over the last 20-40 s, the watch moved no farther
     * than the two fixes' accuracies added together, that movement is GPS
     * wobble: the real speed is the net distance over the time (about 0), unless
     * the motion sensors say the child is walking or running.
     * Replayed on the 2026-12-03 watch log: wrong "moving" while still went from
     * 50 of 73 fixes to 0, and every real walk in the log kept its speed.
     */
    fun jitterCheckedSpeed(
        reportedMps: Float?,
        netMeters: Float?,
        spanMillis: Long?,
        accuracyNow: Float?,
        accuracyThen: Float?,
        sensorsSayMoving: Boolean,
    ): Float? {
        if (reportedMps == null || reportedMps < STILL_BELOW_MPS) return reportedMps
        if (netMeters == null || spanMillis == null || spanMillis < JITTER_WINDOW_MIN_MS) return reportedMps
        if (sensorsSayMoving) return reportedMps
        val noise = (accuracyNow ?: 20f) + (accuracyThen ?: 20f)
        return if (netMeters <= noise) netMeters / (spanMillis / 1000f) else reportedMps
    }

    /** Activity Recognition type -> mode; null for TILTING/UNKNOWN. */
    fun fromActivity(type: Int): String? = when (type) {
        DetectedActivity.IN_VEHICLE, DetectedActivity.ON_BICYCLE -> VEHICLE
        DetectedActivity.RUNNING -> RUNNING
        DetectedActivity.WALKING, DetectedActivity.ON_FOOT -> WALKING
        DetectedActivity.STILL -> STILL
        else -> null
    }

    /**
     * Combines both. A confident, recent activity wins unless the speed clearly
     * disagrees (for example "still" while moving 10 m/s), then speed wins.
     */
    fun combine(speed: Estimate, activity: ActivityTracker.Detected?, nowMillis: Long, speedMps: Float?): Estimate {
        val recent = activity?.takeIf { nowMillis - it.atMillis <= ACTIVITY_MAX_AGE_MS && it.confidence >= 60 }
        val mode = recent?.let { fromActivity(it.type) } ?: return speed
        // No trustworthy speed: the motion sensors alone decide.
        if (speed.mode == UNKNOWN && speed.confidence == 0f) return Estimate(mode, recent.confidence / 100f)
        val confidence = recent.confidence / 100f
        if (speedMps == null) return Estimate(mode, confidence * 0.8f)
        // A trustworthy GPS speed decides the band: the sensors may say "in vehicle"
        // (a stale ride, a bumpy walk) while the child moves at 3 km/h. Only "walking"
        // over a still speed is kept (the steps are felt before GPS sees the move).
        val order = listOf(STILL, WALKING, RUNNING, VEHICLE)
        val byActivity = order.indexOf(mode)
        val bySpeed = order.indexOf(speed.mode)
        if (byActivity >= 0 && bySpeed >= 0 && byActivity != bySpeed &&
            !(mode == WALKING && speed.mode == STILL)
        ) return speed
        val contradicts = (mode == STILL && speedMps > RUNNING_BELOW_MPS) ||
            ((mode == WALKING || mode == RUNNING) && speedMps > RUNNING_BELOW_MPS * 2f)
        if (contradicts) return speed
        return Estimate(mode, if (mode == speed.mode) maxOf(confidence, speed.confidence) else confidence * 0.85f)
    }

    fun isMoving(mode: String) = mode != STILL && mode != UNKNOWN
}
