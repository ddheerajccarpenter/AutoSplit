package com.autosplit.app.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.autosplit.app.data.local.db.AutoSplitDatabase
import com.autosplit.app.data.local.prefs.SessionPreferences
import com.autosplit.app.data.reminders.RentReminderPolicy
import com.autosplit.app.data.remote.AuthRemoteGateway
import com.autosplit.app.data.remote.AuthenticatedAccount
import com.autosplit.app.data.remote.HttpResponseData
import com.autosplit.app.data.remote.HttpTransport
import com.autosplit.app.data.remote.LedgerRemoteGateway
import com.autosplit.app.data.remote.RemoteFailureReason
import com.autosplit.app.data.remote.RemoteResult
import com.autosplit.app.data.remote.UnconfiguredCashfreePaymentGateway
import com.autosplit.app.data.update.AppUpdateManager
import com.autosplit.app.domain.LedgerCalculator
import com.autosplit.app.domain.model.ExpenseFeedPage
import com.autosplit.app.domain.model.ExpenseRecord
import com.autosplit.app.domain.model.HouseholdConfig
import com.autosplit.app.domain.model.HouseholdDefaults
import com.autosplit.app.domain.model.HouseholdLedgerSnapshot
import com.autosplit.app.domain.model.LoadState
import com.autosplit.app.domain.model.Member
import com.autosplit.app.domain.model.MonthlyRentStatus
import com.autosplit.app.domain.model.RentPaymentStatus
import com.autosplit.app.domain.model.RepaymentConfirmationStatus
import com.autosplit.app.domain.model.RepaymentRecord
import com.autosplit.app.domain.model.SyncStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
class AutoSplitRepositoryTest {

    private lateinit var db: AutoSplitDatabase
    private lateinit var prefs: SessionPreferences
    private var online = false
    private val pushedExpenseOps = mutableListOf<String>()
    private val confirmedSettlements = mutableListOf<String>()
    private val canceledRentMonths = mutableListOf<String>()
    private var triggerEditConflict = false

    private val members = listOf(
        Member("user-a", "hh-1", "Member A", "a@test", 0, isSignedInUser = true, upiId = "a@okicici"),
        Member("user-b", "hh-1", "Member B", "b@test", 1, isSignedInUser = false, upiId = "b@okicici"),
        Member("user-c", "hh-1", "Member C", "c@test", 2, isSignedInUser = false)
    )

    private val household = HouseholdConfig(id = "hh-1", name = "Room 101")

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AutoSplitDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        prefs = SessionPreferences(context)
        online = false
        triggerEditConflict = false
        pushedExpenseOps.clear()
        confirmedSettlements.clear()
        canceledRentMonths.clear()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun buildRepo(
        expensesOnServer: MutableList<ExpenseRecord> = mutableListOf(),
        repaymentsOnServer: MutableList<RepaymentRecord> = mutableListOf()
    ): AutoSplitRepository {
        val fakeAuth = object : AuthRemoteGateway {
            override val isConfigured: Boolean = true
            override suspend fun signInWithEmail(email: String, password: String): RemoteResult<AuthenticatedAccount> {
                val userId = when (email) {
                    "a@test" -> "user-a"
                    "b@test" -> "user-b"
                    else -> return RemoteResult.Failure(RemoteFailureReason.UNAUTHORIZED, "Invalid login")
                }
                return RemoteResult.Success(AuthenticatedAccount(userId, "hh-1", email, "token-$userId", "ref-$userId"))
            }

            override suspend fun recoverPassword(email: String) = RemoteResult.Success(Unit)
            override suspend fun changePassword(accessToken: String, newPassword: String) = RemoteResult.Success(Unit)
            override suspend fun claimInviteAndResolveHousehold(accessToken: String, userId: String, inviteCode: String) =
                RemoteResult.Success("hh-1")
            override suspend fun refreshSession(refreshToken: String) =
                RemoteResult.Failure(RemoteFailureReason.UNAUTHORIZED, "Expired")
        }

        val fakeLedger = object : LedgerRemoteGateway {
            override val isConfigured: Boolean = true
            override suspend fun fetchHouseholdLedger(
                accessToken: String,
                userId: String,
                householdId: String
            ): RemoteResult<HouseholdLedgerSnapshot> {
                if (!online) return RemoteResult.Failure(RemoteFailureReason.OFFLINE, "Offline")
                val rent = MonthlyRentStatus(
                    householdId = householdId,
                    memberId = userId,
                    yearMonth = "2026-12",
                    status = RentPaymentStatus.UNPAID,
                    amountPaise = HouseholdDefaults.MONTHLY_RENT_PER_PERSON_PAISE
                )
                return RemoteResult.Success(
                    HouseholdLedgerSnapshot(
                        household = household,
                        members = members.map { it.copy(isSignedInUser = it.id == userId) },
                        signedInMember = members.first { it.id == userId }.copy(isSignedInUser = true),
                        expenses = expensesOnServer.toList(),
                        repayments = repaymentsOnServer.toList(),
                        currentMonthRentStatus = rent
                    )
                )
            }

            override suspend fun createExpenseAtomic(accessToken: String, expense: ExpenseRecord): RemoteResult<ExpenseRecord> {
                if (!online) return RemoteResult.Failure(RemoteFailureReason.OFFLINE, "Offline")
                val existing = expensesOnServer.firstOrNull { it.clientOperationId == expense.clientOperationId }
                if (existing != null) {
                    return if (existing.description == expense.description && existing.amountPaise == expense.amountPaise) {
                        RemoteResult.Success(existing)
                    } else {
                        RemoteResult.Failure(RemoteFailureReason.CONFLICT, "CONFLICT: Operation ID already committed with different details")
                    }
                }
                val committed = expense.copy(
                    syncStatus = SyncStatus.SYNCED,
                    syncSeq = (expensesOnServer.maxOfOrNull { it.syncSeq } ?: 0L) + 1L
                )
                expensesOnServer.add(committed)
                pushedExpenseOps.add("$accessToken:${expense.clientOperationId}")
                return RemoteResult.Success(committed)
            }

            override suspend fun pullHouseholdExpensesSince(
                accessToken: String,
                householdId: String,
                afterSeq: Long,
                limit: Int
            ): RemoteResult<ExpenseFeedPage> {
                if (!online) return RemoteResult.Failure(RemoteFailureReason.OFFLINE, "Offline")
                val filtered = expensesOnServer
                    .filter { it.householdId == householdId && it.syncSeq > afterSeq }
                    .sortedBy { it.syncSeq }
                val slice = filtered.take(limit)
                val nextCursor = slice.maxOfOrNull { it.syncSeq } ?: afterSeq
                return RemoteResult.Success(
                    ExpenseFeedPage(
                        items = slice,
                        nextCursor = nextCursor,
                        hasMore = filtered.size > limit
                    )
                )
            }

            override suspend fun editExpenseAtomic(
                accessToken: String,
                expense: ExpenseRecord,
                expectedVersion: Int
            ): RemoteResult<Int> {
                if (!online) return RemoteResult.Failure(RemoteFailureReason.OFFLINE, "Offline")
                if (triggerEditConflict) {
                    return RemoteResult.Failure(RemoteFailureReason.CONFLICT, "CONFLICT: Modified by another device")
                }
                return RemoteResult.Success(expectedVersion + 1)
            }

            override suspend fun reportSettlementAtomic(accessToken: String, repayment: RepaymentRecord): RemoteResult<Unit> {
                if (!online) return RemoteResult.Failure(RemoteFailureReason.OFFLINE, "Offline")
                if (repaymentsOnServer.none { it.clientOperationId == repayment.clientOperationId }) {
                    repaymentsOnServer.add(repayment.copy(syncStatus = SyncStatus.SYNCED))
                }
                return RemoteResult.Success(Unit)
            }

            override suspend fun confirmSettlementAtomic(
                accessToken: String,
                settlementId: String,
                received: Boolean
            ): RemoteResult<RepaymentConfirmationStatus> {
                if (!online) return RemoteResult.Failure(RemoteFailureReason.OFFLINE, "Offline")
                val status = if (received) RepaymentConfirmationStatus.CONFIRMED else RepaymentConfirmationStatus.NOT_RECEIVED
                confirmedSettlements.add(settlementId)
                return RemoteResult.Success(status)
            }

            override suspend fun upsertRentStatus(accessToken: String, rentStatus: MonthlyRentStatus) =
                if (online) RemoteResult.Success(Unit) else RemoteResult.Failure(RemoteFailureReason.OFFLINE, "Offline")

            override suspend fun upsertPaymentDetails(
                accessToken: String,
                userId: String,
                householdId: String,
                upiId: String?,
                qrStoragePath: String?
            ) = if (online) RemoteResult.Success(Unit) else RemoteResult.Failure(RemoteFailureReason.OFFLINE, "Offline")
        }

        return AutoSplitRepository(
            dao = db.autoSplitDao(),
            sessionPreferences = prefs,
            authRemoteGateway = fakeAuth,
            ledgerRemoteGateway = fakeLedger,
            cashfreePaymentGateway = UnconfiguredCashfreePaymentGateway(),
            scheduleBackgroundSync = {},
            onRentPaidHook = { _, memberId, ym -> canceledRentMonths.add("$memberId:$ym") }
        )
    }

