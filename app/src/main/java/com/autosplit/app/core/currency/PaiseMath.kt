package com.autosplit.app.core.currency

import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode
import kotlin.math.abs

data class ExpenseLineItemDraft(
    val id: String,
    val name: String,
    val quantity: Int = 1,
    val lineTotalPaise: Long,
    val memberWeights: Map<String, Long> // memberId -> weight (e.g. 1 for equal among assigned, or qty per member)
)

data class ItemisedSplitAdjustments(
    val taxPaise: Long = 0L,
    val deliveryPaise: Long = 0L,
    val tipPaise: Long = 0L,
    val discountPaise: Long = 0L
) {
    val netAdjustmentPaise: Long
        get() = taxPaise + deliveryPaise + tipPaise - discountPaise
}

data class ItemisedSplitResult(
    val subtotalPaise: Long,
    val netAdjustmentPaise: Long,
    val grandTotalPaise: Long,
    val itemSubtotalsByMember: Map<String, Long>,
    val finalSharesByMember: Map<String, Long>
)

object PaiseMath {

    /**
     * Parses a user-entered rupee string (e.g. "500", "120.5", "1,250.75") into strictly positive integer paise.
     * Returns null when empty, zero, negative, non-numeric, or having more than 2 decimal places.
     */
    fun parseRupeesToPaise(rawInput: String): Long? {
        val cleaned = rawInput.trim().replace(",", "").replace("₹", "").trim()
        if (cleaned.isEmpty()) return null
        if (!Regex("^\\d+(\\.\\d{1,2})?$").matches(cleaned)) return null

        return try {
            val rupees = BigDecimal(cleaned)
            val paise = rupees.movePointRight(2)
            if (paise.scale() > 0) return null
            val value = paise.setScale(0, RoundingMode.UNNECESSARY).longValueExact()
            if (value <= 0L) null else value
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Parses a user-entered rupee string into non-negative integer paise (allowing "0" or "0.00").
     */
    fun parseNonNegativeRupeesToPaise(rawInput: String): Long? {
        val cleaned = rawInput.trim().replace(",", "").replace("₹", "").trim()
        if (cleaned.isEmpty()) return 0L
        if (!Regex("^\\d+(\\.\\d{1,2})?$").matches(cleaned)) return null

        return try {
            val rupees = BigDecimal(cleaned)
            val paise = rupees.movePointRight(2)
            if (paise.scale() > 0) return null
            val value = paise.setScale(0, RoundingMode.UNNECESSARY).longValueExact()
            if (value < 0L) null else value
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Splits [totalPaise] across [orderedParticipantIds] using integer arithmetic.
     * Sorts participants in stable member-ID order before distributing remainder paise
     * so changing the UI selection order never changes who receives extra paise.
     */
    fun splitEquallyInPaise(
        totalPaise: Long,
        orderedParticipantIds: List<String>
    ): Map<String, Long> {
        require(totalPaise > 0L) { "Amount must be strictly positive in paise." }
        require(orderedParticipantIds.isNotEmpty()) { "At least one participant is required." }
        val distinctSortedIds = orderedParticipantIds.distinct().sorted()
        require(distinctSortedIds.size == orderedParticipantIds.size) { "Duplicate participant IDs are not allowed." }

        val weights = distinctSortedIds.associateWith { 1L }
        return allocateProportionalPaise(totalPaise, weights)
    }

    /**
     * Allocates [totalPaise] (> 0) proportionally across entries with strictly positive weights
     * using Hamilton largest-remainder method and ascending member-ID tie-breaking.
     * Guarantees exact integer sum == [totalPaise] and deterministic results across platforms.
     */
    fun allocateProportionalPaise(
        totalPaise: Long,
        weightsByMemberId: Map<String, Long>
    ): Map<String, Long> {
        require(totalPaise >= 0L) { "Total paise cannot be negative." }
        val positiveEntries = weightsByMemberId.entries
            .filter { it.value > 0L }
            .sortedBy { it.key }
        require(positiveEntries.isNotEmpty()) { "At least one participant with positive weight is required." }

        if (totalPaise == 0L) {
            return positiveEntries.associate { it.key to 0L }
        }

        val totalBig = BigInteger.valueOf(totalPaise)
        val weightSumBig = positiveEntries.fold(BigInteger.ZERO) { acc, e ->
            acc + BigInteger.valueOf(e.value)
        }

        data class Part(val id: String, val floorVal: Long, val remNumerator: BigInteger)

        val parts = positiveEntries.map { (id, weight) ->
            val numerator = totalBig * BigInteger.valueOf(weight)
            val divRem = numerator.divideAndRemainder(weightSumBig)
            Part(id = id, floorVal = divRem[0].longValueExact(), remNumerator = divRem[1])
        }

        val floorSum = parts.sumOf { it.floorVal }
        var leftover = (totalPaise - floorSum).toInt()

        val extraReceivers = parts
            .sortedWith(
                compareByDescending<Part> { it.remNumerator }
                    .thenBy { it.id }
            )
            .take(leftover)
            .map { it.id }
            .toSet()

        return buildMap(parts.size) {
            parts.forEach { part ->
                put(part.id, part.floorVal + if (part.id in extraReceivers) 1L else 0L)
            }
        }
    }

    /**
     * Splits [totalPaise] by percentages given in basis points (100% = 10_000 bps).
     * Requires sum of positive basis points == 10_000.
     */
    fun splitByPercentagesInPaise(
        totalPaise: Long,
        basisPointsByMemberId: Map<String, Long>
    ): Map<String, Long> {
        require(totalPaise > 0L) { "Amount must be strictly positive in paise." }
        val positive = basisPointsByMemberId.filterValues { it > 0L }
        val sumBps = positive.values.sum()
        require(sumBps == 10_000L) { "Percentages must total 100%." }
        return allocateProportionalPaise(totalPaise, positive).filterValues { it > 0L }
    }

    /**
     * Splits [totalPaise] by positive integer/decimal-scaled weights (e.g. 2 shares vs 1 share).
     */
    fun splitByWeightsInPaise(
        totalPaise: Long,
        weightsByMemberId: Map<String, Long>
    ): Map<String, Long> {
        require(totalPaise > 0L) { "Amount must be strictly positive in paise." }
        val positive = weightsByMemberId.filterValues { it > 0L }
        require(positive.isNotEmpty()) { "At least one participant must have positive shares." }
        return allocateProportionalPaise(totalPaise, positive).filterValues { it > 0L }
    }

    /**
     * Validates exact-amount per-participant shares sum to [totalPaise] and drops zero-share exclusions.
     */
    fun validateExactSharesInPaise(
        totalPaise: Long,
        exactSharesByMemberId: Map<String, Long>
    ): Map<String, Long> {
        require(totalPaise > 0L) { "Amount must be strictly positive in paise." }
        exactSharesByMemberId.values.forEach { share ->
            require(share >= 0L) { "Individual share cannot be negative." }
        }
        val positive = exactSharesByMemberId.filterValues { it > 0L }
        require(positive.isNotEmpty()) { "At least one participant must have a positive share." }
        val sum = positive.values.sum()
        require(sum == totalPaise) {
            "Exact shares total (${formatPaiseToRupees(sum)}) must equal bill total (${formatPaiseToRupees(totalPaise)})."
        }
        return positive
    }

    /**
     * Computes item-wise shares with proportional allocation of tax, delivery, tip, and discount.
     * Guarantees [ItemisedSplitResult.finalSharesByMember] sums exactly to [ItemisedSplitResult.grandTotalPaise].
     */
    fun computeItemisedSharesInPaise(
        items: List<ExpenseLineItemDraft>,
        adjustments: ItemisedSplitAdjustments
    ): ItemisedSplitResult {
        require(items.isNotEmpty()) { "Add at least one item." }
        val itemSubtotals = mutableMapOf<String, Long>()
        var subtotal = 0L

        items.forEach { item ->
            require(item.lineTotalPaise > 0L) { "Each item price must be positive." }
            val activeWeights = item.memberWeights.filterValues { it > 0L }
            require(activeWeights.isNotEmpty()) { "Assign \"${item.name.ifBlank { "Item" }}\" to at least one person." }
            subtotal += item.lineTotalPaise
            val itemAlloc = allocateProportionalPaise(item.lineTotalPaise, activeWeights)
            itemAlloc.forEach { (memberId, paise) ->
                itemSubtotals[memberId] = (itemSubtotals[memberId] ?: 0L) + paise
            }
        }

        val netAdj = adjustments.netAdjustmentPaise
        val grandTotal = subtotal + netAdj
        require(grandTotal > 0L) { "Final bill total after discounts must be greater than zero." }

        val finalShares = if (netAdj == 0L) {
            itemSubtotals.filterValues { it > 0L }
        } else if (netAdj > 0L) {
            val extra = allocateProportionalPaise(netAdj, itemSubtotals)
            itemSubtotals.keys.sorted().associateWith { memberId ->
                (itemSubtotals[memberId] ?: 0L) + (extra[memberId] ?: 0L)
            }.filterValues { it > 0L }
        } else {
            // Net discount: reduce proportionally, clamping at 0 and redistributing any residual discount
            // from higher remaining shares so sum(finalShares) == grandTotal strictly.
            val discountToSubtract = -netAdj
            val rawDiscount = allocateProportionalPaise(discountToSubtract, itemSubtotals)
            val remaining = itemSubtotals.keys.sorted().associateWith { id ->
                ((itemSubtotals[id] ?: 0L) - (rawDiscount[id] ?: 0L)).coerceAtLeast(0L)
            }.toMutableMap()
            var diff = remaining.values.sum() - grandTotal
            val orderedIds = remaining.keys.sorted()
            while (diff > 0L) {
                var reduced = false
                for (id in orderedIds) {
                    val cur = remaining[id] ?: 0L
                    if (cur > 0L && diff > 0L) {
                        remaining[id] = cur - 1L
                        diff -= 1L
                        reduced = true
                    }
                }
                if (!reduced) break
            }
            remaining.filterValues { it > 0L }
        }

        return ItemisedSplitResult(
            subtotalPaise = subtotal,
            netAdjustmentPaise = netAdj,
            grandTotalPaise = grandTotal,
            itemSubtotalsByMember = itemSubtotals.toMap(),
            finalSharesByMember = finalShares
        )
    }

    /**
     * Formats integer paise in Indian Rupee notation (e.g. ₹16,500, ₹5,500, ₹33.34, ₹0).
     */
    fun formatPaiseToRupees(paise: Long): String {
        val sign = if (paise < 0L) "-" else ""
        val absPaise = abs(paise)
        val wholeRupees = absPaise / 100L
        val fractionalPaise = (absPaise % 100L).toInt()

        val formattedWhole = formatIndianGrouping(wholeRupees)
        return if (fractionalPaise == 0) {
            "${sign}₹$formattedWhole"
        } else {
            val paddedPaise = fractionalPaise.toString().padStart(2, '0')
            "${sign}₹$formattedWhole.$paddedPaise"
        }
    }

    fun paiseToPlainRupeeInput(paise: Long): String {
        return BigDecimal(paise).movePointLeft(2).stripTrailingZeros().toPlainString()
    }

    /**
     * Converts integer foreign-currency minor units (1/100) into INR paise using
     * micro-scaled FX rate (`1 foreign unit = fxRateMicros / 1_000_000 INR`), HALF_UP.
     */
    fun convertForeignMinorToPaise(
        originalAmountMinor: Long,
        fxRateMicros: Long
    ): Long {
        require(originalAmountMinor >= 0L) { "Foreign amount cannot be negative." }
        require(fxRateMicros > 0L) { "FX rate must be strictly positive." }
        val num = BigDecimal.valueOf(originalAmountMinor).multiply(BigDecimal.valueOf(fxRateMicros))
        return num.divide(BigDecimal.valueOf(1_000_000L), 0, RoundingMode.HALF_UP).longValueExact()
    }

    fun formatForeignMinor(currencyCode: String, amountMinor: Long): String {
        if (currencyCode.equals("INR", ignoreCase = true)) return formatPaiseToRupees(amountMinor)
        val sign = if (amountMinor < 0L) "-" else ""
        val absVal = abs(amountMinor)
        val whole = absVal / 100L
        val frac = (absVal % 100L).toInt().toString().padStart(2, '0')
        return "$sign${currencyCode.uppercase()} $whole.$frac"
    }

    private fun formatIndianGrouping(number: Long): String {
        val digits = number.toString()
        if (digits.length <= 3) return digits
        val lastThree = digits.takeLast(3)
        val prefix = digits.dropLast(3)
        val groupedPrefix = buildString {
            var i = prefix.length
            while (i > 0) {
                val start = maxOf(0, i - 2)
                if (isNotEmpty()) insert(0, ',')
                insert(0, prefix.substring(start, i))
                i = start
            }
        }
        return "$groupedPrefix,$lastThree"
    }
}
