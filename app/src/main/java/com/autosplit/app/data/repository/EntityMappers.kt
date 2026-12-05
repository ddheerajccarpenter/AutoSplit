package com.autosplit.app.data.repository

import com.autosplit.app.data.local.db.AutomationRuleEntity
import com.autosplit.app.data.local.db.BillOccurrenceEntity
import com.autosplit.app.data.local.db.BudgetEntity
import com.autosplit.app.data.local.db.CustomCategoryEntity
import com.autosplit.app.data.local.db.ExpenseEditHistoryEntity
import com.autosplit.app.data.local.db.ExpenseEntity
import com.autosplit.app.data.local.db.ExpenseShareEntity
import com.autosplit.app.data.local.db.ExpenseWithShares
import com.autosplit.app.data.local.db.GroupEntity
import com.autosplit.app.data.local.db.GroupMessageEntity
import com.autosplit.app.data.local.db.HouseholdEntity
import com.autosplit.app.data.local.db.ImportedDraftEntity
import com.autosplit.app.data.local.db.MealPollEntity
import com.autosplit.app.data.local.db.MemberEntity
import com.autosplit.app.data.local.db.MonthlyRentStatusEntity
import com.autosplit.app.data.local.db.PersonalTxnEntity
import com.autosplit.app.data.local.db.RecurringBillEntity
import com.autosplit.app.data.local.db.RepaymentEntity
import com.autosplit.app.data.local.db.SplitRuleEntity
import com.autosplit.app.data.local.db.TripPoolTxnEntity
import com.autosplit.app.domain.model.AutomationRuleRecord
import com.autosplit.app.domain.model.BillOccurrenceRecord
import com.autosplit.app.domain.model.BudgetRecord
import com.autosplit.app.domain.model.CaptureSourceType
import com.autosplit.app.domain.model.CustomCategoryRecord
import com.autosplit.app.domain.model.EvidenceAttachment
import com.autosplit.app.domain.model.ExpenseConflictInfo
import com.autosplit.app.domain.model.ExpenseEditRecord
import com.autosplit.app.domain.model.ExpenseLineItemRecord
import com.autosplit.app.domain.model.ExpenseRecord
import com.autosplit.app.domain.model.ExpenseSplitDetails
import com.autosplit.app.domain.model.GroupMessageRecord
import com.autosplit.app.domain.model.GroupRecord
import com.autosplit.app.domain.model.GroupRole
import com.autosplit.app.domain.model.GroupType
import com.autosplit.app.domain.model.HouseholdConfig
import com.autosplit.app.domain.model.ImportedDraftRecord
import com.autosplit.app.domain.model.ImportedDraftStatus
import com.autosplit.app.domain.model.MealPollVoteRecord
import com.autosplit.app.domain.model.MealSlot
import com.autosplit.app.domain.model.Member
import com.autosplit.app.domain.model.MonthlyRentStatus
import com.autosplit.app.domain.model.PaymentProvider
import com.autosplit.app.domain.model.PersonalAccountType
import com.autosplit.app.domain.model.PersonalTxnRecord
import com.autosplit.app.domain.model.RecurringActionMode
import com.autosplit.app.domain.model.RecurringBillRecord
import com.autosplit.app.domain.model.RecurringCadence
import com.autosplit.app.domain.model.RentPaymentStatus
import com.autosplit.app.domain.model.RepaymentConfirmationStatus
import com.autosplit.app.domain.model.RepaymentRecord
import com.autosplit.app.domain.model.SplitMode
import com.autosplit.app.domain.model.SplitRulePreset
import com.autosplit.app.domain.model.SyncStatus
import com.autosplit.app.domain.model.TransactionDirection
import com.autosplit.app.domain.model.TripPoolTxnRecord
import com.autosplit.app.domain.model.TripPoolTxnType
import org.json.JSONArray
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
    payerContributions = decodePayerContributionsJson(expense.payerContributionsJson),
    splitMode = runCatching { SplitMode.valueOf(expense.splitMode) }.getOrDefault(SplitMode.EQUAL),
    splitDetails = expense.splitDetailsJson?.let(::decodeSplitDetailsJson),
    category = expense.category.ifBlank { "General" },
    merchant = expense.merchant,
    notes = expense.notes,
    evidenceRefs = decodeEvidenceRefsJson(expense.evidenceRefsJson),
    groupId = expense.groupId,
    collectionName = expense.collectionName,
    currencyCode = expense.currencyCode,
    originalAmountMinor = expense.originalAmountMinor,
    fxRateMicros = expense.fxRateMicros,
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

