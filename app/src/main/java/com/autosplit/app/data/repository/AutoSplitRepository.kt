package com.autosplit.app.data.repository

import com.autosplit.app.core.currency.PaiseMath
import com.autosplit.app.core.time.PeriodFilter
import com.autosplit.app.data.local.db.AutoSplitDao
import com.autosplit.app.data.local.db.ExpenseEditHistoryEntity
import com.autosplit.app.data.local.db.ExpenseEntity
import com.autosplit.app.data.local.db.ExpenseShareEntity
import com.autosplit.app.data.local.db.MonthlyRentStatusEntity
import com.autosplit.app.data.local.db.QueuedOperationEntity
import com.autosplit.app.data.local.db.RepaymentEntity
import com.autosplit.app.data.local.prefs.SessionPreferences
import com.autosplit.app.data.local.prefs.SessionState
import com.autosplit.app.data.remote.AuthRemoteGateway
import com.autosplit.app.data.remote.CashfreeOrderSession
import com.autosplit.app.data.remote.CashfreePaymentGateway
import com.autosplit.app.data.remote.LedgerRemoteGateway
import com.autosplit.app.data.remote.RemoteFailureReason
import com.autosplit.app.data.remote.RemoteResult
import com.autosplit.app.domain.model.ExpenseConflictInfo
import com.autosplit.app.domain.model.HouseholdConfig
import com.autosplit.app.domain.model.HouseholdDefaults
import com.autosplit.app.domain.model.HouseholdLedgerSnapshot
import com.autosplit.app.domain.model.LoadState
import com.autosplit.app.domain.model.Member
import com.autosplit.app.domain.model.MonthlyRentStatus
import com.autosplit.app.domain.model.PaymentProvider
import com.autosplit.app.domain.model.QueuedOperationType
import com.autosplit.app.domain.model.RentPaymentStatus
import com.autosplit.app.domain.model.RepaymentConfirmationStatus
import com.autosplit.app.domain.model.SyncStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONObject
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
    private val scheduleBackgroundSync: () -> Unit,
    private val onRentPaidHook: (householdId: String, memberId: String, yearMonth: String) -> Unit = { _, _, _ -> },
    private val onRentUnpaidHook: (householdId: String, memberId: String, timezone: String) -> Unit = { _, _, _ -> }
) {

    val sessionFlow: Flow<SessionState> = sessionPreferences.sessionFlow

    private val _syncBannerState = MutableStateFlow<SyncBannerState>(SyncBannerState.Idle)
    val syncBannerState: StateFlow<SyncBannerState> = _syncBannerState.asStateFlow()

    val isRemoteConfigured: Boolean
        get() = authRemoteGateway.isConfigured && ledgerRemoteGateway.isConfigured

    fun observeLedger(
        householdId: String,
        signedInMemberId: String
    ): Flow<LoadState<HouseholdLedgerSnapshot>> {
        return combine(
            dao.observeHousehold(signedInMemberId, householdId),
            dao.observeMembers(signedInMemberId, householdId),
            dao.observeExpensesWithShares(signedInMemberId, householdId),
            dao.observeRepayments(signedInMemberId, householdId),
            dao.observeRentStatuses(signedInMemberId, householdId)
        ) { householdEntity, memberEntities, expenseEntities, repaymentEntities, rentEntities ->
            if (householdEntity == null) {
                return@combine LoadState.Error(
                    "Household data is not cached on this device yet. Connect to sync your ledger."
                )
            }
            val members = memberEntities.map { it.toDomain() }
            val signedInMember = members.firstOrNull { it.id == signedInMemberId }
                ?: return@combine LoadState.Error("Signed-in household member was not found.")

            val household = householdEntity.toDomain()
            val currentYm = PeriodFilter.currentYearMonth(timezoneId = household.timezone)
            val allRent = rentEntities.map { it.toDomain() }
            val currentRent = allRent.firstOrNull {
                it.memberId == signedInMemberId && it.yearMonth == currentYm
            } ?: MonthlyRentStatus(
                householdId = household.id,
                memberId = signedInMemberId,
                yearMonth = currentYm,
                status = RentPaymentStatus.UNPAID,
                amountPaise = household.monthlyRentPerPersonPaise
            )

            LoadState.Ready(
                HouseholdLedgerSnapshot(
                    household = household,
                    members = members,
                    signedInMember = signedInMember,
                    expenses = expenseEntities.map { it.toDomain() },
                    repayments = repaymentEntities.map { it.toDomain() },
                    currentMonthRentStatus = currentRent,
                    allRentStatuses = allRent
                )
            )
        }
            .combine(dao.observeQueuedOperations(signedInMemberId)) { state, queue ->
                when (state) {
                    is LoadState.Ready -> LoadState.Ready(
                        state.data.copy(pendingOperationsCount = queue.size)
                    )
                    else -> state
                }
            }
            .map<LoadState<HouseholdLedgerSnapshot>, LoadState<HouseholdLedgerSnapshot>> { it }
            .catch { throwable ->
                emit(LoadState.Error(throwable.message ?: "Unable to read local household ledger."))
            }
    }

    suspend fun signInWithEmail(email: String, password: String): RemoteResult<SessionState> {
        return when (val authRes = authRemoteGateway.signInWithEmail(email, password)) {
            is RemoteResult.Failure -> authRes
            is RemoteResult.Success -> {
                val account = authRes.value
                val ledgerRes = ledgerRemoteGateway.fetchHouseholdLedger(
                    accessToken = account.accessToken,
                    userId = account.userId,
                    householdId = account.householdId
                )
                when (ledgerRes) {
                    is RemoteResult.Success -> {
                        reconcileRemoteSnapshotForUser(account.userId, ledgerRes.value)
                        sessionPreferences.saveSession(
                            householdId = account.householdId,
                            signedInMemberId = account.userId,
                            authToken = account.accessToken,
                            refreshToken = account.refreshToken,
                            userEmail = account.email
                        )
                        val rent = ledgerRes.value.currentMonthRentStatus
                        if (rent.status == RentPaymentStatus.UNPAID) {
                            onRentUnpaidHook(account.householdId, account.userId, ledgerRes.value.household.timezone)
                        } else {
                            onRentPaidHook(account.householdId, account.userId, rent.yearMonth)
                        }
                        RemoteResult.Success(
                            SessionState(
                                householdId = account.householdId,
                                signedInMemberId = account.userId,
                                authToken = account.accessToken,
                                refreshToken = account.refreshToken,
                                userEmail = account.email
                            )
                        )
                    }
                    is RemoteResult.Failure -> ledgerRes
                }
            }
        }
    }

    suspend fun recoverPassword(email: String): RemoteResult<Unit> {
        return authRemoteGateway.recoverPassword(email)
    }

    suspend fun changePassword(newPassword: String): RemoteResult<Unit> {
        val session = sessionPreferences.sessionFlow.first()
        val token = session.authToken
            ?: return RemoteResult.Failure(RemoteFailureReason.UNAUTHORIZED, "Sign in again to change your password.")
        return authRemoteGateway.changePassword(token, newPassword)
    }

    /**
     * Trusted local household setup used when the owner provisions a household locally
     * without remote credentials configured yet (still strictly zero demo/pre-seeded rows).
     */
    suspend fun createLocalHousehold(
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

        val household = HouseholdConfig(
            id = householdId,
            name = trimmedHousehold,
            currency = HouseholdDefaults.CURRENCY,
            timezone = HouseholdDefaults.TIMEZONE,
            memberCapacity = HouseholdDefaults.HOUSEHOLD_CAPACITY,
            monthlyRentPerPersonPaise = HouseholdDefaults.MONTHLY_RENT_PER_PERSON_PAISE,
            monthlyRentTotalPaise = HouseholdDefaults.MONTHLY_RENT_TOTAL_PAISE
        )
        val members = listOf(
            Member(signedInMemberId, householdId, names[0], signedInContact.trim(), 0, isSignedInUser = true),
            Member(roommateTwoId, householdId, names[1], roommateTwoContact.trim(), 1, isSignedInUser = false),
            Member(roommateThreeId, householdId, names[2], roommateThreeContact.trim(), 2, isSignedInUser = false)
        )

        dao.setupHouseholdWithMembers(
            household = household.toEntity(signedInMemberId),
            members = members.map { it.toEntity(signedInMemberId) }
        )
        sessionPreferences.saveSession(
            householdId = householdId,
            signedInMemberId = signedInMemberId,
            userEmail = signedInContact.trim().takeIf { it.isNotBlank() }
        )
        onRentUnpaidHook(householdId, signedInMemberId, household.timezone)
        return Result.success(SessionState(householdId = householdId, signedInMemberId = signedInMemberId))
    }

    suspend fun refreshLedger(householdId: String, signedInMemberId: String): RemoteResult<Unit> {
        val session = sessionPreferences.sessionFlow.first()
        var token = session.authToken
        if (token.isNullOrBlank() && !session.refreshToken.isNullOrBlank() && authRemoteGateway.isConfigured) {
            val refreshed = authRemoteGateway.refreshSession(session.refreshToken)
            if (refreshed is RemoteResult.Success) {
                token = refreshed.value.accessToken
                sessionPreferences.saveSession(
                    householdId = refreshed.value.householdId,
                    signedInMemberId = refreshed.value.userId,
                    authToken = refreshed.value.accessToken,
                    refreshToken = refreshed.value.refreshToken,
                    userEmail = refreshed.value.email
                )
            }
        }
        if (token.isNullOrBlank()) {
            val failure = RemoteResult.Failure(
                RemoteFailureReason.NOT_CONFIGURED,
                if (ledgerRemoteGateway.isConfigured) "Sign in to sync with cloud ledger."
                else "Cloud backend is not configured yet. Changes stay saved locally."
            )
            _syncBannerState.value = SyncBannerState.Error(failure.message)
            return failure
        }

        _syncBannerState.value = SyncBannerState.Syncing
        // Push pending operations for THIS user first before pulling remote snapshot
        processQueueForUser(signedInMemberId)

        return when (val res = ledgerRemoteGateway.fetchHouseholdLedger(token, signedInMemberId, householdId)) {
            is RemoteResult.Success -> {
                reconcileRemoteSnapshotForUser(signedInMemberId, res.value)
                _syncBannerState.value = SyncBannerState.Idle
                val rent = res.value.currentMonthRentStatus
                if (rent.status == RentPaymentStatus.PAID) {
                    onRentPaidHook(householdId, signedInMemberId, rent.yearMonth)
                }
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
     * Atomically writes the expense, its exact paise shares, and a queued operation under the
     * signed-in user's identity in one Room transaction.
     */
    suspend fun saveExpense(
        householdId: String,
        signedInMemberId: String,
        clientOperationId: String,
        description: String,
        amountPaise: Long,
        payerId: String,
        purchaseDateIso: String,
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
        val expCacheKey = cacheKey(signedInMemberId, expenseId)
        val expenseEntity = ExpenseEntity(
            cacheKey = expCacheKey,
            ownerUserId = signedInMemberId,
            id = expenseId,
            clientOperationId = clientOperationId,
            householdId = householdId,
            description = cleanDescription,
            amountPaise = amountPaise,
            payerId = payerId,
            recordedById = signedInMemberId,
            purchaseDateIso = purchaseDateIso,
            version = 1,
            createdAtMillis = createdAtMillis,
            syncStatus = SyncStatus.WAITING_TO_SYNC.name,
            syncError = null,
            conflictJson = null
        )
        val shareEntities = shares.map { (memberId, sharePaise) ->
            ExpenseShareEntity(
                expenseCacheKey = expCacheKey,
                memberId = memberId,
                sharePaise = sharePaise
            )
        }
        val queuedOp = QueuedOperationEntity(
            operationId = clientOperationId,
            originatingUserId = signedInMemberId,
            householdId = householdId,
            operationType = QueuedOperationType.CREATE_EXPENSE.name,
            targetRecordId = expenseId,
            payloadJson = JSONObject().put("expenseId", expenseId).toString(),
            createdAtMillis = createdAtMillis,
            lastError = null
        )

        val inserted = dao.saveExpenseWithQueueAtomic(expenseEntity, shareEntities, queuedOp)
        if (!inserted) return Result.success(false)

        val pushed = processSingleOperationIfOnline(queuedOp)
        if (!pushed) {
            scheduleBackgroundSync()
        }
        return Result.success(true)
    }

    /**
     * Corrects an existing expense with edit history tracking and optimistic version check.
     * Restricted to the original recorder ([ExpenseEntity.recordedById] == [signedInMemberId]).
     */
    suspend fun editExpense(
        householdId: String,
        signedInMemberId: String,
        expenseId: String,
        newDescription: String,
        newAmountPaise: Long,
        newPayerId: String,
        newPurchaseDateIso: String,
        orderedParticipantIds: List<String>,
        nowMillis: Long = System.currentTimeMillis()
    ): Result<Unit> {
        val existingWithShares = dao.getExpenseWithSharesById(signedInMemberId, expenseId)
            ?: return Result.failure(IllegalArgumentException("Expense not found."))
        val existing = existingWithShares.expense
        if (existing.recordedById != signedInMemberId) {
            return Result.failure(SecurityException("Only the original recorder can edit this purchase."))
        }
        val cleanDesc = newDescription.trim()
        if (cleanDesc.isEmpty()) {
            return Result.failure(IllegalArgumentException("Description is required."))
        }
        if (newAmountPaise <= 0L) {
            return Result.failure(IllegalArgumentException("Enter a valid rupee amount."))
        }
        if (orderedParticipantIds.isEmpty()) {
            return Result.failure(IllegalArgumentException("Select at least one participant."))
        }

        val newShares = PaiseMath.splitEquallyInPaise(newAmountPaise, orderedParticipantIds)
        val prevShares = existingWithShares.shares.associate { it.memberId to it.sharePaise }

        val historyEntity = ExpenseEditHistoryEntity(
            id = UUID.randomUUID().toString(),
            expenseCacheKey = existing.cacheKey,
            ownerUserId = signedInMemberId,
            editedByUserId = signedInMemberId,
            previousVersion = existing.version,
            previousDescription = existing.description,
            previousAmountPaise = existing.amountPaise,
            previousPayerId = existing.payerId,
            previousPurchaseDateIso = existing.purchaseDateIso,
            previousSharesJson = encodeSharesJson(prevShares),
            editedAtMillis = nowMillis
        )
        val updatedEntity = existing.copy(
            description = cleanDesc,
            amountPaise = newAmountPaise,
            payerId = newPayerId,
            purchaseDateIso = newPurchaseDateIso,
            version = existing.version + 1,
            syncStatus = SyncStatus.WAITING_TO_SYNC.name,
            syncError = null,
            conflictJson = null
        )
        val updatedShares = newShares.map { (mId, share) ->
            ExpenseShareEntity(existing.cacheKey, mId, share)
        }
        val operationId = UUID.randomUUID().toString()
        val queuedOp = QueuedOperationEntity(
            operationId = operationId,
            originatingUserId = signedInMemberId,
            householdId = householdId,
            operationType = QueuedOperationType.EDIT_EXPENSE.name,
            targetRecordId = expenseId,
            payloadJson = JSONObject()
                .put("expenseId", expenseId)
                .put("expectedVersion", existing.version)
                .toString(),
            createdAtMillis = nowMillis,
            lastError = null
        )

        dao.editExpenseWithQueueAtomic(updatedEntity, updatedShares, historyEntity, queuedOp)
        val pushed = processSingleOperationIfOnline(queuedOp)
        if (!pushed) {
            scheduleBackgroundSync()
        }
        return Result.success(Unit)
    }

    /**
     * Sender taps "I've paid" after paying externally via UPI.
     * Creates settlement in [RepaymentConfirmationStatus.AWAITING_CONFIRMATION].
     */
    suspend fun reportUpiSettlementPaid(
        householdId: String,
        signedInMemberId: String,
        clientOperationId: String,
        toMemberId: String,
        amountPaise: Long,
        externalReference: String? = null,
        createdAtMillis: Long = System.currentTimeMillis()
    ): Result<Boolean> {
        if (amountPaise <= 0L) {
            return Result.failure(IllegalArgumentException("Repayment amount must be greater than zero."))
        }
        if (signedInMemberId == toMemberId) {
            return Result.failure(IllegalArgumentException("Payer and recipient must be different roommates."))
        }

        val settlementId = UUID.randomUUID().toString()
        val entity = RepaymentEntity(
            cacheKey = cacheKey(signedInMemberId, settlementId),
            ownerUserId = signedInMemberId,
            id = settlementId,
            clientOperationId = clientOperationId,
            householdId = householdId,
            fromMemberId = signedInMemberId,
            toMemberId = toMemberId,
            amountPaise = amountPaise,
            createdAtMillis = createdAtMillis,
            paymentProvider = PaymentProvider.UPI_MANUAL.name,
            externalReference = externalReference?.trim()?.takeIf { it.isNotBlank() },
            confirmationStatus = RepaymentConfirmationStatus.AWAITING_CONFIRMATION.name,
            confirmedAtMillis = null,
            confirmedByUserId = null,
            syncStatus = SyncStatus.WAITING_TO_SYNC.name,
            syncError = null
        )
        val queuedOp = QueuedOperationEntity(
            operationId = clientOperationId,
            originatingUserId = signedInMemberId,
            householdId = householdId,
            operationType = QueuedOperationType.REPORT_SETTLEMENT.name,
            targetRecordId = settlementId,
            payloadJson = JSONObject().put("settlementId", settlementId).toString(),
            createdAtMillis = createdAtMillis,
            lastError = null
        )

        val inserted = dao.reportRepaymentWithQueueAtomic(entity, queuedOp)
        if (!inserted) return Result.success(false)

        val pushed = processSingleOperationIfOnline(queuedOp)
        if (!pushed) scheduleBackgroundSync()
        return Result.success(true)
    }

    /**
     * Only the recipient ([RepaymentEntity.toMemberId] == [signedInMemberId]) may confirm receipt
     * or mark as not received. Repeated calls on an already-confirmed record are idempotent.
     */
    suspend fun confirmSettlementReceipt(
        householdId: String,
        signedInMemberId: String,
        settlementId: String,
        received: Boolean,
        nowMillis: Long = System.currentTimeMillis()
    ): Result<Unit> {
        val repayment = dao.getRepaymentById(signedInMemberId, settlementId)
            ?: return Result.failure(IllegalArgumentException("Settlement not found."))
        if (repayment.toMemberId != signedInMemberId) {
            return Result.failure(SecurityException("Only the recipient can confirm or reject receipt."))
        }
        val currentStatus = runCatching {
            RepaymentConfirmationStatus.valueOf(repayment.confirmationStatus)
        }.getOrDefault(RepaymentConfirmationStatus.AWAITING_CONFIRMATION)

        if (currentStatus == RepaymentConfirmationStatus.CONFIRMED ||
            currentStatus == RepaymentConfirmationStatus.NOT_RECEIVED
        ) {
            // Idempotent: already finalized, never confirm twice
            return Result.success(Unit)
        }

        val targetStatus = if (received) {
            RepaymentConfirmationStatus.CONFIRMED
        } else {
            RepaymentConfirmationStatus.NOT_RECEIVED
        }

        val opId = UUID.randomUUID().toString()
        val queuedOp = QueuedOperationEntity(
            operationId = opId,
            originatingUserId = signedInMemberId,
            householdId = householdId,
            operationType = QueuedOperationType.CONFIRM_SETTLEMENT.name,
            targetRecordId = settlementId,
            payloadJson = JSONObject()
                .put("settlementId", settlementId)
                .put("received", received)
                .toString(),
            createdAtMillis = nowMillis,
            lastError = null
        )

        dao.confirmRepaymentWithQueueAtomic(
            cacheKey = repayment.cacheKey,
            confirmationStatus = targetStatus.name,
            confirmedAtMillis = nowMillis,
            confirmedByUserId = signedInMemberId,
            queuedOperation = queuedOp
        )
        val pushed = processSingleOperationIfOnline(queuedOp)
        if (!pushed) scheduleBackgroundSync()
        return Result.success(Unit)
    }

    suspend fun markMyRentPaid(
        householdId: String,
        signedInMemberId: String,
        yearMonth: String,
        amountPaise: Long,
        nowMillis: Long = System.currentTimeMillis()
    ): Result<Unit> {
        val existing = dao.getRentStatus(signedInMemberId, householdId, signedInMemberId, yearMonth)
        val entity = MonthlyRentStatusEntity(
            cacheKey = "$signedInMemberId:$householdId:$signedInMemberId:$yearMonth",
            ownerUserId = signedInMemberId,
            householdId = householdId,
            memberId = signedInMemberId,
            yearMonth = yearMonth,
            status = RentPaymentStatus.PAID.name,
            amountPaise = amountPaise,
            paidAtMillis = nowMillis,
            popupDismissed = existing?.popupDismissed ?: true,
            syncStatus = SyncStatus.WAITING_TO_SYNC.name
        )
        val opId = UUID.randomUUID().toString()
        val queuedOp = QueuedOperationEntity(
            operationId = opId,
            originatingUserId = signedInMemberId,
            householdId = householdId,
            operationType = QueuedOperationType.MARK_RENT_PAID.name,
            targetRecordId = entity.cacheKey,
            payloadJson = JSONObject()
                .put("yearMonth", yearMonth)
                .put("status", RentPaymentStatus.PAID.name)
                .put("amountPaise", amountPaise)
                .put("paidAtMillis", nowMillis)
                .put("popupDismissed", true)
                .toString(),
            createdAtMillis = nowMillis,
            lastError = null
        )
        dao.upsertRentStatusWithQueueAtomic(entity, queuedOp)
        onRentPaidHook(householdId, signedInMemberId, yearMonth)

        val pushed = processSingleOperationIfOnline(queuedOp)
        if (!pushed) scheduleBackgroundSync()
        return Result.success(Unit)
    }

    suspend fun dismissRentPopupForMonth(
        householdId: String,
        signedInMemberId: String,
        yearMonth: String,
        amountPaise: Long
    ) {
        val existing = dao.getRentStatus(signedInMemberId, householdId, signedInMemberId, yearMonth)
        val entity = MonthlyRentStatusEntity(
            cacheKey = "$signedInMemberId:$householdId:$signedInMemberId:$yearMonth",
            ownerUserId = signedInMemberId,
            householdId = householdId,
            memberId = signedInMemberId,
            yearMonth = yearMonth,
            status = existing?.status ?: RentPaymentStatus.UNPAID.name,
            amountPaise = existing?.amountPaise ?: amountPaise,
            paidAtMillis = existing?.paidAtMillis,
            popupDismissed = true,
            syncStatus = SyncStatus.WAITING_TO_SYNC.name
        )
        val opId = UUID.randomUUID().toString()
        val queuedOp = QueuedOperationEntity(
            operationId = opId,
            originatingUserId = signedInMemberId,
            householdId = householdId,
            operationType = QueuedOperationType.DISMISS_RENT_POPUP.name,
            targetRecordId = entity.cacheKey,
            payloadJson = JSONObject()
                .put("yearMonth", yearMonth)
                .put("status", entity.status)
                .put("amountPaise", entity.amountPaise)
                .put("paidAtMillis", entity.paidAtMillis ?: JSONObject.NULL)
                .put("popupDismissed", true)
                .toString(),
            createdAtMillis = System.currentTimeMillis(),
            lastError = null
        )
        dao.upsertRentStatusWithQueueAtomic(entity, queuedOp)
        val pushed = processSingleOperationIfOnline(queuedOp)
        if (!pushed) scheduleBackgroundSync()
    }

    suspend fun updateMyPaymentDetails(
        householdId: String,
        signedInMemberId: String,
        upiId: String?,
        qrStoragePath: String?
    ): Result<Unit> {
        val cleanUpi = upiId?.trim()?.takeIf { it.isNotBlank() }
        val cleanQr = qrStoragePath?.trim()?.takeIf { it.isNotBlank() }
        dao.updateMemberPaymentDetails(signedInMemberId, signedInMemberId, cleanUpi, cleanQr)

        val opId = UUID.randomUUID().toString()
        val queuedOp = QueuedOperationEntity(
            operationId = opId,
            originatingUserId = signedInMemberId,
            householdId = householdId,
            operationType = QueuedOperationType.UPDATE_PAYMENT_DETAILS.name,
            targetRecordId = signedInMemberId,
            payloadJson = JSONObject()
                .put("upiId", cleanUpi ?: JSONObject.NULL)
                .put("qrStoragePath", cleanQr ?: JSONObject.NULL)
                .toString(),
            createdAtMillis = System.currentTimeMillis(),
            lastError = null
        )
        dao.enqueueOperationIgnore(queuedOp)
        val pushed = processSingleOperationIfOnline(queuedOp)
        if (!pushed) scheduleBackgroundSync()
        return Result.success(Unit)
    }

    suspend fun setRentRemindersEnabled(enabled: Boolean) {
        sessionPreferences.setRentRemindersEnabled(enabled)
    }

    suspend fun startCashfreeSettlement(
        householdId: String,
        signedInMemberId: String,
        clientOperationId: String,
        toMemberId: String,
        amountPaise: Long
    ): RemoteResult<CashfreeOrderSession> {
        return cashfreePaymentGateway.createPaymentOrder(
            householdId = householdId,
            fromMemberId = signedInMemberId,
            toMemberId = toMemberId,
            amountPaise = amountPaise,
            clientOperationId = clientOperationId
        )
    }

    suspend fun signOut() {
        sessionPreferences.clearSession()
    }

    /**
     * Executes queued offline operations ONLY if the currently signed-in session matches
     * [QueuedOperationEntity.originatingUserId], preventing cross-account execution on account switch.
     */
    suspend fun processQueueForUser(expectedUserId: String): Boolean {
        val session = sessionPreferences.sessionFlow.first()
        if (session.signedInMemberId != expectedUserId || session.authToken.isNullOrBlank()) {
            return false
        }
        if (!ledgerRemoteGateway.isConfigured) return false

        val queued = dao.getQueuedOperationsForUser(expectedUserId)
        var allSucceeded = true
        for (op in queued) {
            if (!processSingleOperationWithToken(op, session.authToken)) {
                allSucceeded = false
            }
        }
        return allSucceeded
    }

    private suspend fun processSingleOperationIfOnline(op: QueuedOperationEntity): Boolean {
        val session = sessionPreferences.sessionFlow.first()
        if (session.signedInMemberId != op.originatingUserId || session.authToken.isNullOrBlank()) {
            return false
        }
        if (!ledgerRemoteGateway.isConfigured) return false
        return processSingleOperationWithToken(op, session.authToken)
    }

    private suspend fun processSingleOperationWithToken(
        op: QueuedOperationEntity,
        accessToken: String
    ): Boolean {
        val type = runCatching { QueuedOperationType.valueOf(op.operationType) }.getOrNull()
            ?: return false
        val payload = runCatching { JSONObject(op.payloadJson) }.getOrDefault(JSONObject())

        val result: RemoteResult<Unit> = when (type) {
            QueuedOperationType.CREATE_EXPENSE -> {
                val exp = dao.getExpenseWithSharesById(op.originatingUserId, op.targetRecordId)?.toDomain()
                    ?: return true.also { dao.deleteQueuedOperation(op.operationId) }
                ledgerRemoteGateway.createExpenseAtomic(accessToken, exp).also { res ->
                    if (res is RemoteResult.Success) {
                        dao.updateExpenseSyncState(
                            cacheKey = cacheKey(op.originatingUserId, exp.id),
                            syncStatus = SyncStatus.SYNCED.name,
                            syncError = null,
                            conflictJson = null
                        )
                    } else if (res is RemoteResult.Failure && res.reason == RemoteFailureReason.FORBIDDEN) {
                        dao.updateExpenseSyncState(
                            cacheKey = cacheKey(op.originatingUserId, exp.id),
                            syncStatus = SyncStatus.SYNC_FAILED.name,
                            syncError = res.message,
                            conflictJson = null
                        )
                    }
                }
            }
            QueuedOperationType.EDIT_EXPENSE -> {
                val exp = dao.getExpenseWithSharesById(op.originatingUserId, op.targetRecordId)?.toDomain()
                    ?: return true.also { dao.deleteQueuedOperation(op.operationId) }
                val expectedVersion = payload.optInt("expectedVersion", (exp.version - 1).coerceAtLeast(1))
                when (val res = ledgerRemoteGateway.editExpenseAtomic(accessToken, exp, expectedVersion)) {
                    is RemoteResult.Success -> {
                        dao.updateExpenseSyncState(
                            cacheKey = cacheKey(op.originatingUserId, exp.id),
                            syncStatus = SyncStatus.SYNCED.name,
                            syncError = null,
                            conflictJson = null
                        )
                        RemoteResult.Success(Unit)
                    }
                    is RemoteResult.Failure -> {
                        if (res.reason == RemoteFailureReason.CONFLICT) {
                            val conflict = ExpenseConflictInfo(
                                localDescription = exp.description,
                                localAmountPaise = exp.amountPaise,
                                localPayerId = exp.payerId,
                                localPurchaseDateIso = exp.purchaseDateIso,
                                localShares = exp.participantShares,
                                serverVersion = expectedVersion + 1,
                                message = res.message
                            )
                            dao.updateExpenseSyncState(
                                cacheKey = cacheKey(op.originatingUserId, exp.id),
                                syncStatus = SyncStatus.SYNC_FAILED.name,
                                syncError = res.message,
                                conflictJson = encodeConflictJson(conflict)
                            )
                            // Remove stalled edit op from queue once conflict is surfaced on the record
                            dao.deleteQueuedOperation(op.operationId)
                            return true
                        }
                        res
                    }
                }
            }
            QueuedOperationType.REPORT_SETTLEMENT -> {
                val rep = dao.getRepaymentById(op.originatingUserId, op.targetRecordId)?.toDomain()
                    ?: return true.also { dao.deleteQueuedOperation(op.operationId) }
                ledgerRemoteGateway.reportSettlementAtomic(accessToken, rep).also { res ->
                    if (res is RemoteResult.Success) {
                        dao.updateRepaymentSyncState(
                            cacheKey(op.originatingUserId, rep.id),
                            SyncStatus.SYNCED.name,
                            null
                        )
                    }
                }
            }
            QueuedOperationType.CONFIRM_SETTLEMENT -> {
                val received = payload.optBoolean("received", true)
                when (val res = ledgerRemoteGateway.confirmSettlementAtomic(accessToken, op.targetRecordId, received)) {
                    is RemoteResult.Success -> {
                        dao.updateRepaymentSyncState(
                            cacheKey(op.originatingUserId, op.targetRecordId),
                            SyncStatus.SYNCED.name,
                            null
                        )
                        RemoteResult.Success(Unit)
                    }
                    is RemoteResult.Failure -> res
                }
            }
            QueuedOperationType.MARK_RENT_PAID, QueuedOperationType.DISMISS_RENT_POPUP -> {
                val ym = payload.optString("yearMonth")
                val status = runCatching {
                    RentPaymentStatus.valueOf(payload.optString("status", "UNPAID"))
                }.getOrDefault(RentPaymentStatus.UNPAID)
                val rent = MonthlyRentStatus(
                    householdId = op.householdId,
                    memberId = op.originatingUserId,
                    yearMonth = ym,
                    status = status,
                    amountPaise = payload.optLong("amountPaise", HouseholdDefaults.MONTHLY_RENT_PER_PERSON_PAISE),
                    paidAtMillis = payload.optLong("paidAtMillis").takeIf { it > 0L },
                    popupDismissed = payload.optBoolean("popupDismissed", false)
                )
                ledgerRemoteGateway.upsertRentStatus(accessToken, rent)
            }
            QueuedOperationType.UPDATE_PAYMENT_DETAILS -> {
                val upi = payload.optString("upiId").takeIf { it.isNotBlank() && it != "null" }
                val qr = payload.optString("qrStoragePath").takeIf { it.isNotBlank() && it != "null" }
                ledgerRemoteGateway.upsertPaymentDetails(
                    accessToken = accessToken,
                    userId = op.originatingUserId,
                    householdId = op.householdId,
                    upiId = upi,
                    qrStoragePath = qr
                )
            }
        }

        return when (result) {
            is RemoteResult.Success -> {
                dao.deleteQueuedOperation(op.operationId)
                true
            }
            is RemoteResult.Failure -> {
                dao.updateQueuedOperationError(op.operationId, result.message)
                false
            }
        }
    }

    private suspend fun reconcileRemoteSnapshotForUser(
        ownerUserId: String,
        snapshot: HouseholdLedgerSnapshot
    ) {
        val householdEntity = snapshot.household.toEntity(ownerUserId)
        val memberEntities = snapshot.members.map { it.toEntity(ownerUserId) }
        val expenseTriples = snapshot.expenses.map { it.toEntities(ownerUserId) }
        val repaymentEntities = snapshot.repayments.map { it.toEntity(ownerUserId) }
        val rentEntities = snapshot.allRentStatuses.ifEmpty {
            listOf(snapshot.currentMonthRentStatus)
        }.map { it.toEntity(ownerUserId) }

        dao.reconcileRemoteSnapshot(
            household = householdEntity,
            members = memberEntities,
            remoteExpenses = expenseTriples,
            remoteRepayments = repaymentEntities,
            remoteRentStatuses = rentEntities
        )
    }
}
