package com.autosplit.app.domain.capture

import com.autosplit.app.core.currency.PaiseMath
import com.autosplit.app.domain.model.ExpenseRecord
import com.autosplit.app.domain.model.Member
import com.autosplit.app.domain.model.SplitMode
import com.autosplit.app.domain.model.SyncStatus
import java.nio.charset.StandardCharsets
import java.time.LocalDate
import java.util.UUID
import kotlin.math.abs

data class SplitwiseParsedRow(
    val rowNumber: Int,
    val dateIso: String,
    val description: String,
    val category: String,
    val costPaise: Long,
    val currencyCode: String,
    val isOpeningBalanceOnly: Boolean,
    val memberNetDeltasPaise: Map<String, Long>, // CSV header name -> signed net paise
    val payerName: String?,
    val participantSharesByCsvName: Map<String, Long>,
    val isDuplicate: Boolean,
    val duplicateReason: String? = null
)

data class SplitwisePreviewResult(
    val detectedMemberColumns: List<String>,
    val rows: List<SplitwiseParsedRow>,
    val skippedNonExpenseRows: Int
)

data class SplitwiseImportReport(
    val totalRowsParsed: Int,
    val importedExpensesCount: Int,
    val openingBalanceRowsCount: Int,
    val skippedDuplicatesCount: Int,
    val skippedUnmappedCount: Int,
    val totalImportedPaise: Long
)

object SplitwiseCsvImporter {

    /**
     * Parses a user-exported Splitwise group CSV (`Date, Description, Category, Cost, Currency, <Member1>, ...`).
     * Supports standard expenses as well as opening-balance summary rows.
     */
    fun parseCsv(
        rawCsv: String,
        existingExpenses: List<ExpenseRecord> = emptyList(),
        fallbackDateIso: String = LocalDate.now().toString()
    ): SplitwisePreviewResult {
        val lines = rawCsv.lines().filter { it.isNotBlank() }
        if (lines.size < 2) return SplitwisePreviewResult(emptyList(), emptyList(), 0)

        val headers = splitCsvRow(lines.first())
        val lowerHeaders = headers.map { it.trim().lowercase() }
        val dateIdx = lowerHeaders.indexOfFirst { it == "date" }
        val descIdx = lowerHeaders.indexOfFirst { it == "description" }
        val catIdx = lowerHeaders.indexOfFirst { it == "category" }
        val costIdx = lowerHeaders.indexOfFirst { it == "cost" || it == "amount" }
        val currIdx = lowerHeaders.indexOfFirst { it == "currency" }

        val standardIndices = setOf(dateIdx, descIdx, catIdx, costIdx, currIdx).filter { it >= 0 }.toSet()
        val memberCols = headers.mapIndexedNotNull { idx, name ->
            if (idx !in standardIndices && name.trim().isNotEmpty()) idx to name.trim() else null
        }

        val parsed = mutableListOf<SplitwiseParsedRow>()
        var skipped = 0

        lines.drop(1).forEachIndexed { i, raw ->
            val cols = splitCsvRow(raw)
            val desc = descIdx.takeIf { it in cols.indices }?.let { cols[it].trim() }.orEmpty()
            val lowerDesc = desc.lowercase()
            if (desc.isBlank() || lowerDesc.startsWith("total balance")) {
                skipped++
                return@forEachIndexed
            }

            val dateRaw = dateIdx.takeIf { it in cols.indices }?.let { cols[it].trim() }.orEmpty()
            val dateIso = runCatching { LocalDate.parse(dateRaw.take(10)).toString() }.getOrDefault(fallbackDateIso)
            val category = catIdx.takeIf { it in cols.indices }?.let { cols[it].trim() }.orEmpty().ifBlank { "General" }
            val currency = currIdx.takeIf { it in cols.indices }?.let { cols[it].trim().uppercase() }.orEmpty().ifBlank { "INR" }
            val costPaise = costIdx.takeIf { it in cols.indices }?.let { parseSignedPaise(cols[it]) } ?: 0L

            val memberDeltas = linkedMapOf<String, Long>()
            for ((colIdx, colName) in memberCols) {
                val delta = if (colIdx in cols.indices) parseSignedPaise(cols[colIdx]) else 0L
                if (delta != 0L) memberDeltas[colName] = delta
            }

            val isOpening = lowerDesc.contains("opening balance") ||
                lowerDesc.contains("initial balance") ||
                (costPaise == 0L && memberDeltas.isNotEmpty())

            val effectiveCostPaise = if (costPaise > 0L) costPaise else memberDeltas.values.filter { it > 0L }.sum()
            if (effectiveCostPaise <= 0L) {
                skipped++
                return@forEachIndexed
            }

            // Splitwise export stores +delta = net owed back (paid - share), -delta = net share owed (-share)
            // Single payer inference: largest positive net delta, otherwise sum of all positive + negative gives shares
            val payerName = memberDeltas.maxByOrNull { it.value }?.key
            val sharesByCsvName = linkedMapOf<String, Long>()
            if (memberDeltas.isNotEmpty()) {
                val positives = memberDeltas.filterValues { it > 0L }
                val negatives = memberDeltas.filterValues { it < 0L }
                if (positives.size == 1 && negatives.isNotEmpty()) {
                    val paidBy = positives.keys.first()
                    val negSum = negatives.values.sumOf { abs(it) }
                    val payerOwnShare = (effectiveCostPaise - negSum).coerceAtLeast(0L)
                    if (payerOwnShare > 0L) sharesByCsvName[paidBy] = payerOwnShare
                    negatives.forEach { (name, neg) -> sharesByCsvName[name] = abs(neg) }
                } else {
                    val equally = PaiseMath.splitEquallyInPaise(
                        effectiveCostPaise,
                        memberDeltas.keys.toList().sorted()
                    )
                    sharesByCsvName.putAll(equally)
                }
            }

            val labelDesc = if (isOpening) "Opening balance import: $desc" else desc
            val dupes = SmartCaptureParsers.findLikelyDuplicates(
                amountPaise = effectiveCostPaise,
                dateIso = dateIso,
                merchantOrDesc = desc,
                externalReference = null,
                existingExpenses = existingExpenses
            )

            parsed += SplitwiseParsedRow(
                rowNumber = i + 1,
                dateIso = dateIso,
                description = labelDesc,
                category = if (isOpening) "Opening Balance" else category,
                costPaise = effectiveCostPaise,
                currencyCode = currency,
                isOpeningBalanceOnly = isOpening,
                memberNetDeltasPaise = memberDeltas,
                payerName = payerName,
                participantSharesByCsvName = sharesByCsvName,
                isDuplicate = dupes.isNotEmpty(),
                duplicateReason = dupes.firstOrNull()?.reason
            )
        }

        return SplitwisePreviewResult(
            detectedMemberColumns = memberCols.map { it.second },
            rows = parsed,
            skippedNonExpenseRows = skipped
        )
    }