internal fun SplitRuleEntity.toDomain(): SplitRulePreset {
    val obj = runCatching { JSONObject(configJson) }.getOrNull()
    val weightsObj = obj?.optJSONObject("weightsOrBps")
    val weights = buildMap {
        weightsObj?.keys()?.forEach { key -> put(key, weightsObj.getLong(key)) }
    }
    val excludedArr = obj?.optJSONArray("excludedMemberIds") ?: JSONArray()
    val excluded = buildSet {
        for (i in 0 until excludedArr.length()) {
            add(excludedArr.getString(i))
        }
    }
    return SplitRulePreset(
        id = id,
        householdId = householdId,
        name = name,
        splitMode = runCatching { SplitMode.valueOf(splitMode) }.getOrDefault(SplitMode.SHARES),
        weightsOrBps = weights,
        excludedMemberIds = excluded,
        createdAtMillis = createdAtMillis
    )
}

internal fun SplitRulePreset.toEntity(ownerUserId: String): SplitRuleEntity {
    val cfg = JSONObject()
        .put("weightsOrBps", JSONObject(weightsOrBps.mapValues { it.value }))
        .put("excludedMemberIds", JSONArray(excludedMemberIds.toList()))
        .toString()
    return SplitRuleEntity(
        cacheKey = cacheKey(ownerUserId, id),
        ownerUserId = ownerUserId,
        id = id,
        householdId = householdId,
        name = name,
        splitMode = splitMode.name,
        configJson = cfg,
        createdAtMillis = createdAtMillis
    )
}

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
        isDeleted = !deletedAtIso.isNullOrBlank(),
        splitMode = splitMode.name,
        payerContributionsJson = encodePayerContributionsJson(payerContributions),
        splitDetailsJson = splitDetails?.let(::encodeSplitDetailsJson),
        category = category,
        merchant = merchant,
        notes = notes,
        evidenceRefsJson = encodeEvidenceRefsJson(evidenceRefs),
        groupId = groupId,
        collectionName = collectionName,
        currencyCode = currencyCode,
        originalAmountMinor = originalAmountMinor,
        fxRateMicros = fxRateMicros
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

internal fun encodePayerContributionsJson(contributions: Map<String, Long>): String {
    if (contributions.isEmpty()) return "[]"
    val arr = JSONArray()
    contributions.entries.sortedBy { it.key }.forEach { (uid, paid) ->
        if (paid > 0L) {
            arr.put(JSONObject().put("user_id", uid).put("paid_paise", paid))
        }
    }
    return arr.toString()
}

internal fun decodePayerContributionsJson(raw: String): Map<String, Long> {
    if (raw.isBlank() || raw == "[]") return emptyMap()
    return runCatching {
        val trimmed = raw.trim()
        if (trimmed.startsWith("[")) {
            val arr = JSONArray(trimmed)
            buildMap {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val paid = o.optLong("paid_paise", 0L)
                    if (paid > 0L) put(o.getString("user_id"), paid)
                }
            }
        } else {
            val obj = JSONObject(trimmed)
            buildMap {
                obj.keys().forEach { k ->
                    val paid = obj.getLong(k)
                    if (paid > 0L) put(k, paid)
                }
            }
        }
    }.getOrDefault(emptyMap())
}

internal fun encodeSplitDetailsJson(details: ExpenseSplitDetails): String {
    val itemsArr = JSONArray().apply {
        details.items.forEach { item ->
            put(
                JSONObject()
                    .put("id", item.id)
                    .put("name", item.name)
                    .put("quantity", item.quantity)
                    .put("lineTotalPaise", item.lineTotalPaise)
                    .put("memberWeights", JSONObject(item.memberWeights.mapValues { it.value }))
            )
        }
    }
    return JSONObject()
        .put("items", itemsArr)
        .put("taxPaise", details.taxPaise)
        .put("deliveryPaise", details.deliveryPaise)
        .put("tipPaise", details.tipPaise)
        .put("discountPaise", details.discountPaise)
        .put("weightsOrBps", JSONObject(details.weightsOrBps.mapValues { it.value }))
        .put("ruleName", details.ruleName ?: JSONObject.NULL)
        .toString()
}

