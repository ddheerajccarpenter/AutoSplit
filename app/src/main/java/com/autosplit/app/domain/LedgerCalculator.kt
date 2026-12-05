package com.autosplit.app.domain

import com.autosplit.app.core.time.PeriodFilter
import com.autosplit.app.core.time.SpendingPeriod
import com.autosplit.app.domain.model.ActivityEntry
import com.autosplit.app.domain.model.BalanceSummary
import com.autosplit.app.domain.model.ContributingExpenseItem
import com.autosplit.app.domain.model.CounterpartyBalanceDetail
import com.autosplit.app.domain.model.ExpenseRecord
import com.autosplit.app.domain.model.HouseholdDefaults
import com.autosplit.app.domain.model.Member
import com.autosplit.app.domain.model.MemberBalance
import com.autosplit.app.domain.model.PeriodOverview
import com.autosplit.app.domain.model.RepaymentConfirmationStatus
import com.autosplit.app.domain.model.RepaymentRecord
import com.autosplit.app.domain.model.SimplifiedTransfer
import java.time.Instant
import java.time.ZoneId

object LedgerCalculator {

    fun computePeriodOverview(
        expenses: List<ExpenseRecord>,
        signedInMemberId: String,
        period: SpendingPeriod,
        periodOffset: Int = 0,
        nowMillis: Long = System.currentTimeMillis(),
        timezoneId: String = HouseholdDefaults.TIMEZONE
    ): PeriodOverview {
        val range = PeriodFilter.dateRangeFor(
            period = period,
            periodOffset = periodOffset,
            nowMillis = nowMillis,
            timezoneId = timezoneId
        )
        val filtered = expenses
            .filter { it.purchaseDateIso in range }
            .sortedWith(
                compareByDescending<ExpenseRecord> { it.purchaseDateIso }
                    .thenByDescending { it.createdAtMillis }
                    .thenBy { it.id }
            )

        val roomSpending = filtered.sumOf { it.amountPaise }
        val myShare = filtered.sumOf { it.participantShares[signedInMemberId] ?: 0L }

        return PeriodOverview(
            roomSpendingPaise = roomSpending,
            mySharePaise = myShare,
            recentExpenses = filtered,
            periodLabel = range.displayLabel
        )
    }

    fun computeActivity(
        expenses: List<ExpenseRecord>,
        repayments: List<RepaymentRecord>,
        timezoneId: String = HouseholdDefaults.TIMEZONE
    ): List<ActivityEntry> {
        val zone = runCatching { ZoneId.of(timezoneId) }
            .getOrElse { ZoneId.of(HouseholdDefaults.TIMEZONE) }
        val items = buildList(expenses.size + repayments.size) {
            expenses.forEach { add(ActivityEntry.Purchase(it)) }
            repayments.forEach { add(ActivityEntry.Repayment(it)) }
        }
        return items.sortedWith(
            compareByDescending<ActivityEntry> { entry ->
                when (entry) {
                    is ActivityEntry.Purchase -> entry.expense.purchaseDateIso
                    is ActivityEntry.Repayment -> Instant.ofEpochMilli(entry.repayment.createdAtMillis)
                        .atZone(zone)
                        .toLocalDate()
                        .toString()
                }
            }
                .thenByDescending { it.createdAtMillis }
                .thenBy { it.id }
        )
    }

    /**
     * Resolves an expense (single or multi-payer) into deterministic pairwise debt edges
     * `(debtorId, creditorId) -> amountPaise`.
     * For single-payer expenses, every non-payer participant owes their share directly to the payer.
     * For multi-payer expenses, members with `paid < share` settle deterministically with members with `paid > share`.
     */
    internal fun computeExpensePairwiseEdges(expense: ExpenseRecord): List<Triple<String, String, Long>> {
        val payers = expense.effectivePayerContributions()
        if (payers.size == 1) {
            val solePayer = payers.keys.first()
            return expense.participantShares.entries
                .filter { (uid, share) -> uid != solePayer && share > 0L }
                .sortedBy { it.key }
                .map { (uid, share) -> Triple(uid, solePayer, share) }
        }

        val allIds = (payers.keys + expense.participantShares.keys).sorted()
        val debtors = mutableListOf<Pair<String, Long>>()
        val creditors = mutableListOf<Pair<String, Long>>()
        allIds.forEach { uid ->
            val net = (payers[uid] ?: 0L) - (expense.participantShares[uid] ?: 0L)
            when {
                net < 0L -> debtors += uid to (-net)
                net > 0L -> creditors += uid to net
            }
        }

        val edges = mutableListOf<Triple<String, String, Long>>()
        var di = 0
        var ci = 0
        var dRem = debtors.getOrNull(0)?.second ?: 0L
        var cRem = creditors.getOrNull(0)?.second ?: 0L

        while (di < debtors.size && ci < creditors.size) {
            val transfer = minOf(dRem, cRem)
            if (transfer > 0L) {
                edges += Triple(debtors[di].first, creditors[ci].first, transfer)
            }
            dRem -= transfer
            cRem -= transfer
            if (dRem == 0L) {
                di++
                dRem = debtors.getOrNull(di)?.second ?: 0L
            }
            if (cRem == 0L) {
                ci++
                cRem = creditors.getOrNull(ci)?.second ?: 0L
            }
        }
        return edges
    }

