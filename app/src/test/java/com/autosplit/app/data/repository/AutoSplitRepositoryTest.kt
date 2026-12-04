package com.autosplit.app.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.autosplit.app.data.local.db.AutoSplitDatabase
import com.autosplit.app.data.local.prefs.SessionPreferences
import com.autosplit.app.data.remote.CashfreeOrderSession
import com.autosplit.app.data.remote.CashfreePaymentGateway
import com.autosplit.app.data.remote.RemoteResult
import com.autosplit.app.data.remote.UnconfiguredAuthRemoteGateway
import com.autosplit.app.data.remote.UnconfiguredLedgerRemoteGateway
import com.autosplit.app.domain.LedgerCalculator
import com.autosplit.app.domain.model.HouseholdDefaults
import com.autosplit.app.domain.model.LoadState
import com.autosplit.app.domain.model.RepaymentConfirmationStatus
import com.autosplit.app.domain.model.SyncStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AutoSplitRepositoryTest {

    private lateinit var db: AutoSplitDatabase
    private lateinit var repository: AutoSplitRepository
    private var syncScheduledCount = 0

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AutoSplitDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        syncScheduledCount = 0

        val fakeCashfree = object : CashfreePaymentGateway {
            override val isConfigured: Boolean = true
            override suspend fun createPaymentOrder(
                householdId: String,
                fromMemberId: String,
                toMemberId: String,
                amountPaise: Long,
                clientTransactionId: String
            ): RemoteResult<CashfreeOrderSession> {
                return RemoteResult.Success(CashfreeOrderSession("cf_order_123", "session_abc"))
            }

            override suspend fun verifyPaymentStatus(orderId: String): RemoteResult<RepaymentConfirmationStatus> {
                return RemoteResult.Success(RepaymentConfirmationStatus.PENDING_VERIFICATION)
            }
        }

        repository = AutoSplitRepository(
            dao = db.autoSplitDao(),
            sessionPreferences = SessionPreferences(context),
            authRemoteGateway = UnconfiguredAuthRemoteGateway(),
            ledgerRemoteGateway = UnconfiguredLedgerRemoteGateway(),
            cashfreePaymentGateway = fakeCashfree,
            scheduleBackgroundSync = { syncScheduledCount++ }
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun acceptanceFlow_newHouseholdRentEmptyLedgerPurchaseAndRepayment() = runTest {
        val session = repository.createHousehold(
            householdName = "Flat 4B",
            signedInName = "Aarav",
            signedInContact = "",
            roommateTwoName = "Bhavya",
            roommateTwoContact = "",
            roommateThreeName = "Chirag",
            roommateThreeContact = ""
        ).getOrThrow()

        val initial = repository.observeLedger(
            session.householdId!!,
            session.signedInMemberId!!
        ).first { it is LoadState.Ready } as LoadState.Ready

        assertEquals(HouseholdDefaults.MONTHLY_RENT_PER_PERSON_PAISE, initial.data.household.monthlyRentPerPersonPaise)
        assertEquals(HouseholdDefaults.MONTHLY_RENT_TOTAL_PAISE, initial.data.household.monthlyRentTotalPaise)
        assertTrue(initial.data.expenses.isEmpty())
        assertTrue(initial.data.repayments.isEmpty())

        val roommate2 = initial.data.members[1]
        val participantIds = initial.data.members.map { it.id }

        // Save purchase idempotently; second call with same clientTransactionId must be ignored
        val firstSave = repository.saveExpense(
            householdId = session.householdId!!,
            clientTransactionId = "idemp-exp-1",
            description = "Electricity",
            amountPaise = 30_000L,
            payerId = roommate2.id,
            orderedParticipantIds = participantIds
        ).getOrThrow()
        val duplicateSave = repository.saveExpense(
            householdId = session.householdId!!,
            clientTransactionId = "idemp-exp-1",
            description = "Electricity",
            amountPaise = 30_000L,
            payerId = roommate2.id,
            orderedParticipantIds = participantIds
        ).getOrThrow()

        assertTrue(firstSave)
        assertFalse(duplicateSave)

        val afterExpense = repository.observeLedger(
            session.householdId!!,
            session.signedInMemberId!!
        ).first { it is LoadState.Ready && it.data.expenses.size == 1 } as LoadState.Ready

        assertEquals(1, afterExpense.data.expenses.size)
        assertEquals(SyncStatus.WAITING_TO_SYNC, afterExpense.data.expenses.first().syncStatus)
        assertEquals(1, syncScheduledCount)

        // Initiating Cashfree order stores PENDING_VERIFICATION and does NOT reduce balance
        val cfOrder = repository.startCashfreeSettlement(
            householdId = session.householdId!!,
            clientTransactionId = "idemp-cf-1",
            fromMemberId = session.signedInMemberId!!,
            toMemberId = roommate2.id,
            amountPaise = 10_000L
        )
        assertTrue(cfOrder is RemoteResult.Success)

        val afterCfInit = repository.observeLedger(
            session.householdId!!,
            session.signedInMemberId!!
        ).first { it is LoadState.Ready && it.data.repayments.size == 1 } as LoadState.Ready

        val balancesWhilePending = LedgerCalculator.computeBalances(
            members = afterCfInit.data.members,
            signedInMemberId = session.signedInMemberId!!,
            expenses = afterCfInit.data.expenses,
            repayments = afterCfInit.data.repayments
        )
        assertEquals(10_000L, balancesWhilePending.youOwe.first().amountPaise)

        // Confirmed direct repayment reduces balance to zero while preserving Room spending
        repository.recordConfirmedDirectRepayment(
            householdId = session.householdId!!,
            clientTransactionId = "idemp-rep-1",
            fromMemberId = session.signedInMemberId!!,
            toMemberId = roommate2.id,
            amountPaise = 10_000L
        ).getOrThrow()

        val afterRepayment = repository.observeLedger(
            session.householdId!!,
            session.signedInMemberId!!
        ).first { it is LoadState.Ready && it.data.repayments.size == 2 } as LoadState.Ready

        val settledBalances = LedgerCalculator.computeBalances(
            members = afterRepayment.data.members,
            signedInMemberId = session.signedInMemberId!!,
            expenses = afterRepayment.data.expenses,
            repayments = afterRepayment.data.repayments
        )
        assertTrue(settledBalances.isEmpty)
        assertEquals(30_000L, afterRepayment.data.expenses.sumOf { it.amountPaise })
    }
}