internal fun decodeSplitDetailsJson(raw: String): ExpenseSplitDetails? {
    if (raw.isBlank() || raw == "null") return null
    return runCatching {
        val obj = JSONObject(raw)
        val itemsArr = obj.optJSONArray("items") ?: JSONArray()
        val items = buildList {
            for (i in 0 until itemsArr.length()) {
                val itObj = itemsArr.getJSONObject(i)
                val mwObj = itObj.optJSONObject("memberWeights") ?: JSONObject()
                val mw = buildMap {
                    mwObj.keys().forEach { k -> put(k, mwObj.getLong(k)) }
                }
                add(
                    ExpenseLineItemRecord(
                        id = itObj.optString("id", "item-$i"),
                        name = itObj.optString("name", ""),
                        quantity = itObj.optInt("quantity", 1),
                        lineTotalPaise = itObj.getLong("lineTotalPaise"),
                        memberWeights = mw
                    )
                )
            }
        }
        val wbObj = obj.optJSONObject("weightsOrBps") ?: JSONObject()
        val wb = buildMap {
            wbObj.keys().forEach { k -> put(k, wbObj.getLong(k)) }
        }
        ExpenseSplitDetails(
            items = items,
            taxPaise = obj.optLong("taxPaise", 0L),
            deliveryPaise = obj.optLong("deliveryPaise", 0L),
            tipPaise = obj.optLong("tipPaise", 0L),
            discountPaise = obj.optLong("discountPaise", 0L),
            weightsOrBps = wb,
            ruleName = obj.optString("ruleName").takeIf { it.isNotBlank() && it != "null" }
        )
    }.getOrNull()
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

internal fun encodeEvidenceRefsJson(refs: List<EvidenceAttachment>): String {
    if (refs.isEmpty()) return "[]"
    val arr = JSONArray()
    refs.forEach { r ->
        arr.put(
            JSONObject()
                .put("id", r.id)
                .put("sourceType", r.sourceType.name)
                .put("reference", r.reference ?: JSONObject.NULL)
                .put("uri", r.uri ?: JSONObject.NULL)
                .put("summary", r.summary)
                .put("attachedAtMillis", r.attachedAtMillis)
        )
    }
    return arr.toString()
}

internal fun decodeEvidenceRefsJson(raw: String): List<EvidenceAttachment> {
    if (raw.isBlank() || raw == "[]") return emptyList()
    return runCatching {
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                add(
                    EvidenceAttachment(
                        id = o.optString("id", "ev-$i"),
                        sourceType = runCatching {
                            CaptureSourceType.valueOf(o.optString("sourceType"))
                        }.getOrDefault(CaptureSourceType.UPI_SHARE),
                        reference = o.optString("reference").takeIf { it.isNotBlank() && it != "null" },
                        uri = o.optString("uri").takeIf { it.isNotBlank() && it != "null" },
                        summary = o.optString("summary", ""),
                        attachedAtMillis = o.optLong("attachedAtMillis", 0L)
                    )
                )
            }
        }
    }.getOrDefault(emptyList())
}

internal fun ImportedDraftEntity.toDomain(): ImportedDraftRecord = ImportedDraftRecord(
    id = id,
    sourceType = runCatching { CaptureSourceType.valueOf(sourceType) }.getOrDefault(CaptureSourceType.UPI_SHARE),
    sourceApp = sourceApp,
    merchant = merchant,
    description = description,
    amountPaise = amountPaise,
    direction = runCatching { TransactionDirection.valueOf(direction) }.getOrDefault(TransactionDirection.DEBIT),
    transactionDateIso = transactionDateIso,
    category = category,
    externalReference = externalReference,
    evidenceUri = evidenceUri,
    rawText = rawText,
    splitDetails = splitDetailsJson?.let(::decodeSplitDetailsJson),
    uncertainFields = uncertainFieldsCsv.split(",").filter { it.isNotBlank() }.toSet(),
    reconciliationDiffPaise = reconciliationDiffPaise,
    status = runCatching { ImportedDraftStatus.valueOf(status) }.getOrDefault(ImportedDraftStatus.PRIVATE_INBOX),
    linkedExpenseId = linkedExpenseId,
    appliedRuleId = appliedRuleId,
    previousCategoryBeforeRule = previousCategoryBeforeRule,
    createdAtMillis = createdAtMillis
)