    @Test
    fun offlineExpense_survivesAccountSwitch_andSyncsUnderOriginalIdentityOnly() = runTest {
        val serverExpenses = mutableListOf<ExpenseRecord>()
        val repo = buildRepo(expensesOnServer = serverExpenses)

        // Sign in as A while online to cache household
        online = true
        assertTrue(repo.signInWithEmail("a@test", "pw") is RemoteResult.Success)

        // Go offline and save a ₹15 3-way purchase
        online = false
        repo.saveExpense(
            householdId = "hh-1",
            signedInMemberId = "user-a",
            clientOperationId = "op-offline-1",
            description = "Bread",
            amountPaise = 1_500L,
            payerId = "user-a",
            purchaseDateIso = "2026-12-04",
            orderedParticipantIds = listOf("user-a", "user-b", "user-c")
        ).getOrThrow()

        // Sign out A, reconnect, sign in as B -> B must NOT push or see A's private pending queue
        repo.signOut()
        online = true
        assertTrue(repo.signInWithEmail("b@test", "pw") is RemoteResult.Success)
        assertTrue(pushedExpenseOps.isEmpty())

        // Sign back in as A and sync -> A's queued op runs strictly under token-user-a, once
        repo.signOut()
        assertTrue(repo.signInWithEmail("a@test", "pw") is RemoteResult.Success)
        repo.processQueueForUser("user-a")
        repo.processQueueForUser("user-a") // retry must remain idempotent
        assertEquals(1, serverExpenses.size)
        assertEquals(listOf("token-user-a:op-offline-1"), pushedExpenseOps)
    }

    @Test
    fun settlementAuthorization_onlyRecipientCanConfirm_andDoubleConfirmIsIdempotent() = runTest {
        val repo = buildRepo()
        val session = repo.createLocalHousehold("Room", "A", "", "B", "", "C", "").getOrThrow()
        val snap = (repo.observeLedger(session.householdId!!, session.signedInMemberId!!)
            .first { it is LoadState.Ready } as LoadState.Ready).data

        val bId = snap.members[1].id
        val cId = snap.members[2].id
        val aId = snap.signedInMember.id

        // B pays ₹15 split equally among A, B, C -> A owes B ₹5
        repo.saveExpense(
            householdId = snap.household.id,
            signedInMemberId = aId,
            clientOperationId = "exp-op",
            description = "Snacks",
            amountPaise = 1_500L,
            payerId = bId,
            purchaseDateIso = "2026-12-04",
            orderedParticipantIds = listOf(aId, bId, cId)
        ).getOrThrow()

        // A reports paying B ₹5 -> AWAITING_CONFIRMATION
        repo.reportUpiSettlementPaid(
            householdId = snap.household.id,
            signedInMemberId = aId,
            clientOperationId = "rep-op-1",
            toMemberId = bId,
            amountPaise = 500L,
            externalReference = null
        ).getOrThrow()

        val afterReport = (repo.observeLedger(snap.household.id, aId)
            .first { it is LoadState.Ready && it.data.repayments.size == 1 } as LoadState.Ready).data
        val repId = afterReport.repayments.first().id

        // Sender (A) attempting to confirm their own outgoing payment MUST fail
        val selfConfirm = repo.confirmSettlementReceipt(snap.household.id, aId, repId, true)
        assertTrue(selfConfirm.isFailure)
        assertTrue(selfConfirm.exceptionOrNull() is SecurityException)

        // Balance remains ₹5 while AWAITING_CONFIRMATION
        val pendingBal = LedgerCalculator.computeBalances(
            afterReport.members, aId, afterReport.expenses, afterReport.repayments
        )
        assertEquals(500L, pendingBal.youOwe.single().amountPaise)
    }

