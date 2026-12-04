package com.autosplit.app.domain

import com.autosplit.app.core.time.SpendingPeriod
import com.autosplit.app.domain.model.ExpenseRecord
import com.autosplit.app.domain.model.Member
import com.autosplit.app.domain.model.PaymentProvider
import com.autosplit.app.domain.model.RepaymentConfirmationStatus
import com.autosplit.app.domain.model.RepaymentRecord
import com.autosplit.app.domain.model.SyncStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LedgerCalculatorTest {

    private val members = listOf(
        Member("A", "h1", "Roommate A", "a@test", 0, isSignedInUser = true),
        Member("B", "h1", "Roommate B", "b@test", 1, isSignedInUser = false),
        Member("C", "h1", "Roommate C", "c@test", 2, isSignedInUser = false)
    )

    @Test
    fun emptyLedger_producesZeroTotalsAndEmptyBalances() {
        val overview = LedgerCalculator.computePeriodOverview(
            expenses = emptyList(),
            signedInMemberId = "A",
            period = SpendingPeriod.MONTH
        )
        assertEquals(0L, overview.roomSpendingPaise)
        assertEquals(0L, overview.mySharePaise)
        assertTrue(overview.recentExpenses.isEmpty())

        val balances = LedgerCalculator.computeBalances(
            members = members,
            signedInMemberId = "A",
            expenses = emptyList(),
            repayments = emptyList()
        )
        assertTrue(balances.isEmpty)
    }

    @Test
    fun specCases_fifteenThreeWay_sixtyTwoWay_and_awaitingVsConfirmedSettlement() {
        // Case 1: A buys ₹15 item for A, B, C
        val exp1 = ExpenseRecord(
            id = "e1",
            clientOperationId = "op1",
            householdId = "h1",
            description = "Milk",
            amountPaise = 1_500L,
            payerId = "A",
            recordedById = "A",
            purchaseDateIso = "2026-12-04",
            participantShares = mapOf("A" to 500L, "B" to 500L, "C" to 500L),
            createdAtMillis = 1000L,
            syncStatus = SyncStatus.SYNCED
        )

        val balAInitial = LedgerCalculator.computeBalances(members, "A", listOf(exp1), emptyList())
        assertEquals(1_000L, balAInitial.owedToYou.sumOf { it.amountPaise })
        val balBInitial = LedgerCalculator.computeBalances(members, "B", listOf(exp1), emptyList())
        assertEquals(500L, balBInitial.youOwe.single().amountPaise)

        // Pending "I've paid" report stays AWAITING_CONFIRMATION and does NOT reduce balance
        val pendingBtoA = RepaymentRecord(
            id = "r1",
            clientOperationId = "rop1",
            householdId = "h1",
            fromMemberId = "B",
            toMemberId = "A",
            amountPaise = 500L,
            createdAtMillis = 2000L,
            paymentProvider = PaymentProvider.UPI_MANUAL,
            externalReference = null,
            confirmationStatus = RepaymentConfirmationStatus.AWAITING_CONFIRMATION,
            syncStatus = SyncStatus.WAITING_TO_SYNC
        )
        val balAPending = LedgerCalculator.computeBalances(members, "A", listOf(exp1), listOf(pendingBtoA))
        assertEquals(1_000L, balAPending.owedToYou.sumOf { it.amountPaise })
        assertEquals(1, balAPending.pendingSettlements.size)

        // Confirmed repayment clears B's ₹5 while C still owes ₹5 and Room spending stays ₹15
        val confirmedBtoA = pendingBtoA.copy(confirmationStatus = RepaymentConfirmationStatus.CONFIRMED)
        val balAConfirmed = LedgerCalculator.computeBalances(members, "A", listOf(exp1), listOf(confirmedBtoA))
        assertEquals(1, balAConfirmed.owedToYou.size)
        assertEquals("C", balAConfirmed.owedToYou.single().member.id)
        assertEquals(500L, balAConfirmed.owedToYou.single().amountPaise)

        // Case 3: B buys ₹60 item shared only by B and C -> A's share is ₹0
        val exp2 = ExpenseRecord(
            id = "e2",
            clientOperationId = "op2",
            householdId = "h1",
            description = "Dinner",
            amountPaise = 6_000L,
            payerId = "B",
            recordedById = "B",
            purchaseDateIso = "2026-12-04",
            participantShares = mapOf("B" to 3_000L, "C" to 3_000L),
            createdAtMillis = 3000L,
            syncStatus = SyncStatus.SYNCED
        )
        val aOverview = LedgerCalculator.computePeriodOverview(
            expenses = listOf(exp1, exp2),
            signedInMemberId = "A",
            period = SpendingPeriod.DAY,
            nowMillis = java.time.ZonedDateTime.of(2026, 12, 4, 12, 0, 0, 0, java.time.ZoneId.of("Asia/Kolkata")).toInstant().toEpochMilli()
        )
        assertEquals(7_500L, aOverview.roomSpendingPaise)
        assertEquals(500L, aOverview.mySharePaise)
    }
}
