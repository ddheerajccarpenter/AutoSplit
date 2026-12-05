package com.autosplit.app.domain

import com.autosplit.app.core.currency.PaiseMath
import com.autosplit.app.domain.model.BillOccurrenceRecord
import com.autosplit.app.domain.model.BudgetRecord
import com.autosplit.app.domain.model.ExpenseRecord
import com.autosplit.app.domain.model.GroupRecord
import com.autosplit.app.domain.model.Member
import com.autosplit.app.domain.model.MealPollVoteRecord
import com.autosplit.app.domain.model.MealSlot
import com.autosplit.app.domain.model.PersonalTxnRecord
import com.autosplit.app.domain.model.RecurringBillRecord
import com.autosplit.app.domain.model.RecurringCadence
import com.autosplit.app.domain.model.RepaymentConfirmationStatus
import com.autosplit.app.domain.model.RepaymentRecord
import com.autosplit.app.domain.model.TransactionDirection
import com.autosplit.app.domain.model.TripPoolTxnRecord
import com.autosplit.app.domain.model.TripPoolTxnType
import java.nio.charset.StandardCharsets
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import java.util.UUID

data class TripPoolSummary(
    val groupId: String,
    val totalContributedPaise: Long,
    val totalSpentFromPoolPaise: Long,
    val remainingPoolPaise: Long,
    val contributionsByMember: Map<String, Long>,
    val netReconciliationByMember: Map<String, Long> // positive = owed back from remaining/shortfall, negative = owes to settle
)

data class CategoryBudgetProgress(
    val category: String,
    val limitPaise: Long,
    val spentPaise: Long,
    val remainingPaise: Long
)

data class PersonalFinanceSummary(
    val monthKey: String,
    val privateIncomePaise: Long,
    val privateOutflowPaise: Long,
    val paidUpfrontSharedPaise: Long,
    val myActualSharedSharePaise: Long,
    val receivedBackRepaymentsPaise: Long,
    val stillOwedToRoommatesPaise: Long,
    val overallBudgetLimitPaise: Long?,
    val overallBudgetSpentPaise: Long,
    val overallBudgetRemainingPaise: Long?,
    val categoryBudgets: List<CategoryBudgetProgress>
)

data class MealSlotHeadcount(
    val slot: MealSlot,
    val attendingMembers: List<Member>,
    val headcount: Int
)

data class ParsedSearchFilters(
    val textQuery: String = "",
    val merchantFilter: String? = null,
    val paidByMemberId: String? = null,
    val participantMemberId: String? = null,
    val groupId: String? = null,
    val categoryFilter: String? = null,
    val minAmountPaise: Long? = null,
    val maxAmountPaise: Long? = null,
    val startDateIso: String? = null,
    val endDateIso: String? = null
)

data class AnalyticsCategoryRow(
    val category: String,
    val totalBillValuePaise: Long,
    val mySharePaise: Long,
    val paidUpfrontPaise: Long,
    val expenseIds: List<String>
)

data class AnalyticsContributorRow(
    val member: Member,
    val paidUpfrontPaise: Long,
    val actualSharePaise: Long,
    val netContributionPaise: Long,
    val expenseIds: List<String>
)

data class AnalyticsMonthTrend(
    val monthKey: String,
    val totalBillValuePaise: Long,
    val mySharePaise: Long,
    val paidUpfrontPaise: Long,
    val expenseIds: List<String>
)

data class AnalyticsSummary(
    val totalBillValuePaise: Long,
    val myActualSharePaise: Long,
    val paidUpfrontPaise: Long,
    val repaymentsMadeConfirmedPaise: Long,
    val repaymentsReceivedConfirmedPaise: Long,
    val byCategory: List<AnalyticsCategoryRow>,
    val byContributor: List<AnalyticsContributorRow>,
    val monthlyTrends: List<AnalyticsMonthTrend>
)

object WorkspaceCalculators {

    fun computeNextDueDateIso(
        currentDueDateIso: String,
        cadence: RecurringCadence,
        customIntervalDays: Int
    ): String {
        val current = runCatching { LocalDate.parse(currentDueDateIso) }.getOrElse { LocalDate.now() }
        return when (cadence) {
            RecurringCadence.MONTHLY -> current.plusMonths(1).toString()
            RecurringCadence.WEEKLY -> current.plusWeeks(1).toString()
            RecurringCadence.CUSTOM_DAYS -> current.plusDays(customIntervalDays.coerceAtLeast(1).toLong()).toString()
        }
    }

