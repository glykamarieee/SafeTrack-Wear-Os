package com.safetrack.watch

import com.safetrack.watch.domain.repository.EmergencyNumbers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** SOS auto-dial: who the watch calls (panel comments, 2026-12-03). */
class AutoDialTest {
    private val numbers = EmergencyNumbers(
        guardianName = "Maria",
        guardianPhone = "09171234567",
        contactPhones = listOf("Lola" to "09181112222", "Tito" to "09193334444"),
        activeSosId = "sos-1",
        escalated = false,
    )

    @Test
    fun `calls the guardian right after the SOS`() {
        assertEquals("Maria" to "09171234567", numbers.numberToCall(afterEscalation = false))
    }

    @Test
    fun `calls the first emergency contact after escalation`() {
        assertEquals("Lola" to "09181112222", numbers.numberToCall(afterEscalation = true))
    }

    @Test
    fun `falls back when a number is missing`() {
        val noGuardian = numbers.copy(guardianPhone = null)
        assertEquals("Lola" to "09181112222", noGuardian.numberToCall(afterEscalation = false))
        val noContacts = numbers.copy(contactPhones = emptyList())
        assertEquals("Maria" to "09171234567", noContacts.numberToCall(afterEscalation = true))
        assertNull(noContacts.copy(guardianPhone = null).numberToCall(afterEscalation = false))
    }
}
