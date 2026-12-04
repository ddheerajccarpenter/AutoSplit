package com.autosplit.app.data.repository

import com.autosplit.app.data.local.db.ExpenseEditHistoryEntity
import com.autosplit.app.data.local.db.ExpenseEntity
import com.autosplit.app.data.local.db.ExpenseShareEntity
import com.autosplit.app.data.local.db.ExpenseWithShares
import com.autosplit.app.data.local.db.HouseholdEntity
import com.autosplit.app.data.local.db.MemberEntity
import com.autosplit.app.data.local.db.MonthlyRentStatusEntity
import com.autosplit.app.data.local.db.RepaymentEntity
import com.autosplit.app.domain.model.ExpenseConflictInfo
import com.autosplit.app.domain.model.ExpenseEditRecord
import com.autosplit.app.domain.model.ExpenseRecord
import com.autosplit.app.domain.model.HouseholdConfig
import com.autosplit.app.domain.model.Member
import com.autosplit.app.domain.model.MonthlyRentStatus
import com.autosplit.app.domain.model.PaymentProvider
import com.autosplit.app.domain.model.RentPaymentStatus
import com.autosplit.app.domain.model.RepaymentConfirmationStatus
import com.autosplit.app.domain.model.RepaymentRecord
import com.autosplit.app.domain.model.SyncStatus
import org.json.JSONObject

internal fun cacheKey(ownerUserId: String, recordId: String): String = "$ownerUserId:$recordId"

internal fun HouseholdEntity.toDomain(): HouseholdConfig = HouseholdConfig(
    id = id,
    name = name,
    currency = currency,
    timezone = timezone,
    memberCapacity = memberCapacity,
    monthlyRentPerPersonPaise = monthlyRentPerPersonPaise,
    monthlyRentTotalPaise = monthlyRentTotalPaise
)

internal fun HouseholdConfig.toEntity(ownerUserId: String): HouseholdEntity = HouseholdEntity(
    cacheKey = cacheKey(ownerUserId, id),
    ownerUserId = ownerUserId,
    id = id,
    name = name,
    currency = currency,
    timezone = timezone,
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
    isSignedInUser = isSignedInUser,
    upiId = upiId,
    qrStoragePath = qrStoragePath
)

internal fun Member.toEntity(ownerUserId: String): MemberEntity = MemberEntity(
    cacheKey = cacheKey(ownerUserId, id),
    ownerUserId = ownerUserId,
    id = id,
    householdId = householdId,
    displayName = displayName,
    contact = contact,
    sortOrder = sortOrder,
    isSignedInUser = isSignedInUser,
    upiId = upiId,
    qrStoragePath = qrStoragePath
)

internal fun ExpenseWithShares.toDomain(): ExpenseRecord = ExpenseRecord(
    id = expense.id,
    clientOperationId = expense.clientOperationId,
    householdId = expense.householdId,
    description = expense.description,
    amountPaise = expense.amountPaise,
    payerId = expense.payerId,
    recordedById = expense.recordedById,
    purchaseDateIso = expense.purchaseDateIso,
    participantShares = shares.associate { it.memberId to it.sharePaise },
    version = expense.version,
    createdAtMillis = expense.createdAtMillis,
    syncStatus = runCatching { SyncStatus.valueOf(expense.syncStatus) }
        .getOrDefault(SyncStatus.WAITING_TO_SYNC),
    editHistory = history.map { it.toDomain() }.sortedByDescending { it.previousVersion },
    conflictInfo = expense.conflictJson?.let(::decodeConflictJson),
    syncError = expense.syncError,
    syncSeq = expense.syncSeq
)

internal fun ExpenseEditHistoryEntity.toDomain(): ExpenseEditRecord = ExpenseEditRecord(
    id = id,
    editedByUserId = editedByUserId,
    previousVersion = previousVersion,
    previousDescription = previousDescription,
    previousAmountPaise = previousAmountPaise,
    previousPayerId = previousPayerId,
    previousPurchaseDateIso = previousPurchaseDateIso,
    previousShares = decodeSharesJson(previousSharesJson),
    editedAtMillis = editedAtMillis
)

internal fun RepaymentEntity.toDomain(): RepaymentRecord = RepaymentRecord(
    id = id,
    clientOperationId = clientOperationId,
    householdId = householdId,
    fromMemberId = fromMemberId,
    toMemberId = toMemberId,
    amountPaise = amountPaise,
    createdAtMillis = createdAtMillis,
    paymentProvider = runCatching { PaymentProvider.valueOf(paymentProvider) }
        .getOrDefault(PaymentProvider.UPI_MANUAL),
    externalReference = externalReference,
    confirmationStatus = runCatching { RepaymentConfirmationStatus.valueOf(confirmationStatus) }
        .getOrDefault(RepaymentConfirmationStatus.AWAITING_CONFIRMATION),
    confirmedAtMillis = confirmedAtMillis,
    confirmedByUserId = confirmedByUserId,
    syncStatus = runCatching { SyncStatus.valueOf(syncStatus) }
        .getOrDefault(SyncStatus.WAITING_TO_SYNC),
    syncError = syncError
)