    /**
     * Computes pairwise net balances relative to [signedInMemberId] from real persisted expenses
     * and CONFIRMED repayments only, plus an optional minimum-transfer simplified settlement plan.
     */
    fun computeBalances(
        members: List<Member>,
        signedInMemberId: String,
        expenses: List<ExpenseRecord>,
        repayments: List<RepaymentRecord>
    ): BalanceSummary {
        val netOwedToMe = members
            .filter { it.id != signedInMemberId }
            .associate { it.id to 0L }
            .toMutableMap()

        expenses.forEach { expense ->
            computeExpensePairwiseEdges(expense).forEach { (debtorId, creditorId, amount) ->
                when {
                    creditorId == signedInMemberId && netOwedToMe.containsKey(debtorId) -> {
                        netOwedToMe[debtorId] = (netOwedToMe[debtorId] ?: 0L) + amount
                    }
                    debtorId == signedInMemberId && netOwedToMe.containsKey(creditorId) -> {
                        netOwedToMe[creditorId] = (netOwedToMe[creditorId] ?: 0L) - amount
                    }
                }
            }
        }

        repayments.forEach { repayment ->
            if (repayment.confirmationStatus != RepaymentConfirmationStatus.CONFIRMED) return@forEach
            when {
                repayment.fromMemberId == signedInMemberId && netOwedToMe.containsKey(repayment.toMemberId) -> {
                    netOwedToMe[repayment.toMemberId] =
                        (netOwedToMe[repayment.toMemberId] ?: 0L) + repayment.amountPaise
                }
                repayment.toMemberId == signedInMemberId && netOwedToMe.containsKey(repayment.fromMemberId) -> {
                    netOwedToMe[repayment.fromMemberId] =
                        (netOwedToMe[repayment.fromMemberId] ?: 0L) - repayment.amountPaise
                }
            }
        }

        val memberById = members.associateBy { it.id }
        val youOwe = mutableListOf<MemberBalance>()
        val owedToYou = mutableListOf<MemberBalance>()

        netOwedToMe.forEach { (otherId, netPaise) ->
            val member = memberById[otherId] ?: return@forEach
            when {
                netPaise < 0L -> youOwe += MemberBalance(member = member, amountPaise = -netPaise)
                netPaise > 0L -> owedToYou += MemberBalance(member = member, amountPaise = netPaise)
            }
        }

        val pending = repayments.filter {
            it.confirmationStatus == RepaymentConfirmationStatus.AWAITING_CONFIRMATION &&
                (it.fromMemberId == signedInMemberId || it.toMemberId == signedInMemberId)
        }.sortedByDescending { it.createdAtMillis }

        val simplified = computeSimplifiedDebts(members, expenses, repayments)

        return BalanceSummary(
            youOwe = youOwe.sortedByDescending { it.amountPaise },
            owedToYou = owedToYou.sortedByDescending { it.amountPaise },
            pendingSettlements = pending,
            simplifiedTransfers = simplified
        )
    }