internal fun ImportedDraftRecord.toEntity(ownerUserId: String): ImportedDraftEntity = ImportedDraftEntity(
    cacheKey = cacheKey(ownerUserId, id),
    ownerUserId = ownerUserId,
    id = id,
    sourceType = sourceType.name,
    sourceApp = sourceApp,
    merchant = merchant,
    description = description,
    amountPaise = amountPaise,
    direction = direction.name,
    transactionDateIso = transactionDateIso,
    category = category,
    externalReference = externalReference,
    evidenceUri = evidenceUri,
    rawText = rawText,
    splitDetailsJson = splitDetails?.let(::encodeSplitDetailsJson),
    uncertainFieldsCsv = uncertainFields.joinToString(","),
    reconciliationDiffPaise = reconciliationDiffPaise,
    status = status.name,
    linkedExpenseId = linkedExpenseId,
    appliedRuleId = appliedRuleId,
    previousCategoryBeforeRule = previousCategoryBeforeRule,
    createdAtMillis = createdAtMillis
)

internal fun AutomationRuleEntity.toDomain(): AutomationRuleRecord = AutomationRuleRecord(
    id = id,
    name = name,
    merchantContains = merchantContains,
    sourceContains = sourceContains,
    minAmountPaise = minAmountPaise,
    maxAmountPaise = maxAmountPaise,
    targetCategory = targetCategory,
    suggestHouseholdShare = suggestHouseholdShare,
    enabled = enabled,
    createdAtMillis = createdAtMillis
)

internal fun GroupEntity.toDomain(): GroupRecord {
    val rolesObj = runCatching { JSONObject(memberRolesJson) }.getOrNull()
    val roles = buildMap {
        rolesObj?.keys()?.forEach { k ->
            put(k, runCatching { GroupRole.valueOf(rolesObj.getString(k)) }.getOrDefault(GroupRole.MEMBER))
        }
    }
    val colArr = runCatching { JSONArray(collectionsJson) }.getOrNull() ?: JSONArray()
    val cols = buildList { for (i in 0 until colArr.length()) add(colArr.getString(i)) }
    return GroupRecord(
        id = id,
        householdId = householdId,
        name = name,
        type = runCatching { GroupType.valueOf(type) }.getOrDefault(GroupType.GENERAL),
        inviteCode = inviteCode,
        createdByUserId = createdByUserId,
        memberIds = memberIdsCsv.split(",").filter { it.isNotBlank() },
        memberRoles = roles,
        collections = cols,
        createdAtMillis = createdAtMillis
    )
}

internal fun GroupRecord.toEntity(ownerUserId: String): GroupEntity = GroupEntity(
    cacheKey = cacheKey(ownerUserId, id),
    ownerUserId = ownerUserId,
    id = id,
    householdId = householdId,
    name = name,
    type = type.name,
    inviteCode = inviteCode,
    createdByUserId = createdByUserId,
    memberIdsCsv = memberIds.joinToString(","),
    memberRolesJson = JSONObject(memberRoles.mapValues { it.value.name }).toString(),
    collectionsJson = JSONArray(collections).toString(),
    createdAtMillis = createdAtMillis
)

internal fun GroupMessageEntity.toDomain(): GroupMessageRecord = GroupMessageRecord(
    id = id,
    groupId = groupId,
    senderUserId = senderUserId,
    senderName = senderName,
    body = body,
    collectionTag = collectionTag,
    createdAtMillis = createdAtMillis
)

internal fun GroupMessageRecord.toEntity(ownerUserId: String): GroupMessageEntity = GroupMessageEntity(
    cacheKey = cacheKey(ownerUserId, id),
    ownerUserId = ownerUserId,
    id = id,
    groupId = groupId,
    senderUserId = senderUserId,
    senderName = senderName,
    body = body,
    collectionTag = collectionTag,
    createdAtMillis = createdAtMillis
)

