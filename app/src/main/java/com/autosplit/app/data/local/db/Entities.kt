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
    val isDeleted: Boolean = false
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