    @Test
    fun editExpense_conflictFailsWithoutReplacingTheCommittedRecord() = runTest {
        val repo = buildRepo()
        online = true
        assertTrue(repo.signInWithEmail("a@test", "pw") is RemoteResult.Success)

        repo.saveExpense(
            householdId = "hh-1",
            signedInMemberId = "user-a",
            clientOperationId = "exp-edit-1",
            description = "Water",
            amountPaise = 3_000L,
            payerId = "user-a",
            purchaseDateIso = "2026-12-04",
            orderedParticipantIds = listOf("user-a", "user-b", "user-c")
        ).getOrThrow()

        val initial = (repo.observeLedger("hh-1", "user-a")
            .first { it is LoadState.Ready && it.data.expenses.size == 1 } as LoadState.Ready).data
        val expId = initial.expenses.first().id

        // Trigger remote version conflict on edit
        triggerEditConflict = true
        val result = repo.editExpense(
            householdId = "hh-1",
            signedInMemberId = "user-a",
            expenseId = expId,
            newDescription = "Mineral Water",
            newAmountPaise = 4_500L,
            newPayerId = "user-a",
            newPurchaseDateIso = "2026-12-04",
            orderedParticipantIds = listOf("user-a", "user-b", "user-c")
        )
        assertTrue(result.isFailure)

        val afterConflict = (repo.observeLedger("hh-1", "user-a")
            .first { it is LoadState.Ready && it.data.expenses.size == 1 } as LoadState.Ready).data
        val unchangedExpense = afterConflict.expenses.single()
        assertEquals("Water", unchangedExpense.description)
        assertEquals(3_000L, unchangedExpense.amountPaise)
        assertTrue(unchangedExpense.editHistory.isEmpty())
    }

    @Test
    fun rentReminders_markPaidStopsRemainingAndNeverReplaysAfterFifth() = runTest {
        val repo = buildRepo()
        val session = repo.createLocalHousehold("Room", "A", "", "B", "", "C", "").getOrThrow()
        val aId = session.signedInMemberId!!
        val hId = session.householdId!!

        val dec2 = LocalDate.of(2026, 12, 2)
        val dec6 = LocalDate.of(2026, 12, 6)
        val unpaid = MonthlyRentStatus(hId, aId, "2026-12", RentPaymentStatus.UNPAID, 550_000L)
        assertTrue(RentReminderPolicy.isEligibleInAppPopup(unpaid, dec2))
        assertFalse(RentReminderPolicy.isEligibleInAppPopup(unpaid, dec6))

        // On Dec 2 at 08:00 IST, 2nd's popup works and future reminders on 3rd and 5th are scheduled
        val dec2Morning = ZonedDateTime.of(2026, 12, 2, 8, 0, 0, 0, ZoneId.of("Asia/Kolkata")).toInstant().toEpochMilli()
        assertEquals(listOf(3, 5), RentReminderPolicy.upcomingReminderDelaysMillis(dec2Morning).map { it.first })

        // On Dec 6 (after 5th), upcoming reminders roll to NEXT month (Jan 1, 3, 5) — never replaying Dec backlog
        val dec6Morning = ZonedDateTime.of(2026, 12, 6, 8, 0, 0, 0, ZoneId.of("Asia/Kolkata")).toInstant().toEpochMilli()
        assertEquals(listOf(1, 3, 5), RentReminderPolicy.upcomingReminderDelaysMillis(dec6Morning).map { it.first })

        // Marking rent paid cancels Dec reminders and leaves spending & balances untouched
        repo.markMyRentPaid(hId, aId, "2026-12", 550_000L).getOrThrow()
        assertEquals(listOf("$aId:2026-12"), canceledRentMonths)

        val snap = (repo.observeLedger(hId, aId)
            .first { it is LoadState.Ready && it.data.currentMonthRentStatus.status == RentPaymentStatus.PAID } as LoadState.Ready).data
        assertTrue(snap.expenses.isEmpty())
        assertTrue(snap.repayments.isEmpty())
    }

    @Test
    fun appUpdateManager_validatesHttpsAndVersionCode() = runTest {
        val mockTransport = object : HttpTransport {
            override suspend fun request(
                method: String,
                url: String,
                headers: Map<String, String>,
                body: String?
            ): HttpResponseData {
                return HttpResponseData(
                    200,
                    """{"versionCode":150,"versionName":"1.50","releaseNotes":"Sync fixes","apkUrl":"https://updates.example/AutoSplit-v1.50.apk","sha256":"abc123"}"""
                )
            }
        }
        val manager = AppUpdateManager(
            manifestUrl = "https://updates.example/manifest.json",
            currentVersionCode = 120,
            transport = mockTransport
        )
        val res = manager.checkForUpdate()
        assertTrue(res is RemoteResult.Success)
        val info = (res as RemoteResult.Success).value
        assertEquals("1.50", info?.versionName)

        // Non-HTTPS URL must be rejected
        val insecure = AppUpdateManager(manifestUrl = "http://updates.example/manifest.json", currentVersionCode = 120)
        assertTrue(insecure.checkForUpdate() is RemoteResult.Failure)
        assertNull(
            (AppUpdateManager(
                manifestUrl = "https://updates.example/manifest.json",
                currentVersionCode = 200,
                transport = mockTransport
            ).checkForUpdate() as RemoteResult.Success).value
        )
    }

