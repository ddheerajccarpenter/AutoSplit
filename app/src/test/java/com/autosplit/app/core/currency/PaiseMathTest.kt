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

    @Test
    fun release1_acceptance_quickEntryNinety_and_itemisedMultiPayerWithDelivery() {
        // Quick entry: ₹90 for three -> ₹30 each
        val quick = PaiseMath.splitEquallyInPaise(9_000L, listOf("A", "B", "C"))
        assertEquals(mapOf("A" to 3_000L, "B" to 3_000L, "C" to 3_000L), quick)

        // Itemised: A takes ₹180, B takes ₹120, C excluded, + ₹30 delivery proportionally -> ₹198, ₹132, ₹0
        val itemised = PaiseMath.computeItemisedSharesInPaise(
            items = listOf(
                com.autosplit.app.core.currency.ExpenseLineItemDraft("i1", "Paneer", 1, 18_000L, mapOf("A" to 1L)),
                com.autosplit.app.core.currency.ExpenseLineItemDraft("i2", "Dal", 1, 12_000L, mapOf("B" to 1L))
            ),
            adjustments = com.autosplit.app.core.currency.ItemisedSplitAdjustments(deliveryPaise = 3_000L)
        )
        assertEquals(33_000L, itemised.grandTotalPaise)
        assertEquals(mapOf("A" to 19_800L, "B" to 13_200L), itemised.finalSharesByMember)
    }

    @Test
    fun release1_exactPercentageAndWeightedSplitsSumStrictly() {
        val pct = PaiseMath.splitByPercentagesInPaise(10_001L, mapOf("A" to 5_000L, "B" to 3_000L, "C" to 2_000L))
        assertEquals(10_001L, pct.values.sum())

        val weights = PaiseMath.splitByWeightsInPaise(4_000L, mapOf("A" to 200L, "B" to 100L, "C" to 100L))
        assertEquals(mapOf("A" to 2_000L, "B" to 1_000L, "C" to 1_000L), weights)

        val exact = PaiseMath.validateExactSharesInPaise(5_000L, mapOf("A" to 3_500L, "B" to 1_500L, "C" to 0L))
        assertEquals(mapOf("A" to 3_500L, "B" to 1_500L), exact)
    }
}
