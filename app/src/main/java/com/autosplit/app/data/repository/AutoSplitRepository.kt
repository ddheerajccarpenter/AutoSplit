package com.autosplit.app.data.repository

import com.autosplit.app.core.currency.PaiseMath
import com.autosplit.app.data.local.db.AutoSplitDao
import com.autosplit.app.data.local.db.ExpenseEntity
import com.autosplit.app.data.local.db.ExpenseShareEntity
import com.autosplit.app.data.local.db.HouseholdEntity
import com.autosplit.app.data.local.db.MemberEntity
import com.autosplit.app.data.local.db.RepaymentEntity
import com.autosplit.app.data.local.prefs.SessionPreferences
import com.autosplit.app.data.local.prefs.SessionState
import com.autosplit.app.data.remote.AuthRemoteGateway
import com.autosplit.app.data.remote.CashfreeOrderSession
import com.autosplit.app.data.remote.CashfreePaymentGateway
import com.autosplit.app.data.remote.LedgerRemoteGateway
import com.autosplit.app.data.remote.RemoteResult
import com.autosplit.app.domain.model.HouseholdDefaults
import com.autosplit.app.domain.model.HouseholdLedgerSnapshot
import com.autosplit.app.domain.model.LoadState
import com.autosplit.app.domain.model.PaymentProvider
import com.autosplit.app.domain.model.RepaymentConfirmationStatus
import com.autosplit.app.domain.model.SyncStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.util.UUID

sealed interface SyncBannerState {
    data object Idle : SyncBannerState
    data object Syncing : SyncBannerState
    data class Error(val message: String) : SyncBannerState
}

