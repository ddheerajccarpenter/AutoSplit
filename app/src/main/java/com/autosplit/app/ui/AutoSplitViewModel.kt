package com.autosplit.app.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.autosplit.app.core.time.SpendingPeriod
import com.autosplit.app.data.local.prefs.SessionState
import com.autosplit.app.data.remote.RemoteResult
import com.autosplit.app.data.remote.SupabaseRealtimeClient
import com.autosplit.app.data.repository.AutoSplitRepository
import com.autosplit.app.data.repository.SyncBannerState
import com.autosplit.app.data.update.AppUpdateManager
import com.autosplit.app.domain.LedgerCalculator
import com.autosplit.app.domain.model.ActivityEntry
import com.autosplit.app.domain.model.AppUpdateInfo
import com.autosplit.app.domain.model.BalanceSummary
import com.autosplit.app.domain.model.CounterpartyBalanceDetail
import com.autosplit.app.domain.model.ExpenseRecord
import com.autosplit.app.domain.model.HouseholdConfig
import com.autosplit.app.domain.model.HouseholdDefaults
import com.autosplit.app.domain.model.HouseholdLedgerSnapshot
import com.autosplit.app.domain.model.LoadState
import com.autosplit.app.domain.model.Member
import com.autosplit.app.domain.model.MonthlyRentStatus
import com.autosplit.app.domain.model.PeriodOverview
import com.autosplit.app.domain.model.RepaymentRecord
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HomeUiData(
    val household: HouseholdConfig,
    val signedInMember: Member,
    val membersById: Map<String, Member>,
    val overview: PeriodOverview,
    val currentMonthRentStatus: MonthlyRentStatus,
    val pendingOperationsCount: Int
)

data class ActivityUiData(
    val householdId: String,
    val signedInMemberId: String,
    val timezoneId: String = HouseholdDefaults.TIMEZONE,
    val membersById: Map<String, Member>,
    val entries: List<ActivityEntry>
)

data class BalancesUiData(
    val householdId: String,
    val signedInMember: Member,
    val membersById: Map<String, Member>,
    val summary: BalanceSummary,
    val expenses: List<ExpenseRecord>,
    val repayments: List<RepaymentRecord>
)

sealed interface UpdateCheckUiState {
    data object Idle : UpdateCheckUiState
    data object Checking : UpdateCheckUiState
    data object UpToDate : UpdateCheckUiState
    data class Available(val info: AppUpdateInfo) : UpdateCheckUiState
    data class Downloading(val info: AppUpdateInfo) : UpdateCheckUiState
    data class Error(val message: String) : UpdateCheckUiState
}