internal fun MonthlyRentStatusEntity.toDomain(): MonthlyRentStatus = MonthlyRentStatus(
    householdId = householdId,
    memberId = memberId,
    yearMonth = yearMonth,
    status = runCatching { RentPaymentStatus.valueOf(status) }.getOrDefault(RentPaymentStatus.UNPAID),
    amountPaise = amountPaise,
    paidAtMillis = paidAtMillis,
    popupDismissed = popupDismissed,
    syncStatus = runCatching { SyncStatus.valueOf(syncStatus) }.getOrDefault(SyncStatus.WAITING_TO_SYNC)
)

internal fun ExpenseRecord.toEntities(
    ownerUserId: String
): Triple<ExpenseEntity, List<ExpenseShareEntity>, List<ExpenseEditHistoryEntity>> {
    val expCacheKey = cacheKey(ownerUserId, id)
    val entity = ExpenseEntity(
        cacheKey = expCacheKey,
        ownerUserId = ownerUserId,
        id = id,
        clientOperationId = clientOperationId,
        householdId = householdId,
        description = description,
        amountPaise = amountPaise,
        payerId = payerId,
        recordedById = recordedById,
        purchaseDateIso = purchaseDateIso,
        version = version,
        createdAtMillis = createdAtMillis,
        syncStatus = syncStatus.name,
        syncError = syncError,
        conflictJson = conflictInfo?.let(::encodeConflictJson),
        syncSeq = syncSeq,
        isDeleted = !deletedAtIso.isNullOrBlank()
    )
    val shareEntities = participantShares.map { (memberId, sharePaise) ->
        ExpenseShareEntity(
            expenseCacheKey = expCacheKey,
            memberId = memberId,
            sharePaise = sharePaise
        )
    }
    val historyEntities = editHistory.map { h ->
        ExpenseEditHistoryEntity(
            id = h.id,
            expenseCacheKey = expCacheKey,
            ownerUserId = ownerUserId,
            editedByUserId = h.editedByUserId,
            previousVersion = h.previousVersion,
            previousDescription = h.previousDescription,
            previousAmountPaise = h.previousAmountPaise,
            previousPayerId = h.previousPayerId,
            previousPurchaseDateIso = h.previousPurchaseDateIso,
            previousSharesJson = encodeSharesJson(h.previousShares),
            editedAtMillis = h.editedAtMillis
        )
    }
    return Triple(entity, shareEntities, historyEntities)
}

internal fun RepaymentRecord.toEntity(ownerUserId: String): RepaymentEntity = RepaymentEntity(
    cacheKey = cacheKey(ownerUserId, id),
    ownerUserId = ownerUserId,
    id = id,
    clientOperationId = clientOperationId,
    householdId = householdId,
    fromMemberId = fromMemberId,
    toMemberId = toMemberId,
    amountPaise = amountPaise,
    createdAtMillis = createdAtMillis,
    paymentProvider = paymentProvider.name,
    externalReference = externalReference,
    confirmationStatus = confirmationStatus.name,
    confirmedAtMillis = confirmedAtMillis,
    confirmedByUserId = confirmedByUserId,
    syncStatus = syncStatus.name,
    syncError = syncError
)

internal fun MonthlyRentStatus.toEntity(ownerUserId: String): MonthlyRentStatusEntity = MonthlyRentStatusEntity(
    cacheKey = "$ownerUserId:$householdId:$memberId:$yearMonth",
    ownerUserId = ownerUserId,
    householdId = householdId,
    memberId = memberId,
    yearMonth = yearMonth,
    status = status.name,
    amountPaise = amountPaise,
    paidAtMillis = paidAtMillis,
    popupDismissed = popupDismissed,
    syncStatus = syncStatus.name
)

internal fun encodeSharesJson(shares: Map<String, Long>): String {
    val obj = JSONObject()
    shares.forEach { (k, v) -> obj.put(k, v) }
    return obj.toString()
}

internal fun decodeSharesJson(raw: String): Map<String, Long> {
    return runCatching {
        val obj = JSONObject(raw)
        buildMap {
            obj.keys().forEach { key -> put(key, obj.getLong(key)) }
        }
    }.getOrDefault(emptyMap())
}

internal fun encodeConflictJson(info: ExpenseConflictInfo): String {
    return JSONObject()
        .put("localDescription", info.localDescription)
        .put("localAmountPaise", info.localAmountPaise)
        .put("localPayerId", info.localPayerId)
        .put("localPurchaseDateIso", info.localPurchaseDateIso)
        .put("localShares", JSONObject(info.localShares.mapValues { it.value }))
        .put("serverVersion", info.serverVersion)
        .put("message", info.message)
        .toString()
}

internal fun decodeConflictJson(raw: String): ExpenseConflictInfo? {
    return runCatching {
        val obj = JSONObject(raw)
        val sharesObj = obj.getJSONObject("localShares")
        val shares = buildMap {
            sharesObj.keys().forEach { k -> put(k, sharesObj.getLong(k)) }
        }
        ExpenseConflictInfo(
            localDescription = obj.getString("localDescription"),
            localAmountPaise = obj.getLong("localAmountPaise"),
            localPayerId = obj.getString("localPayerId"),
            localPurchaseDateIso = obj.getString("localPurchaseDateIso"),
            localShares = shares,
            serverVersion = obj.getInt("serverVersion"),
            message = obj.getString("message")
        )
    }.getOrNull()
}
