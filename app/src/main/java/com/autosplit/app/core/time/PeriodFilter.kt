package com.autosplit.app.core.time

import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

enum class SpendingPeriod(val label: String) {
    DAY("Day"),
    WEEK("Week"),
    MONTH("Month")
}

data class PeriodRange(
    val startInclusiveMillis: Long,
    val endExclusiveMillis: Long
) {
    operator fun contains(timestampMillis: Long): Boolean {
        return timestampMillis >= startInclusiveMillis && timestampMillis < endExclusiveMillis
    }
}

object PeriodFilter {

    fun rangeFor(
        period: SpendingPeriod,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): PeriodRange {
        val localDate = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate()
        val startDate = when (period) {
            SpendingPeriod.DAY -> localDate
            SpendingPeriod.WEEK -> localDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            SpendingPeriod.MONTH -> localDate.withDayOfMonth(1)
        }
        val endDate = when (period) {
            SpendingPeriod.DAY -> startDate.plusDays(1)
            SpendingPeriod.WEEK -> startDate.plusWeeks(1)
            SpendingPeriod.MONTH -> startDate.plusMonths(1)
        }
        return PeriodRange(
            startInclusiveMillis = startDate.atStartOfDay(zoneId).toInstant().toEpochMilli(),
            endExclusiveMillis = endDate.atStartOfDay(zoneId).toInstant().toEpochMilli()
        )
    }
}