internal fun RecurringBillEntity.toDomain(): RecurringBillRecord = RecurringBillRecord(
    id = id,
    householdId = householdId,
    title = title,
    category = category,
    amountPaise = amountPaise,
    cadence = runCatching { RecurringCadence.valueOf(cadence) }.getOrDefault(RecurringCadence.MONTHLY),
    customIntervalDays = customIntervalDays,
    nextDueDateIso = nextDueDateIso,
    actionMode = runCatching { RecurringActionMode.valueOf(actionMode) }.getOrDefault(RecurringActionMode.REMINDER_ONLY),
    paidByMemberId = paidByMemberId,
    participantIds = participantIdsCsv.split(",").filter { it.isNotBlank() },
    reminderDaysCsv = reminderDaysCsv,
    remindersEnabled = remindersEnabled,
    createdAtMillis = createdAtMillis
)

internal fun RecurringBillRecord.toEntity(ownerUserId: String): RecurringBillEntity = RecurringBillEntity(
    cacheKey = cacheKey(ownerUserId, id),
    ownerUserId = ownerUserId,
    id = id,
    householdId = householdId,
    title = title,
    category = category,
    amountPaise = amountPaise,
    cadence = cadence.name,
    customIntervalDays = customIntervalDays,
    nextDueDateIso = nextDueDateIso,
    actionMode = actionMode.name,
    paidByMemberId = paidByMemberId,
    participantIdsCsv = participantIds.joinToString(","),
    reminderDaysCsv = reminderDaysCsv,
    remindersEnabled = remindersEnabled,
    createdAtMillis = createdAtMillis
)

internal fun BillOccurrenceEntity.toDomain(): BillOccurrenceRecord {
    val obj = runCatching { JSONObject(statusByMemberJson) }.getOrNull()
    val statuses = buildMap { obj?.keys()?.forEach { k -> put(k, obj.optBoolean(k, false)) } }
    return BillOccurrenceRecord(
        id = id,
        billId = billId,
        householdId = householdId,
        occurrenceKey = occurrenceKey,
        dueDateIso = dueDateIso,
        amountPaise = amountPaise,
        statusByMember = statuses,
        linkedExpenseId = linkedExpenseId,
        createdAtMillis = createdAtMillis
    )
}

internal fun BillOccurrenceRecord.toEntity(ownerUserId: String): BillOccurrenceEntity = BillOccurrenceEntity(
    cacheKey = "$ownerUserId:$billId:$occurrenceKey",
    ownerUserId = ownerUserId,
    id = id,
    billId = billId,
    householdId = householdId,
    occurrenceKey = occurrenceKey,
    dueDateIso = dueDateIso,
    amountPaise = amountPaise,
    statusByMemberJson = JSONObject(statusByMember).toString(),
    linkedExpenseId = linkedExpenseId,
    createdAtMillis = createdAtMillis
)

internal fun MealPollEntity.toDomain(): MealPollVoteRecord = MealPollVoteRecord(
    id = id,
    householdId = householdId,
    pollDateIso = pollDateIso,
    slot = runCatching { MealSlot.valueOf(slot) }.getOrDefault(MealSlot.DINNER),
    memberId = memberId,
    attending = attending,
    note = note,
    updatedAtMillis = updatedAtMillis
)

internal fun MealPollVoteRecord.toEntity(ownerUserId: String): MealPollEntity = MealPollEntity(
    cacheKey = "$ownerUserId:$householdId:$pollDateIso:${slot.name}:$memberId",
    ownerUserId = ownerUserId,
    id = id,
    householdId = householdId,
    pollDateIso = pollDateIso,
    slot = slot.name,
    memberId = memberId,
    attending = attending,
    note = note,
    updatedAtMillis = updatedAtMillis
)

internal fun TripPoolTxnEntity.toDomain(): TripPoolTxnRecord = TripPoolTxnRecord(
    id = id,
    groupId = groupId,
    householdId = householdId,
    type = runCatching { TripPoolTxnType.valueOf(type) }.getOrDefault(TripPoolTxnType.POOL_SPEND),
    memberId = memberId,
    description = description,
    amountPaise = amountPaise,
    txnDateIso = txnDateIso,
    currencyCode = currencyCode,
    originalAmountMinor = originalAmountMinor,
    fxRateMicros = fxRateMicros,
    createdAtMillis = createdAtMillis
)