    /**
     * Converts mapped Splitwise rows into deterministic ExpenseRecords ready for saving + reconciliation.
     */
    fun buildExpensesFromPreview(
        preview: SplitwisePreviewResult,
        householdId: String,
        signedInMemberId: String,
        memberMapping: Map<String, String>, // CSV member column -> AutoSplit Member ID
        members: List<Member>,
        skipDuplicates: Boolean = true
    ): Pair<List<ExpenseRecord>, SplitwiseImportReport> {
        val outExpenses = mutableListOf<ExpenseRecord>()
        var openingCount = 0
        var dupCount = 0
        var unmappedCount = 0

        for (row in preview.rows) {
            if (skipDuplicates && row.isDuplicate) {
                dupCount++
                continue
            }
            val mappedShares = linkedMapOf<String, Long>()
            row.participantSharesByCsvName.forEach { (csvName, share) ->
                val uid = memberMapping[csvName]
                if (uid != null && share > 0L) {
                    mappedShares[uid] = (mappedShares[uid] ?: 0L) + share
                }
            }
            val mappedPayerId = row.payerName?.let { memberMapping[it] } ?: signedInMemberId

            // Reconcile any rounding or unmapped difference to equal split among mapped or all members if incomplete
            val sumShares = mappedShares.values.sum()
            val finalShares = if (mappedShares.isNotEmpty() && sumShares == row.costPaise) {
                mappedShares
            } else {
                val fallbackIds = mappedShares.keys.toList().ifEmpty { members.map { it.id } }
                if (fallbackIds.isEmpty()) {
                    unmappedCount++
                    continue
                }
                PaiseMath.splitEquallyInPaise(row.costPaise, fallbackIds)
            }

            if (row.isOpeningBalanceOnly) openingCount++
            val deterministicOpId = UUID.nameUUIDFromBytes(
                "splitwise:$householdId:${row.rowNumber}:${row.dateIso}:${row.description}:${row.costPaise}"
                    .toByteArray(StandardCharsets.UTF_8)
            ).toString()

            outExpenses += ExpenseRecord(
                id = UUID.randomUUID().toString(),
                clientOperationId = deterministicOpId,
                householdId = householdId,
                description = row.description,
                amountPaise = row.costPaise,
                payerId = mappedPayerId,
                recordedById = signedInMemberId,
                purchaseDateIso = row.dateIso,
                participantShares = finalShares,
                payerContributions = mapOf(mappedPayerId to row.costPaise),
                splitMode = SplitMode.EXACT,
                category = row.category,
                notes = if (row.isOpeningBalanceOnly) {
                    "Imported Splitwise opening balance"
                } else {
                    "Imported from Splitwise CSV (${row.currencyCode})"
                },
                currencyCode = row.currencyCode,
                createdAtMillis = System.currentTimeMillis(),
                syncStatus = SyncStatus.WAITING_TO_SYNC
            )
        }

        val report = SplitwiseImportReport(
            totalRowsParsed = preview.rows.size,
            importedExpensesCount = outExpenses.size,
            openingBalanceRowsCount = openingCount,
            skippedDuplicatesCount = dupCount,
            skippedUnmappedCount = unmappedCount,
            totalImportedPaise = outExpenses.sumOf { it.amountPaise }
        )
        return outExpenses to report
    }

    private fun parseSignedPaise(raw: String): Long {
        val clean = raw.trim().replace(",", "").replace("₹", "")
        if (clean.isBlank()) return 0L
        val neg = clean.startsWith("-")
        val mag = PaiseMath.parseNonNegativeRupeesToPaise(clean.removePrefix("-").removePrefix("+")) ?: 0L
        return if (neg) -mag else mag
    }

    private fun splitCsvRow(line: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var inQuotes = false
        for (ch in line) {
            when {
                ch == '"' -> inQuotes = !inQuotes
                ch == ',' && !inQuotes -> {
                    out += cur.toString().trim()
                    cur.clear()
                }
                else -> cur.append(ch)
            }
        }
        out += cur.toString().trim()
        return out
    }
}