class AutoSplitViewModel(
    private val repository: AutoSplitRepository,
    private val appUpdateManager: AppUpdateManager,
    private val realtimeClient: SupabaseRealtimeClient? = null
) : ViewModel() {

    init {
        if (realtimeClient != null) {
            viewModelScope.launch {
                realtimeClient.expenseEvents.collect { eventHouseholdId ->
                    val current = sessionState.value
                    val hId = current?.householdId
                    val mId = current?.signedInMemberId
                    if (hId != null && mId != null && hId == eventHouseholdId) {
                        repository.refreshLedger(hId, mId)
                    }
                }
            }
        }
    }

    val sessionState: StateFlow<SessionState?> = repository.sessionFlow
        .map<SessionState, SessionState?> { it }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = null
        )

    private val _selectedPeriod = MutableStateFlow(SpendingPeriod.DAY)
    val selectedPeriod: StateFlow<SpendingPeriod> = _selectedPeriod.asStateFlow()

    private val _periodOffset = MutableStateFlow(0)
    val periodOffset: StateFlow<Int> = _periodOffset.asStateFlow()

    private val _updateCheckState = MutableStateFlow<UpdateCheckUiState>(UpdateCheckUiState.Idle)
    val updateCheckState: StateFlow<UpdateCheckUiState> = _updateCheckState.asStateFlow()

    val syncBannerState: StateFlow<SyncBannerState> = repository.syncBannerState

    @OptIn(ExperimentalCoroutinesApi::class)
    val ledgerState: StateFlow<LoadState<HouseholdLedgerSnapshot>> = repository.sessionFlow
        .flatMapLatest { session ->
            val hId = session.householdId
            val mId = session.signedInMemberId
            if (hId.isNullOrBlank() || mId.isNullOrBlank()) {
                flowOf(LoadState.Loading)
            } else {
                repository.observeLedger(hId, mId)
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = LoadState.Loading
        )

    val homeState: StateFlow<LoadState<HomeUiData>> = combine(
        ledgerState,
        selectedPeriod,
        periodOffset
    ) { ledger, period, offset ->
        when (ledger) {
            is LoadState.Loading -> LoadState.Loading
            is LoadState.Error -> LoadState.Error(ledger.message)
            is LoadState.Ready -> {
                val snap = ledger.data
                val overview = LedgerCalculator.computePeriodOverview(
                    expenses = snap.expenses,
                    signedInMemberId = snap.signedInMember.id,
                    period = period,
                    periodOffset = offset,
                    timezoneId = snap.household.timezone
                )
                LoadState.Ready(
                    HomeUiData(
                        household = snap.household,
                        signedInMember = snap.signedInMember,
                        membersById = snap.members.associateBy { it.id },
                        overview = overview,
                        currentMonthRentStatus = snap.currentMonthRentStatus,
                        pendingOperationsCount = snap.pendingOperationsCount
                    )
                )
            }
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = LoadState.Loading
    )

    val activityState: StateFlow<LoadState<ActivityUiData>> = ledgerState.map { ledger ->
        when (ledger) {
            is LoadState.Loading -> LoadState.Loading
            is LoadState.Error -> LoadState.Error(ledger.message)
            is LoadState.Ready -> {
                val snap = ledger.data
                LoadState.Ready(
                    ActivityUiData(
                        householdId = snap.household.id,
                        signedInMemberId = snap.signedInMember.id,
                        timezoneId = snap.household.timezone,
                        membersById = snap.members.associateBy { it.id },
                        entries = LedgerCalculator.computeActivity(
                            expenses = snap.expenses,
                            repayments = snap.repayments,
                            timezoneId = snap.household.timezone
                        )
                    )
                )
            }
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = LoadState.Loading
    )

    val balancesState: StateFlow<LoadState<BalancesUiData>> = ledgerState.map { ledger ->
        when (ledger) {
            is LoadState.Loading -> LoadState.Loading
            is LoadState.Error -> LoadState.Error(ledger.message)
            is LoadState.Ready -> {
                val snap = ledger.data
                val summary = LedgerCalculator.computeBalances(
                    members = snap.members,
                    signedInMemberId = snap.signedInMember.id,
                    expenses = snap.expenses,
                    repayments = snap.repayments
                )
                LoadState.Ready(
                    BalancesUiData(
                        householdId = snap.household.id,
                        signedInMember = snap.signedInMember,
                        membersById = snap.members.associateBy { it.id },
                        summary = summary,
                        expenses = snap.expenses,
                        repayments = snap.repayments
                    )
                )
            }
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = LoadState.Loading
    )

    fun selectPeriod(period: SpendingPeriod) {
        _selectedPeriod.value = period
        _periodOffset.value = 0
        refreshHomeForCurrentPeriod()
    }

    fun shiftPeriodOffset(delta: Int) {
        val next = (_periodOffset.value + delta).coerceAtMost(0)
        _periodOffset.value = next
        refreshHomeForCurrentPeriod()
    }

    fun refreshHomeForCurrentPeriod() {
        val session = sessionState.value ?: return
        val hId = session.householdId ?: return
        val mId = session.signedInMemberId ?: return
        viewModelScope.launch {
            repository.refreshHomeForPeriod(
                householdId = hId,
                signedInMemberId = mId,
                period = _selectedPeriod.value,
                periodOffset = _periodOffset.value
            )
        }
    }

    fun retrySyncOrLoad() {
        val session = sessionState.value ?: return
        val hId = session.householdId ?: return
        val mId = session.signedInMemberId ?: return
        viewModelScope.launch {
            repository.refreshLedger(hId, mId)
        }
    }

    fun startRealtimeSync() {
        val current = sessionState.value ?: return
        val hId = current.householdId ?: return
        val token = current.authToken ?: return
        realtimeClient?.connect(hId, token)
    }

    fun stopRealtimeSync() {
        realtimeClient?.disconnect()
    }

    fun retryFailedExpense(expenseId: String) {
        val mId = sessionState.value?.signedInMemberId ?: return
        viewModelScope.launch {
            repository.retryFailedExpenseSync(mId, expenseId)
        }
    }

    fun discardFailedExpense(expenseId: String) {
        val mId = sessionState.value?.signedInMemberId ?: return
        viewModelScope.launch {
            repository.discardFailedExpense(mId, expenseId)
        }
    }

    fun dismissSyncBanner() {
        repository.dismissSyncBanner()
    }

    fun markMyRentPaid() {
        val snap = (ledgerState.value as? LoadState.Ready)?.data ?: return
        viewModelScope.launch {
            repository.markMyRentPaid(
                householdId = snap.household.id,
                signedInMemberId = snap.signedInMember.id,
                yearMonth = snap.currentMonthRentStatus.yearMonth,
                amountPaise = snap.household.monthlyRentPerPersonPaise
            )
        }
    }

    fun dismissRentPopupForMonth() {
        val snap = (ledgerState.value as? LoadState.Ready)?.data ?: return
        viewModelScope.launch {
            repository.dismissRentPopupForMonth(
                householdId = snap.household.id,
                signedInMemberId = snap.signedInMember.id,
                yearMonth = snap.currentMonthRentStatus.yearMonth,
                amountPaise = snap.household.monthlyRentPerPersonPaise
            )
        }
    }

    fun setRentRemindersEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setRentRemindersEnabled(enabled)
        }
    }

    fun setShakeToAddEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setShakeToAddEnabled(enabled)
        }
    }

    fun setDarkTheme(isDark: Boolean) {
        viewModelScope.launch {
            repository.setDarkTheme(isDark)
        }
    }

    fun initializeThemeIfUnset(systemIsDark: Boolean) {
        viewModelScope.launch {
            repository.initializeThemeIfUnset(systemIsDark)
        }
    }

    suspend fun saveExpense(
        householdId: String,
        signedInMemberId: String,
        clientOperationId: String,
        description: String,
        amountPaise: Long,
        payerId: String,
        purchaseDateIso: String,
        orderedParticipantIds: List<String>
    ): Result<Boolean> {
        return repository.saveExpense(
            householdId = householdId,
            signedInMemberId = signedInMemberId,
            clientOperationId = clientOperationId,
            description = description,
            amountPaise = amountPaise,
            payerId = payerId,
            purchaseDateIso = purchaseDateIso,
            orderedParticipantIds = orderedParticipantIds
        )
    }

    suspend fun editExpense(
        householdId: String,
        signedInMemberId: String,
        expenseId: String,
        newDescription: String,
        newAmountPaise: Long,
        newPayerId: String,
        newPurchaseDateIso: String,
        orderedParticipantIds: List<String>
    ): Result<Unit> {
        return repository.editExpense(
            householdId = householdId,
            signedInMemberId = signedInMemberId,
            expenseId = expenseId,
            newDescription = newDescription,
            newAmountPaise = newAmountPaise,
            newPayerId = newPayerId,
            newPurchaseDateIso = newPurchaseDateIso,
            orderedParticipantIds = orderedParticipantIds
        )
    }

    suspend fun deleteExpense(
        householdId: String,
        signedInMemberId: String,
        expenseId: String
    ): Result<Unit> {
        return repository.deleteExpense(
            householdId = householdId,
            signedInMemberId = signedInMemberId,
            expenseId = expenseId
        )
    }

    suspend fun reportUpiSettlementPaid(
        householdId: String,
        signedInMemberId: String,
        clientOperationId: String,
        toMemberId: String,
        amountPaise: Long,
        externalReference: String?
    ): Result<Boolean> {
        return repository.reportUpiSettlementPaid(
            householdId = householdId,
            signedInMemberId = signedInMemberId,
            clientOperationId = clientOperationId,
            toMemberId = toMemberId,
            amountPaise = amountPaise,
            externalReference = externalReference
        )
    }

    suspend fun confirmSettlementReceipt(
        householdId: String,
        signedInMemberId: String,
        settlementId: String,
        received: Boolean
    ): Result<Unit> {
        return repository.confirmSettlementReceipt(
            householdId = householdId,
            signedInMemberId = signedInMemberId,
            settlementId = settlementId,
            received = received
        )
    }

    suspend fun startCashfreeSettlement(
        householdId: String,
        signedInMemberId: String,
        clientOperationId: String,
        toMemberId: String,
        amountPaise: Long
    ): RemoteResult<com.autosplit.app.data.remote.CashfreeOrderSession> {
        return repository.startCashfreeSettlement(
            householdId = householdId,
            signedInMemberId = signedInMemberId,
            clientOperationId = clientOperationId,
            toMemberId = toMemberId,
            amountPaise = amountPaise
        )
    }

    suspend fun updateMyPaymentDetails(
        householdId: String,
        signedInMemberId: String,
        upiId: String?,
        qrStoragePath: String?
    ): Result<Unit> {
        return repository.updateMyPaymentDetails(
            householdId = householdId,
            signedInMemberId = signedInMemberId,
            upiId = upiId,
            qrStoragePath = qrStoragePath
        )
    }

    suspend fun changePassword(newPassword: String): RemoteResult<Unit> {
        return repository.changePassword(newPassword)
    }

    fun checkForUpdate() {
        viewModelScope.launch {
            _updateCheckState.value = UpdateCheckUiState.Checking
            when (val res = appUpdateManager.checkForUpdate()) {
                is RemoteResult.Success -> {
                    val info = res.value
                    _updateCheckState.value = if (info == null) {
                        UpdateCheckUiState.UpToDate
                    } else {
                        UpdateCheckUiState.Available(info)
                    }
                }
                is RemoteResult.Failure -> {
                    _updateCheckState.value = UpdateCheckUiState.Error(res.message)
                }
            }
        }
    }

    fun downloadAndInstallUpdate(context: Context, info: AppUpdateInfo) {
        viewModelScope.launch {
            _updateCheckState.value = UpdateCheckUiState.Downloading(info)
            when (val res = appUpdateManager.downloadAndVerifyApk(context, info)) {
                is RemoteResult.Success -> {
                    appUpdateManager.launchAndroidInstaller(context, res.value)
                    _updateCheckState.value = UpdateCheckUiState.Available(info)
                }
                is RemoteResult.Failure -> {
                    _updateCheckState.value = UpdateCheckUiState.Error(res.message)
                }
            }
        }
    }

    fun counterpartyDetail(counterparty: Member): CounterpartyBalanceDetail? {
        val data = (balancesState.value as? LoadState.Ready)?.data ?: return null
        return LedgerCalculator.computeCounterpartyDetail(
            counterparty = counterparty,
            signedInMemberId = data.signedInMember.id,
            expenses = data.expenses,
            repayments = data.repayments
        )
    }

    fun signOut() {
        viewModelScope.launch {
            repository.signOut()
        }
    }

    class Factory(
        private val repository: AutoSplitRepository,
        private val appUpdateManager: AppUpdateManager,
        private val realtimeClient: SupabaseRealtimeClient? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AutoSplitViewModel(repository, appUpdateManager, realtimeClient) as T
        }
    }
}