internal fun TripPoolTxnRecord.toEntity(ownerUserId: String): TripPoolTxnEntity = TripPoolTxnEntity(
    cacheKey = cacheKey(ownerUserId, id),
    ownerUserId = ownerUserId,
    id = id,
    groupId = groupId,
    householdId = householdId,
    type = type.name,
    memberId = memberId,
    description = description,
    amountPaise = amountPaise,
    txnDateIso = txnDateIso,
    currencyCode = currencyCode,
    originalAmountMinor = originalAmountMinor,
    fxRateMicros = fxRateMicros,
    createdAtMillis = createdAtMillis
)

internal fun PersonalTxnEntity.toDomain(): PersonalTxnRecord = PersonalTxnRecord(
    id = id,
    accountName = accountName,
    accountType = runCatching { PersonalAccountType.valueOf(accountType) }.getOrDefault(PersonalAccountType.BANK),
    direction = runCatching { TransactionDirection.valueOf(direction) }.getOrDefault(TransactionDirection.DEBIT),
    category = category,
    description = description,
    amountPaise = amountPaise,
    txnDateIso = txnDateIso,
    notes = notes,
    createdAtMillis = createdAtMillis
)

internal fun PersonalTxnRecord.toEntity(ownerUserId: String): PersonalTxnEntity = PersonalTxnEntity(
    cacheKey = cacheKey(ownerUserId, id),
    ownerUserId = ownerUserId,
    id = id,
    accountName = accountName,
    accountType = accountType.name,
    direction = direction.name,
    category = category,
    description = description,
    amountPaise = amountPaise,
    txnDateIso = txnDateIso,
    notes = notes,
    createdAtMillis = createdAtMillis
)

internal fun BudgetEntity.toDomain(): BudgetRecord = BudgetRecord(
    id = id,
    monthKey = monthKey,
    category = category,
    limitPaise = limitPaise,
    createdAtMillis = createdAtMillis
)

internal fun BudgetRecord.toEntity(ownerUserId: String): BudgetEntity = BudgetEntity(
    cacheKey = "$ownerUserId:$monthKey:${category.lowercase()}",
    ownerUserId = ownerUserId,
    id = id,
    monthKey = monthKey,
    category = category,
    limitPaise = limitPaise,
    createdAtMillis = createdAtMillis
)

internal fun CustomCategoryEntity.toDomain(): CustomCategoryRecord = CustomCategoryRecord(
    id = id,
    name = name,
    colorHex = colorHex,
    createdAtMillis = createdAtMillis
)

internal fun CustomCategoryRecord.toEntity(ownerUserId: String): CustomCategoryEntity = CustomCategoryEntity(
    cacheKey = "$ownerUserId:${name.trim().lowercase()}",
    ownerUserId = ownerUserId,
    id = id,
    name = name,
    colorHex = colorHex,
    createdAtMillis = createdAtMillis
)

internal fun AutomationRuleRecord.toEntity(ownerUserId: String): AutomationRuleEntity = AutomationRuleEntity(
    cacheKey = cacheKey(ownerUserId, id),
    ownerUserId = ownerUserId,
    id = id,
    name = name,
    merchantContains = merchantContains,
    sourceContains = sourceContains,
    minAmountPaise = minAmountPaise,
    maxAmountPaise = maxAmountPaise,
    targetCategory = targetCategory,
    suggestHouseholdShare = suggestHouseholdShare,
    enabled = enabled,
    createdAtMillis = createdAtMillis
)

internal fun GroupEntity.toDomain(): GroupRecord {
    val rolesObj = runCatching { JSONObject(memberRolesJson) }.getOrNull()
    val roles = buildMap {
        rolesObj?.keys()?.forEach { k ->
            put(k, runCatching { GroupRole.valueOf(rolesObj.getString(k)) }.getOrDefault(GroupRole.MEMBER))
        }
    }
    val colArr = runCatching { JSONArray(collectionsJson) }.getOrNull() ?: JSONArray()
    val cols = buildList { for (i in 0 until colArr.length()) add(colArr.getString(i)) }
    return GroupRecord(
        id = id,
        householdId = householdId,
        name = name,
        type = runCatching { GroupType.valueOf(type) }.getOrDefault(GroupType.GENERAL),
        inviteCode = inviteCode,
        createdByUserId = createdByUserId,
        memberIds = memberIdsCsv.split(",").filter { it.isNotBlank() },
        memberRoles = roles,
        collections = cols,
        createdAtMillis = createdAtMillis
    )
}

