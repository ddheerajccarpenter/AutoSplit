package com.autosplit.app.core.currency

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs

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

        val count = distinctSortedIds.size.toLong()
        val baseShare = totalPaise / count
        val remainder = (totalPaise % count).toInt()

        return buildMap(distinctSortedIds.size) {
            distinctSortedIds.forEachIndexed { index, memberId ->
                val extra = if (index < remainder) 1L else 0L
                put(memberId, baseShare + extra)
            }
        }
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
