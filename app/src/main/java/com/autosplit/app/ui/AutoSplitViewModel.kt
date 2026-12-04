package com.autosplit.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.autosplit.app.core.time.SpendingPeriod
import com.autosplit.app.data.local.prefs.SessionState
import com.autosplit.app.data.remote.RemoteResult
import com.autosplit.app.data.repository.AutoSplitRepository
import com.autosplit.app.data.repository.SyncBannerState
import com.autosplit.app.domain.LedgerCalculator
import com.autosplit.app.domain.model.ActivityEntry
import com.autosplit.app.domain.model.BalanceSummary
import com.autosplit.app.domain.model.HouseholdConfig
import com.autosplit.app.domain.model.HouseholdLedgerSnapshot
import com.autosplit.app.domain.model.LoadState
import com.autosplit.app.domain.model.Member
import com.autosplit.app.domain.model.PeriodOverview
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
    val overview: PeriodOverview
)

data class ActivityUiData(
    val signedInMemberId: String,
    val membersById: Map<String, Member>,
    val entries: List<ActivityEntry>
)

data class BalancesUiData(
    val householdId: String,
    val signedInMember: Member,
    val summary: BalanceSummary
)

class AutoSplitViewModel(
    private val repository: AutoSplitRepository
) : ViewModel() {

    val sessionState: StateFlow<SessionState?> = repository.sessionFlow
        .map<SessionState, SessionState?> { it }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = null
        )

    private val _selectedPeriod = MutableStateFlow(SpendingPeriod.MONTH)
    val selectedPeriod: StateFlow<SpendingPeriod> = _selectedPeriod.asStateFlow()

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
        selectedPeriod
    ) { ledger, period ->
        when (ledger) {
            is LoadState.Loading -> LoadState.Loading
            is LoadState.Error -> LoadState.Error(ledger.message)
            is LoadState.Ready -> {
                val snap = ledger.data
                val overview = LedgerCalculator.computePeriodOverview(
                    expenses = snap.expenses,
                    signedInMemberId = snap.signedInMember.id,
                    period = period
                )
                LoadState.Ready(
                    HomeUiData(
                        household = snap.household,
                        signedInMember = snap.signedInMember,
                        membersById = snap.members.associateBy { it.id },
                        overview = overview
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
                        signedInMemberId = snap.signedInMember.id,
                        membersById = snap.members.associateBy { it.id },
                        entries = LedgerCalculator.computeActivity(snap.expenses, snap.repayments)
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
                        summary = summary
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
    }

    fun retrySyncOrLoad() {
        val session = sessionState.value ?: return
        val hId = session.householdId ?: return
        val mId = session.signedInMemberId ?: return
        viewModelScope.launch {
            repository.refreshLedger(hId, mId)
        }
    }

    fun dismissSyncBanner() {
        repository.dismissSyncBanner()
    }

    suspend fun saveExpense(
        householdId: String,
        clientTransactionId: String,
        description: String,
        amountPaise: Long,
        payerId: String,
        orderedParticipantIds: List<String>
    ): Result<Boolean> {
        return repository.saveExpense(
            householdId = householdId,
            clientTransactionId = clientTransactionId,
            description = description,
            amountPaise = amountPaise,
            payerId = payerId,
            orderedParticipantIds = orderedParticipantIds
        )
    }

    suspend fun recordConfirmedDirectRepayment(
        householdId: String,
        clientTransactionId: String,
        fromMemberId: String,
        toMemberId: String,
        amountPaise: Long
    ): Result<Boolean> {
        return repository.recordConfirmedDirectRepayment(
            householdId = householdId,
            clientTransactionId = clientTransactionId,
            fromMemberId = fromMemberId,
            toMemberId = toMemberId,
            amountPaise = amountPaise
        )
    }

    suspend fun startCashfreeSettlement(
        householdId: String,
        clientTransactionId: String,
        fromMemberId: String,
        toMemberId: String,
        amountPaise: Long
    ): RemoteResult<com.autosplit.app.data.remote.CashfreeOrderSession> {
        return repository.startCashfreeSettlement(
            householdId = householdId,
            clientTransactionId = clientTransactionId,
            fromMemberId = fromMemberId,
            toMemberId = toMemberId,
            amountPaise = amountPaise
        )
    }

    class Factory(private val repository: AutoSplitRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AutoSplitViewModel(repository) as T
        }
    }
}