    fun occurrenceKeyForDueDate(cadence: RecurringCadence, dueDateIso: String): String {
        val date = runCatching { LocalDate.parse(dueDateIso) }.getOrElse { LocalDate.now() }
        return when (cadence) {
            RecurringCadence.MONTHLY -> "${date.year}-${date.monthValue.toString().padStart(2, '0')}"
            RecurringCadence.WEEKLY, RecurringCadence.CUSTOM_DAYS -> date.toString()
        }
    }

    fun deterministicOccurrenceOperationId(billId: String, occurrenceKey: String): String {
        return UUID.nameUUIDFromBytes("bill_occ:$billId:$occurrenceKey".toByteArray(StandardCharsets.UTF_8)).toString()
    }

    fun computeMealHeadcounts(
        pollDateIso: String,
        members: List<Member>,
        votes: List<MealPollVoteRecord>
    ): List<MealSlotHeadcount> {
        val membersById = members.associateBy { it.id }
        return MealSlot.entries.map { slot ->
            val attendingIds = votes
                .filter { it.pollDateIso == pollDateIso && it.slot == slot && it.attending }
                .map { it.memberId }
                .distinct()
            val attendingMembers = attendingIds.mapNotNull { membersById[it] }
            MealSlotHeadcount(slot = slot, attendingMembers = attendingMembers, headcount = attendingMembers.size)
        }
    }

    /**
     * Pool contributions are transfers into the pool and NOT trip spending.
     * Spending is counted strictly when POOL_SPEND transactions occur (or pool expenses).
     * End-of-trip reconciliation splits total spending equally across participating contributors.
     */
    fun computeTripPoolSummary(
        groupId: String,
        memberIds: List<String>,
        txns: List<TripPoolTxnRecord>
    ): TripPoolSummary {
        val groupTxns = txns.filter { it.groupId == groupId }
        val contributions = groupTxns.filter { it.type == TripPoolTxnType.CONTRIBUTION }
        val spends = groupTxns.filter { it.type == TripPoolTxnType.POOL_SPEND }

        val totalContributed = contributions.sumOf { it.amountPaise }
        val totalSpent = spends.sumOf { it.amountPaise }
        val remaining = totalContributed - totalSpent

        val contribByMember = linkedMapOf<String, Long>()
        val participants = (memberIds + groupTxns.map { it.memberId }).distinct().sorted()
        participants.forEach { contribByMember[it] = 0L }
        contributions.forEach { tx ->
            contribByMember[tx.memberId] = (contribByMember[tx.memberId] ?: 0L) + tx.amountPaise
        }

        val fairShares = if (totalSpent > 0L && participants.isNotEmpty()) {
            PaiseMath.splitEquallyInPaise(totalSpent, participants)
        } else {
            emptyMap()
        }

        // Net reconciliation = Contributed - FairShare (positive = receives back at end of trip; negative = owes shortfall)
        val netByMember = participants.associateWith { mId ->
            (contribByMember[mId] ?: 0L) - (fairShares[mId] ?: 0L)
        }

        return TripPoolSummary(
            groupId = groupId,
            totalContributedPaise = totalContributed,
            totalSpentFromPoolPaise = totalSpent,
            remainingPoolPaise = remaining,
            contributionsByMember = contribByMember,
            netReconciliationByMember = netByMember
        )
    }

