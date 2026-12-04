package com.autosplit.app.data.local.db

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

@Entity(tableName = "households")
data class HouseholdEntity(
    @PrimaryKey val id: String,
    val name: String,
    val memberCapacity: Int,
    val monthlyRentPerPersonPaise: Long,
    val monthlyRentTotalPaise: Long
)

@Entity(
    tableName = "members",
    foreignKeys = [
        ForeignKey(
            entity = HouseholdEntity::class,
            parentColumns = ["id"],
            childColumns = ["householdId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("householdId")]
)
data class MemberEntity(
    @PrimaryKey val id: String,
    val householdId: String,
    val displayName: String,
    val contact: String,
    val sortOrder: Int,
    val isSignedInUser: Boolean
)

@Entity(
    tableName = "expenses",
    foreignKeys = [
        ForeignKey(
            entity = HouseholdEntity::class,
            parentColumns = ["id"],
            childColumns = ["householdId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index("householdId"),
        Index(value = ["clientTransactionId"], unique = true)
    ]
)
data class ExpenseEntity(
    @PrimaryKey val id: String,
    val clientTransactionId: String,
    val householdId: String,
    val description: String,
    val amountPaise: Long,
    val payerId: String,
    val createdAtMillis: Long,
    val syncStatus: String
)

@Entity(
    tableName = "expense_shares",
    primaryKeys = ["expenseId", "memberId"],
    foreignKeys = [
        ForeignKey(
            entity = ExpenseEntity::class,
            parentColumns = ["id"],
            childColumns = ["expenseId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("expenseId"), Index("memberId")]
)
data class ExpenseShareEntity(
    val expenseId: String,
    val memberId: String,
    val sharePaise: Long
)

data class ExpenseWithShares(
    @Embedded val expense: ExpenseEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "expenseId"
    )
    val shares: List<ExpenseShareEntity>
)

@Entity(
    tableName = "repayments",
    foreignKeys = [
        ForeignKey(
            entity = HouseholdEntity::class,
            parentColumns = ["id"],
            childColumns = ["householdId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index("householdId"),
        Index(value = ["clientTransactionId"], unique = true)
    ]
)
data class RepaymentEntity(
    @PrimaryKey val id: String,
    val clientTransactionId: String,
    val householdId: String,
    val fromMemberId: String,
    val toMemberId: String,
    val amountPaise: Long,
    val createdAtMillis: Long,
    val paymentProvider: String,
    val paymentReference: String?,
    val confirmationStatus: String,
    val syncStatus: String
)