class AutoSplitRepository(
    private val dao: AutoSplitDao,
    private val sessionPreferences: SessionPreferences,
    private val authRemoteGateway: AuthRemoteGateway,
    private val ledgerRemoteGateway: LedgerRemoteGateway,
    private val cashfreePaymentGateway: CashfreePaymentGateway,
    private val scheduleBackgroundSync: () -> Unit
) {

    val sessionFlow: Flow<SessionState> = sessionPreferences.sessionFlow

    private val _syncBannerState = MutableStateFlow<SyncBannerState>(SyncBannerState.Idle)
    val syncBannerState: StateFlow<SyncBannerState> = _syncBannerState.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeLedger(householdId: String, signedInMemberId: String): Flow<LoadState<HouseholdLedgerSnapshot>> {
        return combine(
            dao.observeHousehold(householdId),
            dao.observeMembers(householdId),
            dao.observeExpensesWithShares(householdId),
            dao.observeRepayments(householdId)
        ) { householdEntity, memberEntities, expenseEntities, repaymentEntities ->
            if (householdEntity == null) {
                return@combine LoadState.Error("Household configuration could not be loaded.")
            }
            val members = memberEntities.map { it.toDomain() }
            val signedInMember = members.firstOrNull { it.id == signedInMemberId }
                ?: return@combine LoadState.Error("Signed-in household member was not found.")

            LoadState.Ready(
                HouseholdLedgerSnapshot(
                    household = householdEntity.toDomain(),
                    members = members,
                    signedInMember = signedInMember,
                    expenses = expenseEntities.map { it.toDomain() },
                    repayments = repaymentEntities.map { it.toDomain() }
                )
            )
        }
            .map<LoadState<HouseholdLedgerSnapshot>, LoadState<HouseholdLedgerSnapshot>> { it }
            .catch { throwable ->
                emit(LoadState.Error(throwable.message ?: "Unable to read local household ledger."))
            }
    }

    suspend fun createHousehold(
        householdName: String,
        signedInName: String,
        signedInContact: String,
        roommateTwoName: String,
        roommateTwoContact: String,
        roommateThreeName: String,
        roommateThreeContact: String
    ): Result<SessionState> {
        val trimmedHousehold = householdName.trim()
        val names = listOf(signedInName.trim(), roommateTwoName.trim(), roommateThreeName.trim())
        if (trimmedHousehold.isBlank()) {
            return Result.failure(IllegalArgumentException("Enter a household name."))
        }
        if (names.any { it.isBlank() }) {
            return Result.failure(IllegalArgumentException("Enter all three roommate names."))
        }
        if (names.map { it.lowercase() }.distinct().size < HouseholdDefaults.HOUSEHOLD_CAPACITY) {
            return Result.failure(IllegalArgumentException("Use distinct names for all three roommates."))
        }

        val householdId = UUID.randomUUID().toString()
        val signedInMemberId = UUID.randomUUID().toString()
        val roommateTwoId = UUID.randomUUID().toString()
        val roommateThreeId = UUID.randomUUID().toString()

        val household = HouseholdEntity(
            id = householdId,
            name = trimmedHousehold,
            memberCapacity = HouseholdDefaults.HOUSEHOLD_CAPACITY,
            monthlyRentPerPersonPaise = HouseholdDefaults.MONTHLY_RENT_PER_PERSON_PAISE,
            monthlyRentTotalPaise = HouseholdDefaults.MONTHLY_RENT_TOTAL_PAISE
        )

        val members = listOf(
            MemberEntity(
                id = signedInMemberId,
                householdId = householdId,
                displayName = names[0],
                contact = signedInContact.trim(),
                sortOrder = 0,
                isSignedInUser = true
            ),
            MemberEntity(
                id = roommateTwoId,
                householdId = householdId,
                displayName = names[1],
                contact = roommateTwoContact.trim(),
                sortOrder = 1,
                isSignedInUser = false
            ),
            MemberEntity(
                id = roommateThreeId,
                householdId = householdId,
                displayName = names[2],
                contact = roommateThreeContact.trim(),
                sortOrder = 2,
                isSignedInUser = false
            )
        )

        dao.setupHouseholdWithMembers(household, members)
        sessionPreferences.saveSession(householdId = householdId, signedInMemberId = signedInMemberId)
        return Result.success(SessionState(householdId = householdId, signedInMemberId = signedInMemberId))
    }

    suspend fun signInRemotely(identifier: String, credential: String): RemoteResult<Unit> {
        return when (val result = authRemoteGateway.signInWithAccount(identifier, credential)) {
            is RemoteResult.Success -> {
                val account = result.value
                when (val ledgerRes = ledgerRemoteGateway.fetchHouseholdLedger(account.householdId)) {
                    is RemoteResult.Success -> {
                        persistRemoteSnapshot(ledgerRes.value, account.memberId)
                        sessionPreferences.saveSession(
                            householdId = account.householdId,
                            signedInMemberId = account.memberId,
                            authToken = account.authToken
                        )
                        RemoteResult.Success(Unit)
                    }
                    is RemoteResult.Failure -> ledgerRes
                }
            }
            is RemoteResult.Failure -> result
        }
    }

    suspend fun joinHouseholdRemotely(
        inviteCode: String,
        memberName: String,
        contact: String
    ): RemoteResult<Unit> {
        return when (val result = authRemoteGateway.joinHouseholdByCode(inviteCode, memberName, contact)) {
            is RemoteResult.Success -> {
                val snapshot = result.value
                persistRemoteSnapshot(snapshot, snapshot.signedInMember.id)
                sessionPreferences.saveSession(
                    householdId = snapshot.household.id,
                    signedInMemberId = snapshot.signedInMember.id
                )
                RemoteResult.Success(Unit)
            }
            is RemoteResult.Failure -> result
        }
    }

    suspend fun refreshLedger(householdId: String, signedInMemberId: String): RemoteResult<Unit> {
        _syncBannerState.value = SyncBannerState.Syncing
        return when (val res = ledgerRemoteGateway.fetchHouseholdLedger(householdId)) {
            is RemoteResult.Success -> {
                persistRemoteSnapshot(res.value, signedInMemberId)
                _syncBannerState.value = SyncBannerState.Idle
                RemoteResult.Success(Unit)
            }
            is RemoteResult.Failure -> {
                _syncBannerState.value = SyncBannerState.Error(res.message)
                res
            }
        }
    }

    fun dismissSyncBanner() {
        _syncBannerState.value = SyncBannerState.Idle
    }

    /**
     * Persists an expense locally with idempotency guaranteed by [clientTransactionId].
     * Offline or unconfigured remote sync immediately displays "Waiting to sync" without blocking local state.
     */
    suspend fun saveExpense(
        householdId: String,
        clientTransactionId: String,
        description: String,
        amountPaise: Long,
        payerId: String,
        orderedParticipantIds: List<String>,
        createdAtMillis: Long = System.currentTimeMillis()
    ): Result<Boolean> {
        val cleanDescription = description.trim()
        if (cleanDescription.isEmpty()) {
            return Result.failure(IllegalArgumentException("Description is required."))
        }
        if (amountPaise <= 0L) {
            return Result.failure(IllegalArgumentException("Enter a valid rupee amount."))
        }
        if (orderedParticipantIds.isEmpty()) {
            return Result.failure(IllegalArgumentException("Select at least one participant."))
        }

        val shares = PaiseMath.splitEquallyInPaise(
            totalPaise = amountPaise,
            orderedParticipantIds = orderedParticipantIds
        )

        val expenseId = UUID.randomUUID().toString()
        val expenseEntity = ExpenseEntity(
            id = expenseId,
            clientTransactionId = clientTransactionId,
            householdId = householdId,
            description = cleanDescription,
            amountPaise = amountPaise,
            payerId = payerId,
            createdAtMillis = createdAtMillis,
            syncStatus = SyncStatus.WAITING_TO_SYNC.name
        )
        val shareEntities = shares.map { (memberId, sharePaise) ->
            ExpenseShareEntity(
                expenseId = expenseId,
                memberId = memberId,
                sharePaise = sharePaise
            )
        }

        val inserted = dao.insertExpenseIdempotently(expenseEntity, shareEntities)
        if (!inserted) {
            return Result.success(false)
        }

        val savedDomain = dao.getExpenseWithSharesById(expenseId)?.toDomain()
        if (savedDomain != null && ledgerRemoteGateway.isConfigured) {
            when (ledgerRemoteGateway.pushExpenseIdempotently(savedDomain)) {
                is RemoteResult.Success -> {
                    dao.updateExpenseSyncStatus(expenseId, SyncStatus.SYNCED.name)
                }
                is RemoteResult.Failure -> {
                    scheduleBackgroundSync()
                }
            }
        } else {
            scheduleBackgroundSync()
        }

        return Result.success(true)
    }

    /**
     * Records an explicitly confirmed direct repayment (e.g., cash or bank transfer verified between roommates).
     * Never used when launching/returning from Cashfree Payments.
     */
    suspend fun recordConfirmedDirectRepayment(
        householdId: String,
        clientTransactionId: String,
        fromMemberId: String,
        toMemberId: String,
        amountPaise: Long,
        createdAtMillis: Long = System.currentTimeMillis()
    ): Result<Boolean> {
        if (amountPaise <= 0L) {
            return Result.failure(IllegalArgumentException("Repayment amount must be greater than zero."))
        }
        if (fromMemberId == toMemberId) {
            return Result.failure(IllegalArgumentException("Payer and recipient must be different roommates."))
        }

        val repaymentId = UUID.randomUUID().toString()
        val entity = RepaymentEntity(
            id = repaymentId,
            clientTransactionId = clientTransactionId,
            householdId = householdId,
            fromMemberId = fromMemberId,
            toMemberId = toMemberId,
            amountPaise = amountPaise,
            createdAtMillis = createdAtMillis,
            paymentProvider = PaymentProvider.DIRECT.name,
            paymentReference = null,
            confirmationStatus = RepaymentConfirmationStatus.CONFIRMED.name,
            syncStatus = SyncStatus.WAITING_TO_SYNC.name
        )

        val inserted = dao.insertRepaymentIdempotently(entity)
        if (!inserted) return Result.success(false)

        if (ledgerRemoteGateway.isConfigured) {
            when (ledgerRemoteGateway.pushRepaymentIdempotently(entity.toDomain())) {
                is RemoteResult.Success -> dao.updateRepaymentSyncStatus(repaymentId, SyncStatus.SYNCED.name)
                is RemoteResult.Failure -> scheduleBackgroundSync()
            }
        } else {
            scheduleBackgroundSync()
        }

        return Result.success(true)
    }

    /**
     * Initiates a Cashfree payment order. Even when an order session succeeds, the repayment remains
     * [RepaymentConfirmationStatus.PENDING_VERIFICATION] until verified by the backend.
     */
    suspend fun startCashfreeSettlement(
        householdId: String,
        clientTransactionId: String,
        fromMemberId: String,
        toMemberId: String,
        amountPaise: Long,
        createdAtMillis: Long = System.currentTimeMillis()
    ): RemoteResult<CashfreeOrderSession> {
        val orderRes = cashfreePaymentGateway.createPaymentOrder(
            householdId = householdId,
            fromMemberId = fromMemberId,
            toMemberId = toMemberId,
            amountPaise = amountPaise,
            clientTransactionId = clientTransactionId
        )
        if (orderRes is RemoteResult.Success) {
            val entity = RepaymentEntity(
                id = UUID.randomUUID().toString(),
                clientTransactionId = clientTransactionId,
                householdId = householdId,
                fromMemberId = fromMemberId,
                toMemberId = toMemberId,
                amountPaise = amountPaise,
                createdAtMillis = createdAtMillis,
                paymentProvider = PaymentProvider.CASHFREE.name,
                paymentReference = orderRes.value.orderId,
                confirmationStatus = RepaymentConfirmationStatus.PENDING_VERIFICATION.name,
                syncStatus = SyncStatus.WAITING_TO_SYNC.name
            )
            dao.insertRepaymentIdempotently(entity)
            scheduleBackgroundSync()
        }
        return orderRes
    }

    suspend fun verifyCashfreeRepayment(
        repaymentId: String,
        orderId: String
    ): RemoteResult<RepaymentConfirmationStatus> {
        val verification = cashfreePaymentGateway.verifyPaymentStatus(orderId)
        if (verification is RemoteResult.Success) {
            dao.updateRepaymentConfirmation(
                repaymentId = repaymentId,
                confirmationStatus = verification.value.name,
                paymentReference = orderId,
                syncStatus = SyncStatus.WAITING_TO_SYNC.name
            )
            scheduleBackgroundSync()
        }
        return verification
    }

    suspend fun signOut() {
        sessionPreferences.clearSession()
    }

    private suspend fun persistRemoteSnapshot(
        snapshot: HouseholdLedgerSnapshot,
        signedInMemberId: String
    ) {
        val householdEntity = HouseholdEntity(
            id = snapshot.household.id,
            name = snapshot.household.name,
            memberCapacity = snapshot.household.memberCapacity,
            monthlyRentPerPersonPaise = snapshot.household.monthlyRentPerPersonPaise,
            monthlyRentTotalPaise = snapshot.household.monthlyRentTotalPaise
        )
        val memberEntities = snapshot.members.map { member ->
            MemberEntity(
                id = member.id,
                householdId = member.householdId,
                displayName = member.displayName,
                contact = member.contact,
                sortOrder = member.sortOrder,
                isSignedInUser = member.id == signedInMemberId
            )
        }
        dao.setupHouseholdWithMembers(householdEntity, memberEntities)

        snapshot.expenses.forEach { expense ->
            val (entity, shares) = expense.toEntity()
            dao.insertExpenseIdempotently(entity, shares)
        }
        snapshot.repayments.forEach { repayment ->
            dao.insertRepaymentIdempotently(repayment.toEntity())
        }
    }
}
