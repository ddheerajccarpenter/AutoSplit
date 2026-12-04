package com.autosplit.app.core.time

import com.autosplit.app.domain.model.HouseholdDefaults
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

enum class SpendingPeriod(val label: String) {
    DAY("Day"),
    WEEK("Week"),
    MONTH("Month")
}

data class DatePeriodRange(
    val startInclusive: LocalDate,
    val endExclusive: LocalDate,
    val displayLabel: String
) {
    operator fun contains(purchaseDateIso: String): Boolean {
        val date = runCatching { LocalDate.parse(purchaseDateIso) }.getOrNull() ?: return false
        return !date.isBefore(startInclusive) && date.isBefore(endExclusive)
    }
}

object PeriodFilter {

    private val dayFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault())
    private val shortDayFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())
    private val monthFormatter = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())

    fun householdZone(timezoneId: String = HouseholdDefaults.TIMEZONE): ZoneId {
        return runCatching { ZoneId.of(timezoneId) }.getOrElse { ZoneId.of(HouseholdDefaults.TIMEZONE) }
    }

    fun todayInHousehold(
        nowMillis: Long = System.currentTimeMillis(),
        timezoneId: String = HouseholdDefaults.TIMEZONE
    ): LocalDate {
        return Instant.ofEpochMilli(nowMillis).atZone(householdZone(timezoneId)).toLocalDate()
    }

    fun currentYearMonth(
        nowMillis: Long = System.currentTimeMillis(),
        timezoneId: String = HouseholdDefaults.TIMEZONE
    ): String {
        val today = todayInHousehold(nowMillis, timezoneId)
        return YearMonth.from(today).toString()
    }

    fun dateRangeFor(
        period: SpendingPeriod,
        periodOffset: Int = 0,
        nowMillis: Long = System.currentTimeMillis(),
        timezoneId: String = HouseholdDefaults.TIMEZONE
    ): DatePeriodRange {
        val today = todayInHousehold(nowMillis, timezoneId)
        return when (period) {
            SpendingPeriod.DAY -> {
                val target = today.plusDays(periodOffset.toLong())
                val label = when (periodOffset) {
                    0 -> "Today · ${target.format(dayFormatter)}"
                    -1 -> "Yesterday · ${target.format(dayFormatter)}"
                    else -> target.format(dayFormatter)
                }
                DatePeriodRange(target, target.plusDays(1), label)
            }
            SpendingPeriod.WEEK -> {
                val start = today
                    .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                    .plusWeeks(periodOffset.toLong())
                val end = start.plusWeeks(1)
                val label = when (periodOffset) {
                    0 -> "This week"
                    -1 -> "Last week"
                    else -> "${start.format(shortDayFormatter)} – ${end.minusDays(1).format(shortDayFormatter)}"
                }
                DatePeriodRange(start, end, label)
            }
            SpendingPeriod.MONTH -> {
                val start = today.withDayOfMonth(1).plusMonths(periodOffset.toLong())
                val end = start.plusMonths(1)
                val label = if (periodOffset == 0) {
                    start.format(monthFormatter)
                } else {
                    start.format(monthFormatter)
                }
                DatePeriodRange(start, end, label)
            }
        }
    }
}
