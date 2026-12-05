package com.autosplit.app.data.repository

import com.autosplit.app.core.currency.PaiseMath
import com.autosplit.app.core.time.PeriodFilter
import com.autosplit.app.core.time.SpendingPeriod
import com.autosplit.app.data.local.db.AutoSplitDao
import com.autosplit.app.data.local.db.ExpenseEditHistoryEntity
import com.autosplit.app.data.local.db.ExpenseEntity
import com.autosplit.app.data.local.db.ExpenseShareEntity
import com.autosplit.app.data.local.db.MonthlyRentStatusEntity
import com.autosplit.app.data.local.db.QueuedOperationEntity
import com.autosplit.app.data.local.db.RepaymentEntity
import com.autosplit.app.data.local.db.SyncCursorEntity
import com.autosplit.app.data.local.prefs.SessionPreferences
import com.autosplit.app.data.local.prefs.SessionState
import com.autosplit.app.data.remote.AuthRemoteGateway
import com.autosplit.app.data.remote.CashfreeOrderSession
import com.autosplit.app.data.remote.CashfreePaymentGateway
import com.autosplit.app.data.remote.LedgerRemoteGateway
import com.autosplit.app.data.remote.RemoteFailureReason
import com.autosplit.app.data.remote.RemoteResult
import com.autosplit.app.domain.WorkspaceCalculators
import com.autosplit.app.domain.capture.SmartCaptureParsers
import com.autosplit.app.domain.capture.StatementRowDraft
import com.autosplit.app.domain.model.AutomationRuleRecord
import com.autosplit.app.domain.model.BillOccurrenceRecord
import com.autosplit.app.domain.model.BudgetRecord
import com.autosplit.app.domain.model.CaptureSourceType
import com.autosplit.app.domain.model.CustomCategoryRecord
import com.autosplit.app.domain.model.EvidenceAttachment
import com.autosplit.app.domain.model.ExpenseConflictInfo
import com.autosplit.app.domain.model.ExpenseRecord
import com.autosplit.app.domain.model.ExpenseSplitDetails
import com.autosplit.app.domain.model.GroupMessageRecord
import com.autosplit.app.domain.model.GroupRecord
import com.autosplit.app.domain.model.HouseholdConfig
import com.autosplit.app.domain.model.HouseholdDefaults
import com.autosplit.app.domain.model.HouseholdLedgerSnapshot
import com.autosplit.app.domain.model.ImportedDraftRecord
import com.autosplit.app.domain.model.ImportedDraftStatus
import com.autosplit.app.domain.model.LoadState
import com.autosplit.app.domain.model.MealPollVoteRecord
import com.autosplit.app.domain.model.Member
import com.autosplit.app.domain.model.MonthlyRentStatus
import com.autosplit.app.domain.model.PaymentProvider
import com.autosplit.app.domain.model.PersonalTxnRecord
import com.autosplit.app.domain.model.QueuedOperationType
import com.autosplit.app.domain.model.RecurringActionMode
import com.autosplit.app.domain.model.RecurringBillRecord
import com.autosplit.app.domain.model.RentPaymentStatus
import com.autosplit.app.domain.model.RepaymentConfirmationStatus
import com.autosplit.app.domain.model.SplitMode
import com.autosplit.app.domain.model.SplitRulePreset
import com.autosplit.app.domain.model.SyncStatus
import com.autosplit.app.domain.model.TripPoolTxnRecord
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
    data class AuthExpired(val message: String) : SyncBannerState
    data class Error(val message: String) : SyncBannerState
}

