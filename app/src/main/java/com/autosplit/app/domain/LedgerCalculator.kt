package com.autosplit.app.domain

import com.autosplit.app.core.time.PeriodFilter
import com.autosplit.app.core.time.SpendingPeriod
import com.autosplit.app.domain.model.ActivityEntry
import com.autosplit.app.domain.model.BalanceSummary
import com.autosplit.app.domain.model.ExpenseRecord
import com.autosplit.app.domain.model.Member
import com.autosplit.app.domain.model.MemberBalance
import com.autosplit.app.domain.model.PeriodOverview
import com.autosplit.app.domain.model.RepaymentConfirmationStatus
import com.autosplit.app.domain.model.RepaymentRecord
import java.time.ZoneId

object LedgerCalculator {

    fun computePeriodOverview(
        expenses: List<ExpenseRecord>,
        signedInMemberId: String,
        period: SpendingPeriod,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): PeriodOverview {
        val range = PeriodFilter.rangeFor(period = period, nowMillis = nowMillis, zoneId = zoneId)
        val filtered = expenses
            .filter { it.createdAtMillis in range }
            .sortedByDescending { it.createdAtMillis }

        val roomSpending = filtered.sumOf { it.amountPaise }
        val myShare = filtered.sumOf { it.participantShares[signedInMemberId] ?: 0L }

        return PeriodOverview(
            roomSpendingPaise = roomSpending,
            mySharePaise = myShare,
            recentExpenses = filtered
        )
    }

    fun computeActivity(
        expenses: List<ExpenseRecord>,
        repayments: List<RepaymentRecord>
    ): List<ActivityEntry> {
        val items = buildList(expenses.size + repayments.size) {
            expenses.forEach { add(ActivityEntry.Purchase(it)) }
            repayments.forEach { add(ActivityEntry.Repayment(it)) }
        }
        return items.sortedByDescending { it.createdAtMillis }
    }

    /**
     * Computes pairwise net balances relative to [signedInMemberId] from real persisted expenses
     * and CONFIRMED repayments only. Pending/failed repayments never reduce balances.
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

        return BalanceSummary(
            youOwe = youOwe.sortedByDescending { it.amountPaise },
            owedToYou = owedToYou.sortedByDescending { it.amountPaise }
        )
    }
}