    fun computePersonalFinanceSummary(
        signedInMemberId: String,
        monthKey: String,
        personalTxns: List<PersonalTxnRecord>,
        sharedExpenses: List<ExpenseRecord>,
        repayments: List<RepaymentRecord>,
        budgets: List<BudgetRecord>
    ): PersonalFinanceSummary {
        val monthPersonal = personalTxns.filter { it.txnDateIso.startsWith(monthKey) }
        val privateIncome = monthPersonal
            .filter { it.direction == TransactionDirection.CREDIT }
            .sumOf { it.amountPaise }
        val privateOutflow = monthPersonal
            .filter { it.direction == TransactionDirection.DEBIT }
            .sumOf { it.amountPaise }

        val monthShared = sharedExpenses.filter { it.purchaseDateIso.startsWith(monthKey) }
        val paidUpfrontShared = monthShared.sumOf { it.effectivePayerContributions()[signedInMemberId] ?: 0L }
        val myActualSharedShare = monthShared.sumOf { it.participantShares[signedInMemberId] ?: 0L }

        val confirmedReceivedBack = repayments.filter {
            it.toMemberId == signedInMemberId && it.confirmationStatus == RepaymentConfirmationStatus.CONFIRMED
        }.sumOf { it.amountPaise }

        val balances = LedgerCalculator.computeBalances(signedInMemberId, sharedExpenses, repayments)
        val stillOwed = balances.filterValues { it < 0L }.values.sumOf { -it }

        // Budgets compare against owner's actual consumption (personal debits + shared expense shares)
        val spendByCategory = linkedMapOf<String, Long>()
        monthPersonal.filter { it.direction == TransactionDirection.DEBIT }.forEach { tx ->
            val cat = tx.category.ifBlank { "General" }
            spendByCategory[cat] = (spendByCategory[cat] ?: 0L) + tx.amountPaise
        }
        monthShared.forEach { exp ->
            val share = exp.participantShares[signedInMemberId] ?: 0L
            if (share > 0L) {
                val cat = exp.category.ifBlank { "General" }
                spendByCategory[cat] = (spendByCategory[cat] ?: 0L) + share
            }
        }
        val totalConsumption = spendByCategory.values.sum()

        val monthBudgets = budgets.filter { it.monthKey == monthKey }
        val overallLimit = monthBudgets.firstOrNull { it.category.equals("OVERALL", ignoreCase = true) }?.limitPaise
        val categoryRows = monthBudgets
            .filter { !it.category.equals("OVERALL", ignoreCase = true) }
            .map { b ->
                val spent = spendByCategory.entries
                    .firstOrNull { it.key.equals(b.category, ignoreCase = true) }?.value ?: 0L
                CategoryBudgetProgress(
                    category = b.category,
                    limitPaise = b.limitPaise,
                    spentPaise = spent,
                    remainingPaise = b.limitPaise - spent
                )
            }

        return PersonalFinanceSummary(
            monthKey = monthKey,
            privateIncomePaise = privateIncome,
            privateOutflowPaise = privateOutflow,
            paidUpfrontSharedPaise = paidUpfrontShared,
            myActualSharedSharePaise = myActualSharedShare,
            receivedBackRepaymentsPaise = confirmedReceivedBack,
            stillOwedToRoommatesPaise = stillOwed,
            overallBudgetLimitPaise = overallLimit,
            overallBudgetSpentPaise = totalConsumption,
            overallBudgetRemainingPaise = overallLimit?.let { it - totalConsumption },
            categoryBudgets = categoryRows
        )
    }

