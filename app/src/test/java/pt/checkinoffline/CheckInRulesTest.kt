package pt.checkinoffline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pt.checkinoffline.domain.CheckInRules
import pt.checkinoffline.domain.Outcome

class CheckInRulesTest {
    @Test fun distinguishesThreeOutcomes() {
        assertEquals(Outcome.UNKNOWN, CheckInRules.decide(false, false))
        assertEquals(Outcome.USED, CheckInRules.decide(true, true))
        assertEquals(Outcome.ACCEPTED, CheckInRules.decide(true, false))
    }

    @Test fun tokensAreOpaqueAndUnique() {
        val tokens = List(100) { CheckInRules.newToken() }
        assertEquals(100, tokens.toSet().size)
        assertTrue(tokens.all { it.matches(Regex("CIO1-[0-9a-f-]{36}")) })
    }

    @Test fun scanRejectsBlankAndOversizedPayloads() {
        assertFalse(CheckInRules.validScan("  "))
        assertFalse(CheckInRules.validScan("a".repeat(4097)))
        assertTrue(CheckInRules.validScan("QR de outro sistema"))
    }
}
