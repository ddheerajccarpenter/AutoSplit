package com.autosplit.app.ui.activity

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.autosplit.app.core.currency.PaiseMath
import com.autosplit.app.core.motion.PressWeight
import com.autosplit.app.core.motion.elasticClickable
import com.autosplit.app.core.ui.FaIcon
import com.autosplit.app.core.ui.FaSolidIcon
import com.autosplit.app.core.ui.LedgerErrorCard
import com.autosplit.app.core.ui.SpringButton
import com.autosplit.app.core.ui.SpringOutlinedButton
import com.autosplit.app.core.ui.SyncStatusBadge
import com.autosplit.app.data.repository.SyncBannerState
import com.autosplit.app.domain.model.ActivityEntry
import com.autosplit.app.domain.model.LoadState
import com.autosplit.app.domain.model.Member
import com.autosplit.app.domain.model.RepaymentConfirmationStatus
import com.autosplit.app.domain.model.SyncStatus
import com.autosplit.app.ui.ActivityUiData
import com.autosplit.app.ui.home.formatShortTimestamp
import com.autosplit.app.ui.theme.AutoSplitSpacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActivityScreen(
    activityState: LoadState<ActivityUiData>,
    initialSelectedExpenseId: String? = null,
    syncBannerState: SyncBannerState = SyncBannerState.Idle,
    onRetry: () -> Unit,
    onDismissSyncBanner: () -> Unit = {},
    onSignInAgain: () -> Unit = {},
    onRetryFailedExpense: (String) -> Unit = {},
    onDiscardFailedExpense: (String) -> Unit = {},
    onEditExpense: (String) -> Unit = {},
    onConfirmSettlementReceipt: suspend (
        householdId: String,
        signedInMemberId: String,
        settlementId: String,
        received: Boolean
    ) -> Result<Unit> = { _, _, _, _ -> Result.success(Unit) },
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    var selectedEntry by remember(initialSelectedExpenseId, activityState) {
        val ready = (activityState as? LoadState.Ready)?.data
        val preselected = if (initialSelectedExpenseId != null && ready != null) {
            ready.entries.firstOrNull {
                it is ActivityEntry.Purchase && it.expense.id == initialSelectedExpenseId
            }
        } else {
            null
        }
        mutableStateOf<ActivityEntry?>(preselected)
    }
    var actionBusy by remember { mutableStateOf(false) }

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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "activity_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Activity",
                            style = MaterialTheme.typography.headlineLarge,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = "Chronological record of shared purchases and repayments",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onRetry) {
                        FaIcon(
                            icon = FaSolidIcon.ROTATE_RIGHT,
                            contentDescription = "Refresh activity",
                            size = 14.dp,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (syncBannerState is SyncBannerState.Error || syncBannerState is SyncBannerState.AuthExpired) {
                val msg = when (syncBannerState) {
                    is SyncBannerState.Error -> syncBannerState.message
                    is SyncBannerState.AuthExpired -> syncBannerState.message
                    else -> ""
                }
                item(key = "activity_sync_banner") {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            if (syncBannerState is SyncBannerState.AuthExpired) {
                                TextButton(onClick = onSignInAgain) {
                                    Text("Sign in")
                                }
                            } else {
                                TextButton(onClick = onRetry) {
                                    Text("Retry")
                                }
                                TextButton(onClick = onDismissSyncBanner) {
                                    Text("Dismiss")
                                }
                            }
                        }
                    }
                }
            }

            when (activityState) {
                is LoadState.Loading -> {
                    item(key = "activity_loading") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerLow
                        ) {
                            Text(
                                text = "Loading activity…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(18.dp)
                            )
                        }
                    }
                }

                is LoadState.Error -> {
                    item(key = "activity_error") {
                        LedgerErrorCard(
                            title = "Could not load activity",
                            message = activityState.message,
                            onRetry = onRetry
                        )
                    }
                }

                is LoadState.Ready -> {
                    val data = activityState.data
                    if (data.entries.isEmpty()) {
                        item(key = "activity_empty") {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                Text(
                                    text = "No activity yet",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(18.dp)
                                )
                            }
                        }
                    } else {
                        items(
                            items = data.entries,
                            key = { it.id }
                        ) { entry ->
                            when (entry) {
                                is ActivityEntry.Purchase -> PurchaseActivityCard(
                                    entry = entry,
                                    membersById = data.membersById,
                                    signedInMemberId = data.signedInMemberId,
                                    onClick = { selectedEntry = entry }
                                )
                                is ActivityEntry.Repayment -> RepaymentActivityCard(
                                    entry = entry,
                                    membersById = data.membersById,
                                    signedInMemberId = data.signedInMemberId,
                                    onClick = { selectedEntry = entry }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    val entry = selectedEntry
    val readyData = (activityState as? LoadState.Ready)?.data
    if (entry != null && readyData != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { if (!actionBusy) selectedEntry = null },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = AutoSplitSpacing.ScreenHorizontal)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                when (entry) {
                    is ActivityEntry.Purchase -> {
                        val exp = entry.expense
                        val payerName = memberDisplay(readyData.membersById, exp.payerId, readyData.signedInMemberId)
                        val recorderName = memberDisplay(readyData.membersById, exp.recordedById, readyData.signedInMemberId)

                        Text(
                            text = exp.description,
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "${PaiseMath.formatPaiseToRupees(exp.amountPaise)} · ${exp.purchaseDateIso} · Paid by $payerName",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "Recorded by $recorderName",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (exp.syncStatus == SyncStatus.SYNC_FAILED) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "Sync failed",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                                    )
                                    Text(
                                        text = exp.syncError ?: "Unable to upload this entry automatically.",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        SpringButton(
                                            onClick = {
                                                onRetryFailedExpense(exp.id)
                                                selectedEntry = null
                                            },
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text("Retry upload")
                                        }
                                        SpringOutlinedButton(
                                            onClick = {
                                                onDiscardFailedExpense(exp.id)
                                                selectedEntry = null
                                            },
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            FaIcon(icon = FaSolidIcon.TRASH, contentDescription = null, size = 13.dp)
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Discard")
                                        }
                                    }
                                }
                            }
                        }

                        if (exp.conflictInfo != null) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = "Edit conflict detected",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                                    )
                                    Text(
                                        text = exp.conflictInfo.message,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    Text(
                                        text = "Your pending edit: ${exp.conflictInfo.localDescription} · ${
                                            PaiseMath.formatPaiseToRupees(exp.conflictInfo.localAmountPaise)
                                        } (${exp.conflictInfo.localPurchaseDateIso})",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Shares",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                                )
                                exp.participantShares.forEach { (uid, share) ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = memberDisplay(readyData.membersById, uid, readyData.signedInMemberId),
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                        Text(
                                            text = PaiseMath.formatPaiseToRupees(share),
                                            style = MaterialTheme.typography.titleSmall
                                        )
                                    }
                                }
                            }
                        }

                        if (exp.editHistory.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "Edit history",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                                    )
                                    exp.editHistory.forEachIndexed { idx, h ->
                                        if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                        Text(
                                            text = "v${h.previousVersion}: ${h.previousDescription} · ${
                                                PaiseMath.formatPaiseToRupees(h.previousAmountPaise)
                                            } (${h.previousPurchaseDateIso})",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }

                        if (exp.recordedById == readyData.signedInMemberId) {
                            SpringButton(
                                onClick = {
                                    selectedEntry = null
                                    onEditExpense(exp.id)
                                },
                                shape = RoundedCornerShape(50),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                FaIcon(icon = FaSolidIcon.PEN_TO_SQUARE, contentDescription = null, size = 14.dp)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Edit purchase", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }

                    is ActivityEntry.Repayment -> {
                        val rep = entry.repayment
                        val fromName = memberDisplay(readyData.membersById, rep.fromMemberId, readyData.signedInMemberId)
                        val toName = memberDisplay(readyData.membersById, rep.toMemberId, readyData.signedInMemberId)

                        Text(
                            text = "Repayment · ${PaiseMath.formatPaiseToRupees(rep.amountPaise)}",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = "$fromName → $toName · ${formatShortTimestamp(rep.createdAtMillis)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (!rep.externalReference.isNullOrBlank()) {
                            Text(
                                text = "Reference: ${rep.externalReference}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = "Status: ${confirmationStatusLabel(rep.confirmationStatus)}",
                            style = MaterialTheme.typography.titleSmall
                        )

                        if (rep.confirmationStatus == RepaymentConfirmationStatus.AWAITING_CONFIRMATION &&
                            rep.toMemberId == readyData.signedInMemberId
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                SpringButton(
                                    onClick = {
                                        scope.launch(Dispatchers.Main.immediate) {
                                            actionBusy = true
                                            onConfirmSettlementReceipt(
                                                readyData.householdId,
                                                readyData.signedInMemberId,
                                                rep.id,
                                                true
                                            )
                                            actionBusy = false
                                            selectedEntry = null
                                        }
                                    },
                                    enabled = !actionBusy,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Confirm received")
                                }
                                SpringOutlinedButton(
                                    onClick = {
                                        scope.launch(Dispatchers.Main.immediate) {
                                            actionBusy = true
                                            onConfirmSettlementReceipt(
                                                readyData.householdId,
                                                readyData.signedInMemberId,
                                                rep.id,
                                                false
                                            )
                                            actionBusy = false
                                            selectedEntry = null
                                        }
                                    },
                                    enabled = !actionBusy,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Not received")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PurchaseActivityCard(
    entry: ActivityEntry.Purchase,
    membersById: Map<String, Member>,
    signedInMemberId: String,
    onClick: () -> Unit
) {
    val expense = entry.expense
    val payerName = memberDisplay(membersById, expense.payerId, signedInMemberId)
    val myShare = expense.participantShares[signedInMemberId] ?: 0L

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .elasticClickable(
                weight = PressWeight.HEAVY,
                shape = MaterialTheme.shapes.medium,
                onClick = onClick
            ),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                EntryTypeBadge(
                    label = "Purchase",
                    icon = FaSolidIcon.RECEIPT,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Text(
                    text = PaiseMath.formatPaiseToRupees(expense.amountPaise),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Text(
                text = expense.description,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Paid by $payerName · ${expense.purchaseDateIso}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (myShare > 0L) "Your share ${PaiseMath.formatPaiseToRupees(myShare)}" else "Excluded",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (expense.editHistory.isNotEmpty() || expense.conflictInfo != null || expense.syncStatus != SyncStatus.SYNCED) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (expense.syncStatus != SyncStatus.SYNCED) {
                        SyncStatusBadge(syncStatus = expense.syncStatus)
                    }
                    if (expense.editHistory.isNotEmpty()) {
                        Text(
                            text = "Edited (v${expense.version})",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (expense.conflictInfo != null) {
                        Text(
                            text = "Conflict",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RepaymentActivityCard(
    entry: ActivityEntry.Repayment,
    membersById: Map<String, Member>,
    signedInMemberId: String,
    onClick: () -> Unit
) {
    val repayment = entry.repayment
    val fromName = memberDisplay(membersById, repayment.fromMemberId, signedInMemberId)
    val toName = memberDisplay(membersById, repayment.toMemberId, signedInMemberId)
    val dateLabel = remember(repayment.createdAtMillis) { formatShortTimestamp(repayment.createdAtMillis) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .elasticClickable(
                weight = PressWeight.HEAVY,
                shape = MaterialTheme.shapes.medium,
                onClick = onClick
            ),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                EntryTypeBadge(
                    label = "Repayment",
                    icon = FaSolidIcon.ARROW_RIGHT_ARROW_LEFT,
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                )
                Text(
                    text = PaiseMath.formatPaiseToRupees(repayment.amountPaise),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Text(
                text = "$fromName paid $toName",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )

            Text(
                text = "${confirmationStatusLabel(repayment.confirmationStatus)} · $dateLabel",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (repayment.syncStatus != SyncStatus.SYNCED) {
                SyncStatusBadge(syncStatus = repayment.syncStatus)
            }
        }
    }
}

@Composable
private fun EntryTypeBadge(
    label: String,
    icon: FaSolidIcon,
    containerColor: androidx.compose.ui.graphics.Color,
    contentColor: androidx.compose.ui.graphics.Color
) {
    Surface(
        shape = MaterialTheme.shapes.extraSmall,
        color = containerColor,
        contentColor = contentColor
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FaIcon(icon = icon, contentDescription = null, size = 12.dp)
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium
            )
        }
    }
}

private fun memberDisplay(
    membersById: Map<String, Member>,
    memberId: String,
    signedInMemberId: String
): String {
    val member = membersById[memberId] ?: return "Former member (${memberId.take(4)})"
    return if (member.id == signedInMemberId) "You" else member.displayName
}

private fun confirmationStatusLabel(status: RepaymentConfirmationStatus): String {
    return when (status) {
        RepaymentConfirmationStatus.AWAITING_CONFIRMATION -> "Awaiting confirmation"
        RepaymentConfirmationStatus.CONFIRMED -> "Confirmed"
        RepaymentConfirmationStatus.NOT_RECEIVED -> "Marked not received"
        RepaymentConfirmationStatus.FAILED -> "Payment failed"
    }
}
