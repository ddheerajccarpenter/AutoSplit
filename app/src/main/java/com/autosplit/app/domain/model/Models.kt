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

enum class SplitMode(val label: String) {
    EQUAL("Equal"),
    EXACT("Exact"),
    PERCENTAGE("%"),
    SHARES("Shares"),
    ITEMISED("Items")
}

enum class PaymentProvider {
    UPI_MANUAL,
    CASHFREE,
    CASH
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

enum class CaptureSourceType(val label: String) {
    UPI_SHARE("UPI Share"),
    RECEIPT_OCR("Receipt Photo"),
    STATEMENT_ROW("Statement"),
    ORDER_INVOICE("Order Invoice"),
    SMS_PASTE("Bank Alert")
}

enum class TransactionDirection(val label: String) {
    DEBIT("Debit"),
    CREDIT("Credit"),
    TRANSFER("Transfer")
}

enum class ImportedDraftStatus {
    PRIVATE_INBOX,
    LINKED_TO_EXPENSE,
    SHARED_AS_EXPENSE,
    SHARED_AS_REPAYMENT,
    DISMISSED
}

data class EvidenceAttachment(
    val id: String,
    val sourceType: CaptureSourceType,
    val reference: String?,
    val uri: String?,
    val summary: String,
    val attachedAtMillis: Long
)

data class ImportedDraftRecord(
    val id: String,
    val sourceType: CaptureSourceType,
    val sourceApp: String?,
    val merchant: String?,
    val description: String,
    val amountPaise: Long?,
    val direction: TransactionDirection,
    val transactionDateIso: String,
    val category: String = "General",
    val externalReference: String? = null,
    val evidenceUri: String? = null,
    val rawText: String = "",
    val splitDetails: ExpenseSplitDetails? = null,
    val uncertainFields: Set<String> = emptySet(),
    val reconciliationDiffPaise: Long = 0L,
    val status: ImportedDraftStatus = ImportedDraftStatus.PRIVATE_INBOX,
    val linkedExpenseId: String? = null,
    val appliedRuleId: String? = null,
    val previousCategoryBeforeRule: String? = null,
    val createdAtMillis: Long = System.currentTimeMillis()
)

data class AutomationRuleRecord(
    val id: String,
    val name: String,
    val merchantContains: String,
    val sourceContains: String? = null,
    val minAmountPaise: Long? = null,
    val maxAmountPaise: Long? = null,
    val targetCategory: String,
    val suggestHouseholdShare: Boolean = true,
    val enabled: Boolean = true,
    val createdAtMillis: Long = System.currentTimeMillis()
)

enum class GroupType(val label: String) {
    HOUSEHOLD("Household"),
    PERSONAL("Personal"),
    COUPLE("Couple"),
    TRIP("Trip"),
    GENERAL("General")
}

enum class GroupRole {
    EQUAL,
    OWNER,
    ADMIN,
    MEMBER
}

data class GroupRecord(
    val id: String,
    val householdId: String,
    val name: String,
    val type: GroupType,
    val inviteCode: String? = null,
    val createdByUserId: String,
    val memberIds: List<String> = emptyList(),
    val memberRoles: Map<String, GroupRole> = emptyMap(),
    val collections: List<String> = emptyList(),
    val createdAtMillis: Long = System.currentTimeMillis()
)

data class GroupMessageRecord(
    val id: String,
    val groupId: String,
    val senderUserId: String,
    val senderName: String,
    val body: String,
    val collectionTag: String? = null,
    val createdAtMillis: Long = System.currentTimeMillis()
)

enum class RecurringCadence(val label: String) {
    MONTHLY("Monthly"),
    WEEKLY("Weekly"),
    CUSTOM_DAYS("Custom days")
}

enum class RecurringActionMode(val label: String) {
    REMINDER_ONLY("Reminder only"),
    AUTO_CREATE_EXPENSE("Auto-create expense")
}

data class RecurringBillRecord(
    val id: String,
    val householdId: String,
    val title: String,
    val category: String = "Utilities",
    val amountPaise: Long,
    val cadence: RecurringCadence = RecurringCadence.MONTHLY,
    val customIntervalDays: Int = 30,
    val nextDueDateIso: String,
    val actionMode: RecurringActionMode = RecurringActionMode.REMINDER_ONLY,
    val paidByMemberId: String,
    val participantIds: List<String>,
    val reminderDaysCsv: String = "1,3,5",
    val remindersEnabled: Boolean = true,
    val createdAtMillis: Long = System.currentTimeMillis()
)

data class BillOccurrenceRecord(
    val id: String,
    val billId: String,
    val householdId: String,
    val occurrenceKey: String,
    val dueDateIso: String,
    val amountPaise: Long,
    val statusByMember: Map<String, Boolean> = emptyMap(),
    val linkedExpenseId: String? = null,
    val createdAtMillis: Long = System.currentTimeMillis()
)

enum class MealSlot(val label: String) {
    BREAKFAST("Breakfast"),
    LUNCH("Lunch"),
    DINNER("Dinner")
}

data class MealPollVoteRecord(
    val id: String,
    val householdId: String,
    val pollDateIso: String,
    val slot: MealSlot,
    val memberId: String,
    val attending: Boolean,
    val note: String? = null,
    val updatedAtMillis: Long = System.currentTimeMillis()
)

enum class TripPoolTxnType(val label: String) {
    CONTRIBUTION("Contribution into pool"),
    POOL_SPEND("Paid from pool")
}

data class TripPoolTxnRecord(
    val id: String,
    val groupId: String,
    val householdId: String,
    val type: TripPoolTxnType,
    val memberId: String,
    val description: String,
    val amountPaise: Long,
    val txnDateIso: String,
    val currencyCode: String = "INR",
    val originalAmountMinor: Long? = null,
    val fxRateMicros: Long? = null,
    val createdAtMillis: Long = System.currentTimeMillis()
)

enum class PersonalAccountType(val label: String) {
    BANK("Bank"),
    SALARY("Salary"),
    UPI("UPI"),
    CASH("Cash"),
    CARD("Card")
}

data class PersonalTxnRecord(
    val id: String,
    val accountName: String,
    val accountType: PersonalAccountType,
    val direction: TransactionDirection,
    val category: String,
    val description: String,
    val amountPaise: Long,
    val txnDateIso: String,
    val notes: String? = null,
    val createdAtMillis: Long = System.currentTimeMillis()
)

data class BudgetRecord(
    val id: String,
    val monthKey: String,
    val category: String,
    val limitPaise: Long,
    val createdAtMillis: Long = System.currentTimeMillis()
)

data class CustomCategoryRecord(
    val id: String,
    val name: String,
    val colorHex: String = "#1D4ED8",
    val createdAtMillis: Long = System.currentTimeMillis()
)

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

data class ExpenseLineItemRecord(
    val id: String,
    val name: String,
    val quantity: Int = 1,
    val lineTotalPaise: Long,
    val memberWeights: Map<String, Long>
)

data class ExpenseSplitDetails(
    val items: List<ExpenseLineItemRecord> = emptyList(),
    val taxPaise: Long = 0L,
    val deliveryPaise: Long = 0L,
    val tipPaise: Long = 0L,
    val discountPaise: Long = 0L,
    val weightsOrBps: Map<String, Long> = emptyMap(),
    val ruleName: String? = null
)

data class SplitRulePreset(
    val id: String,
    val householdId: String,
    val name: String,
    val splitMode: SplitMode,
    val weightsOrBps: Map<String, Long>,
    val excludedMemberIds: Set<String> = emptySet(),
    val createdAtMillis: Long = System.currentTimeMillis()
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
    val payerContributions: Map<String, Long> = emptyMap(),
    val splitMode: SplitMode = SplitMode.EQUAL,
    val splitDetails: ExpenseSplitDetails? = null,
    val category: String = "General",
    val merchant: String? = null,
    val notes: String? = null,
    val evidenceRefs: List<EvidenceAttachment> = emptyList(),
    val groupId: String? = null,
    val collectionName: String? = null,
    val currencyCode: String = HouseholdDefaults.CURRENCY,
    val originalAmountMinor: Long? = null,
    val fxRateMicros: Long? = null,
    val version: Int = 1,
    val createdAtMillis: Long,
    val syncStatus: SyncStatus,
    val editHistory: List<ExpenseEditRecord> = emptyList(),
    val conflictInfo: ExpenseConflictInfo? = null,
    val syncError: String? = null,
    val syncSeq: Long = 0L,
    val deletedAtIso: String? = null
) {
    fun effectivePayerContributions(): Map<String, Long> {
        val positive = payerContributions.filterValues { it > 0L }
        return if (positive.isNotEmpty()) positive else mapOf(payerId to amountPaise)
    }
}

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

data class SimplifiedTransfer(
    val fromMember: Member,
    val toMember: Member,
    val amountPaise: Long
)

data class BalanceSummary(
    val youOwe: List<MemberBalance>,
    val owedToYou: List<MemberBalance>,
    val pendingSettlements: List<RepaymentRecord> = emptyList(),
    val simplifiedTransfers: List<SimplifiedTransfer> = emptyList()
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
    val splitRules: List<SplitRulePreset> = emptyList(),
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