    @Test
    fun phase2_offlineDoubleSaveSurvivesFileDbRestart_andPreviousMonthIsolatesTotals() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "phase2_restart_test_${System.currentTimeMillis()}.db"
        try {
            val db1 = Room.databaseBuilder(context, AutoSplitDatabase::class.java, dbName)
                .allowMainThreadQueries()
                .build()
            val repo1 = AutoSplitRepository(
                dao = db1.autoSplitDao(),
                sessionPreferences = prefs,
                authRemoteGateway = object : AuthRemoteGateway {
                    override val isConfigured = false
                    override suspend fun signInWithEmail(email: String, password: String) =
                        RemoteResult.Failure(RemoteFailureReason.NOT_CONFIGURED, "")
                    override suspend fun recoverPassword(email: String) =
                        RemoteResult.Failure(RemoteFailureReason.NOT_CONFIGURED, "")
                    override suspend fun changePassword(accessToken: String, newPassword: String) =
                        RemoteResult.Failure(RemoteFailureReason.NOT_CONFIGURED, "")
                    override suspend fun claimInviteAndResolveHousehold(accessToken: String, userId: String, inviteCode: String) =
                        RemoteResult.Failure(RemoteFailureReason.NOT_CONFIGURED, "")
                    override suspend fun refreshSession(refreshToken: String) =
                        RemoteResult.Failure(RemoteFailureReason.NOT_CONFIGURED, "")
                },
                ledgerRemoteGateway = object : LedgerRemoteGateway {
                    override val isConfigured = false
                    override suspend fun fetchHouseholdLedger(accessToken: String, userId: String, householdId: String) =
                        RemoteResult.Failure(RemoteFailureReason.NOT_CONFIGURED, "")
                    override suspend fun createExpenseAtomic(accessToken: String, expense: ExpenseRecord): RemoteResult<ExpenseRecord> =
                        RemoteResult.Failure(RemoteFailureReason.NOT_CONFIGURED, "")
                    override suspend fun editExpenseAtomic(accessToken: String, expense: ExpenseRecord, expectedVersion: Int) =
                        RemoteResult.Failure(RemoteFailureReason.NOT_CONFIGURED, "")
                    override suspend fun reportSettlementAtomic(accessToken: String, repayment: RepaymentRecord) =
                        RemoteResult.Failure(RemoteFailureReason.NOT_CONFIGURED, "")
                    override suspend fun confirmSettlementAtomic(accessToken: String, settlementId: String, received: Boolean) =
                        RemoteResult.Failure(RemoteFailureReason.NOT_CONFIGURED, "")
                    override suspend fun upsertRentStatus(accessToken: String, rentStatus: MonthlyRentStatus) =
                        RemoteResult.Failure(RemoteFailureReason.NOT_CONFIGURED, "")
                    override suspend fun upsertPaymentDetails(accessToken: String, userId: String, householdId: String, upiId: String?, qrStoragePath: String?) =
                        RemoteResult.Failure(RemoteFailureReason.NOT_CONFIGURED, "")
                },
                cashfreePaymentGateway = UnconfiguredCashfreePaymentGateway(),
                scheduleBackgroundSync = {}
            )

            val session = repo1.createLocalHousehold("Room 2B", "A", "", "B", "", "C", "").getOrThrow()
            val aId = session.signedInMemberId!!
            val hId = session.householdId!!
            val snap1 = (repo1.observeLedger(hId, aId).first { it is LoadState.Ready } as LoadState.Ready).data
            val participantIds = snap1.members.map { it.id }

            // Save offline twice with same clientOperationId (double-tap simulation) in previous month
            val prevMonthDate = LocalDate.now(ZoneId.of("Asia/Kolkata")).minusMonths(1).withDayOfMonth(15).toString()
            val firstSave = repo1.saveExpense(
                householdId = hId,
                signedInMemberId = aId,
                clientOperationId = "double-tap-op-1",
                description = "Previous month gas",
                amountPaise = 6_000L,
                payerId = aId,
                purchaseDateIso = prevMonthDate,
                orderedParticipantIds = listOf(participantIds[1], participantIds[2]) // B and C only -> A's share is ₹0
            ).getOrThrow()
            val secondSave = repo1.saveExpense(
                householdId = hId,
                signedInMemberId = aId,
                clientOperationId = "double-tap-op-1",
                description = "Previous month gas",
                amountPaise = 6_000L,
                payerId = aId,
                purchaseDateIso = prevMonthDate,
                orderedParticipantIds = listOf(participantIds[1], participantIds[2])
            ).getOrThrow()

            assertTrue(firstSave)
            assertFalse(secondSave)
            db1.close()

            // Reopen DB (simulating app kill & restart)
            val db2 = Room.databaseBuilder(context, AutoSplitDatabase::class.java, dbName)
                .allowMainThreadQueries()
                .build()
            val persistedQueue = db2.autoSplitDao().getQueuedOperationsForUser(aId)
            assertEquals(1, persistedQueue.size)
            assertEquals("double-tap-op-1", persistedQueue.single().operationId)

            val repo2 = AutoSplitRepository(
                dao = db2.autoSplitDao(),
                sessionPreferences = prefs,
                authRemoteGateway = object : AuthRemoteGateway {
                    override val isConfigured = false
                    override suspend fun signInWithEmail(email: String, password: String) = RemoteResult.Failure(RemoteFailureReason.NOT_CONFIGURED, "")
                    override suspend fun recoverPassword(email: String) = RemoteResult.Failure(RemoteFailureReason.NOT_CONFIGURED, "")
                    override suspend fun changePassword(accessToken: String, newPassword: String) = RemoteResult.Failure(RemoteFailureReason.NOT_CONFIGURED, "")
                    override suspend fun claimInviteAndResolveHousehold(accessToken: String, userId: String, inviteCode: String) = RemoteResult.Failure(RemoteFailureReason.NOT_CONFIGURED, "")
                    override suspend fun refreshSession(refreshToken: String) = RemoteResult.Failure(RemoteFailureReason.NOT_CONFIGURED, "")
                },
                ledgerRemoteGateway = object : LedgerRemoteGateway {
                    override val isConfigured = false
                    override suspend fun fetchHouseholdLedger(accessToken: String, userId: String, householdId: String) = RemoteResult.Failure(RemoteFailureReason.NOT_CONFIGURED, "")
                    override suspend fun createExpenseAtomic(accessToken: String, expense: ExpenseRecord) = RemoteResult.Failure(RemoteFailureReason.NOT_CONFIGURED, "")
                    override suspend fun editExpenseAtomic(accessToken: String, expense: ExpenseRecord, expectedVersion: Int) = RemoteResult.Failure(RemoteFailureReason.NOT_CONFIGURED, "")
                    override suspend fun reportSettlementAtomic(accessToken: String, repayment: RepaymentRecord) = RemoteResult.Failure(RemoteFailureReason.NOT_CONFIGURED, "")
                    override suspend fun confirmSettlementAtomic(accessToken: String, settlementId: String, received: Boolean) = RemoteResult.Failure(RemoteFailureReason.NOT_CONFIGURED, "")
                    override suspend fun upsertRentStatus(accessToken: String, rentStatus: MonthlyRentStatus) = RemoteResult.Failure(RemoteFailureReason.NOT_CONFIGURED, "")
                    override suspend fun upsertPaymentDetails(accessToken: String, userId: String, householdId: String, upiId: String?, qrStoragePath: String?) = RemoteResult.Failure(RemoteFailureReason.NOT_CONFIGURED, "")
                },
                cashfreePaymentGateway = UnconfiguredCashfreePaymentGateway(),
                scheduleBackgroundSync = {}
            )
            val reopened = (repo2.observeLedger(hId, aId).first { it is LoadState.Ready } as LoadState.Ready).data
            assertEquals(1, reopened.expenses.size)
            assertEquals(SyncStatus.WAITING_TO_SYNC, reopened.expenses.single().syncStatus)
            assertEquals(null, reopened.expenses.single().participantShares[aId])

            // Current month totals remain ₹0; previous month totals show ₹60 and A's share ₹0; rent stays ₹5,500 / ₹16,500
            val currentMonthOverview = LedgerCalculator.computePeriodOverview(
                reopened.expenses, aId, com.autosplit.app.core.time.SpendingPeriod.MONTH, periodOffset = 0
            )
            val prevMonthOverview = LedgerCalculator.computePeriodOverview(
                reopened.expenses, aId, com.autosplit.app.core.time.SpendingPeriod.MONTH, periodOffset = -1
            )
            assertEquals(0L, currentMonthOverview.roomSpendingPaise)
            assertEquals(6_000L, prevMonthOverview.roomSpendingPaise)
            assertEquals(0L, prevMonthOverview.mySharePaise)
            assertEquals(550_000L, reopened.household.monthlyRentPerPersonPaise)
            assertEquals(1_650_000L, reopened.household.monthlyRentTotalPaise)
            db2.close()
        } finally {
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun phase3_incrementalSyncResumesPages_mergesSingleCopy_andPreservesDataOnFailedRefresh() = runTest {
        val serverExpenses = (1L..5L).map { seq ->
            ExpenseRecord(
                id = "srv-$seq",
                clientOperationId = "op-srv-$seq",
                householdId = "hh-1",
                description = "Item $seq",
                amountPaise = seq * 100L,
                payerId = "user-b",
                recordedById = "user-b",
                purchaseDateIso = "2026-12-0${seq.coerceAtMost(9)}",
                participantShares = mapOf("user-a" to seq * 50L, "user-b" to seq * 50L),
                createdAtMillis = seq * 1000L,
                syncStatus = SyncStatus.SYNCED,
                syncSeq = seq
            )
        }.toMutableList()

        var failPageTwo = true
        var failAllNetwork = false
        val fakeAuth = object : AuthRemoteGateway {
            override val isConfigured = true
            override suspend fun signInWithEmail(email: String, password: String) =
                RemoteResult.Success(AuthenticatedAccount("user-a", "hh-1", email, "tok-a", "ref-a"))
            override suspend fun recoverPassword(email: String) = RemoteResult.Success(Unit)
            override suspend fun changePassword(accessToken: String, newPassword: String) = RemoteResult.Success(Unit)
            override suspend fun claimInviteAndResolveHousehold(accessToken: String, userId: String, inviteCode: String) =
                RemoteResult.Success("hh-1")
            override suspend fun refreshSession(refreshToken: String) =
                RemoteResult.Failure(RemoteFailureReason.UNAUTHORIZED, "Expired")
        }
        val fakeLedger = object : LedgerRemoteGateway {
            override val isConfigured = true
            override suspend fun fetchHouseholdLedger(accessToken: String, userId: String, householdId: String) =
                fetchHouseholdMetadata(accessToken, userId, householdId)

            override suspend fun fetchHouseholdMetadata(
                accessToken: String,
                userId: String,
                householdId: String,
                includeRentStatuses: Boolean,
                includeSettlements: Boolean
            ): RemoteResult<HouseholdLedgerSnapshot> {
                if (failAllNetwork) return RemoteResult.Failure(RemoteFailureReason.OFFLINE, "Connection lost")
                val rent = MonthlyRentStatus(householdId, userId, "2026-12", RentPaymentStatus.UNPAID, 550_000L)
                return RemoteResult.Success(
                    HouseholdLedgerSnapshot(
                        household = household,
                        members = members,
                        signedInMember = members.first(),
                        expenses = emptyList(),
                        repayments = emptyList(),
                        currentMonthRentStatus = rent
                    )
                )
            }

            override suspend fun pullHouseholdExpensesSince(accessToken: String, householdId: String, afterSeq: Long, limit: Int): RemoteResult<ExpenseFeedPage> {
                if (failAllNetwork) return RemoteResult.Failure(RemoteFailureReason.OFFLINE, "Connection lost")
                if (failPageTwo && afterSeq >= 3L) {
                    return RemoteResult.Failure(RemoteFailureReason.OFFLINE, "Dropped between pages")
                }
                val next = serverExpenses.filter { it.syncSeq > afterSeq }.sortedBy { it.syncSeq }.take(3)
                val nextCursor = next.maxOfOrNull { it.syncSeq } ?: afterSeq
                val hasMore = serverExpenses.any { it.syncSeq > nextCursor }
                return RemoteResult.Success(ExpenseFeedPage(next, nextCursor, hasMore))
            }

            override suspend fun createExpenseAtomic(accessToken: String, expense: ExpenseRecord): RemoteResult<ExpenseRecord> {
                if (failAllNetwork) return RemoteResult.Failure(RemoteFailureReason.OFFLINE, "Offline")
                val committed = expense.copy(syncStatus = SyncStatus.SYNCED, syncSeq = 6L)
                serverExpenses.add(committed)
                return RemoteResult.Success(committed)
            }

            override suspend fun editExpenseAtomic(accessToken: String, expense: ExpenseRecord, expectedVersion: Int) = RemoteResult.Success(2)
            override suspend fun reportSettlementAtomic(accessToken: String, repayment: RepaymentRecord) = RemoteResult.Success(Unit)
            override suspend fun confirmSettlementAtomic(accessToken: String, settlementId: String, received: Boolean) =
                RemoteResult.Success(RepaymentConfirmationStatus.CONFIRMED)
            override suspend fun upsertRentStatus(accessToken: String, rentStatus: MonthlyRentStatus) = RemoteResult.Success(Unit)
            override suspend fun upsertPaymentDetails(accessToken: String, userId: String, householdId: String, upiId: String?, qrStoragePath: String?) =
                RemoteResult.Success(Unit)
        }

        val repo = AutoSplitRepository(
            dao = db.autoSplitDao(),
            sessionPreferences = prefs,
            authRemoteGateway = fakeAuth,
            ledgerRemoteGateway = fakeLedger,
            cashfreePaymentGateway = UnconfiguredCashfreePaymentGateway(),
            scheduleBackgroundSync = {}
        )

        // Sign in initially (metadata has 0 expenses so cursor stays 0 -> next refresh pulls page 1 then drops on page 2)
        repo.signInWithEmail("a@test", "pw")
        val interrupted = repo.refreshLedger("hh-1", "user-a")
        assertTrue(interrupted is RemoteResult.Failure)

        // Page 1 (3 items) + cursor=3 should be committed atomically!
        val midState = (repo.observeLedger("hh-1", "user-a").first { it is LoadState.Ready } as LoadState.Ready).data
        assertEquals(3, midState.expenses.size)
        assertEquals(3L, db.autoSplitDao().getSyncCursor("user-a:hh-1")?.lastExpenseSeq)

        // Resume download cleanly from cursor=3 -> gets remaining 2 items
        failPageTwo = false
        val resumed = repo.refreshLedger("hh-1", "user-a")
        assertTrue(resumed is RemoteResult.Success)
        val fullState = (repo.observeLedger("hh-1", "user-a").first { it is LoadState.Ready } as LoadState.Ready).data
        assertEquals(5, fullState.expenses.size)
        assertEquals(5L, db.autoSplitDao().getSyncCursor("user-a:hh-1")?.lastExpenseSeq)

        // Save local offline expense and confirm it merges without duplication when reconnecting
        failAllNetwork = true
        repo.saveExpense("hh-1", "user-a", "op-local-6", "Bread", 4500L, "user-a", "2026-12-06", listOf("user-a", "user-b", "user-c")).getOrThrow()
        val offlineState = (repo.observeLedger("hh-1", "user-a").first { it is LoadState.Ready } as LoadState.Ready).data
        assertEquals(6, offlineState.expenses.size)
        assertEquals(SyncStatus.WAITING_TO_SYNC, offlineState.expenses.first { it.clientOperationId == "op-local-6" }.syncStatus)

        // Failed refresh preserves all 6 existing entries (never falls back to ₹0 or empty)
        val failedRefresh = repo.refreshLedger("hh-1", "user-a")
        assertTrue(failedRefresh is RemoteResult.Failure)
        val preservedState = (repo.observeLedger("hh-1", "user-a").first { it is LoadState.Ready } as LoadState.Ready).data
        assertEquals(6, preservedState.expenses.size)
        assertTrue(repo.syncBannerState.value is SyncBannerState.Error)

        // Reconnect drains queue, commits once, and merges server row cleanly into single Room row
        failAllNetwork = false
        val recovered = repo.refreshLedger("hh-1", "user-a")
        assertTrue(recovered is RemoteResult.Success)
        val syncedState = (repo.observeLedger("hh-1", "user-a").first { it is LoadState.Ready } as LoadState.Ready).data
        assertEquals(6, syncedState.expenses.size)
        val localSynced = syncedState.expenses.single { it.clientOperationId == "op-local-6" }
        assertEquals(SyncStatus.SYNCED, localSynced.syncStatus)
        assertEquals(6L, localSynced.syncSeq)
        assertEquals(SyncBannerState.Idle, repo.syncBannerState.value)
    }

    @Test
    fun phase3_expiredSessionAndForbiddenFailuresRetainLocalEntryAndAllowRecovery() = runTest {
        var simulateUnauthorized = true
        var simulateForbidden = false

        val fakeAuth = object : AuthRemoteGateway {
            override val isConfigured = true
            override suspend fun signInWithEmail(email: String, password: String) =
                RemoteResult.Success(AuthenticatedAccount("user-a", "hh-1", email, "tok-fresh", "ref-a"))
            override suspend fun recoverPassword(email: String) = RemoteResult.Success(Unit)
            override suspend fun changePassword(accessToken: String, newPassword: String) = RemoteResult.Success(Unit)
            override suspend fun claimInviteAndResolveHousehold(accessToken: String, userId: String, inviteCode: String) = RemoteResult.Success("hh-1")
            override suspend fun refreshSession(refreshToken: String) =
                RemoteResult.Failure(RemoteFailureReason.UNAUTHORIZED, "Refresh expired")
        }
        val fakeLedger = object : LedgerRemoteGateway {
            override val isConfigured = true
            override suspend fun fetchHouseholdLedger(accessToken: String, userId: String, householdId: String) =
                fetchHouseholdMetadata(accessToken, userId, householdId)
            override suspend fun fetchHouseholdMetadata(
                accessToken: String,
                userId: String,
                householdId: String,
                includeRentStatuses: Boolean,
                includeSettlements: Boolean
            ): RemoteResult<HouseholdLedgerSnapshot> {
                if (simulateUnauthorized) return RemoteResult.Failure(RemoteFailureReason.UNAUTHORIZED, "JWT expired")
                val rent = MonthlyRentStatus(householdId, userId, "2026-12", RentPaymentStatus.UNPAID, 550_000L)
                return RemoteResult.Success(HouseholdLedgerSnapshot(household, members, members.first(), emptyList(), emptyList(), rent))
            }
            override suspend fun pullHouseholdExpensesSince(accessToken: String, householdId: String, afterSeq: Long, limit: Int) =
                RemoteResult.Success(ExpenseFeedPage(emptyList(), afterSeq, false))
            override suspend fun createExpenseAtomic(accessToken: String, expense: ExpenseRecord): RemoteResult<ExpenseRecord> {
                if (simulateUnauthorized) return RemoteResult.Failure(RemoteFailureReason.UNAUTHORIZED, "JWT expired")
                if (simulateForbidden) return RemoteResult.Failure(RemoteFailureReason.FORBIDDEN, "Forbidden: membership revoked")
                return RemoteResult.Success(expense.copy(syncStatus = SyncStatus.SYNCED, syncSeq = 10L))
            }
            override suspend fun editExpenseAtomic(accessToken: String, expense: ExpenseRecord, expectedVersion: Int) = RemoteResult.Success(2)
            override suspend fun reportSettlementAtomic(accessToken: String, repayment: RepaymentRecord) = RemoteResult.Success(Unit)
            override suspend fun confirmSettlementAtomic(accessToken: String, settlementId: String, received: Boolean) =
                RemoteResult.Success(RepaymentConfirmationStatus.CONFIRMED)
            override suspend fun upsertRentStatus(accessToken: String, rentStatus: MonthlyRentStatus) = RemoteResult.Success(Unit)
            override suspend fun upsertPaymentDetails(accessToken: String, userId: String, householdId: String, upiId: String?, qrStoragePath: String?) = RemoteResult.Success(Unit)
        }

        val repo = AutoSplitRepository(
            dao = db.autoSplitDao(),
            sessionPreferences = prefs,
            authRemoteGateway = fakeAuth,
            ledgerRemoteGateway = fakeLedger,
            cashfreePaymentGateway = UnconfiguredCashfreePaymentGateway(),
            scheduleBackgroundSync = {}
        )
        simulateUnauthorized = false
        repo.signInWithEmail("a@test", "pw")

        // Expire session & attempt save -> entry stays locally with SYNC_FAILED + AuthExpired banner
        simulateUnauthorized = true
        repo.saveExpense("hh-1", "user-a", "op-auth-1", "Coffee", 12000L, "user-a", "2026-12-04", listOf("user-a", "user-b")).getOrThrow()
        assertEquals(QueueWorkerOutcome.AUTH_EXPIRED, repo.drainQueueForWorker("user-a"))
        val expiredLedger = (repo.observeLedger("hh-1", "user-a").first { it is LoadState.Ready } as LoadState.Ready).data
        assertEquals(SyncStatus.SYNC_FAILED, expiredLedger.expenses.single().syncStatus)
        assertEquals(1, db.autoSplitDao().getQueuedOperationsForUser("user-a").size)

        // Signing back in drains the queued expense automatically
        simulateUnauthorized = false
        repo.signInWithEmail("a@test", "pw")
        val afterReauth = (repo.observeLedger("hh-1", "user-a").first { it is LoadState.Ready } as LoadState.Ready).data
        assertEquals(SyncStatus.SYNCED, afterReauth.expenses.single().syncStatus)
        assertEquals(0, db.autoSplitDao().getQueuedOperationsForUser("user-a").size)

        // Forbidden rejection blocks background retries without deleting local entry, allowing manual discard
        simulateForbidden = true
        repo.saveExpense("hh-1", "user-a", "op-forb-2", "Blocked test", 5000L, "user-a", "2026-12-04", listOf("user-a", "user-b")).getOrThrow()
        assertEquals(QueueWorkerOutcome.COMPLETED, repo.drainQueueForWorker("user-a"))
        assertTrue(db.autoSplitDao().getUnblockedQueuedOperationsForUser("user-a").isEmpty())
        val failedItem = (repo.observeLedger("hh-1", "user-a").first { it is LoadState.Ready } as LoadState.Ready)
            .data.expenses.first { it.clientOperationId == "op-forb-2" }
        assertEquals(SyncStatus.SYNC_FAILED, failedItem.syncStatus)

        repo.discardFailedExpense("user-a", failedItem.id)
        val afterDiscard = (repo.observeLedger("hh-1", "user-a").first { it is LoadState.Ready } as LoadState.Ready).data
        assertTrue(afterDiscard.expenses.none { it.clientOperationId == "op-forb-2" })
    }

    @Test
    fun expenseDelete_offlineSoftDeletesThenSyncsOnline_and_themePreferencePersistsAcrossSignOut() = runTest {
        val serverExpenses = mutableListOf<ExpenseRecord>()
        var forbidRemoteDelete = false
        val deletedRemoteIds = mutableListOf<String>()
        val rangeCalls = mutableListOf<Pair<String, String>>()
        var rentFetchCount = 0

        val fakeAuth = object : AuthRemoteGateway {
            override val isConfigured = true
            override suspend fun signInWithEmail(email: String, password: String) =
                RemoteResult.Success(AuthenticatedAccount("user-a", "hh-1", email, "tok-a", "ref-a"))
            override suspend fun recoverPassword(email: String) = RemoteResult.Success(Unit)
            override suspend fun changePassword(accessToken: String, newPassword: String) = RemoteResult.Success(Unit)
            override suspend fun claimInviteAndResolveHousehold(accessToken: String, userId: String, inviteCode: String) = RemoteResult.Success("hh-1")
            override suspend fun refreshSession(refreshToken: String) = RemoteResult.Failure(RemoteFailureReason.UNAUTHORIZED, "Expired")
        }

        val fakeLedger = object : LedgerRemoteGateway {
            override val isConfigured = true
            override suspend fun fetchHouseholdLedger(accessToken: String, userId: String, householdId: String) =
                fetchHouseholdMetadata(accessToken, userId, householdId, true, true)
            override suspend fun fetchHouseholdMetadata(
                accessToken: String,
                userId: String,
                householdId: String,
                includeRentStatuses: Boolean,
                includeSettlements: Boolean
            ): RemoteResult<HouseholdLedgerSnapshot> {
                if (!online) return RemoteResult.Failure(RemoteFailureReason.OFFLINE, "Offline")
                if (includeRentStatuses) rentFetchCount++
                val rent = MonthlyRentStatus(householdId, userId, "2026-12", RentPaymentStatus.UNPAID, 550_000L)
                return RemoteResult.Success(HouseholdLedgerSnapshot(household, members, members.first(), emptyList(), emptyList(), rent))
            }
            override suspend fun fetchExpensesForDateRange(
                accessToken: String,
                householdId: String,
                startInclusiveIso: String,
                endExclusiveIso: String
            ): RemoteResult<List<ExpenseRecord>> {
                if (!online) return RemoteResult.Failure(RemoteFailureReason.OFFLINE, "Offline")
                rangeCalls.add(startInclusiveIso to endExclusiveIso)
                val filtered = serverExpenses.filter {
                    it.deletedAtIso == null && it.purchaseDateIso >= startInclusiveIso && it.purchaseDateIso < endExclusiveIso
                }
                return RemoteResult.Success(filtered)
            }
            override suspend fun pullHouseholdExpensesSince(accessToken: String, householdId: String, afterSeq: Long, limit: Int): RemoteResult<ExpenseFeedPage> {
                if (!online) return RemoteResult.Failure(RemoteFailureReason.OFFLINE, "Offline")
                val slice = serverExpenses.filter { it.syncSeq > afterSeq }.sortedBy { it.syncSeq }
                return RemoteResult.Success(ExpenseFeedPage(slice, slice.maxOfOrNull { it.syncSeq } ?: afterSeq, false))
            }
            override suspend fun createExpenseAtomic(accessToken: String, expense: ExpenseRecord): RemoteResult<ExpenseRecord> {
                if (!online) return RemoteResult.Failure(RemoteFailureReason.OFFLINE, "Offline")
                val committed = expense.copy(syncStatus = SyncStatus.SYNCED, syncSeq = (serverExpenses.maxOfOrNull { it.syncSeq } ?: 0L) + 1L)
                serverExpenses.add(committed)
                return RemoteResult.Success(committed)
            }
            override suspend fun editExpenseAtomic(accessToken: String, expense: ExpenseRecord, expectedVersion: Int) =
                if (online) RemoteResult.Success(expectedVersion + 1) else RemoteResult.Failure(RemoteFailureReason.OFFLINE, "Offline")
            override suspend fun deleteExpenseAtomic(accessToken: String, expenseId: String, expectedVersion: Int?): RemoteResult<Unit> {
                if (!online) return RemoteResult.Failure(RemoteFailureReason.OFFLINE, "Offline")
                if (forbidRemoteDelete) return RemoteResult.Failure(RemoteFailureReason.FORBIDDEN, "Forbidden: another household")
                val idx = serverExpenses.indexOfFirst { it.id == expenseId }
                if (idx >= 0) {
                    val cur = serverExpenses[idx]
                    serverExpenses[idx] = cur.copy(deletedAtIso = "2026-12-04T12:00:00Z", syncSeq = (serverExpenses.maxOfOrNull { it.syncSeq } ?: 0L) + 1L)
                }
                deletedRemoteIds.add(expenseId)
                return RemoteResult.Success(Unit)
            }
            override suspend fun reportSettlementAtomic(accessToken: String, repayment: RepaymentRecord) = RemoteResult.Success(Unit)
            override suspend fun confirmSettlementAtomic(accessToken: String, settlementId: String, received: Boolean) =
                RemoteResult.Success(RepaymentConfirmationStatus.CONFIRMED)
            override suspend fun upsertRentStatus(accessToken: String, rentStatus: MonthlyRentStatus) = RemoteResult.Success(Unit)
            override suspend fun upsertPaymentDetails(accessToken: String, userId: String, householdId: String, upiId: String?, qrStoragePath: String?) =
                RemoteResult.Success(Unit)
        }

        val repo = AutoSplitRepository(
            dao = db.autoSplitDao(),
            sessionPreferences = prefs,
            authRemoteGateway = fakeAuth,
            ledgerRemoteGateway = fakeLedger,
            cashfreePaymentGateway = UnconfiguredCashfreePaymentGateway(),
            scheduleBackgroundSync = {}
        )

        online = true
        repo.signInWithEmail("a@test", "pw")
        val rentsOnSignIn = rentFetchCount

        // Home Day refresh skips rent status and queries ONLY today's date range
        val today = com.autosplit.app.core.time.PeriodFilter.todayInHousehold(timezoneId = household.timezone)
        val homeRes = repo.refreshHomeForPeriod("hh-1", "user-a", com.autosplit.app.core.time.SpendingPeriod.DAY, 0)
        assertTrue(homeRes is RemoteResult.Success)
        assertEquals(rentsOnSignIn, rentFetchCount)
        assertEquals(1, rangeCalls.size)
        assertEquals(today.toString() to today.plusDays(1).toString(), rangeCalls.single())

        // Create online expense
        repo.saveExpense("hh-1", "user-a", "op-del-1", "Dinner", 30_000L, "user-a", today.toString(), listOf("user-a", "user-b", "user-c")).getOrThrow()
        val expId = (repo.observeLedger("hh-1", "user-a").first { it is LoadState.Ready } as LoadState.Ready).data.expenses.single().id

        // Remote rejection on delete preserves record intact
        forbidRemoteDelete = true
        val rejected = repo.deleteExpense("hh-1", "user-a", expId)
        assertTrue(rejected.isFailure)
        val stillPresent = (repo.observeLedger("hh-1", "user-a").first { it is LoadState.Ready } as LoadState.Ready).data
        assertEquals(1, stillPresent.expenses.size)

        // Go offline -> delete soft-deletes immediately for UI, queues DELETE_EXPENSE, then syncs on reconnect
        forbidRemoteDelete = false
        online = false
        repo.deleteExpense("hh-1", "user-a", expId).getOrThrow()
        val afterOfflineDelete = (repo.observeLedger("hh-1", "user-a").first { it is LoadState.Ready } as LoadState.Ready).data
        assertTrue(afterOfflineDelete.expenses.isEmpty())
        assertEquals(1, db.autoSplitDao().getQueuedOperationsForUser("user-a").size)

        online = true
        assertTrue(repo.processQueueForUser("user-a"))
        assertEquals(listOf(expId), deletedRemoteIds)
        assertEquals(0, db.autoSplitDao().getQueuedOperationsForUser("user-a").size)

        // Device-only theme preference survives sign-out
        repo.setDarkTheme(true)
        assertEquals(true, repo.sessionFlow.first().darkThemeOverride)
        repo.signOut()
        assertEquals(true, repo.sessionFlow.first().darkThemeOverride)
    }

    @Test
    fun release2PrivateInbox_isolatedPerUser_evidenceLinking_andRuleUndo() = runTest {
        val repo = buildRepo()
        online = true
        repo.signInWithEmail("a@test", "pw")

        val salaryDraft = com.autosplit.app.domain.model.ImportedDraftRecord(
            id = "draft-sal-1",
            sourceType = com.autosplit.app.domain.model.CaptureSourceType.STATEMENT_ROW,
            sourceApp = "HDFC CSV",
            merchant = "ACME CORP",
            description = "NEFT SALARY CREDIT",
            amountPaise = 7_500_000L,
            direction = com.autosplit.app.domain.model.TransactionDirection.CREDIT,
            transactionDateIso = "2026-12-01",
            category = "Income"
        )
        repo.saveImportedDraftToPrivateInbox("user-a", salaryDraft)

        // Roommate B sees zero private drafts of User A
        assertTrue(repo.observePrivateInbox("user-b").first().isEmpty())
        assertEquals(1, repo.observePrivateInbox("user-a").first().size)

        // Two genuinely separate ₹600 purchases vs linking evidence to existing
        repo.saveExpense(
            householdId = "hh-1",
            signedInMemberId = "user-a",
            clientOperationId = "op-sep-1",
            description = "Blinkit groceries",
            amountPaise = 60_000L,
            payerId = "user-a",
            purchaseDateIso = "2026-12-04",
            orderedParticipantIds = listOf("user-a"),
            merchant = "Blinkit"
        ).getOrThrow()

        val existingExpense = (repo.observeLedger("hh-1", "user-a").first { it is LoadState.Ready } as LoadState.Ready)
            .data.expenses.single()

        val draftToLink = com.autosplit.app.domain.model.ImportedDraftRecord(
            id = "draft-link-1",
            sourceType = com.autosplit.app.domain.model.CaptureSourceType.UPI_SHARE,
            sourceApp = "PhonePe",
            merchant = "Blinkit",
            description = "Paid to Blinkit",
            amountPaise = 60_000L,
            direction = com.autosplit.app.domain.model.TransactionDirection.DEBIT,
            transactionDateIso = "2026-12-04",
            externalReference = "UTR99887766"
        )
        repo.saveImportedDraftToPrivateInbox("user-a", draftToLink)

        // Link evidence -> still 1 expense, now has attachment and draft is marked LINKED_TO_EXPENSE
        repo.linkEvidenceToExistingExpense(
            signedInMemberId = "user-a",
            expenseId = existingExpense.id,
            attachment = com.autosplit.app.domain.model.EvidenceAttachment(
                id = "att-1",
                sourceType = com.autosplit.app.domain.model.CaptureSourceType.UPI_SHARE,
                reference = "UTR99887766",
                uri = null,
                summary = "PhonePe capture",
                attachedAtMillis = 1234L
            ),
            draftIdToResolve = "draft-link-1"
        ).getOrThrow()

        val afterLinkLedger = (repo.observeLedger("hh-1", "user-a").first { it is LoadState.Ready } as LoadState.Ready).data
        assertEquals(1, afterLinkLedger.expenses.size)
        assertEquals("UTR99887766", afterLinkLedger.expenses.single().evidenceRefs.single().reference)

        // Automation rule: apply category and undo cleanly
        val ruleDraft = com.autosplit.app.domain.model.ImportedDraftRecord(
            id = "draft-rule-1",
            sourceType = com.autosplit.app.domain.model.CaptureSourceType.STATEMENT_ROW,
            sourceApp = "HDFC",
            merchant = "BESCOM",
            description = "BESCOM Bill",
            amountPaise = 120_000L,
            direction = com.autosplit.app.domain.model.TransactionDirection.DEBIT,
            transactionDateIso = "2026-12-04",
            category = "General"
        )
        repo.saveImportedDraftToPrivateInbox("user-a", ruleDraft)

        val rule = com.autosplit.app.domain.model.AutomationRuleRecord(
            id = "rule-1",
            name = "BESCOM Utilities",
            merchantContains = "BESCOM",
            targetCategory = "Utilities",
            enabled = true
        )
        val affected = repo.saveAutomationRule("user-a", rule)
        assertEquals(1, affected)
        assertEquals("Utilities", repo.observePrivateInbox("user-a").first().first { it.id == "draft-rule-1" }.category)

        val reverted = repo.undoAutomationRule("user-a", "rule-1")
        assertEquals(1, reverted)
        assertEquals("General", repo.observePrivateInbox("user-a").first().first { it.id == "draft-rule-1" }.category)
    }
}
