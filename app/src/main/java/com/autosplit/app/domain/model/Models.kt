package com.autosplit.app.domain.model

object HouseholdDefaults {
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
    DIRECT,
    CASHFREE
}

enum class RepaymentConfirmationStatus {
    CONFIRMED,
    PENDING_VERIFICATION,
    FAILED
}

data class HouseholdConfig(
    val id: String,
    val name: String,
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
    val isSignedInUser: Boolean
)

data class ExpenseRecord(
    val id: String,
    val clientTransactionId: String,
    val householdId: String,
    val description: String,
    val amountPaise: Long,
    val payerId: String,
    val participantShares: Map<String, Long>,
    val createdAtMillis: Long,
    val syncStatus: SyncStatus
)

data class RepaymentRecord(
    val id: String,
    val clientTransactionId: String,
    val householdId: String,
    val fromMemberId: String,
    val toMemberId: String,
    val amountPaise: Long,
    val createdAtMillis: Long,
    val paymentProvider: PaymentProvider,
    val paymentReference: String?,
    val confirmationStatus: RepaymentConfirmationStatus,
    val syncStatus: SyncStatus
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
    val owedToYou: List<MemberBalance>
) {
    val isEmpty: Boolean get() = youOwe.isEmpty() && owedToYou.isEmpty()
}

data class PeriodOverview(
    val roomSpendingPaise: Long,
    val mySharePaise: Long,
    val recentExpenses: List<ExpenseRecord>
)

data class HouseholdLedgerSnapshot(
    val household: HouseholdConfig,
    val members: List<Member>,
    val signedInMember: Member,
    val expenses: List<ExpenseRecord>,
    val repayments: List<RepaymentRecord>
)

sealed interface LoadState<out T> {
    data object Loading : LoadState<Nothing>
    data class Ready<T>(val data: T) : LoadState<T>
    data class Error(val message: String) : LoadState<Nothing>
}
