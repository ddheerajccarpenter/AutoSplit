package com.autosplit.app.core.currency

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PaiseMathTest {

    @Test
    fun parseRupeesToPaise_acceptsValidAmountsAndRejectsInvalidOnes() {
        assertEquals(500_00L, PaiseMath.parseRupeesToPaise("500"))
        assertEquals(120_50L, PaiseMath.parseRupeesToPaise("120.5"))
        assertEquals(120_50L, PaiseMath.parseRupeesToPaise("120.50"))
        assertEquals(1_650_000L, PaiseMath.parseRupeesToPaise("16,500"))

        assertNull(PaiseMath.parseRupeesToPaise(""))
        assertNull(PaiseMath.parseRupeesToPaise("0"))
        assertNull(PaiseMath.parseRupeesToPaise("0.00"))
        assertNull(PaiseMath.parseRupeesToPaise("-10"))
        assertNull(PaiseMath.parseRupeesToPaise("10.123"))
        assertNull(PaiseMath.parseRupeesToPaise("abc"))
    }

    @Test
    fun splitEquallyInPaise_distributesRemainderConsistentlyAndSumsExactly() {
        val threeWay = PaiseMath.splitEquallyInPaise(
            totalPaise = 10_000L, // ₹100
            orderedParticipantIds = listOf("m1", "m2", "m3")
        )
        assertEquals(3_334L, threeWay["m1"])
        assertEquals(3_333L, threeWay["m2"])
        assertEquals(3_333L, threeWay["m3"])
        assertEquals(10_000L, threeWay.values.sum())

        val twoRemainder = PaiseMath.splitEquallyInPaise(
            totalPaise = 10_001L,
            orderedParticipantIds = listOf("m1", "m2", "m3")
        )
        assertEquals(3_334L, twoRemainder["m1"])
        assertEquals(3_334L, twoRemainder["m2"])
        assertEquals(3_333L, twoRemainder["m3"])
        assertEquals(10_001L, twoRemainder.values.sum())

        // Changing selection order must NOT change who receives the extra paisa
        val scrambledOrder = PaiseMath.splitEquallyInPaise(
            totalPaise = 10_000L,
            orderedParticipantIds = listOf("m3", "m1", "m2")
        )
        assertEquals(threeWay, scrambledOrder)
    }

    @Test
    fun formatPaiseToRupees_formatsIndianGroupingAndZero() {
        assertEquals("₹0", PaiseMath.formatPaiseToRupees(0L))
        assertEquals("₹5,500", PaiseMath.formatPaiseToRupees(550_000L))
        assertEquals("₹16,500", PaiseMath.formatPaiseToRupees(1_650_000L))
        assertEquals("₹1,00,000", PaiseMath.formatPaiseToRupees(10_000_000L))
        assertEquals("₹33.34", PaiseMath.formatPaiseToRupees(3_334L))
        assertEquals("₹33.05", PaiseMath.formatPaiseToRupees(3_305L))
    }
}
