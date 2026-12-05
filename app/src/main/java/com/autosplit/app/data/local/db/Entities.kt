package com.autosplit.app.data.local.db

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

@Entity(
    tableName = "households_v2",
    indices = [Index("ownerUserId"), Index(value = ["ownerUserId", "id"], unique = true)]
)
data class HouseholdEntity(
    @PrimaryKey val cacheKey: String,
    val ownerUserId: String,
    val id: String,
    val name: String,
    val currency: String,
    val timezone: String,
    val memberCapacity: Int,
    val monthlyRentPerPersonPaise: Long,
    val monthlyRentTotalPaise: Long
)

@Entity(
    tableName = "members_v2",
    indices = [Index("ownerUserId"), Index("householdId")]
)
data class MemberEntity(
    @PrimaryKey val cacheKey: String,
    val ownerUserId: String,
    val id: String,
    val householdId: String,
    val displayName: String,
    val contact: String,
    val sortOrder: Int,
    val isSignedInUser: Boolean,
    val upiId: String?,
    val qrStoragePath: String?
)

@Entity(
    tableName = "expenses_v2",
    indices = [
        Index("ownerUserId"),
        Index("householdId"),
        Index(value = ["ownerUserId", "clientOperationId"], unique = true)
    ]
)
data class ExpenseEntity(
    @PrimaryKey val cacheKey: String,
    val ownerUserId: String,
    val id: String,
    val clientOperationId: String,
    val householdId: String,
    val description: String,
    val amountPaise: Long,
    val payerId: String,
    val recordedById: String,
    val purchaseDateIso: String,
    val version: Int,
    val createdAtMillis: Long,
    val syncStatus: String,
    val syncError: String?,
    val conflictJson: String?,
    val syncSeq: Long = 0L,
    val isDeleted: Boolean = false,
    val splitMode: String = "EQUAL",
    val payerContributionsJson: String = "[]",
    val splitDetailsJson: String? = null,
    val category: String = "General",
    val merchant: String? = null,
    val notes: String? = null,
    val evidenceRefsJson: String = "[]",
    val groupId: String? = null,
    val collectionName: String? = null,
    val currencyCode: String = "INR",
    val originalAmountMinor: Long? = null,
    val fxRateMicros: Long? = null
)

