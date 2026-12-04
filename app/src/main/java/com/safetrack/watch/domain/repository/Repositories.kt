package com.safetrack.watch.domain.repository

import com.safetrack.watch.domain.model.MonitoringSnapshot
import com.safetrack.watch.domain.model.Outcome
import com.safetrack.watch.domain.model.PendingSos
import com.safetrack.watch.domain.model.Session
import com.safetrack.watch.domain.model.WatchLocation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface DeviceRepository {
    /** Null until the watch is paired; cleared if SafeTrack revokes the watch. */
    val session: StateFlow<Session?>

    /** Why the session ended, if SafeTrack revoked it. Shown once on the connection screen. */
    val unlinkNotice: StateFlow<String?>

    /** The child's name right after a successful pairing, until the child taps Continue. */
    val justConnected: StateFlow<String?>

    fun acknowledgeConnected()

    /** Stable ST-WATCH-XXXXXXXX identifier for this watch. */
    suspend fun watchId(): String

    suspend fun pair(connectionCode: String): Outcome<Session>

    fun clearUnlinkNotice()
}

interface MonitoringRepository {
    val snapshot: StateFlow<MonitoringSnapshot>

    /** Sends a heartbeat unless SafeTrack was reached very recently. Returns true when SafeTrack is reachable. */
    suspend fun heartbeat(force: Boolean = false): Boolean

    /** Sends a location, or keeps it to send later if SafeTrack cannot be reached. */
    suspend fun reportLocation(location: WatchLocation)

    /** Sends a location kept while offline, if any. */
    suspend fun flushPendingLocation()

    /**
     * Sends one fix to the guardian's live map (not saved). Returns true while a
     * guardian is watching, false otherwise, null when live updates are unavailable.
     */
    suspend fun pushLive(location: WatchLocation): Boolean?

    fun setLocationAvailable(available: Boolean)

    /** Re-reads battery and network. */
    fun refreshDeviceStatus()
}

interface SosRepository {
    val pending: Flow<List<PendingSos>>

    /** Persists a confirmed SOS. Must be called before the first send attempt. */
    suspend fun save(sos: PendingSos)

    /** Sends one SOS. True once SafeTrack has recorded it (including an earlier duplicate). */
    suspend fun transmit(localId: String): Boolean

    /** Sends every pending SOS, oldest first. True when none remain. */
    suspend fun transmitAll(): Boolean

    /** SafeTrack's id for an SOS this watch delivered since the app started, if known. */
    fun deliveredAlertId(localId: String): String?

    /** Removes an SOS that hasn't been sent yet, so it is never sent. */
    suspend fun discard(localId: String)

    /** Cancels a delivered SOS sent by mistake (the guardian is told). True when it is no longer active. */
    suspend fun cancelDelivered(alertId: String): Boolean

    /**
     * Who to auto-dial for an SOS: the guardian's number, the emergency contacts and whether the
     * child's active SOS was escalated (get_watch_emergency_numbers). Null when unreachable or the
     * database does not have the function yet.
     */
    suspend fun emergencyNumbers(): EmergencyNumbers? = null

    /**
     * Records an automatic call (record_watch_call_attempt, migration 20261205): the SOS, the
     * number, who was called (guardian / emergency_contact) and the outcome (placed / no_line).
     */
    suspend fun recordCallAttempt(sosAlertId: String?, number: String, target: String, outcome: String) {}
}

/** Numbers for the SOS auto-dial (panel comments, 2026-12-03). */
data class EmergencyNumbers(
    val guardianName: String?,
    val guardianPhone: String?,
    val contactPhones: List<Pair<String, String>>,
    val activeSosId: String?,
    val escalated: Boolean,
) {
    /** The guardian first; after escalation the first emergency contact with a number. */
    fun numberToCall(afterEscalation: Boolean): Pair<String, String>? {
        val guardian = guardianPhone?.takeIf { it.isNotBlank() }?.let { (guardianName ?: "Guardian") to it }
        val contact = contactPhones.firstOrNull()
        return if (afterEscalation) contact ?: guardian else guardian ?: contact
    }
}

/** One automatic call for the SOS record (migration 20261205). */
data class CallAttempt(val sosAlertId: String?, val number: String, val target: String, val outcome: String)

/**
 * Calls the right number with [dial] and describes the attempt: the guardian first, the first
 * emergency contact after escalation; "placed" when the call started, "no_line" otherwise
 * (no eSIM or no Phone permission). Null when there is no number to call.
 */
fun EmergencyNumbers.callAttempt(afterEscalation: Boolean, dial: (number: String, who: String) -> Boolean): CallAttempt? {
    val (who, number) = numberToCall(afterEscalation) ?: return null
    val placed = dial(number, who)
    val target = if (number != guardianPhone) "emergency_contact" else "guardian"
    return CallAttempt(activeSosId, number, target, if (placed) "placed" else "no_line")
}
