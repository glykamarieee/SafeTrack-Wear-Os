package com.safetrack.watch

import com.safetrack.watch.services.location.TravelMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Running" while the watch lies still (2026-12-03): numbers from the real watch log. */
class JitterSpeedTest {
    private fun mode(speed: Float?, acc: Float) = TravelMode.fromSpeed(speed, acc).mode

    @Test
    fun `still watch wobbling 35 m with a reported 2_6 m per s is still`() {
        // 09:17:58 log: net 35 m in ~30 s, accuracy 19.6 and 16.7 m, reported speed 2.6 m/s ("running").
        val speed = TravelMode.jitterCheckedSpeed(2.6f, 35f, 30_000L, 19.6f, 16.7f, sensorsSayMoving = false)
        assertTrue(speed!! < 1.3f)
        // Before the fix the reported 2.6 m/s gave "running".
        assertEquals(TravelMode.RUNNING, mode(2.6f, 19.6f))
    }

    @Test
    fun `small wobble with a reported 4_65 m per s is still`() {
        // 09:19:58 log: reported 4.65 m/s while the watch stayed within about 10 m.
        val speed = TravelMode.jitterCheckedSpeed(4.65f, 10f, 30_000L, 22.8f, 18.9f, sensorsSayMoving = false)
        assertEquals(TravelMode.STILL, mode(speed, 22.8f))
    }

    @Test
    fun `a real walk keeps its speed`() {
        // Walking 1.4 m/s for 35 s = 49 m, beyond 18 + 18 m of accuracy.
        assertEquals(1.4f, TravelMode.jitterCheckedSpeed(1.4f, 49f, 35_000L, 18f, 18f, sensorsSayMoving = false))
        // A slow walk inside the wobble keeps its speed when the motion sensors say walking.
        assertEquals(1.0f, TravelMode.jitterCheckedSpeed(1.0f, 30f, 30_000L, 20f, 20f, sensorsSayMoving = true))
    }

    @Test
    fun `no history or too short a window keeps the reported speed`() {
        assertEquals(2.0f, TravelMode.jitterCheckedSpeed(2.0f, null, null, 15f, null, false))
        assertEquals(2.0f, TravelMode.jitterCheckedSpeed(2.0f, 5f, 10_000L, 15f, 15f, false))
        assertEquals(0.3f, TravelMode.jitterCheckedSpeed(0.3f, 5f, 30_000L, 15f, 15f, false))
    }
}