@Entity(
    tableName = "expense_shares_v2",
    primaryKeys = ["expenseCacheKey", "memberId"],
    foreignKeys = [
        ForeignKey(
            entity = ExpenseEntity::class,
            parentColumns = ["cacheKey"],
            childColumns = ["expenseCacheKey"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("expenseCacheKey"), Index("memberId")]
)
data class ExpenseShareEntity(
    val expenseCacheKey: String,
    val memberId: String,
    val sharePaise: Long
)

@Entity(
    tableName = "expense_edit_history_v2",
    foreignKeys = [
        ForeignKey(
            entity = ExpenseEntity::class,
            parentColumns = ["cacheKey"],
            childColumns = ["expenseCacheKey"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("expenseCacheKey")]
)
data class ExpenseEditHistoryEntity(
    @PrimaryKey val id: String,
    val expenseCacheKey: String,
    val ownerUserId: String,
    val editedByUserId: String,
    val previousVersion: Int,
    val previousDescription: String,
    val previousAmountPaise: Long,
    val previousPayerId: String,
    val previousPurchaseDateIso: String,
    val previousSharesJson: String,
    val editedAtMillis: Long
)

data class ExpenseWithShares(
    @Embedded val expense: ExpenseEntity,
    @Relation(
        parentColumn = "cacheKey",
        entityColumn = "expenseCacheKey"
    )
    val shares: List<ExpenseShareEntity>,
    @Relation(
        parentColumn = "cacheKey",
        entityColumn = "expenseCacheKey"
    )
    val history: List<ExpenseEditHistoryEntity>
)

@Entity(
    tableName = "repayments_v2",
    indices = [
        Index("ownerUserId"),
        Index("householdId"),
        Index(value = ["ownerUserId", "clientOperationId"], unique = true)
    ]
)
data class RepaymentEntity(
    @PrimaryKey val cacheKey: String,
    val ownerUserId: String,
    val id: String,
    val clientOperationId: String,
    val householdId: String,
    val fromMemberId: String,
    val toMemberId: String,
    val amountPaise: Long,
    val createdAtMillis: Long,
    val paymentProvider: String,
    val externalReference: String?,
    val confirmationStatus: String,
    val confirmedAtMillis: Long?,
    val confirmedByUserId: String?,
    val syncStatus: String,
    val syncError: String?
)

@Entity(
    tableName = "monthly_rent_status_v2",
    indices = [Index("ownerUserId"), Index("householdId")]
)
data class MonthlyRentStatusEntity(
    @PrimaryKey val cacheKey: String,
    val ownerUserId: String,
    val householdId: String,
    val memberId: String,
    val yearMonth: String,
    val status: String,
    val amountPaise: Long,
    val paidAtMillis: Long?,
    val popupDismissed: Boolean,
    val syncStatus: String
)

@Entity(
    tableName = "queued_operations_v2",
    indices = [Index("originatingUserId"), Index("createdAtMillis")]
)
data class QueuedOperationEntity(
    @PrimaryKey val operationId: String,
    val originatingUserId: String,
    val householdId: String,
    val operationType: String,
    val targetRecordId: String,
    val payloadJson: String,
    val createdAtMillis: Long,
    val lastError: String?,
    val isBlocked: Boolean = false
)

@Entity(
    tableName = "sync_cursors_v3",
    indices = [Index("ownerUserId")]
)
data class SyncCursorEntity(
    @PrimaryKey val cacheKey: String,
    val ownerUserId: String,
    val householdId: String,
    val lastExpenseSeq: Long
)

@Entity(
    tableName = "split_rules_v5",
    indices = [Index("ownerUserId"), Index("householdId")]
)
data class SplitRuleEntity(
    @PrimaryKey val cacheKey: String,
    val ownerUserId: String,
    val id: String,
    val householdId: String,
    val name: String,
    val splitMode: String,
    val configJson: String,
    val createdAtMillis: Long
)

@Entity(
    tableName = "imported_drafts_v6",
    indices = [Index("ownerUserId"), Index("status"), Index("createdAtMillis")]
)
data class ImportedDraftEntity(
    @PrimaryKey val cacheKey: String,
    val ownerUserId: String,
    val id: String,
    val sourceType: String,
    val sourceApp: String?,
    val merchant: String?,
    val description: String,
    val amountPaise: Long?,
    val direction: String,
    val transactionDateIso: String,
    val category: String,
    val externalReference: String?,
    val evidenceUri: String?,
    val rawText: String,
    val splitDetailsJson: String?,
    val uncertainFieldsCsv: String,
    val reconciliationDiffPaise: Long,
    val status: String,
    val linkedExpenseId: String?,
    val appliedRuleId: String?,
    val previousCategoryBeforeRule: String?,
    val createdAtMillis: Long
)

@Entity(
    tableName = "automation_rules_v6",
    indices = [Index("ownerUserId")]
)
data class AutomationRuleEntity(
    @PrimaryKey val cacheKey: String,
    val ownerUserId: String,
    val id: String,
    val name: String,
    val merchantContains: String,
    val sourceContains: String?,
    val minAmountPaise: Long?,
    val maxAmountPaise: Long?,
    val targetCategory: String,
    val suggestHouseholdShare: Boolean,
    val enabled: Boolean,
    val createdAtMillis: Long
)

@Entity(
    tableName = "groups_v7",
    indices = [Index("ownerUserId"), Index("householdId")]
)
data class GroupEntity(
    @PrimaryKey val cacheKey: String,
    val ownerUserId: String,
    val id: String,
    val householdId: String,
    val name: String,
    val type: String,
    val inviteCode: String?,
    val createdByUserId: String,
    val memberIdsCsv: String,
    val memberRolesJson: String,
    val collectionsJson: String,
    val createdAtMillis: Long
)

@Entity(
    tableName = "group_messages_v7",
    indices = [Index("ownerUserId"), Index("groupId"), Index("createdAtMillis")]
)
data class GroupMessageEntity(
    @PrimaryKey val cacheKey: String,
    val ownerUserId: String,
    val id: String,
    val groupId: String,
    val senderUserId: String,
    val senderName: String,
    val body: String,
    val collectionTag: String?,
    val createdAtMillis: Long
)

@Entity(
    tableName = "recurring_bills_v7",
    indices = [Index("ownerUserId"), Index("householdId")]
)
data class RecurringBillEntity(
    @PrimaryKey val cacheKey: String,
    val ownerUserId: String,
    val id: String,
    val householdId: String,
    val title: String,
    val category: String,
    val amountPaise: Long,
    val cadence: String,
    val customIntervalDays: Int,
    val nextDueDateIso: String,
    val actionMode: String,
    val paidByMemberId: String,
    val participantIdsCsv: String,
    val reminderDaysCsv: String,
    val remindersEnabled: Boolean,
    val createdAtMillis: Long
)

@Entity(
    tableName = "bill_occurrences_v7",
    indices = [Index("ownerUserId"), Index("billId"), Index(value = ["ownerUserId", "billId", "occurrenceKey"], unique = true)]
)
data class BillOccurrenceEntity(
    @PrimaryKey val cacheKey: String,
    val ownerUserId: String,
    val id: String,
    val billId: String,
    val householdId: String,
    val occurrenceKey: String,
    val dueDateIso: String,
    val amountPaise: Long,
    val statusByMemberJson: String,
    val linkedExpenseId: String?,
    val createdAtMillis: Long
)

@Entity(
    tableName = "meal_polls_v7",
    indices = [Index("ownerUserId"), Index("householdId"), Index("pollDateIso")]
)
data class MealPollEntity(
    @PrimaryKey val cacheKey: String,
    val ownerUserId: String,
    val id: String,
    val householdId: String,
    val pollDateIso: String,
    val slot: String,
    val memberId: String,
    val attending: Boolean,
    val note: String?,
    val updatedAtMillis: Long
)

@Entity(
    tableName = "trip_pool_txns_v7",
    indices = [Index("ownerUserId"), Index("groupId"), Index("householdId")]
)
data class TripPoolTxnEntity(
    @PrimaryKey val cacheKey: String,
    val ownerUserId: String,
    val id: String,
    val groupId: String,
    val householdId: String,
    val type: String,
    val memberId: String,
    val description: String,
    val amountPaise: Long,
    val txnDateIso: String,
    val currencyCode: String,
    val originalAmountMinor: Long?,
    val fxRateMicros: Long?,
    val createdAtMillis: Long
)

@Entity(
    tableName = "personal_txns_v7",
    indices = [Index("ownerUserId"), Index("txnDateIso")]
)
data class PersonalTxnEntity(
    @PrimaryKey val cacheKey: String,
    val ownerUserId: String,
    val id: String,
    val accountName: String,
    val accountType: String,
    val direction: String,
    val category: String,
    val description: String,
    val amountPaise: Long,
    val txnDateIso: String,
    val notes: String?,
    val createdAtMillis: Long
)

@Entity(
    tableName = "budgets_v7",
    indices = [Index("ownerUserId"), Index("monthKey")]
)
data class BudgetEntity(
    @PrimaryKey val cacheKey: String,
    val ownerUserId: String,
    val id: String,
    val monthKey: String,
    val category: String,
    val limitPaise: Long,
    val createdAtMillis: Long
)

@Entity(
    tableName = "custom_categories_v7",
    indices = [Index("ownerUserId")]
)
data class CustomCategoryEntity(
    @PrimaryKey val cacheKey: String,
    val ownerUserId: String,
    val id: String,
    val name: String,
    val colorHex: String,
    val createdAtMillis: Long
)
