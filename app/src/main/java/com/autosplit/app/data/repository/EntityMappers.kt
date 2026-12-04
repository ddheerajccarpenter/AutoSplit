package com.autosplit.app.data.repository

import com.autosplit.app.data.local.db.ExpenseEntity
import com.autosplit.app.data.local.db.ExpenseShareEntity
import com.autosplit.app.data.local.db.ExpenseWithShares
import com.autosplit.app.data.local.db.HouseholdEntity
import com.autosplit.app.data.local.db.MemberEntity
import com.autosplit.app.data.local.db.RepaymentEntity
import com.autosplit.app.domain.model.ExpenseRecord
import com.autosplit.app.domain.model.HouseholdConfig
import com.autosplit.app.domain.model.Member
import com.autosplit.app.domain.model.PaymentProvider
import com.autosplit.app.domain.model.RepaymentConfirmationStatus
import com.autosplit.app.domain.model.RepaymentRecord
import com.autosplit.app.domain.model.SyncStatus

internal fun HouseholdEntity.toDomain(): HouseholdConfig = HouseholdConfig(
    id = id,
    name = name,
    memberCapacity = memberCapacity,
    monthlyRentPerPersonPaise = monthlyRentPerPersonPaise,
    monthlyRentTotalPaise = monthlyRentTotalPaise
)

internal fun MemberEntity.toDomain(): Member = Member(
    id = id,
    householdId = householdId,
    displayName = displayName,
    contact = contact,
    sortOrder = sortOrder,
    isSignedInUser = isSignedInUser
)

internal fun ExpenseWithShares.toDomain(): ExpenseRecord = ExpenseRecord(
    id = expense.id,
    clientTransactionId = expense.clientTransactionId,
    householdId = expense.householdId,
    description = expense.description,
    amountPaise = expense.amountPaise,
    payerId = expense.payerId,
    participantShares = shares.associate { it.memberId to it.sharePaise },
    createdAtMillis = expense.createdAtMillis,
    syncStatus = runCatching { SyncStatus.valueOf(expense.syncStatus) }
        .getOrDefault(SyncStatus.WAITING_TO_SYNC)
)

internal fun RepaymentEntity.toDomain(): RepaymentRecord = RepaymentRecord(
    id = id,
    clientTransactionId = clientTransactionId,
    householdId = householdId,
    fromMemberId = fromMemberId,
    toMemberId = toMemberId,
    amountPaise = amountPaise,
    createdAtMillis = createdAtMillis,
    paymentProvider = runCatching { PaymentProvider.valueOf(paymentProvider) }
        .getOrDefault(PaymentProvider.DIRECT),
    paymentReference = paymentReference,
    confirmationStatus = runCatching { RepaymentConfirmationStatus.valueOf(confirmationStatus) }
        .getOrDefault(RepaymentConfirmationStatus.PENDING_VERIFICATION),
    syncStatus = runCatching { SyncStatus.valueOf(syncStatus) }
        .getOrDefault(SyncStatus.WAITING_TO_SYNC)
)

internal fun ExpenseRecord.toEntity(): Pair<ExpenseEntity, List<ExpenseShareEntity>> {
    val entity = ExpenseEntity(
        id = id,
        clientTransactionId = clientTransactionId,
        householdId = householdId,
        description = description,
        amountPaise = amountPaise,
        payerId = payerId,
        createdAtMillis = createdAtMillis,
        syncStatus = syncStatus.name
    )
    val shareEntities = participantShares.map { (memberId, sharePaise) ->
        ExpenseShareEntity(
            expenseId = id,
            memberId = memberId,
            sharePaise = sharePaise
        )
    }
    return entity to shareEntities
}

internal fun RepaymentRecord.toEntity(): RepaymentEntity = RepaymentEntity(
    id = id,
    clientTransactionId = clientTransactionId,
    householdId = householdId,
    fromMemberId = fromMemberId,
    toMemberId = toMemberId,
    amountPaise = amountPaise,
    createdAtMillis = createdAtMillis,
    paymentProvider = paymentProvider.name,
    paymentReference = paymentReference,
    confirmationStatus = confirmationStatus.name,
    syncStatus = syncStatus.name
)