internal fun GroupRecord.toEntity(ownerUserId: String): GroupEntity = GroupEntity(
    cacheKey = cacheKey(ownerUserId, id),
    ownerUserId = ownerUserId,
    id = id,
    householdId = householdId,
    name = name,
    type = type.name,
    inviteCode = inviteCode,
    createdByUserId = createdByUserId,
    memberIdsCsv = memberIds.joinToString(","),
    memberRolesJson = JSONObject(memberRoles.mapValues { it.value.name }).toString(),
    collectionsJson = JSONArray(collections).toString(),
    createdAtMillis = createdAtMillis
)

internal fun GroupMessageEntity.toDomain(): GroupMessageRecord = GroupMessageRecord(
    id = id,
    groupId = groupId,
    senderUserId = senderUserId,
    senderName = senderName,
    body = body,
    collectionTag = collectionTag,
    createdAtMillis = createdAtMillis
)

internal fun GroupMessageRecord.toEntity(ownerUserId: String): GroupMessageEntity = GroupMessageEntity(
    cacheKey = cacheKey(ownerUserId, id),
    ownerUserId = ownerUserId,
    id = id,
    groupId = groupId,
    senderUserId = senderUserId,
    senderName = senderName,
    body = body,
    collectionTag = collectionTag,
    createdAtMillis = createdAtMillis
)

internal fun RecurringBillEntity.toDomain(): RecurringBillRecord = RecurringBillRecord(
    id = id,
    householdId = householdId,
    title = title,
    category = category,
    amountPaise = amountPaise,
    cadence = runCatching { RecurringCadence.valueOf(cadence) }.getOrDefault(RecurringCadence.MONTHLY),
    customIntervalDays = customIntervalDays,
    nextDueDateIso = nextDueDateIso,
    actionMode = runCatching { RecurringActionMode.valueOf(actionMode) }.getOrDefault(RecurringActionMode.REMINDER_ONLY),
    paidByMemberId = paidByMemberId,
    participantIds = participantIdsCsv.split(",").filter { it.isNotBlank() },
    reminderDaysCsv = reminderDaysCsv,
    remindersEnabled = remindersEnabled,
    createdAtMillis = createdAtMillis
)

internal fun RecurringBillRecord.toEntity(ownerUserId: String): RecurringBillEntity = RecurringBillEntity(
    cacheKey = cacheKey(ownerUserId, id),
    ownerUserId = ownerUserId,
    id = id,
    householdId = householdId,
    title = title,
    category = category,
    amountPaise = amountPaise,
    cadence = cadence.name,
    customIntervalDays = customIntervalDays,
    nextDueDateIso = nextDueDateIso,
    actionMode = actionMode.name,
    paidByMemberId = paidByMemberId,
    participantIdsCsv = participantIds.joinToString(","),
    reminderDaysCsv = reminderDaysCsv,
    remindersEnabled = remindersEnabled,
    createdAtMillis = createdAtMillis
)

internal fun BillOccurrenceEntity.toDomain(): BillOccurrenceRecord {
    val obj = runCatching { JSONObject(statusByMemberJson) }.getOrNull()
    val statuses = buildMap { obj?.keys()?.forEach { k -> put(k, obj.optBoolean(k, false)) } }
    return BillOccurrenceRecord(
        id = id,
        billId = billId,
        householdId = householdId,
        occurrenceKey = occurrenceKey,
        dueDateIso = dueDateIso,
        amountPaise = amountPaise,
        statusByMember = statuses,
        linkedExpenseId = linkedExpenseId,
        createdAtMillis = createdAtMillis
    )
}

internal fun BillOccurrenceRecord.toEntity(ownerUserId: String): BillOccurrenceEntity = BillOccurrenceEntity(
    cacheKey = "$ownerUserId:$billId:$occurrenceKey",
    ownerUserId = ownerUserId,
    id = id,
    billId = billId,
    householdId = householdId,
    occurrenceKey = occurrenceKey,
    dueDateIso = dueDateIso,
    amountPaise = amountPaise,
    statusByMemberJson = JSONObject(statusByMember).toString(),
    linkedExpenseId = linkedExpenseId,
    createdAtMillis = createdAtMillis
)

