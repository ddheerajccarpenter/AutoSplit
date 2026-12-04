package com.autosplit.app.ui.balances

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.autosplit.app.core.currency.PaiseMath
import com.autosplit.app.core.ui.FaIcon
import com.autosplit.app.core.ui.FaSolidIcon
import com.autosplit.app.core.ui.LedgerErrorCard
import com.autosplit.app.core.ui.SpringButton
import com.autosplit.app.core.ui.SpringOutlinedButton
import com.autosplit.app.data.remote.CashfreeOrderSession
import com.autosplit.app.data.remote.RemoteResult
import com.autosplit.app.domain.model.LoadState
import com.autosplit.app.domain.model.MemberBalance
import com.autosplit.app.ui.BalancesUiData
import com.autosplit.app.ui.theme.AutoSplitSpacing
import kotlinx.coroutines.launch
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BalancesScreen(
    balancesState: LoadState<BalancesUiData>,
    onRetry: () -> Unit,
    onRecordConfirmedDirectRepayment: suspend (
        householdId: String,
        clientTransactionId: String,
        fromMemberId: String,
        toMemberId: String,
        amountPaise: Long
    ) -> Result<Boolean>,
    onStartCashfreeSettlement: suspend (
        householdId: String,
        clientTransactionId: String,
        fromMemberId: String,
        toMemberId: String,
        amountPaise: Long
    ) -> RemoteResult<CashfreeOrderSession>,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    var activeSettlementTarget by remember { mutableStateOf<MemberBalance?>(null) }
    var settlementClientTxId by remember { mutableStateOf<String?>(null) }
    var settlementBusy by remember { mutableStateOf(false) }
    var settlementError by remember { mutableStateOf<String?>(null) }
    var cashfreePendingMessage by remember { mutableStateOf<String?>(null) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = AutoSplitSpacing.MaxContentWidth)
                .fillMaxSize(),
            contentPadding = PaddingValues(
                start = AutoSplitSpacing.ScreenHorizontal,
                end = AutoSplitSpacing.ScreenHorizontal,
                top = 14.dp,
                bottom = AutoSplitSpacing.ListBottomClearance
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item(key = "balances_header") {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Balances",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Net balances from real shared purchases and confirmed repayments",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            when (balancesState) {
                is LoadState.Loading -> {
                    item(key = "balances_loading") {
                        BalanceSectionHeader(title = "You owe")
                        Spacer(modifier = Modifier.padding(top = 8.dp))
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(18.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Loading balances…", style = MaterialTheme.typography.bodyMedium)
                                Text("—", style = MaterialTheme.typography.titleMedium)
                            }
                        }
                    }
                }

                is LoadState.Error -> {
                    item(key = "balances_error") {
                        LedgerErrorCard(
                            title = "Could not load balances",
                            message = balancesState.message,
                            onRetry = onRetry
                        )
                    }
                }

                is LoadState.Ready -> {
                    val data = balancesState.data
                    val summary = data.summary

                    item(key = "you_owe_header") {
                        BalanceSectionHeader(title = "You owe")
                    }

                    if (summary.youOwe.isEmpty()) {
                        item(key = "you_owe_empty") {
                            EmptyBalanceNote(text = "You do not owe anyone right now.")
                        }
                    } else {
                        items(
                            items = summary.youOwe,
                            key = { "owe_${it.member.id}" }
                        ) { balance ->
                            YouOweRow(
                                balance = balance,
                                onSettleUp = {
                                    activeSettlementTarget = balance
                                    settlementClientTxId = UUID.randomUUID().toString()
                                    settlementError = null
                                    cashfreePendingMessage = null
                                }
                            )
                        }
                    }

                    item(key = "owed_to_you_header") {
                        BalanceSectionHeader(title = "Owed to you")
                    }

                    if (summary.owedToYou.isEmpty()) {
                        item(key = "owed_to_you_empty") {
                            EmptyBalanceNote(text = "Nobody owes you right now.")
                        }
                    } else {
                        items(
                            items = summary.owedToYou,
                            key = { "owed_${it.member.id}" }
                        ) { balance ->
                            OwedToYouRow(balance = balance)
                        }
                    }
                }
            }
        }
    }

    val target = activeSettlementTarget
    val readyData = (balancesState as? LoadState.Ready)?.data
    if (target != null && readyData != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = {
                if (!settlementBusy) activeSettlementTarget = null
            },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AutoSplitSpacing.ScreenHorizontal)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "Settle up with ${target.member.displayName}",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Outstanding balance",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = PaiseMath.formatPaiseToRupees(target.amountPaise),
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                if (settlementError != null) {
                    LedgerErrorCard(
                        title = "Payment unavailable",
                        message = settlementError.orEmpty(),
                        onRetry = {
                            val txId = settlementClientTxId ?: UUID.randomUUID().toString()
                            scope.launch {
                                settlementBusy = true
                                settlementError = null
                                when (
                                    val res = onStartCashfreeSettlement(
                                        readyData.householdId,
                                        txId,
                                        readyData.signedInMember.id,
                                        target.member.id,
                                        target.amountPaise
                                    )
                                ) {
                                    is RemoteResult.Success -> {
                                        cashfreePendingMessage =
                                            "Order ${res.value.orderId} created. Balance updates only after Cashfree confirms settlement."
                                    }
                                    is RemoteResult.Failure -> {
                                        settlementError = res.message
                                    }
                                }
                                settlementBusy = false
                            }
                        }
                    )
                }

                if (cashfreePendingMessage != null) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = cashfreePendingMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }

                SpringButton(
                    onClick = {
                        val txId = settlementClientTxId ?: UUID.randomUUID().toString()
                        scope.launch {
                            settlementBusy = true
                            settlementError = null
                            cashfreePendingMessage = null
                            when (
                                val res = onStartCashfreeSettlement(
                                    readyData.householdId,
                                    txId,
                                    readyData.signedInMember.id,
                                    target.member.id,
                                    target.amountPaise
                                )
                            ) {
                                is RemoteResult.Success -> {
                                    cashfreePendingMessage =
                                        "Order ${res.value.orderId} created. Balance updates only after Cashfree confirms settlement."
                                }
                                is RemoteResult.Failure -> {
                                    settlementError = res.message
                                }
                            }
                            settlementBusy = false
                        }
                    },
                    enabled = !settlementBusy,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Pay via Cashfree Payments",
                        style = MaterialTheme.typography.labelLarge
                    )
                }

                SpringOutlinedButton(
                    onClick = {
                        val txId = settlementClientTxId ?: UUID.randomUUID().toString()
                        scope.launch {
                            settlementBusy = true
                            settlementError = null
                            val res = onRecordConfirmedDirectRepayment(
                                readyData.householdId,
                                txId,
                                readyData.signedInMember.id,
                                target.member.id,
                                target.amountPaise
                            )
                            res.onSuccess {
                                activeSettlementTarget = null
                            }.onFailure { err ->
                                settlementError = err.message ?: "Unable to record repayment."
                            }
                            settlementBusy = false
                        }
                    },
                    enabled = !settlementBusy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    FaIcon(
                        icon = FaSolidIcon.CHECK,
                        contentDescription = null,
                        size = 14.dp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Record confirmed direct repayment",
                        style = MaterialTheme.typography.labelLarge
                    )
                }

                Text(
                    text = "Online payments stay pending until Cashfree confirms them. Room spending stays unchanged.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun BalanceSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onBackground
    )
}

@Composable
private fun EmptyBalanceNote(text: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp)
        )
    }
}

@Composable
private fun YouOweRow(
    balance: MemberBalance,
    onSettleUp: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = balance.member.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "You owe ${PaiseMath.formatPaiseToRupees(balance.amountPaise)}",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            SpringButton(
                onClick = onSettleUp,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                ),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Text(
                    text = "Settle up",
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

@Composable
private fun OwedToYouRow(balance: MemberBalance) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = balance.member.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Owes you",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = PaiseMath.formatPaiseToRupees(balance.amountPaise),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}
