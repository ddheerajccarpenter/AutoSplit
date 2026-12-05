package com.autosplit.app.ui.balances

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.autosplit.app.core.currency.PaiseMath
import com.autosplit.app.core.motion.PressWeight
import com.autosplit.app.core.motion.elasticClickable
import com.autosplit.app.core.ui.FaIcon
import com.autosplit.app.core.ui.FaSolidIcon
import com.autosplit.app.core.ui.LedgerErrorCard
import com.autosplit.app.core.ui.SpringButton
import com.autosplit.app.core.ui.SpringFilterChip
import com.autosplit.app.core.ui.SpringOutlinedButton
import com.autosplit.app.core.ui.SpringSegmentedControl
import com.autosplit.app.core.ui.SyncStatusBadge
import com.autosplit.app.data.remote.CashfreeOrderSession
import com.autosplit.app.data.remote.RemoteResult
import com.autosplit.app.domain.LedgerCalculator
import com.autosplit.app.domain.model.LoadState
import com.autosplit.app.domain.model.Member
import com.autosplit.app.domain.model.MemberBalance
import com.autosplit.app.domain.model.PaymentProvider
import com.autosplit.app.domain.model.RepaymentConfirmationStatus
import com.autosplit.app.domain.model.RepaymentRecord
import com.autosplit.app.domain.model.SyncStatus
import com.autosplit.app.ui.BalancesUiData
import com.autosplit.app.ui.home.formatShortTimestamp
import com.autosplit.app.ui.theme.AutoSplitSpacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BalancesScreen(
    balancesState: LoadState<BalancesUiData>,
    onRetry: () -> Unit,
    onReportUpiSettlementPaid: suspend (
        householdId: String,
        signedInMemberId: String,
        clientOperationId: String,
        toMemberId: String,
        amountPaise: Long,
        externalReference: String?,
        paymentProvider: PaymentProvider
    ) -> Result<Boolean> = { _, _, _, _, _, _, _ -> Result.success(true) },
    onConfirmSettlementReceipt: suspend (
        householdId: String,
        signedInMemberId: String,
        settlementId: String,
        received: Boolean
    ) -> Result<Unit> = { _, _, _, _ -> Result.success(Unit) },
    onStartCashfreeSettlement: suspend (
        householdId: String,
        signedInMemberId: String,
        clientOperationId: String,
        toMemberId: String,
        amountPaise: Long
    ) -> RemoteResult<CashfreeOrderSession> = { _, _, _, _, _ ->
        RemoteResult.Failure(com.autosplit.app.data.remote.RemoteFailureReason.NOT_CONFIGURED, "Cashfree not configured")
    },
    onOpenExpenseDetail: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var simplifyEnabled by rememberSaveable { mutableStateOf(false) }
    var activeCounterparty by remember { mutableStateOf<Member?>(null) }
    var settlementClientOpId by remember { mutableStateOf<String?>(null) }
    var settlementAmountInput by remember { mutableStateOf("") }
    var externalReferenceInput by remember { mutableStateOf("") }
    var selectedProvider by remember { mutableStateOf(PaymentProvider.UPI_MANUAL) }
    var settlementBusy by remember { mutableStateOf(false) }
    var settlementError by remember { mutableStateOf<String?>(null) }
    var upiStatusMessage by remember { mutableStateOf<String?>(null) }

    fun openCounterpartySheet(member: Member, suggestedPaise: Long?) {
        activeCounterparty = member
        settlementClientOpId = UUID.randomUUID().toString()
        settlementAmountInput = if (suggestedPaise != null && suggestedPaise > 0L) {
            BigDecimal(suggestedPaise).movePointLeft(2).stripTrailingZeros().toPlainString()
        } else {
            ""
        }
        externalReferenceInput = ""
        selectedProvider = PaymentProvider.UPI_MANUAL
        settlementError = null
        upiStatusMessage = null
    }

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
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item(key = "balances_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Balances",
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    if (balancesState is LoadState.Ready && !balancesState.data.summary.isEmpty) {
                        SpringFilterChip(
                            label = if (simplifyEnabled) "Simplified plan" else "Simplify debts",
                            selected = simplifyEnabled,
                            onClick = { simplifyEnabled = !simplifyEnabled }
                        )
                    }
                }
            }

            when (balancesState) {
                is LoadState.Loading -> {
                    item(key = "loading_you_owe") {
                        BalanceSummaryCard(
                            title = "You owe",
                            amountText = "—",
                            icon = FaSolidIcon.ARROW_RIGHT
                        )
                    }
                    item(key = "loading_owed_to_you") {
                        BalanceSummaryCard(
                            title = "Owed to you",
                            amountText = "—",
                            icon = FaSolidIcon.ARROW_LEFT
                        )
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
                    val totalYouOwe = summary.youOwe.sumOf { it.amountPaise }
                    val totalOwedToYou = summary.owedToYou.sumOf { it.amountPaise }

                    if (simplifyEnabled && summary.simplifiedTransfers.isNotEmpty()) {
                        item(key = "simplified_plan") {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = "Suggested settlement plan (${summary.simplifiedTransfers.size} transfer${if (summary.simplifiedTransfers.size == 1) "" else "s"})",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "Preserves everyone's exact net balance and purchase history while reducing transfers.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    summary.simplifiedTransfers.forEach { t ->
                                        val fromLabel = if (t.fromMember.id == data.signedInMember.id) "You" else t.fromMember.displayName
                                        val toLabel = if (t.toMember.id == data.signedInMember.id) "You" else t.toMember.displayName
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .elasticClickable(
                                                    weight = PressWeight.LIGHT,
                                                    shape = RoundedCornerShape(12.dp)
                                                ) {
                                                    if (t.fromMember.id == data.signedInMember.id) {
                                                        openCounterpartySheet(t.toMember, t.amountPaise)
                                                    } else if (t.toMember.id == data.signedInMember.id) {
                                                        openCounterpartySheet(t.fromMember, null)
                                                    }
                                                }
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "$fromLabel → $toLabel",
                                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
                                                )
                                                Text(
                                                    text = PaiseMath.formatPaiseToRupees(t.amountPaise),
                                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item(key = "summary_you_owe") {
                        BalanceSummaryCard(
                            title = "You owe",
                            amountText = PaiseMath.formatPaiseToRupees(totalYouOwe),
                            icon = FaSolidIcon.ARROW_RIGHT
                        )
                    }

                    if (summary.youOwe.isNotEmpty()) {
                        items(
                            items = summary.youOwe,
                            key = { "owe_${it.member.id}" }
                        ) { balance ->
                            Box(modifier = Modifier.animateItem()) {
                                YouOweRow(
                                    balance = balance,
                                    onOpenDetail = { openCounterpartySheet(balance.member, balance.amountPaise) }
                                )
                            }
                        }
                    }

                    item(key = "summary_owed_to_you") {
                        BalanceSummaryCard(
                            title = "Owed to you",
                            amountText = PaiseMath.formatPaiseToRupees(totalOwedToYou),
                            icon = FaSolidIcon.ARROW_LEFT
                        )
                    }

                    if (summary.owedToYou.isNotEmpty()) {
                        items(
                            items = summary.owedToYou,
                            key = { "owed_${it.member.id}" }
                        ) { balance ->
                            Box(modifier = Modifier.animateItem()) {
                                OwedToYouRow(
                                    balance = balance,
                                    onOpenDetail = { openCounterpartySheet(balance.member, null) }
                                )
                            }
                        }
                    }

                    if (summary.pendingSettlements.isNotEmpty()) {
                        item(key = "pending_settlements_header") {
                            Text(
                                text = "Awaiting confirmation",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }
                        items(
                            items = summary.pendingSettlements,
                            key = { "pending_${it.id}" }
                        ) { settlement ->
                            Box(modifier = Modifier.animateItem()) {
                                PendingSettlementCard(
                                    settlement = settlement,
                                    membersById = data.membersById,
                                    signedInMemberId = data.signedInMember.id,
                                    busy = settlementBusy,
                                    onConfirm = { received ->
                                        scope.launch(Dispatchers.Main.immediate) {
                                            settlementBusy = true
                                            onConfirmSettlementReceipt(
                                                data.householdId,
                                                data.signedInMember.id,
                                                settlement.id,
                                                received
                                            )
                                            settlementBusy = false
                                        }
                                    }
                                )
                            }
                        }
                    }

                    if (summary.isEmpty) {
                        item(key = "empty_balances_illustration") {
                            EmptyBalancesState(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .animateItem()
                                    .padding(top = 24.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    val targetMember = activeCounterparty
    val readyData = (balancesState as? LoadState.Ready)?.data
    if (targetMember != null && readyData != null) {
        val detail = remember(targetMember.id, readyData.expenses, readyData.repayments) {
            LedgerCalculator.computeCounterpartyDetail(
                counterparty = targetMember,
                signedInMemberId = readyData.signedInMember.id,
                expenses = readyData.expenses,
                repayments = readyData.repayments
            )
        }
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val fieldColors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            focusedBorderColor = MaterialTheme.colorScheme.primary,
            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
        )

        ModalBottomSheet(
            onDismissRequest = { if (!settlementBusy) activeCounterparty = null },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = AutoSplitSpacing.ScreenHorizontal)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = targetMember.displayName,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )

                val net = detail.netBalancePaise
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = when {
                                net < 0L -> "You owe"
                                net > 0L -> "Owes you"
                                else -> "Settled"
                            },
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = PaiseMath.formatPaiseToRupees(kotlin.math.abs(net)),
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                // Why this amount? Linked expenses + confirmed repayments breakdown
                if (detail.contributingPurchases.isNotEmpty() || detail.confirmedRepayments.isNotEmpty()) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Why this amount?",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                            )
                            detail.contributingPurchases.forEachIndexed { idx, item ->
                                if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .elasticClickable(
                                            weight = PressWeight.LIGHT,
                                            shape = RoundedCornerShape(10.dp)
                                        ) {
                                            activeCounterparty = null
                                            onOpenExpenseDetail(item.expense.id)
                                        }
                                        .padding(vertical = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.expense.description,
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                        Text(
                                            text = "${item.expense.purchaseDateIso} · Bill ${PaiseMath.formatPaiseToRupees(item.expense.amountPaise)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        text = if (item.netImpactOnMePaise >= 0L) {
                                            "+${PaiseMath.formatPaiseToRupees(item.netImpactOnMePaise)}"
                                        } else {
                                            PaiseMath.formatPaiseToRupees(item.netImpactOnMePaise)
                                        },
                                        style = MaterialTheme.typography.titleSmall,
                                        color = if (item.netImpactOnMePaise >= 0L) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                            if (detail.confirmedRepayments.isNotEmpty()) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                Text(
                                    text = "Confirmed transfers",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                detail.confirmedRepayments.forEach { rep ->
                                    val isOutgoing = rep.fromMemberId == readyData.signedInMember.id
                                    val method = if (rep.paymentProvider == PaymentProvider.CASH) "Cash" else "UPI"
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = if (isOutgoing) "You paid ($method)" else "${targetMember.displayName} paid ($method)",
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                            Text(
                                                text = formatShortTimestamp(rep.createdAtMillis),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Text(
                                            text = if (isOutgoing) "+${PaiseMath.formatPaiseToRupees(rep.amountPaise)}" else "-${PaiseMath.formatPaiseToRupees(rep.amountPaise)}",
                                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Pending confirmations between signed-in user and this counterparty
                if (detail.pendingSettlements.isNotEmpty()) {
                    detail.pendingSettlements.forEach { pending ->
                        PendingSettlementCard(
                            settlement = pending,
                            membersById = readyData.membersById,
                            signedInMemberId = readyData.signedInMember.id,
                            busy = settlementBusy,
                            onConfirm = { received ->
                                scope.launch(Dispatchers.Main.immediate) {
                                    settlementBusy = true
                                    onConfirmSettlementReceipt(
                                        readyData.householdId,
                                        readyData.signedInMember.id,
                                        pending.id,
                                        received
                                    )
                                    settlementBusy = false
                                }
                            }
                        )
                    }
                }

                // Repayment action when signed-in user owes counterparty
                if (net < 0L) {
                    val maxOwedPaise = -net
                    val parsedRepayPaise = PaiseMath.parseRupeesToPaise(settlementAmountInput)
                    val amountError = when {
                        settlementAmountInput.isNotBlank() && parsedRepayPaise == null -> "Enter a valid rupee amount."
                        parsedRepayPaise != null && parsedRepayPaise > maxOwedPaise ->
                            "Cannot exceed ${PaiseMath.formatPaiseToRupees(maxOwedPaise)}."
                        else -> null
                    }

                    SpringSegmentedControl(
                        options = listOf(PaymentProvider.UPI_MANUAL, PaymentProvider.CASH),
                        selectedOption = selectedProvider,
                        optionLabel = { p -> if (p == PaymentProvider.CASH) "Cash" else "UPI" },
                        onSelectOption = { selectedProvider = it },
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    )

                    if (selectedProvider == PaymentProvider.UPI_MANUAL) {
                        // Recipient saved UPI ID / QR
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "${targetMember.displayName}'s UPI details",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                                )
                                val savedUpi = targetMember.upiId
                                if (!savedUpi.isNullOrBlank()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = savedUpi,
                                            style = MaterialTheme.typography.bodyLarge,
                                            modifier = Modifier.weight(1f)
                                        )
                                        SpringOutlinedButton(
                                            onClick = {
                                                val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                cb.setPrimaryClip(ClipData.newPlainText("UPI ID", savedUpi))
                                                upiStatusMessage = "Copied $savedUpi"
                                            }
                                        ) {
                                            Text("Copy UPI ID")
                                        }
                                    }
                                } else {
                                    Text(
                                        text = "${targetMember.displayName} has not added a UPI ID yet. Ask them to add it in Account & payment.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (!targetMember.qrStoragePath.isNullOrBlank()) {
                                    Text(
                                        text = "Saved receive QR: ${targetMember.qrStoragePath} (enter amount manually if reusable QR)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = settlementAmountInput,
                        onValueChange = { next ->
                            val filtered = next.filter { it.isDigit() || it == '.' }
                            if (filtered.count { it == '.' } <= 1) settlementAmountInput = filtered
                        },
                        label = { Text("Repayment amount (full or partial ₹)") },
                        isError = amountError != null,
                        supportingText = amountError?.let { msg -> { Text(msg) } },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = fieldColors,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = externalReferenceInput,
                        onValueChange = { externalReferenceInput = it },
                        label = { Text("UPI reference / note (optional)") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (upiStatusMessage != null) {
                        Text(
                            text = upiStatusMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (settlementError != null) {
                        Text(
                            text = settlementError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    val validRepayPaise = if (amountError == null) parsedRepayPaise else null

                    if (selectedProvider == PaymentProvider.UPI_MANUAL && !targetMember.upiId.isNullOrBlank() && validRepayPaise != null) {
                        SpringOutlinedButton(
                            onClick = {
                                val rupeesStr = BigDecimal(validRepayPaise)
                                    .movePointLeft(2)
                                    .stripTrailingZeros()
                                    .toPlainString()
                                val uri = Uri.Builder()
                                    .scheme("upi")
                                    .authority("pay")
                                    .appendQueryParameter("pa", targetMember.upiId)
                                    .appendQueryParameter("pn", targetMember.displayName)
                                    .appendQueryParameter("am", rupeesStr)
                                    .appendQueryParameter("cu", "INR")
                                    .appendQueryParameter("tn", "Auto Split settlement")
                                    .build()
                                val intent = Intent(Intent.ACTION_VIEW, uri)
                                val chooser = Intent.createChooser(intent, "Open UPI app")
                                runCatching {
                                    context.startActivity(chooser)
                                    upiStatusMessage =
                                        "Returned from UPI chooser. Tap 'I've paid' only after your transfer actually succeeded."
                                }.onFailure {
                                    upiStatusMessage =
                                        "No UPI app available on this device. Copy UPI ID (${targetMember.upiId}) and pay ${PaiseMath.formatPaiseToRupees(validRepayPaise)}."
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Open UPI app (${PaiseMath.formatPaiseToRupees(validRepayPaise)})")
                        }
                    }

                    SpringButton(
                        onClick = {
                            val amount = validRepayPaise ?: return@SpringButton
                            val opId = settlementClientOpId ?: UUID.randomUUID().toString()
                            scope.launch(Dispatchers.Main.immediate) {
                                settlementBusy = true
                                settlementError = null
                                val res = onReportUpiSettlementPaid(
                                    readyData.householdId,
                                    readyData.signedInMember.id,
                                    opId,
                                    targetMember.id,
                                    amount,
                                    externalReferenceInput,
                                    selectedProvider
                                )
                                res.onSuccess {
                                    activeCounterparty = null
                                }.onFailure { err ->
                                    settlementError = err.message ?: "Unable to record payment report."
                                }
                                settlementBusy = false
                            }
                        },
                        enabled = validRepayPaise != null && !settlementBusy,
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        FaIcon(icon = FaSolidIcon.CHECK, contentDescription = null, size = 14.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = when {
                                settlementBusy -> "Submitting…"
                                selectedProvider == PaymentProvider.CASH -> "I paid cash"
                                else -> "I've paid"
                            },
                            style = MaterialTheme.typography.labelLarge
                        )
                    }

                    Text(
                        text = "Tapping 'I've paid' marks the transfer Awaiting confirmation until ${targetMember.displayName} taps Confirm received.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun BalanceSummaryCard(
    title: String,
    amountText: String,
    icon: FaSolidIcon
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = amountText,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f)),
                contentAlignment = Alignment.Center
            ) {
                FaIcon(
                    icon = icon,
                    contentDescription = null,
                    size = 15.dp,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }
    }
}

@Composable
private fun PendingSettlementCard(
    settlement: RepaymentRecord,
    membersById: Map<String, Member>,
    signedInMemberId: String,
    busy: Boolean,
    onConfirm: (Boolean) -> Unit
) {
    val fromName = membersById[settlement.fromMemberId]?.let {
        if (it.id == signedInMemberId) "You" else it.displayName
    } ?: "Roommate"
    val toName = membersById[settlement.toMemberId]?.let {
        if (it.id == signedInMemberId) "You" else it.displayName
    } ?: "Roommate"

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f),
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "$fromName paid $toName · ${PaiseMath.formatPaiseToRupees(settlement.amountPaise)}",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                )
                Text(
                    text = "Awaiting confirmation",
                    style = MaterialTheme.typography.labelSmall
                )
            }
            if (!settlement.externalReference.isNullOrBlank()) {
                Text(
                    text = "Ref: ${settlement.externalReference}",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (settlement.syncStatus != SyncStatus.SYNCED) {
                SyncStatusBadge(syncStatus = settlement.syncStatus)
            }
            if (settlement.toMemberId == signedInMemberId &&
                settlement.confirmationStatus == RepaymentConfirmationStatus.AWAITING_CONFIRMATION
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SpringButton(
                        onClick = { onConfirm(true) },
                        enabled = !busy,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Received")
                    }
                    SpringOutlinedButton(
                        onClick = { onConfirm(false) },
                        enabled = !busy,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Not received")
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyBalancesState(modifier: Modifier = Modifier) {
    val cardColor = MaterialTheme.colorScheme.surfaceContainerLowest
    val borderColor = MaterialTheme.colorScheme.outlineVariant
    val lineColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val sageColor = MaterialTheme.colorScheme.primaryContainer
    val checkColor = MaterialTheme.colorScheme.onPrimaryContainer

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Canvas(modifier = Modifier.size(120.dp)) {
            val w = size.width
            val h = size.height
            drawOval(
                color = borderColor.copy(alpha = 0.5f),
                topLeft = Offset(w * 0.08f, h * 0.22f),
                size = Size(w * 0.84f, h * 0.56f),
                style = Stroke(width = 2.dp.toPx())
            )
            rotate(degrees = -10f, pivot = Offset(w * 0.42f, h * 0.48f)) {
                drawRoundRect(
                    color = cardColor,
                    topLeft = Offset(w * 0.20f, h * 0.18f),
                    size = Size(w * 0.42f, h * 0.58f),
                    cornerRadius = CornerRadius(10.dp.toPx())
                )
                drawRoundRect(
                    color = borderColor,
                    topLeft = Offset(w * 0.20f, h * 0.18f),
                    size = Size(w * 0.42f, h * 0.58f),
                    cornerRadius = CornerRadius(10.dp.toPx()),
                    style = Stroke(width = 1.dp.toPx())
                )
                drawLine(
                    color = lineColor,
                    start = Offset(w * 0.27f, h * 0.32f),
                    end = Offset(w * 0.54f, h * 0.32f),
                    strokeWidth = 3.dp.toPx(),
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = lineColor,
                    start = Offset(w * 0.27f, h * 0.44f),
                    end = Offset(w * 0.48f, h * 0.44f),
                    strokeWidth = 3.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
            rotate(degrees = 7f, pivot = Offset(w * 0.62f, h * 0.52f)) {
                drawRoundRect(
                    color = cardColor,
                    topLeft = Offset(w * 0.42f, h * 0.24f),
                    size = Size(w * 0.42f, h * 0.58f),
                    cornerRadius = CornerRadius(10.dp.toPx())
                )
                drawRoundRect(
                    color = borderColor,
                    topLeft = Offset(w * 0.42f, h * 0.24f),
                    size = Size(w * 0.42f, h * 0.58f),
                    cornerRadius = CornerRadius(10.dp.toPx()),
                    style = Stroke(width = 1.dp.toPx())
                )
                drawCircle(
                    color = sageColor,
                    radius = 12.dp.toPx(),
                    center = Offset(w * 0.63f, h * 0.56f)
                )
                drawLine(
                    color = checkColor,
                    start = Offset(w * 0.58f, h * 0.56f),
                    end = Offset(w * 0.62f, h * 0.60f),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = checkColor,
                    start = Offset(w * 0.62f, h * 0.60f),
                    end = Offset(w * 0.68f, h * 0.52f),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }
        Text(
            text = "No balances yet",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun YouOweRow(
    balance: MemberBalance,
    onOpenDetail: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .elasticClickable(
                weight = PressWeight.HEAVY,
                shape = MaterialTheme.shapes.medium,
                onClick = onOpenDetail
            ),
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
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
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
                onClick = onOpenDetail,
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
private fun OwedToYouRow(
    balance: MemberBalance,
    onOpenDetail: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .elasticClickable(
                weight = PressWeight.HEAVY,
                shape = MaterialTheme.shapes.medium,
                onClick = onOpenDetail
            ),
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
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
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
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}