    /**
     * Parses natural-language search phrases (e.g. "groceries I paid for last month",
     * "swiggy over 500 last week") into structured, editable filter chips.
     */
    fun parseNaturalLanguageQuery(
        rawQuery: String,
        signedInMemberId: String,
        members: List<Member>,
        groups: List<GroupRecord>,
        knownCategories: List<String>,
        today: LocalDate = LocalDate.now()
    ): ParsedSearchFilters {
        var remaining = rawQuery.trim()
        if (remaining.isBlank()) return ParsedSearchFilters()
        val lower = remaining.lowercase(Locale.ROOT)

        var startDate: String? = null
        var endDate: String? = null
        when {
            lower.contains("last month") -> {
                val ym = YearMonth.from(today).minusMonths(1)
                startDate = ym.atDay(1).toString()
                endDate = ym.atEndOfMonth().toString()
                remaining = remaining.replace(Regex("last\\s+month", RegexOption.IGNORE_CASE), " ")
            }
            lower.contains("this month") -> {
                val ym = YearMonth.from(today)
                startDate = ym.atDay(1).toString()
                endDate = ym.atEndOfMonth().toString()
                remaining = remaining.replace(Regex("this\\s+month", RegexOption.IGNORE_CASE), " ")
            }
            lower.contains("last week") -> {
                val thisMon = today.with(DayOfWeek.MONDAY)
                startDate = thisMon.minusWeeks(1).toString()
                endDate = thisMon.minusDays(1).toString()
                remaining = remaining.replace(Regex("last\\s+week", RegexOption.IGNORE_CASE), " ")
            }
            lower.contains("this week") -> {
                startDate = today.with(DayOfWeek.MONDAY).toString()
                endDate = today.toString()
                remaining = remaining.replace(Regex("this\\s+week", RegexOption.IGNORE_CASE), " ")
            }
            lower.contains("today") -> {
                startDate = today.toString()
                endDate = today.toString()
                remaining = remaining.replace(Regex("\\btoday\\b", RegexOption.IGNORE_CASE), " ")
            }
        }

        var paidById: String? = null
        if (Regex("\\bi paid(\\s+for)?\\b", RegexOption.IGNORE_CASE).containsMatchIn(lower) ||
            lower.contains("paid by me")
        ) {
            paidById = signedInMemberId
            remaining = remaining
                .replace(Regex("\\bi paid(\\s+for)?\\b", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("paid by me", RegexOption.IGNORE_CASE), " ")
        } else {
            for (m in members) {
                val firstName = m.displayName.split(" ").first()
                if (firstName.length >= 2 &&
                    Regex("\\bpaid by\\s+${Regex.escape(firstName)}\\b", RegexOption.IGNORE_CASE).containsMatchIn(lower)
                ) {
                    paidById = m.id
                    remaining = remaining.replace(
                        Regex("\\bpaid by\\s+${Regex.escape(firstName)}\\b", RegexOption.IGNORE_CASE),
                        " "
                    )
                    break
                }
            }
        }

        var minAmount: Long? = null
        var maxAmount: Long? = null
        Regex("(?:over|above|>=?)\\s*₹?(\\d+(?:\\.\\d{1,2})?)", RegexOption.IGNORE_CASE).find(remaining)?.let { m ->
            minAmount = PaiseMath.parseRupeesToPaise(m.groupValues[1])
            remaining = remaining.replace(m.value, " ")
        }
        Regex("(?:under|below|<=?)\\s*₹?(\\d+(?:\\.\\d{1,2})?)", RegexOption.IGNORE_CASE).find(remaining)?.let { m ->
            maxAmount = PaiseMath.parseRupeesToPaise(m.groupValues[1])
            remaining = remaining.replace(m.value, " ")
        }

        var matchedCat: String? = null
        for (cat in knownCategories) {
            if (cat.length >= 3 && Regex("\\b${Regex.escape(cat)}\\b", RegexOption.IGNORE_CASE).containsMatchIn(remaining)) {
                matchedCat = cat
                remaining = remaining.replace(Regex("\\b${Regex.escape(cat)}\\b", RegexOption.IGNORE_CASE), " ")
                break
            }
        }

        var matchedGroupId: String? = null
        for (g in groups) {
            if (g.name.length >= 3 && remaining.contains(g.name, ignoreCase = true)) {
                matchedGroupId = g.id
                remaining = remaining.replace(Regex(Regex.escape(g.name), RegexOption.IGNORE_CASE), " ")
                break
            }
        }

        val cleanedText = remaining
            .replace(Regex("\\b(for|from|in|on|during)\\b", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        return ParsedSearchFilters(
            textQuery = cleanedText,
            paidByMemberId = paidById,
            groupId = matchedGroupId,
            categoryFilter = matchedCat,
            minAmountPaise = minAmount,
            maxAmountPaise = maxAmount,
            startDateIso = startDate,
            endDateIso = endDate
        )
    }

    fun filterExpenses(
        expenses: List<ExpenseRecord>,
        filters: ParsedSearchFilters
    ): List<ExpenseRecord> {
        return expenses.filter { exp ->
            val q = filters.textQuery.trim()
            val textMatch = q.isBlank() ||
                exp.description.contains(q, ignoreCase = true) ||
                (exp.merchant?.contains(q, ignoreCase = true) == true) ||
                (exp.notes?.contains(q, ignoreCase = true) == true) ||
                exp.category.contains(q, ignoreCase = true)
            val merchantMatch = filters.merchantFilter.isNullOrBlank() ||
                (exp.merchant?.contains(filters.merchantFilter, ignoreCase = true) == true) ||
                exp.description.contains(filters.merchantFilter, ignoreCase = true)
            val paidMatch = filters.paidByMemberId == null ||
                exp.effectivePayerContributions().containsKey(filters.paidByMemberId)
            val partMatch = filters.participantMemberId == null ||
                exp.participantShares.containsKey(filters.participantMemberId)
            val groupMatch = filters.groupId == null || exp.groupId == filters.groupId
            val catMatch = filters.categoryFilter.isNullOrBlank() ||
                exp.category.equals(filters.categoryFilter, ignoreCase = true)
            val minMatch = filters.minAmountPaise == null || exp.amountPaise >= filters.minAmountPaise
            val maxMatch = filters.maxAmountPaise == null || exp.amountPaise <= filters.maxAmountPaise
            val startMatch = filters.startDateIso.isNullOrBlank() || exp.purchaseDateIso >= filters.startDateIso
            val endMatch = filters.endDateIso.isNullOrBlank() || exp.purchaseDateIso <= filters.endDateIso

            textMatch && merchantMatch && paidMatch && partMatch && groupMatch && catMatch &&
                minMatch && maxMatch && startMatch && endMatch
        }
    }

    fun computeAnalyticsSummary(
        signedInMemberId: String,
        members: List<Member>,
        expenses: List<ExpenseRecord>,
        repayments: List<RepaymentRecord>
    ): AnalyticsSummary {
        val totalBill = expenses.sumOf { it.amountPaise }
        val myShare = expenses.sumOf { it.participantShares[signedInMemberId] ?: 0L }
        val paidUpfront = expenses.sumOf { it.effectivePayerContributions()[signedInMemberId] ?: 0L }
        val repaidOut = repayments.filter {
            it.fromMemberId == signedInMemberId && it.confirmationStatus == RepaymentConfirmationStatus.CONFIRMED
        }.sumOf { it.amountPaise }
        val repaidIn = repayments.filter {
            it.toMemberId == signedInMemberId && it.confirmationStatus == RepaymentConfirmationStatus.CONFIRMED
        }.sumOf { it.amountPaise }

        val catMap = expenses.groupBy { it.category.ifBlank { "General" } }
        val byCat = catMap.entries.map { (cat, list) ->
            AnalyticsCategoryRow(
                category = cat,
                totalBillValuePaise = list.sumOf { it.amountPaise },
                mySharePaise = list.sumOf { it.participantShares[signedInMemberId] ?: 0L },
                paidUpfrontPaise = list.sumOf { it.effectivePayerContributions()[signedInMemberId] ?: 0L },
                expenseIds = list.map { it.id }
            )
        }.sortedByDescending { it.totalBillValuePaise }

        val byContributor = members.map { m ->
            val paid = expenses.sumOf { it.effectivePayerContributions()[m.id] ?: 0L }
            val share = expenses.sumOf { it.participantShares[m.id] ?: 0L }
            val ids = expenses.filter {
                (it.effectivePayerContributions()[m.id] ?: 0L) > 0L || (it.participantShares[m.id] ?: 0L) > 0L
            }.map { it.id }
            AnalyticsContributorRow(
                member = m,
                paidUpfrontPaise = paid,
                actualSharePaise = share,
                netContributionPaise = paid - share,
                expenseIds = ids
            )
        }

        val monthMap = expenses.groupBy { it.purchaseDateIso.take(7) }
        val byMonth = monthMap.entries
            .sortedBy { it.key }
            .map { (ym, list) ->
                AnalyticsMonthTrend(
                    monthKey = ym,
                    totalBillValuePaise = list.sumOf { it.amountPaise },
                    mySharePaise = list.sumOf { it.participantShares[signedInMemberId] ?: 0L },
                    paidUpfrontPaise = list.sumOf { it.effectivePayerContributions()[signedInMemberId] ?: 0L },
                    expenseIds = list.map { it.id }
                )
            }

        return AnalyticsSummary(
            totalBillValuePaise = totalBill,
            myActualSharePaise = myShare,
            paidUpfrontPaise = paidUpfront,
            repaymentsMadeConfirmedPaise = repaidOut,
            repaymentsReceivedConfirmedPaise = repaidIn,
            byCategory = byCat,
            byContributor = byContributor,
            monthlyTrends = byMonth
        )
    }
}
