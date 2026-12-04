package com.safetrack.watch

import com.safetrack.watch.domain.repository.EmergencyNumbers
import com.safetrack.watch.domain.repository.callAttempt
import com.safetrack.watch.services.location.TravelMode
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Unit testing after the final oral defense (2026-12-03), Smartwatch and Mobile
 * Location Tracking Module, Detect Travel Mode (CASE-400, CASE-401).
 * Numbers from the real watch log of 2026-12-03, when the watch lay still on a
 * table but showed "Running".
 */
class RevisionCasesTest {
    private fun mode(speed: Float?, acc: Float) = TravelMode.fromSpeed(speed, acc).mode

    @Test
    fun `CASE-400 watch lies still while GPS reports 4_65 m per s inside a 10 m wobble`() {
        // 09:19:58 log: reported 4.65 m/s while the watch stayed within about 10 m (accuracy 22.8 and 18.9 m).
        val speed = TravelMode.jitterCheckedSpeed(4.65f, 10f, 30_000L, 22.8f, 18.9f, sensorsSayMoving = false)
        println("CASE-400: checked speed ${"%.2f".format(speed)} m/s -> ${mode(speed, 22.8f)} (reported 4.65 m/s alone -> ${mode(4.65f, 22.8f)})")
        assertEquals(TravelMode.RUNNING, mode(4.65f, 22.8f))
        assertEquals(TravelMode.STILL, mode(speed, 22.8f))
    }

    @Test
    fun `CASE-401 child really walks 49 m in 35 s`() {
        val speed = TravelMode.jitterCheckedSpeed(1.4f, 49f, 35_000L, 18f, 18f, sensorsSayMoving = false)
        println("CASE-401: checked speed ${"%.2f".format(speed)} m/s -> ${mode(speed, 18f)}")
        assertEquals(1.4f, speed)
        assertEquals(TravelMode.WALKING, mode(speed, 18f))
    }

    private val numbers = EmergencyNumbers("Maria", "09171234567", listOf("Lola" to "09181112222"), "sos-1", escalated = true)

    @Test
    fun `CASE-412 watch with an eSIM calls the emergency contact after escalation and records it`() {
        val attempt = numbers.callAttempt(afterEscalation = true) { _, _ -> true }!!
        println("CASE-412: $attempt")
        assertEquals("sos-1", attempt.sosAlertId)
        assertEquals("09181112222", attempt.number)
        assertEquals("emergency_contact", attempt.target)
        assertEquals("placed", attempt.outcome)
    }

    @Test
    fun `CASE-413 watch without a mobile line records no_line`() {
        val attempt = numbers.callAttempt(afterEscalation = false) { _, _ -> false }!!
        println("CASE-413: $attempt")
        assertEquals("guardian", attempt.target)
        assertEquals("no_line", attempt.outcome)
    }
}
