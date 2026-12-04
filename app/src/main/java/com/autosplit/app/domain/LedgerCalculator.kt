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
     * Computes pairwise net balances relative to [signedInMemberId] from real persisted expenses
     * and CONFIRMED repayments only. AWAITING_CONFIRMATION / NOT_RECEIVED / FAILED repayments
     * never reduce balances, while pending reports remain visible so senders do not pay twice.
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
            if (expense.payerId == signedInMemberId) {
                expense.participantShares.forEach { (participantId, sharePaise) ->
                    if (participantId != signedInMemberId && netOwedToMe.containsKey(participantId)) {
                        netOwedToMe[participantId] = (netOwedToMe[participantId] ?: 0L) + sharePaise
                    }
                }
            } else if (netOwedToMe.containsKey(expense.payerId)) {
                val myShare = expense.participantShares[signedInMemberId] ?: 0L
                if (myShare > 0L) {
                    netOwedToMe[expense.payerId] = (netOwedToMe[expense.payerId] ?: 0L) - myShare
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

        return BalanceSummary(
            youOwe = youOwe.sortedByDescending { it.amountPaise },
            owedToYou = owedToYou.sortedByDescending { it.amountPaise },
            pendingSettlements = pending
        )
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
            when {
                expense.payerId == signedInMemberId -> {
                    val theirShare = expense.participantShares[counterparty.id] ?: 0L
                    if (theirShare > 0L) {
                        netPaise += theirShare
                        contributing += ContributingExpenseItem(expense, netImpactOnMePaise = theirShare)
                    }
                }
                expense.payerId == counterparty.id -> {
                    val myShare = expense.participantShares[signedInMemberId] ?: 0L
                    if (myShare > 0L) {
                        netPaise -= myShare
                        contributing += ContributingExpenseItem(expense, netImpactOnMePaise = -myShare)
                    }
                }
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
