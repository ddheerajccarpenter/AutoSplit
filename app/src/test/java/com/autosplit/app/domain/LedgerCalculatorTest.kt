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
import java.time.ZoneId
import java.time.ZonedDateTime

class LedgerCalculatorTest {

    private val zone = ZoneId.of("Asia/Kolkata")
    private val members = listOf(
        Member("u1", "h1", "Member One", "", 0, isSignedInUser = true),
        Member("u2", "h1", "Member Two", "", 1, isSignedInUser = false),
        Member("u3", "h1", "Member Three", "", 2, isSignedInUser = false)
    )

    @Test
    fun emptyLedger_producesZeroTotalsAndEmptyBalances() {
        val overview = LedgerCalculator.computePeriodOverview(
            expenses = emptyList(),
            signedInMemberId = "u1",
            period = SpendingPeriod.MONTH
        )
        assertEquals(0L, overview.roomSpendingPaise)
        assertEquals(0L, overview.mySharePaise)
        assertTrue(overview.recentExpenses.isEmpty())

        val balances = LedgerCalculator.computeBalances(
            members = members,
            signedInMemberId = "u1",
            expenses = emptyList(),
            repayments = emptyList()
        )
        assertTrue(balances.isEmpty)
    }

    @Test
    fun confirmedRepaymentReducesBalanceWithoutIncreasingRoomSpending() {
        val now = ZonedDateTime.of(2026, 12, 4, 10, 0, 0, 0, zone).toInstant().toEpochMilli()
        val expense = ExpenseRecord(
            id = "e1",
            clientTransactionId = "tx-1",
            householdId = "h1",
            description = "Groceries",
            amountPaise = 30_000L, // ₹300 paid by u2, split ₹100 each
            payerId = "u2",
            participantShares = mapOf("u1" to 10_000L, "u2" to 10_000L, "u3" to 10_000L),
            createdAtMillis = now,
            syncStatus = SyncStatus.WAITING_TO_SYNC
        )

        val beforeRepaymentBalances = LedgerCalculator.computeBalances(
            members = members,
            signedInMemberId = "u1",
            expenses = listOf(expense),
            repayments = emptyList()
        )
        assertEquals(1, beforeRepaymentBalances.youOwe.size)
        assertEquals(10_000L, beforeRepaymentBalances.youOwe.first().amountPaise)

        // Pending Cashfree payment must NOT reduce balance
        val pendingCashfree = RepaymentRecord(
            id = "r-pending",
            clientTransactionId = "tx-r-pending",
            householdId = "h1",
            fromMemberId = "u1",
            toMemberId = "u2",
            amountPaise = 10_000L,
            createdAtMillis = now + 1000,
            paymentProvider = PaymentProvider.CASHFREE,
            paymentReference = "cf_order_1",
            confirmationStatus = RepaymentConfirmationStatus.PENDING_VERIFICATION,
            syncStatus = SyncStatus.WAITING_TO_SYNC
        )
        val afterPendingBalances = LedgerCalculator.computeBalances(
            members = members,
            signedInMemberId = "u1",
            expenses = listOf(expense),
            repayments = listOf(pendingCashfree)
        )
        assertEquals(10_000L, afterPendingBalances.youOwe.first().amountPaise)

        // Confirmed repayment settles balance while keeping Room spending at ₹300
        val confirmedRepayment = pendingCashfree.copy(
            id = "r-confirmed",
            clientTransactionId = "tx-r-confirmed",
            confirmationStatus = RepaymentConfirmationStatus.CONFIRMED
        )
        val afterConfirmedBalances = LedgerCalculator.computeBalances(
            members = members,
            signedInMemberId = "u1",
            expenses = listOf(expense),
            repayments = listOf(confirmedRepayment)
        )
        assertTrue(afterConfirmedBalances.isEmpty)

        val overview = LedgerCalculator.computePeriodOverview(
            expenses = listOf(expense),
            signedInMemberId = "u1",
            period = SpendingPeriod.DAY,
            nowMillis = now,
            zoneId = zone
        )
        assertEquals(30_000L, overview.roomSpendingPaise)
        assertEquals(10_000L, overview.mySharePaise)
    }

    @Test
    fun periodFiltering_excludesOutOfRangeExpenses() {
        val today = ZonedDateTime.of(2026, 12, 4, 11, 0, 0, 0, zone).toInstant().toEpochMilli()
        val twoDaysAgo = ZonedDateTime.of(2026, 12, 2, 11, 0, 0, 0, zone).toInstant().toEpochMilli()
        val expenses = listOf(
            ExpenseRecord("e1", "tx1", "h1", "Today item", 10_000L, "u1", mapOf("u1" to 5_000L, "u2" to 5_000L), today, SyncStatus.SYNCED),
            ExpenseRecord("e2", "tx2", "h1", "Earlier week item", 20_000L, "u1", mapOf("u1" to 10_000L, "u2" to 10_000L), twoDaysAgo, SyncStatus.SYNCED)
        )

        val dayOverview = LedgerCalculator.computePeriodOverview(expenses, "u1", SpendingPeriod.DAY, today, zone)
        assertEquals(10_000L, dayOverview.roomSpendingPaise)
        assertEquals(5_000L, dayOverview.mySharePaise)

        val weekOverview = LedgerCalculator.computePeriodOverview(expenses, "u1", SpendingPeriod.WEEK, today, zone)
        assertEquals(30_000L, weekOverview.roomSpendingPaise)
        assertEquals(15_000L, weekOverview.mySharePaise)
    }
}