enum class QueueWorkerOutcome {
    COMPLETED,
    RETRY_LATER,
    AUTH_EXPIRED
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
            .combine(dao.observeSplitRules(signedInMemberId, householdId)) { state, rules ->
                when (state) {
                    is LoadState.Ready -> LoadState.Ready(
                        state.data.copy(splitRules = rules.map { it.toDomain() })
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
                        val maxSeq = ledgerRes.value.expenses.maxOfOrNull { it.syncSeq } ?: 0L
                        dao.upsertSyncCursor(
                            SyncCursorEntity(
                                cacheKey = cacheKey(account.userId, account.householdId),
                                ownerUserId = account.userId,
                                householdId = account.householdId,
                                lastExpenseSeq = maxSeq
                            )
                        )
                        sessionPreferences.saveSession(
                            householdId = account.householdId,
                            signedInMemberId = account.userId,
                            authToken = account.accessToken,
                            refreshToken = account.refreshToken,
                            userEmail = account.email
                        )
                        // Drain any offline operations saved earlier by this exact user before token expired
                        processQueueForUser(account.userId)
                        pullIncrementalExpenses(
                            accessToken = account.accessToken,
                            signedInMemberId = account.userId,
                            householdId = account.householdId
                        )
                        val rent = ledgerRes.value.currentMonthRentStatus
                        if (rent.status == RentPaymentStatus.UNPAID) {
                            onRentUnpaidHook(account.householdId, account.userId, ledgerRes.value.household.timezone)
                        } else {
                            onRentPaidHook(account.householdId, account.userId, rent.yearMonth)
                        }
                        _syncBannerState.value = SyncBannerState.Idle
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
            token = refreshAndPersistToken(session.refreshToken)
        }
        if (token.isNullOrBlank()) {
            val failure = RemoteResult.Failure(
                if (ledgerRemoteGateway.isConfigured) RemoteFailureReason.UNAUTHORIZED else RemoteFailureReason.NOT_CONFIGURED,
                if (ledgerRemoteGateway.isConfigured) "Session expired. Sign in again to sync with cloud ledger."
                else "Cloud backend is not configured yet. Changes stay saved locally."
            )
            _syncBannerState.value = if (ledgerRemoteGateway.isConfigured) {
                SyncBannerState.AuthExpired(failure.message)
            } else {
                SyncBannerState.Error(failure.message)
            }
            return failure
        }

        _syncBannerState.value = SyncBannerState.Syncing
        // Push pending operations for THIS user first before pulling remote delta
        val queueOutcome = drainQueueInternal(signedInMemberId)
        if (queueOutcome == QueueWorkerOutcome.AUTH_EXPIRED) {
            val msg = "Session expired. Sign in again to upload queued expenses."
            _syncBannerState.value = SyncBannerState.AuthExpired(msg)
            return RemoteResult.Failure(RemoteFailureReason.UNAUTHORIZED, msg)
        }

        // Re-read possibly refreshed access token after queue push
        val activeToken = sessionPreferences.sessionFlow.first().authToken ?: token

        var metaRes = ledgerRemoteGateway.fetchHouseholdMetadata(activeToken, signedInMemberId, householdId)
        if (metaRes is RemoteResult.Failure && metaRes.reason == RemoteFailureReason.UNAUTHORIZED) {
            val freshToken = sessionPreferences.sessionFlow.first().refreshToken?.let { refreshAndPersistToken(it) }
            if (freshToken != null) {
                metaRes = ledgerRemoteGateway.fetchHouseholdMetadata(freshToken, signedInMemberId, householdId)
            }
        }

        return when (val res = metaRes) {
            is RemoteResult.Success -> {
                val latestToken = sessionPreferences.sessionFlow.first().authToken ?: activeToken
                val cursorKey = cacheKey(signedInMemberId, householdId)
                val initialCursor = dao.getSyncCursor(cursorKey)?.lastExpenseSeq ?: 0L

                val householdEntity = res.value.household.toEntity(signedInMemberId)
                val memberEntities = res.value.members.map { it.toEntity(signedInMemberId) }
                val repaymentEntities = res.value.repayments.map { it.toEntity(signedInMemberId) }
                val rentEntities = res.value.allRentStatuses.ifEmpty {
                    listOf(res.value.currentMonthRentStatus)
                }.map { it.toEntity(signedInMemberId) }

                dao.reconcileHouseholdMetadataAndAuxiliary(
                    household = householdEntity,
                    members = memberEntities,
                    remoteRepayments = repaymentEntities,
                    remoteRentStatuses = rentEntities
                )

                val pullResult = pullIncrementalExpenses(
                    accessToken = latestToken,
                    signedInMemberId = signedInMemberId,
                    householdId = householdId,
                    fallbackExpensesIfCursorZero = if (initialCursor == 0L) res.value.expenses else emptyList()
                )
                if (pullResult is RemoteResult.Failure) {
                    _syncBannerState.value = if (pullResult.reason == RemoteFailureReason.UNAUTHORIZED) {
                        SyncBannerState.AuthExpired("Session expired. Sign in again to finish syncing.")
                    } else {
                        SyncBannerState.Error(pullResult.message)
                    }
                    return pullResult
                }

                _syncBannerState.value = SyncBannerState.Idle
                val rent = res.value.currentMonthRentStatus
                if (rent.status == RentPaymentStatus.PAID) {
                    onRentPaidHook(householdId, signedInMemberId, rent.yearMonth)
                }
                RemoteResult.Success(Unit)
            }
            is RemoteResult.Failure -> {
                _syncBannerState.value = if (res.reason == RemoteFailureReason.UNAUTHORIZED) {
                    SyncBannerState.AuthExpired("Session expired. Sign in again to sync with cloud ledger.")
                } else {
                    SyncBannerState.Error(res.message)
                }
                res
            }
        }
    }

    /**
     * Fetches household config + members (skipping monthly_rent_status and settlements) and queries
     * ONLY the selected Home date range (on fresh launch: Day = today in the household's timezone).
     */
    suspend fun refreshHomeForPeriod(
        householdId: String,
        signedInMemberId: String,
        period: SpendingPeriod,
        periodOffset: Int = 0
    ): RemoteResult<Unit> {
        val session = sessionPreferences.sessionFlow.first()
        var token = session.authToken
        if (token.isNullOrBlank() && !session.refreshToken.isNullOrBlank() && authRemoteGateway.isConfigured) {
            token = refreshAndPersistToken(session.refreshToken)
        }
        if (token.isNullOrBlank()) {
            val failure = RemoteResult.Failure(
                if (ledgerRemoteGateway.isConfigured) RemoteFailureReason.UNAUTHORIZED else RemoteFailureReason.NOT_CONFIGURED,
                if (ledgerRemoteGateway.isConfigured) "Session expired. Sign in again to sync with cloud ledger."
                else "Cloud backend is not configured yet. Changes stay saved locally."
            )
            _syncBannerState.value = if (ledgerRemoteGateway.isConfigured) {
                SyncBannerState.AuthExpired(failure.message)
            } else {
                SyncBannerState.Error(failure.message)
            }
            return failure
        }

        _syncBannerState.value = SyncBannerState.Syncing
        val queueOutcome = drainQueueInternal(signedInMemberId)
        if (queueOutcome == QueueWorkerOutcome.AUTH_EXPIRED) {
            val msg = "Session expired. Sign in again to upload queued expenses."
            _syncBannerState.value = SyncBannerState.AuthExpired(msg)
            return RemoteResult.Failure(RemoteFailureReason.UNAUTHORIZED, msg)
        }

        val activeToken = sessionPreferences.sessionFlow.first().authToken ?: token
        var metaRes = ledgerRemoteGateway.fetchHouseholdMetadata(
            accessToken = activeToken,
            userId = signedInMemberId,
            householdId = householdId,
            includeRentStatuses = false,
            includeSettlements = false
        )
        if (metaRes is RemoteResult.Failure && metaRes.reason == RemoteFailureReason.UNAUTHORIZED) {
            val freshToken = sessionPreferences.sessionFlow.first().refreshToken?.let { refreshAndPersistToken(it) }
            if (freshToken != null) {
                metaRes = ledgerRemoteGateway.fetchHouseholdMetadata(
                    accessToken = freshToken,
                    userId = signedInMemberId,
                    householdId = householdId,
                    includeRentStatuses = false,
                    includeSettlements = false
                )
            }
        }

        return when (val res = metaRes) {
            is RemoteResult.Success -> {
                val latestToken = sessionPreferences.sessionFlow.first().authToken ?: activeToken
                val range = PeriodFilter.dateRangeFor(
                    period = period,
                    periodOffset = periodOffset,
                    timezoneId = res.value.household.timezone
                )
                val startIso = range.startInclusive.toString()
                val endIso = range.endExclusive.toString()
                val expRes = ledgerRemoteGateway.fetchExpensesForDateRange(
                    accessToken = latestToken,
                    householdId = householdId,
                    startInclusiveIso = startIso,
                    endExclusiveIso = endIso
                )
                when (expRes) {
                    is RemoteResult.Success -> {
                        dao.reconcileHouseholdAndPeriodExpensesAtomic(
                            household = res.value.household.toEntity(signedInMemberId),
                            members = res.value.members.map { it.toEntity(signedInMemberId) },
                            startInclusiveIso = startIso,
                            endExclusiveIso = endIso,
                            periodExpenses = expRes.value.map { it.toEntities(signedInMemberId) }
                        )
                        _syncBannerState.value = SyncBannerState.Idle
                        RemoteResult.Success(Unit)
                    }
                    is RemoteResult.Failure -> {
                        _syncBannerState.value = if (expRes.reason == RemoteFailureReason.UNAUTHORIZED) {
                            SyncBannerState.AuthExpired("Session expired. Sign in again to finish syncing.")
                        } else {
                            SyncBannerState.Error(expRes.message)
                        }
                        expRes
                    }
                }
            }
            is RemoteResult.Failure -> {
                _syncBannerState.value = if (res.reason == RemoteFailureReason.UNAUTHORIZED) {
                    SyncBannerState.AuthExpired("Session expired. Sign in again to sync with cloud ledger.")
                } else {
                    SyncBannerState.Error(res.message)
                }
                res
            }
        }
    }

    private suspend fun refreshAndPersistToken(refreshToken: String): String? {
        if (!authRemoteGateway.isConfigured) return null
        return when (val refreshed = authRemoteGateway.refreshSession(refreshToken)) {
            is RemoteResult.Success -> {
                sessionPreferences.saveSession(
                    householdId = refreshed.value.householdId,
                    signedInMemberId = refreshed.value.userId,
                    authToken = refreshed.value.accessToken,
                    refreshToken = refreshed.value.refreshToken,
                    userEmail = refreshed.value.email
                )
                refreshed.value.accessToken
            }
            is RemoteResult.Failure -> null
        }
    }

    private suspend fun pullIncrementalExpenses(
        accessToken: String,
        signedInMemberId: String,
        householdId: String,
        fallbackExpensesIfCursorZero: List<ExpenseRecord> = emptyList()
    ): RemoteResult<Unit> {
        val cursorKey = cacheKey(signedInMemberId, householdId)
        var afterSeq = dao.getSyncCursor(cursorKey)?.lastExpenseSeq ?: 0L
        var anyPageReceived = false
        var guard = 0
        do {
            guard++
            when (val pageRes = ledgerRemoteGateway.pullHouseholdExpensesSince(accessToken, householdId, afterSeq, 50)) {
                is RemoteResult.Failure -> return pageRes
                is RemoteResult.Success -> {
                    val page = pageRes.value
                    if (page.items.isNotEmpty()) {
                        anyPageReceived = true
                    }
                    val entities = page.items.map { it.toEntities(signedInMemberId) }
                    dao.applyExpensePageWithCursorAtomic(
                        ownerUserId = signedInMemberId,
                        householdId = householdId,
                        cursorCacheKey = cursorKey,
                        newCursorSeq = page.nextCursor,
                        expensesPage = entities
                    )
                    if (!page.hasMore || page.nextCursor <= afterSeq && page.items.isEmpty()) {
                        break
                    }
                    afterSeq = page.nextCursor
                }
            }
        } while (guard < 200)

        // Backwards-compatible safeguard when using a test fake that only implements fetchHouseholdLedger
        if (!anyPageReceived && afterSeq == 0L && fallbackExpensesIfCursorZero.isNotEmpty()) {
            val entities = fallbackExpensesIfCursorZero.map { it.toEntities(signedInMemberId) }
            val maxSeq = fallbackExpensesIfCursorZero.maxOfOrNull { it.syncSeq } ?: 0L
            dao.applyExpensePageWithCursorAtomic(
                ownerUserId = signedInMemberId,
                householdId = householdId,
                cursorCacheKey = cursorKey,
                newCursorSeq = maxSeq,
                expensesPage = entities
            )
        }
        return RemoteResult.Success(Unit)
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
        createdAtMillis: Long = System.currentTimeMillis(),
        splitMode: SplitMode = SplitMode.EQUAL,
        customShares: Map<String, Long>? = null,
        payerContributions: Map<String, Long> = emptyMap(),
        splitDetails: ExpenseSplitDetails? = null,
        category: String = "General",
        merchant: String? = null,
        notes: String? = null,
        evidenceRefs: List<EvidenceAttachment> = emptyList(),
        groupId: String? = null,
        collectionName: String? = null,
        currencyCode: String = HouseholdDefaults.CURRENCY,
        originalAmountMinor: Long? = null,
        fxRateMicros: Long? = null
    ): Result<Boolean> {
        val cleanDescription = description.trim()
        if (cleanDescription.isEmpty()) {
            return Result.failure(IllegalArgumentException("Description is required."))
        }
        if (amountPaise <= 0L) {
            return Result.failure(IllegalArgumentException("Enter a valid rupee amount."))
        }

        val shares = if (customShares != null) {
            val positive = customShares.filterValues { it > 0L }
            if (positive.isEmpty()) {
                return Result.failure(IllegalArgumentException("Select at least one participant."))
            }
            if (positive.values.sum() != amountPaise) {
                return Result.failure(IllegalArgumentException("Participant shares must equal bill total."))
            }
            positive
        } else {
            if (orderedParticipantIds.isEmpty()) {
                return Result.failure(IllegalArgumentException("Select at least one participant."))
            }
            PaiseMath.splitEquallyInPaise(
                totalPaise = amountPaise,
                orderedParticipantIds = orderedParticipantIds
            )
        }

        val normalizedPayers = payerContributions.filterValues { it > 0L }
        if (normalizedPayers.isNotEmpty() && normalizedPayers.values.sum() != amountPaise) {
            return Result.failure(IllegalArgumentException("Payer contributions must equal bill total."))
        }
        val primaryPayerId = if (normalizedPayers.isNotEmpty()) {
            normalizedPayers.entries.maxWithOrNull(
                compareBy<Map.Entry<String, Long>> { it.value }.thenBy { it.key }
            )?.key ?: payerId
        } else {
            payerId
        }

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
            payerId = primaryPayerId,
            recordedById = signedInMemberId,
            purchaseDateIso = purchaseDateIso,
            version = 1,
            createdAtMillis = createdAtMillis,
            syncStatus = SyncStatus.WAITING_TO_SYNC.name,
            syncError = null,
            conflictJson = null,
            splitMode = splitMode.name,
            payerContributionsJson = encodePayerContributionsJson(normalizedPayers),
            splitDetailsJson = splitDetails?.let(::encodeSplitDetailsJson),
            category = category.trim().ifBlank { "General" },
            merchant = merchant?.trim()?.takeIf { it.isNotBlank() },
            notes = notes?.trim()?.takeIf { it.isNotBlank() },
            evidenceRefsJson = encodeEvidenceRefsJson(evidenceRefs),
            groupId = groupId,
            collectionName = collectionName?.trim()?.takeIf { it.isNotBlank() },
            currencyCode = currencyCode.ifBlank { HouseholdDefaults.CURRENCY },
            originalAmountMinor = originalAmountMinor,
            fxRateMicros = fxRateMicros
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
        nowMillis: Long = System.currentTimeMillis(),
        splitMode: SplitMode = SplitMode.EQUAL,
        customShares: Map<String, Long>? = null,
        payerContributions: Map<String, Long> = emptyMap(),
        splitDetails: ExpenseSplitDetails? = null,
        category: String = "General",
        merchant: String? = null,
        notes: String? = null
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

        val newShares = if (customShares != null) {
            val positive = customShares.filterValues { it > 0L }
            if (positive.isEmpty()) {
                return Result.failure(IllegalArgumentException("Select at least one participant."))
            }
            if (positive.values.sum() != newAmountPaise) {
                return Result.failure(IllegalArgumentException("Participant shares must equal bill total."))
            }
            positive
        } else {
            if (orderedParticipantIds.isEmpty()) {
                return Result.failure(IllegalArgumentException("Select at least one participant."))
            }
            PaiseMath.splitEquallyInPaise(newAmountPaise, orderedParticipantIds)
        }

        val normalizedPayers = payerContributions.filterValues { it > 0L }
        if (normalizedPayers.isNotEmpty() && normalizedPayers.values.sum() != newAmountPaise) {
            return Result.failure(IllegalArgumentException("Payer contributions must equal bill total."))
        }
        val primaryPayerId = if (normalizedPayers.isNotEmpty()) {
            normalizedPayers.entries.maxWithOrNull(
                compareBy<Map.Entry<String, Long>> { it.value }.thenBy { it.key }
            )?.key ?: newPayerId
        } else {
            newPayerId
        }

        val prevShares = existingWithShares.shares.associate { it.memberId to it.sharePaise }
        val historyId = UUID.randomUUID().toString()

        val historyEntity = ExpenseEditHistoryEntity(
            id = historyId,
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
            payerId = primaryPayerId,
            purchaseDateIso = newPurchaseDateIso,
            version = existing.version + 1,
            syncStatus = SyncStatus.WAITING_TO_SYNC.name,
            syncError = null,
            conflictJson = null,
            splitMode = splitMode.name,
            payerContributionsJson = encodePayerContributionsJson(normalizedPayers),
            splitDetailsJson = splitDetails?.let(::encodeSplitDetailsJson),
            category = category.trim().ifBlank { existing.category },
            merchant = merchant?.trim()?.takeIf { it.isNotBlank() },
            notes = notes?.trim()?.takeIf { it.isNotBlank() }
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
        val immediateResult = processSingleOperationIfOnlineDetailed(queuedOp)
        if (immediateResult is OperationOutcome.Rejected) {
            dao.rollbackEditExpenseAtomic(
                previousExpense = existing,
                previousShares = existingWithShares.shares,
                historyIdToRemove = historyId,
                operationIdToRemove = operationId
            )
            return Result.failure(IllegalStateException(immediateResult.message))
        }
        if (immediateResult != OperationOutcome.DONE) {
            scheduleBackgroundSync()
        }
        return Result.success(Unit)
    }

    /**
     * Deletes a purchase recorded by [signedInMemberId].
     * - If the expense has an unsynced CREATE_EXPENSE still waiting in the local queue, removes both cleanly.
     * - Otherwise hides it locally immediately (`isDeleted = 1`) and pushes `delete_expense_atomic`
     *   (or queues for automatic sync when connectivity returns). Permanent remote rejection rolls back cleanly.
     */
    suspend fun deleteExpense(
        householdId: String,
        signedInMemberId: String,
        expenseId: String,
        nowMillis: Long = System.currentTimeMillis()
    ): Result<Unit> {
        val existingWithShares = dao.getExpenseWithSharesById(signedInMemberId, expenseId)
            ?: return Result.failure(IllegalArgumentException("Expense not found."))
        val existing = existingWithShares.expense
        if (existing.recordedById != signedInMemberId) {
            return Result.failure(SecurityException("Only the original recorder can delete this purchase."))
        }

        val pendingForTarget = dao.getQueuedOperationsForUser(signedInMemberId)
            .filter { it.targetRecordId == expenseId }
        val hasPendingCreate = pendingForTarget.any { it.operationType == QueuedOperationType.CREATE_EXPENSE.name }

        if (hasPendingCreate) {
            dao.deleteExpenseAndOperationsAtomic(signedInMemberId, expenseId, existing.cacheKey)
            return Result.success(Unit)
        }

        // Remove any unsent EDIT ops for this expense before queueing DELETE so they do not conflict
        pendingForTarget.forEach { dao.deleteQueuedOperation(it.operationId) }

        val opId = UUID.randomUUID().toString()
        val queuedOp = QueuedOperationEntity(
            operationId = opId,
            originatingUserId = signedInMemberId,
            householdId = householdId,
            operationType = QueuedOperationType.DELETE_EXPENSE.name,
            targetRecordId = expenseId,
            payloadJson = JSONObject()
                .put("expenseId", expenseId)
                .put("expectedVersion", existing.version)
                .toString(),
            createdAtMillis = nowMillis,
            lastError = null
        )

        dao.softDeleteExpenseWithQueueAtomic(existing.cacheKey, queuedOp)
        val immediateResult = processSingleOperationIfOnlineDetailed(queuedOp)
        if (immediateResult is OperationOutcome.Rejected) {
            dao.rollbackSoftDeleteAtomic(
                cacheKey = existing.cacheKey,
                previousSyncStatus = existing.syncStatus,
                operationIdToRemove = opId
            )
            return Result.failure(IllegalStateException(immediateResult.message))
        }
        if (immediateResult != OperationOutcome.DONE) {
            scheduleBackgroundSync()
        }
        return Result.success(Unit)
    }

    suspend fun saveSplitRule(
        householdId: String,
        signedInMemberId: String,
        name: String,
        splitMode: SplitMode,
        weightsOrBps: Map<String, Long>,
        excludedMemberIds: Set<String>
    ): Result<SplitRulePreset> {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) {
            return Result.failure(IllegalArgumentException("Rule name is required."))
        }
        val preset = SplitRulePreset(
            id = UUID.randomUUID().toString(),
            householdId = householdId,
            name = cleanName,
            splitMode = splitMode,
            weightsOrBps = weightsOrBps,
            excludedMemberIds = excludedMemberIds
        )
        dao.upsertSplitRule(preset.toEntity(signedInMemberId))
        return Result.success(preset)
    }

    suspend fun deleteSplitRule(signedInMemberId: String, ruleId: String) {
        dao.deleteSplitRuleByCacheKey(cacheKey(signedInMemberId, ruleId))
    }

    fun observePrivateInbox(signedInMemberId: String): Flow<List<ImportedDraftRecord>> {
        return dao.observeImportedDrafts(signedInMemberId).map { list ->
            list.map { it.toDomain() }
        }
    }

    fun observeAutomationRules(signedInMemberId: String): Flow<List<AutomationRuleRecord>> {
        return dao.observeAutomationRules(signedInMemberId).map { list ->
            list.map { it.toDomain() }
        }
    }

    suspend fun saveImportedDraftToPrivateInbox(
        signedInMemberId: String,
        draft: ImportedDraftRecord
    ): ImportedDraftRecord {
        val rules = dao.observeAutomationRules(signedInMemberId).first().map { it.toDomain() }
        val matched = SmartCaptureParsers.matchAutomationRule(
            merchantOrDesc = "${draft.merchant.orEmpty()} ${draft.description}",
            sourceApp = draft.sourceApp,
            amountPaise = draft.amountPaise ?: 0L,
            rules = rules
        )
        val enriched = if (matched != null) {
            draft.copy(
                previousCategoryBeforeRule = draft.category,
                category = matched.targetCategory,
                appliedRuleId = matched.id
            )
        } else {
            draft
        }
        dao.upsertImportedDraft(enriched.toEntity(signedInMemberId))
        return enriched
    }

    suspend fun saveStatementRowsToPrivateInbox(
        signedInMemberId: String,
        rows: List<StatementRowDraft>,
        sourceLabel: String
    ): Int {
        val selected = rows.filter { it.selected }
        if (selected.isEmpty()) return 0
        val rules = dao.observeAutomationRules(signedInMemberId).first().map { it.toDomain() }
        val entities = selected.map { row ->
            val baseCat = row.categoryGuess
            val matched = SmartCaptureParsers.matchAutomationRule(
                merchantOrDesc = "${row.merchant.orEmpty()} ${row.narration}",
                sourceApp = sourceLabel,
                amountPaise = row.amountPaise,
                rules = rules
            )
            ImportedDraftRecord(
                id = UUID.randomUUID().toString(),
                sourceType = CaptureSourceType.STATEMENT_ROW,
                sourceApp = sourceLabel,
                merchant = row.merchant,
                description = row.narration,
                amountPaise = row.amountPaise,
                direction = row.direction,
                transactionDateIso = row.dateIso,
                category = matched?.targetCategory ?: baseCat,
                externalReference = row.reference,
                rawText = row.narration,
                status = ImportedDraftStatus.PRIVATE_INBOX,
                appliedRuleId = matched?.id,
                previousCategoryBeforeRule = if (matched != null) baseCat else null
            ).toEntity(signedInMemberId)
        }
        dao.upsertImportedDrafts(entities)
        return entities.size
    }

    suspend fun linkEvidenceToExistingExpense(
        signedInMemberId: String,
        expenseId: String,
        attachment: EvidenceAttachment,
        draftIdToResolve: String? = null
    ): Result<Unit> {
        val existing = dao.getExpenseWithSharesById(signedInMemberId, expenseId)?.toDomain()
            ?: return Result.failure(IllegalArgumentException("Expense not found."))
        val updatedRefs = (existing.evidenceRefs + attachment).distinctBy { "${it.sourceType}:${it.reference}:${it.summary}" }
        dao.updateExpenseEvidenceRefs(
            cacheKey = cacheKey(signedInMemberId, expenseId),
            evidenceRefsJson = encodeEvidenceRefsJson(updatedRefs)
        )
        if (!draftIdToResolve.isNullOrBlank()) {
            dao.updateImportedDraftStatus(
                cacheKey = cacheKey(signedInMemberId, draftIdToResolve),
                status = ImportedDraftStatus.LINKED_TO_EXPENSE.name,
                linkedExpenseId = expenseId
            )
        }
        return Result.success(Unit)
    }

    suspend fun markDraftShared(
        signedInMemberId: String,
        draftId: String,
        asRepayment: Boolean,
        linkedRecordId: String? = null
    ) {
        val status = if (asRepayment) ImportedDraftStatus.SHARED_AS_REPAYMENT else ImportedDraftStatus.SHARED_AS_EXPENSE
        dao.updateImportedDraftStatus(cacheKey(signedInMemberId, draftId), status.name, linkedRecordId)
    }

    suspend fun dismissImportedDraft(signedInMemberId: String, draftId: String) {
        dao.updateImportedDraftStatus(
            cacheKey = cacheKey(signedInMemberId, draftId),
            status = ImportedDraftStatus.DISMISSED.name,
            linkedExpenseId = null
        )
    }

    suspend fun saveAutomationRule(
        signedInMemberId: String,
        rule: AutomationRuleRecord
    ): Int {
        dao.upsertAutomationRule(rule.toEntity(signedInMemberId))
        if (!rule.enabled) return 0
        val drafts = dao.getImportedDrafts(signedInMemberId).map { it.toDomain() }
        var affected = 0
        drafts.filter { it.status == ImportedDraftStatus.PRIVATE_INBOX }.forEach { draft ->
            val matched = SmartCaptureParsers.matchAutomationRule(
                merchantOrDesc = "${draft.merchant.orEmpty()} ${draft.description}",
                sourceApp = draft.sourceApp,
                amountPaise = draft.amountPaise ?: 0L,
                rules = listOf(rule)
            )
            if (matched != null) {
                affected++
                dao.upsertImportedDraft(
                    draft.copy(
                        previousCategoryBeforeRule = draft.category,
                        category = rule.targetCategory,
                        appliedRuleId = rule.id
                    ).toEntity(signedInMemberId)
                )
            }
        }
        return affected
    }

    suspend fun toggleAutomationRule(signedInMemberId: String, ruleId: String, enabled: Boolean) {
        dao.setAutomationRuleEnabled(cacheKey(signedInMemberId, ruleId), enabled)
    }

    suspend fun undoAutomationRule(signedInMemberId: String, ruleId: String): Int {
        val drafts = dao.getImportedDrafts(signedInMemberId).map { it.toDomain() }
        var reverted = 0
        drafts.filter { it.appliedRuleId == ruleId }.forEach { draft ->
            reverted++
            dao.upsertImportedDraft(
                draft.copy(
                    category = draft.previousCategoryBeforeRule ?: "General",
                    appliedRuleId = null,
                    previousCategoryBeforeRule = null
                ).toEntity(signedInMemberId)
            )
        }
        dao.setAutomationRuleEnabled(cacheKey(signedInMemberId, ruleId), false)
        return reverted
    }

    suspend fun deleteAutomationRule(signedInMemberId: String, ruleId: String) {
        undoAutomationRule(signedInMemberId, ruleId)
        dao.deleteAutomationRule(cacheKey(signedInMemberId, ruleId))
    }

    // --- Release 3 & 4 Repository APIs ---

    fun observeGroups(signedInMemberId: String, householdId: String): Flow<List<GroupRecord>> {
        return dao.observeGroups(signedInMemberId, householdId).map { list -> list.map { it.toDomain() } }
    }

    suspend fun saveGroup(signedInMemberId: String, group: GroupRecord) {
        dao.upsertGroup(group.toEntity(signedInMemberId))
    }

    suspend fun deleteGroup(signedInMemberId: String, groupId: String) {
        dao.deleteGroup(cacheKey(signedInMemberId, groupId))
    }

    fun observeGroupMessages(signedInMemberId: String): Flow<List<GroupMessageRecord>> {
        return dao.observeGroupMessages(signedInMemberId).map { list -> list.map { it.toDomain() } }
    }

    suspend fun sendGroupMessage(signedInMemberId: String, message: GroupMessageRecord) {
        dao.upsertGroupMessage(message.toEntity(signedInMemberId))
    }

    fun observeRecurringBills(signedInMemberId: String, householdId: String): Flow<List<RecurringBillRecord>> {
        return dao.observeRecurringBills(signedInMemberId, householdId).map { list -> list.map { it.toDomain() } }
    }

    suspend fun saveRecurringBill(signedInMemberId: String, bill: RecurringBillRecord) {
        dao.upsertRecurringBill(bill.toEntity(signedInMemberId))
    }

    suspend fun deleteRecurringBill(signedInMemberId: String, billId: String) {
        dao.deleteRecurringBill(cacheKey(signedInMemberId, billId))
    }

    fun observeBillOccurrences(signedInMemberId: String, householdId: String): Flow<List<BillOccurrenceRecord>> {
        return dao.observeBillOccurrences(signedInMemberId, householdId).map { list -> list.map { it.toDomain() } }
    }

    /**
     * Generates the bill occurrence idempotently using `(billId, occurrenceKey)` so editing a schedule
     * or retrying never creates duplicate expenses or duplicate occurrences.
     */
    suspend fun triggerRecurringBillOccurrence(
        signedInMemberId: String,
        bill: RecurringBillRecord
    ): Result<BillOccurrenceRecord> {
        val occKey = WorkspaceCalculators.occurrenceKeyForDueDate(bill.cadence, bill.nextDueDateIso)
        val existing = dao.getBillOccurrence(signedInMemberId, bill.id, occKey)?.toDomain()
        if (existing != null) return Result.success(existing)

        var linkedExpId: String? = null
        if (bill.actionMode == RecurringActionMode.AUTO_CREATE_EXPENSE && bill.participantIds.isNotEmpty()) {
            val opId = WorkspaceCalculators.deterministicOccurrenceOperationId(bill.id, occKey)
            saveExpense(
                householdId = bill.householdId,
                signedInMemberId = signedInMemberId,
                clientOperationId = opId,
                description = "${bill.title} ($occKey)",
                amountPaise = bill.amountPaise,
                payerId = bill.paidByMemberId,
                purchaseDateIso = bill.nextDueDateIso,
                orderedParticipantIds = bill.participantIds,
                category = bill.category,
                notes = "Auto-created recurring bill ($occKey)"
            )
            linkedExpId = dao.getExpenseByOperationId(signedInMemberId, opId)?.id
        }

        val statusMap = bill.participantIds.associateWith { false }
        val occurrence = BillOccurrenceRecord(
            id = UUID.randomUUID().toString(),
            billId = bill.id,
            householdId = bill.householdId,
            occurrenceKey = occKey,
            dueDateIso = bill.nextDueDateIso,
            amountPaise = bill.amountPaise,
            statusByMember = statusMap,
            linkedExpenseId = linkedExpId
        )
        dao.upsertBillOccurrence(occurrence.toEntity(signedInMemberId))
        val nextDue = WorkspaceCalculators.computeNextDueDateIso(
            currentDueDateIso = bill.nextDueDateIso,
            cadence = bill.cadence,
            customIntervalDays = bill.customIntervalDays
        )
        dao.upsertRecurringBill(bill.copy(nextDueDateIso = nextDue).toEntity(signedInMemberId))
        return Result.success(occurrence)
    }

    suspend fun markBillOccurrenceMemberPaid(
        signedInMemberId: String,
        occurrence: BillOccurrenceRecord,
        memberId: String,
        paid: Boolean
    ) {
        val updated = occurrence.copy(
            statusByMember = occurrence.statusByMember.toMutableMap().apply { put(memberId, paid) }
        )
        dao.upsertBillOccurrence(updated.toEntity(signedInMemberId))
    }

    fun observeMealPolls(signedInMemberId: String, householdId: String): Flow<List<MealPollVoteRecord>> {
        return dao.observeMealPolls(signedInMemberId, householdId).map { list -> list.map { it.toDomain() } }
    }

    suspend fun voteMealPoll(signedInMemberId: String, vote: MealPollVoteRecord) {
        dao.upsertMealPoll(vote.toEntity(signedInMemberId))
    }

    fun observeTripPoolTxns(signedInMemberId: String, householdId: String): Flow<List<TripPoolTxnRecord>> {
        return dao.observeTripPoolTxns(signedInMemberId, householdId).map { list -> list.map { it.toDomain() } }
    }

    suspend fun addTripPoolTxn(signedInMemberId: String, txn: TripPoolTxnRecord) {
        dao.upsertTripPoolTxn(txn.toEntity(signedInMemberId))
    }

    fun observePersonalTxns(signedInMemberId: String): Flow<List<PersonalTxnRecord>> {
        return dao.observePersonalTxns(signedInMemberId).map { list -> list.map { it.toDomain() } }
    }

    suspend fun savePersonalTxn(signedInMemberId: String, txn: PersonalTxnRecord) {
        dao.upsertPersonalTxn(txn.toEntity(signedInMemberId))
    }

    suspend fun deletePersonalTxn(signedInMemberId: String, txnId: String) {
        dao.deletePersonalTxn(cacheKey(signedInMemberId, txnId))
    }

    fun observeBudgets(signedInMemberId: String): Flow<List<BudgetRecord>> {
        return dao.observeBudgets(signedInMemberId).map { list -> list.map { it.toDomain() } }
    }

    suspend fun saveBudget(signedInMemberId: String, budget: BudgetRecord) {
        dao.upsertBudget(budget.toEntity(signedInMemberId))
    }

    suspend fun deleteBudget(signedInMemberId: String, monthKey: String, category: String) {
        dao.deleteBudget("$signedInMemberId:$monthKey:${category.lowercase()}")
    }

    fun observeCustomCategories(signedInMemberId: String): Flow<List<CustomCategoryRecord>> {
        return dao.observeCustomCategories(signedInMemberId).map { list -> list.map { it.toDomain() } }
    }

    suspend fun saveCustomCategory(signedInMemberId: String, category: CustomCategoryRecord) {
        dao.upsertCustomCategory(category.toEntity(signedInMemberId))
    }

    suspend fun deleteCustomCategory(signedInMemberId: String, categoryName: String) {
        dao.deleteCustomCategory("$signedInMemberId:${categoryName.trim().lowercase()}")
    }

    suspend fun importSplitwiseExpenses(
        householdId: String,
        signedInMemberId: String,
        expensesToImport: List<ExpenseRecord>
    ): Int {
        var imported = 0
        for (exp in expensesToImport) {
            val res = saveExpense(
                householdId = householdId,
                signedInMemberId = signedInMemberId,
                clientOperationId = exp.clientOperationId,
                description = exp.description,
                amountPaise = exp.amountPaise,
                payerId = exp.payerId,
                purchaseDateIso = exp.purchaseDateIso,
                orderedParticipantIds = exp.participantShares.keys.toList(),
                splitMode = exp.splitMode,
                customShares = exp.participantShares,
                payerContributions = exp.payerContributions,
                splitDetails = exp.splitDetails,
                category = exp.category,
                merchant = exp.merchant,
                notes = exp.notes,
                currencyCode = exp.currencyCode
            )
            if (res.getOrNull() == true) imported++
        }
        return imported
    }

    /**
     * Sender taps "I've paid" after paying externally via UPI or Cash.
     * Creates settlement in [RepaymentConfirmationStatus.AWAITING_CONFIRMATION].
     */
    suspend fun reportUpiSettlementPaid(
        householdId: String,
        signedInMemberId: String,
        clientOperationId: String,
        toMemberId: String,
        amountPaise: Long,
        externalReference: String? = null,
        createdAtMillis: Long = System.currentTimeMillis(),
        paymentProvider: PaymentProvider = PaymentProvider.UPI_MANUAL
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
            paymentProvider = paymentProvider.name,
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

    suspend fun setShakeToAddEnabled(enabled: Boolean) {
        sessionPreferences.setShakeToAddEnabled(enabled)
    }

    suspend fun setDarkTheme(isDark: Boolean) {
        sessionPreferences.setDarkTheme(isDark)
    }

    suspend fun initializeThemeIfUnset(systemIsDark: Boolean) {
        sessionPreferences.initializeThemeIfUnset(systemIsDark)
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
        return drainQueueInternal(expectedUserId) == QueueWorkerOutcome.COMPLETED
    }

    suspend fun drainQueueForWorker(expectedUserId: String): QueueWorkerOutcome {
        return drainQueueInternal(expectedUserId)
    }

    private suspend fun drainQueueInternal(expectedUserId: String): QueueWorkerOutcome {
        val session = sessionPreferences.sessionFlow.first()
        if (session.signedInMemberId != expectedUserId) {
            return QueueWorkerOutcome.RETRY_LATER
        }
        var token = session.authToken
        if (token.isNullOrBlank() && !session.refreshToken.isNullOrBlank()) {
            token = refreshAndPersistToken(session.refreshToken)
        }
        if (token.isNullOrBlank()) {
            return QueueWorkerOutcome.AUTH_EXPIRED
        }
        if (!ledgerRemoteGateway.isConfigured) return QueueWorkerOutcome.RETRY_LATER

        val queued = dao.getUnblockedQueuedOperationsForUser(expectedUserId)
        var allSucceeded = true
        for (op in queued) {
            val activeSession = sessionPreferences.sessionFlow.first()
            if (activeSession.signedInMemberId != expectedUserId) {
                return QueueWorkerOutcome.RETRY_LATER
            }
            val currentToken = activeSession.authToken ?: token
            val outcome = processSingleOperationWithToken(op, currentToken, activeSession.refreshToken)
            when (outcome) {
                OperationOutcome.DONE -> Unit
                is OperationOutcome.Rejected -> Unit
                OperationOutcome.RETRY_LATER -> allSucceeded = false
                OperationOutcome.AUTH_EXPIRED -> return QueueWorkerOutcome.AUTH_EXPIRED
            }
        }
        return if (allSucceeded) QueueWorkerOutcome.COMPLETED else QueueWorkerOutcome.RETRY_LATER
    }

    private sealed interface OperationOutcome {
        data object DONE : OperationOutcome
        data object RETRY_LATER : OperationOutcome
        data object AUTH_EXPIRED : OperationOutcome
        data class Rejected(val message: String) : OperationOutcome
    }

    suspend fun retryFailedExpenseSync(signedInMemberId: String, expenseId: String): RemoteResult<Unit> {
        val exp = dao.getExpenseWithSharesById(signedInMemberId, expenseId)?.toDomain()
            ?: return RemoteResult.Failure(RemoteFailureReason.SERVER_ERROR, "Expense not found locally.")
        dao.resetQueuedExpenseForRetryAtomic(
            operationId = exp.clientOperationId,
            cacheKey = cacheKey(signedInMemberId, expenseId)
        )
        return refreshLedger(exp.householdId, signedInMemberId)
    }

    suspend fun discardFailedExpense(signedInMemberId: String, expenseId: String) {
        val exp = dao.getExpenseWithSharesById(signedInMemberId, expenseId)?.toDomain() ?: return
        if (exp.syncStatus != SyncStatus.SYNCED) {
            dao.discardPendingExpenseAtomic(
                operationId = exp.clientOperationId,
                cacheKey = cacheKey(signedInMemberId, expenseId)
            )
        }
    }

    private suspend fun processSingleOperationIfOnline(op: QueuedOperationEntity): Boolean {
        return processSingleOperationIfOnlineDetailed(op) == OperationOutcome.DONE
    }

    private suspend fun processSingleOperationIfOnlineDetailed(op: QueuedOperationEntity): OperationOutcome {
        val session = sessionPreferences.sessionFlow.first()
        if (session.signedInMemberId != op.originatingUserId || session.authToken.isNullOrBlank()) {
            return OperationOutcome.RETRY_LATER
        }
        if (!ledgerRemoteGateway.isConfigured) return OperationOutcome.RETRY_LATER
        return processSingleOperationWithToken(op, session.authToken, session.refreshToken)
    }

    private suspend fun processSingleOperationWithToken(
        op: QueuedOperationEntity,
        initialAccessToken: String,
        refreshToken: String?
    ): OperationOutcome {
        val type = runCatching { QueuedOperationType.valueOf(op.operationType) }.getOrNull()
            ?: return OperationOutcome.RETRY_LATER
        val payload = runCatching { JSONObject(op.payloadJson) }.getOrDefault(JSONObject())
        var accessToken = initialAccessToken

        val result: RemoteResult<Unit> = when (type) {
            QueuedOperationType.CREATE_EXPENSE -> {
                val exp = dao.getExpenseWithSharesById(op.originatingUserId, op.targetRecordId)?.toDomain()
                    ?: return OperationOutcome.DONE.also { dao.deleteQueuedOperation(op.operationId) }
                var res = ledgerRemoteGateway.createExpenseAtomic(accessToken, exp)
                if (res is RemoteResult.Failure && res.reason == RemoteFailureReason.UNAUTHORIZED && !refreshToken.isNullOrBlank()) {
                    val fresh = refreshAndPersistToken(refreshToken)
                    if (fresh != null) {
                        accessToken = fresh
                        res = ledgerRemoteGateway.createExpenseAtomic(accessToken, exp)
                    }
                }
                when (res) {
                    is RemoteResult.Success -> {
                        val (committedEntity, committedShares, _) = res.value.toEntities(op.originatingUserId)
                        dao.mergeCommittedExpenseAtomic(
                            operationId = op.operationId,
                            committed = committedEntity,
                            shares = committedShares
                        )
                        return OperationOutcome.DONE
                    }
                    is RemoteResult.Failure -> {
                        when (res.reason) {
                            RemoteFailureReason.UNAUTHORIZED -> {
                                dao.updateExpenseSyncState(
                                    cacheKey = cacheKey(op.originatingUserId, exp.id),
                                    syncStatus = SyncStatus.SYNC_FAILED.name,
                                    syncError = "Session expired. Sign in again to upload this expense.",
                                    conflictJson = null
                                )
                                return OperationOutcome.AUTH_EXPIRED
                            }
                            RemoteFailureReason.CONFLICT -> {
                                val conflict = ExpenseConflictInfo(
                                    localDescription = exp.description,
                                    localAmountPaise = exp.amountPaise,
                                    localPayerId = exp.payerId,
                                    localPurchaseDateIso = exp.purchaseDateIso,
                                    localShares = exp.participantShares,
                                    serverVersion = exp.version,
                                    message = res.message
                                )
                                dao.markExpenseSyncRejectedAtomic(
                                    operationId = op.operationId,
                                    cacheKey = cacheKey(op.originatingUserId, exp.id),
                                    errorMessage = res.message,
                                    conflictJson = encodeConflictJson(conflict)
                                )
                                return OperationOutcome.DONE
                            }
                            RemoteFailureReason.FORBIDDEN,
                            RemoteFailureReason.VALIDATION_ERROR -> {
                                dao.markExpenseSyncRejectedAtomic(
                                    operationId = op.operationId,
                                    cacheKey = cacheKey(op.originatingUserId, exp.id),
                                    errorMessage = res.message,
                                    conflictJson = null
                                )
                                return OperationOutcome.DONE
                            }
                            RemoteFailureReason.OFFLINE,
                            RemoteFailureReason.SERVER_ERROR,
                            RemoteFailureReason.NOT_CONFIGURED -> res
                        }
                    }
                }
            }
            QueuedOperationType.EDIT_EXPENSE -> {
                val exp = dao.getExpenseAnyStateWithSharesById(op.originatingUserId, op.targetRecordId)?.toDomain()
                    ?: return OperationOutcome.DONE.also { dao.deleteQueuedOperation(op.operationId) }
                val expectedVersion = payload.optInt("expectedVersion", (exp.version - 1).coerceAtLeast(1))
                var res = ledgerRemoteGateway.editExpenseAtomic(accessToken, exp, expectedVersion)
                if (res is RemoteResult.Failure && res.reason == RemoteFailureReason.UNAUTHORIZED && !refreshToken.isNullOrBlank()) {
                    val fresh = refreshAndPersistToken(refreshToken)
                    if (fresh != null) {
                        accessToken = fresh
                        res = ledgerRemoteGateway.editExpenseAtomic(accessToken, exp, expectedVersion)
                    }
                }
                when (res) {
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
                        when (res.reason) {
                            RemoteFailureReason.CONFLICT -> {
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
                                dao.deleteQueuedOperation(op.operationId)
                                return OperationOutcome.Rejected(res.message)
                            }
                            RemoteFailureReason.FORBIDDEN,
                            RemoteFailureReason.VALIDATION_ERROR -> {
                                dao.markExpenseSyncRejectedAtomic(
                                    operationId = op.operationId,
                                    cacheKey = cacheKey(op.originatingUserId, exp.id),
                                    errorMessage = res.message,
                                    conflictJson = null
                                )
                                return OperationOutcome.Rejected(res.message)
                            }
                            RemoteFailureReason.UNAUTHORIZED -> return OperationOutcome.AUTH_EXPIRED
                            RemoteFailureReason.OFFLINE,
                            RemoteFailureReason.SERVER_ERROR,
                            RemoteFailureReason.NOT_CONFIGURED -> res
                        }
                    }
                }
            }
            QueuedOperationType.DELETE_EXPENSE -> {
                val expectedVersion = payload.optInt("expectedVersion", -1).takeIf { it >= 1 }
                var res = ledgerRemoteGateway.deleteExpenseAtomic(accessToken, op.targetRecordId, expectedVersion)
                if (res is RemoteResult.Failure && res.reason == RemoteFailureReason.UNAUTHORIZED && !refreshToken.isNullOrBlank()) {
                    val fresh = refreshAndPersistToken(refreshToken)
                    if (fresh != null) {
                        accessToken = fresh
                        res = ledgerRemoteGateway.deleteExpenseAtomic(accessToken, op.targetRecordId, expectedVersion)
                    }
                }
                when (res) {
                    is RemoteResult.Success -> {
                        dao.deleteExpenseByCacheKey(cacheKey(op.originatingUserId, op.targetRecordId))
                        dao.deleteQueuedOperation(op.operationId)
                        return OperationOutcome.DONE
                    }
                    is RemoteResult.Failure -> {
                        when (res.reason) {
                            RemoteFailureReason.UNAUTHORIZED -> return OperationOutcome.AUTH_EXPIRED
                            RemoteFailureReason.CONFLICT,
                            RemoteFailureReason.FORBIDDEN,
                            RemoteFailureReason.VALIDATION_ERROR -> {
                                val cache = cacheKey(op.originatingUserId, op.targetRecordId)
                                dao.restoreSoftDeletedExpense(cache, SyncStatus.SYNC_FAILED.name)
                                dao.updateExpenseSyncState(cache, SyncStatus.SYNC_FAILED.name, res.message, null)
                                dao.deleteQueuedOperation(op.operationId)
                                return OperationOutcome.Rejected(res.message)
                            }
                            RemoteFailureReason.OFFLINE,
                            RemoteFailureReason.SERVER_ERROR,
                            RemoteFailureReason.NOT_CONFIGURED -> res
                        }
                    }
                }
            }
            QueuedOperationType.REPORT_SETTLEMENT -> {
                val rep = dao.getRepaymentById(op.originatingUserId, op.targetRecordId)?.toDomain()
                    ?: return OperationOutcome.DONE.also { dao.deleteQueuedOperation(op.operationId) }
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
                OperationOutcome.DONE
            }
            is RemoteResult.Failure -> {
                if (result.reason == RemoteFailureReason.UNAUTHORIZED) {
                    OperationOutcome.AUTH_EXPIRED
                } else {
                    dao.updateQueuedOperationError(op.operationId, result.message)
                    OperationOutcome.RETRY_LATER
                }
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