    /**
     * Computes an optional minimum-transfer settlement plan across all [members]
     * while preserving every member's exact net balance from [expenses] and CONFIRMED [repayments].
     */
    fun computeSimplifiedDebts(
        members: List<Member>,
        expenses: List<ExpenseRecord>,
        repayments: List<RepaymentRecord>
    ): List<SimplifiedTransfer> {
        val memberById = members.associateBy { it.id }
        val netByMember = members.associate { it.id to 0L }.toMutableMap()

        expenses.forEach { expense ->
            computeExpensePairwiseEdges(expense).forEach { (debtorId, creditorId, amount) ->
                if (debtorId in netByMember && creditorId in netByMember) {
                    netByMember[debtorId] = (netByMember[debtorId] ?: 0L) - amount
                    netByMember[creditorId] = (netByMember[creditorId] ?: 0L) + amount
                }
            }
        }

        repayments.forEach { rep ->
            if (rep.confirmationStatus != RepaymentConfirmationStatus.CONFIRMED) return@forEach
            if (rep.fromMemberId in netByMember && rep.toMemberId in netByMember) {
                netByMember[rep.fromMemberId] = (netByMember[rep.fromMemberId] ?: 0L) + rep.amountPaise
                netByMember[rep.toMemberId] = (netByMember[rep.toMemberId] ?: 0L) - rep.amountPaise
            }
        }

        val debtors = netByMember.entries
            .filter { it.value < 0L }
            .map { it.key to (-it.value) }
            .sortedWith(compareByDescending<Pair<String, Long>> { it.second }.thenBy { it.first })
            .toMutableList()
        val creditors = netByMember.entries
            .filter { it.value > 0L }
            .map { it.key to it.value }
            .sortedWith(compareByDescending<Pair<String, Long>> { it.second }.thenBy { it.first })
            .toMutableList()

        val transfers = mutableListOf<SimplifiedTransfer>()
        var di = 0
        var ci = 0
        while (di < debtors.size && ci < creditors.size) {
            val (debtorId, debtAmt) = debtors[di]
            val (creditorId, creditAmt) = creditors[ci]
            val transfer = minOf(debtAmt, creditAmt)
            if (transfer > 0L) {
                val fromM = memberById[debtorId]
                val toM = memberById[creditorId]
                if (fromM != null && toM != null) {
                    transfers += SimplifiedTransfer(fromM, toM, transfer)
                }
            }
            val nextDebt = debtAmt - transfer
            val nextCredit = creditAmt - transfer
            if (nextDebt == 0L) di++ else debtors[di] = debtorId to nextDebt
            if (nextCredit == 0L) ci++ else creditors[ci] = creditorId to nextCredit
        }
        return transfers
    }

    fun computeCounterpartyDetail(
        counterparty: Member,
        signedInMemberId: String,
        expenses: List<ExpenseRecord>,
        repayments: List<RepaymentRecord>
    ): CounterpartyBalanceDetail {
        var netPaise = 0L
        val contributing = mutableListOf<ContributingExpenseItem>()

        expenses.sortedByDescending { it.purchaseDateIso }.forEach { expense ->
            var expenseImpact = 0L
            computeExpensePairwiseEdges(expense).forEach { (debtorId, creditorId, amount) ->
                when {
                    creditorId == signedInMemberId && debtorId == counterparty.id -> expenseImpact += amount
                    debtorId == signedInMemberId && creditorId == counterparty.id -> expenseImpact -= amount
                }
            }
            if (expenseImpact != 0L) {
                netPaise += expenseImpact
                contributing += ContributingExpenseItem(expense, netImpactOnMePaise = expenseImpact)
            }
        }

        val relevantRepayments = repayments.filter {
            (it.fromMemberId == signedInMemberId && it.toMemberId == counterparty.id) ||
                (it.fromMemberId == counterparty.id && it.toMemberId == signedInMemberId)
        }.sortedByDescending { it.createdAtMillis }

        relevantRepayments.forEach { rep ->
            if (rep.confirmationStatus == RepaymentConfirmationStatus.CONFIRMED) {
                if (rep.fromMemberId == signedInMemberId) {
                    netPaise += rep.amountPaise
                } else {
                    netPaise -= rep.amountPaise
                }
            }
        }

        return CounterpartyBalanceDetail(
            counterparty = counterparty,
            netBalancePaise = netPaise,
            contributingPurchases = contributing,
            pendingSettlements = relevantRepayments.filter {
                it.confirmationStatus == RepaymentConfirmationStatus.AWAITING_CONFIRMATION
            },
            confirmedRepayments = relevantRepayments.filter {
                it.confirmationStatus == RepaymentConfirmationStatus.CONFIRMED
            }
        )
    }
}