internal fun MealPollEntity.toDomain(): MealPollVoteRecord = MealPollVoteRecord(
    id = id,
    householdId = householdId,
    pollDateIso = pollDateIso,
    slot = runCatching { MealSlot.valueOf(slot) }.getOrDefault(MealSlot.DINNER),
    memberId = memberId,
    attending = attending,
    note = note,
    updatedAtMillis = updatedAtMillis
)

internal fun MealPollVoteRecord.toEntity(ownerUserId: String): MealPollEntity = MealPollEntity(
    cacheKey = "$ownerUserId:$householdId:$pollDateIso:${slot.name}:$memberId",
    ownerUserId = ownerUserId,
    id = id,
    householdId = householdId,
    pollDateIso = pollDateIso,
    slot = slot.name,
    memberId = memberId,
    attending = attending,
    note = note,
    updatedAtMillis = updatedAtMillis
)

internal fun TripPoolTxnEntity.toDomain(): TripPoolTxnRecord = TripPoolTxnRecord(
    id = id,
    groupId = groupId,
    householdId = householdId,
    type = runCatching { TripPoolTxnType.valueOf(type) }.getOrDefault(TripPoolTxnType.POOL_SPEND),
    memberId = memberId,
    description = description,
    amountPaise = amountPaise,
    txnDateIso = txnDateIso,
    currencyCode = currencyCode,
    originalAmountMinor = originalAmountMinor,
    fxRateMicros = fxRateMicros,
    createdAtMillis = createdAtMillis
)

internal fun TripPoolTxnRecord.toEntity(ownerUserId: String): TripPoolTxnEntity = TripPoolTxnEntity(
    cacheKey = cacheKey(ownerUserId, id),
    ownerUserId = ownerUserId,
    id = id,
    groupId = groupId,
    householdId = householdId,
    type = type.name,
    memberId = memberId,
    description = description,
    amountPaise = amountPaise,
    txnDateIso = txnDateIso,
    currencyCode = currencyCode,
    originalAmountMinor = originalAmountMinor,
    fxRateMicros = fxRateMicros,
    createdAtMillis = createdAtMillis
)

internal fun PersonalTxnEntity.toDomain(): PersonalTxnRecord = PersonalTxnRecord(
    id = id,
    accountName = accountName,
    accountType = runCatching { PersonalAccountType.valueOf(accountType) }.getOrDefault(PersonalAccountType.BANK),
    direction = runCatching { TransactionDirection.valueOf(direction) }.getOrDefault(TransactionDirection.DEBIT),
    category = category,
    description = description,
    amountPaise = amountPaise,
    txnDateIso = txnDateIso,
    notes = notes,
    createdAtMillis = createdAtMillis
)

internal fun PersonalTxnRecord.toEntity(ownerUserId: String): PersonalTxnEntity = PersonalTxnEntity(
    cacheKey = cacheKey(ownerUserId, id),
    ownerUserId = ownerUserId,
    id = id,
    accountName = accountName,
    accountType = accountType.name,
    direction = direction.name,
    category = category,
    description = description,
    amountPaise = amountPaise,
    txnDateIso = txnDateIso,
    notes = notes,
    createdAtMillis = createdAtMillis
)

internal fun BudgetEntity.toDomain(): BudgetRecord = BudgetRecord(
    id = id,
    monthKey = monthKey,
    category = category,
    limitPaise = limitPaise,
    createdAtMillis = createdAtMillis
)

internal fun BudgetRecord.toEntity(ownerUserId: String): BudgetEntity = BudgetEntity(
    cacheKey = "$ownerUserId:$monthKey:${category.lowercase()}",
    ownerUserId = ownerUserId,
    id = id,
    monthKey = monthKey,
    category = category,
    limitPaise = limitPaise,
    createdAtMillis = createdAtMillis
)

internal fun CustomCategoryEntity.toDomain(): CustomCategoryRecord = CustomCategoryRecord(
    id = id,
    name = name,
    colorHex = colorHex,
    createdAtMillis = createdAtMillis
)

internal fun CustomCategoryRecord.toEntity(ownerUserId: String): CustomCategoryEntity = CustomCategoryEntity(
    cacheKey = "$ownerUserId:${name.trim().lowercase()}",
    ownerUserId = ownerUserId,
    id = id,
    name = name,
    colorHex = colorHex,
    createdAtMillis = createdAtMillis
)
