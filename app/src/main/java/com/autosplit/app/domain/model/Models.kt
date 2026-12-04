package com.autosplit.app.domain.model

object HouseholdDefaults {
    const val CURRENCY = "INR"
    const val TIMEZONE = "Asia/Kolkata"
    const val HOUSEHOLD_CAPACITY = 3
    const val MONTHLY_RENT_PER_PERSON_PAISE = 550_000L // ₹5,500
    const val MONTHLY_RENT_TOTAL_PAISE = 1_650_000L    // ₹16,500
}

enum class SyncStatus {
    SYNCED,
    WAITING_TO_SYNC,
    SYNC_FAILED
}

enum class PaymentProvider {
    UPI_MANUAL,
    CASHFREE
}

enum class RepaymentConfirmationStatus {
    AWAITING_CONFIRMATION,
    CONFIRMED,
    NOT_RECEIVED,
    FAILED
}

enum class RentPaymentStatus {
    UNPAID,
    PAID
}

data class HouseholdConfig(
    val id: String,
    val name: String,
    val currency: String = HouseholdDefaults.CURRENCY,
    val timezone: String = HouseholdDefaults.TIMEZONE,
    val memberCapacity: Int = HouseholdDefaults.HOUSEHOLD_CAPACITY,
    val monthlyRentPerPersonPaise: Long = HouseholdDefaults.MONTHLY_RENT_PER_PERSON_PAISE,
    val monthlyRentTotalPaise: Long = HouseholdDefaults.MONTHLY_RENT_TOTAL_PAISE
)

data class Member(
    val id: String,
    val householdId: String,
    val displayName: String,
    val contact: String,
    val sortOrder: Int,
    val isSignedInUser: Boolean,
    val upiId: String? = null,
    val qrStoragePath: String? = null
)

data class ExpenseEditRecord(
    val id: String,
    val editedByUserId: String,
    val previousVersion: Int,
    val previousDescription: String,
    val previousAmountPaise: Long,
    val previousPayerId: String,
    val previousPurchaseDateIso: String,
    val previousShares: Map<String, Long>,
    val editedAtMillis: Long
)

data class ExpenseConflictInfo(
    val localDescription: String,
    val localAmountPaise: Long,
    val localPayerId: String,
    val localPurchaseDateIso: String,
    val localShares: Map<String, Long>,
    val serverVersion: Int,
    val message: String
)

data class ExpenseRecord(
    val id: String,
    val clientOperationId: String,
    val householdId: String,
    val description: String,
    val amountPaise: Long,
    val payerId: String,
    val recordedById: String,
    val purchaseDateIso: String,
    val participantShares: Map<String, Long>,
    val version: Int = 1,
    val createdAtMillis: Long,
    val syncStatus: SyncStatus,
    val editHistory: List<ExpenseEditRecord> = emptyList(),
    val conflictInfo: ExpenseConflictInfo? = null,
    val syncError: String? = null,
    val syncSeq: Long = 0L,
    val deletedAtIso: String? = null
)

data class ExpenseFeedPage(
    val items: List<ExpenseRecord>,
    val nextCursor: Long,
    val hasMore: Boolean
)

data class RepaymentRecord(
    val id: String,
    val clientOperationId: String,
    val householdId: String,
    val fromMemberId: String,
    val toMemberId: String,
    val amountPaise: Long,
    val createdAtMillis: Long,
    val paymentProvider: PaymentProvider,
    val externalReference: String?,
    val confirmationStatus: RepaymentConfirmationStatus,
    val confirmedAtMillis: Long? = null,
    val confirmedByUserId: String? = null,
    val syncStatus: SyncStatus,
    val syncError: String? = null
)

data class MonthlyRentStatus(
    val householdId: String,
    val memberId: String,
    val yearMonth: String,
    val status: RentPaymentStatus,
    val amountPaise: Long,
    val paidAtMillis: Long? = null,
    val popupDismissed: Boolean = false,
    val syncStatus: SyncStatus = SyncStatus.SYNCED
)

enum class QueuedOperationType {
    CREATE_EXPENSE,
    EDIT_EXPENSE,
    DELETE_EXPENSE,
    REPORT_SETTLEMENT,
    CONFIRM_SETTLEMENT,
    MARK_RENT_PAID,
    DISMISS_RENT_POPUP,
    UPDATE_PAYMENT_DETAILS
}

data class QueuedOperation(
    val operationId: String,
    val originatingUserId: String,
    val householdId: String,
    val operationType: QueuedOperationType,
    val targetRecordId: String,
    val payloadJson: String,
    val createdAtMillis: Long,
    val lastError: String? = null
)

sealed interface ActivityEntry {
    val id: String
    val createdAtMillis: Long
    val syncStatus: SyncStatus

    data class Purchase(val expense: ExpenseRecord) : ActivityEntry {
        override val id: String = "purchase_${expense.id}"
        override val createdAtMillis: Long = expense.createdAtMillis
        override val syncStatus: SyncStatus = expense.syncStatus
    }

    data class Repayment(val repayment: RepaymentRecord) : ActivityEntry {
        override val id: String = "repayment_${repayment.id}"
        override val createdAtMillis: Long = repayment.createdAtMillis
        override val syncStatus: SyncStatus = repayment.syncStatus
    }
}

data class MemberBalance(
    val member: Member,
    val amountPaise: Long
)

data class BalanceSummary(
    val youOwe: List<MemberBalance>,
    val owedToYou: List<MemberBalance>,
    val pendingSettlements: List<RepaymentRecord> = emptyList()
) {
    val isEmpty: Boolean
        get() = youOwe.isEmpty() && owedToYou.isEmpty() && pendingSettlements.isEmpty()
}

data class ContributingExpenseItem(
    val expense: ExpenseRecord,
    val netImpactOnMePaise: Long // positive = they owe me, negative = I owe them
)

data class CounterpartyBalanceDetail(
    val counterparty: Member,
    val netBalancePaise: Long, // negative = signed-in user owes counterparty, positive = counterparty owes signed-in user
    val contributingPurchases: List<ContributingExpenseItem>,
    val pendingSettlements: List<RepaymentRecord>,
    val confirmedRepayments: List<RepaymentRecord>
)

data class PeriodOverview(
    val roomSpendingPaise: Long,
    val mySharePaise: Long,
    val recentExpenses: List<ExpenseRecord>,
    val periodLabel: String
)

data class HouseholdLedgerSnapshot(
    val household: HouseholdConfig,
    val members: List<Member>,
    val signedInMember: Member,
    val expenses: List<ExpenseRecord>,
    val repayments: List<RepaymentRecord>,
    val currentMonthRentStatus: MonthlyRentStatus,
    val allRentStatuses: List<MonthlyRentStatus> = emptyList(),
    val pendingOperationsCount: Int = 0
)

data class AppUpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val releaseNotes: String,
    val apkUrl: String,
    val sha256: String
)

sealed interface LoadState<out T> {
    data object Loading : LoadState<Nothing>
    data class Ready<T>(val data: T) : LoadState<T>
    data class Error(val message: String) : LoadState<Nothing>
}
