package com.autosplit.app.ui.activity

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import com.autosplit.app.core.ui.PressIconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import com.autosplit.app.core.ui.PressTextButton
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
import com.autosplit.app.core.ui.FaIcon
import com.autosplit.app.core.ui.FaSolidIcon
import com.autosplit.app.core.ui.LedgerErrorCard
import com.autosplit.app.core.ui.SpringButton
import com.autosplit.app.core.ui.SpringOutlinedButton
import com.autosplit.app.core.ui.SyncStatusBadge
import com.autosplit.app.domain.model.HouseholdLedgerSnapshot
import com.autosplit.app.domain.model.LoadState
import com.autosplit.app.domain.model.Member
import com.autosplit.app.domain.model.SyncStatus
import com.autosplit.app.ui.theme.AutoSplitSpacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Composable
fun PurchaseDetailScreen(
    ledgerState: LoadState<HouseholdLedgerSnapshot>,
    expenseId: String,
    onBack: () -> Unit,
    onRetryLoad: () -> Unit,
    onEditExpense: (String) -> Unit,
    onDeleteExpense: suspend (
        householdId: String,
        signedInMemberId: String,
        expenseId: String
    ) -> Result<Unit>,
    onDeleted: () -> Unit,
    onRetryFailedExpense: (String) -> Unit = {},
    onDiscardFailedExpense: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var isDeleting by remember { mutableStateOf(false) }
    var actionError by remember { mutableStateOf<String?>(null) }

    val snapshot = (ledgerState as? LoadState.Ready)?.data
    val expense = remember(snapshot, expenseId) {
        snapshot?.expenses?.firstOrNull { it.id == expenseId }
    }
    val membersById = remember(snapshot) {
        snapshot?.members?.associateBy { it.id }.orEmpty()
    }

    if (showDeleteConfirm && snapshot != null && expense != null) {
        val payerName = detailMemberName(membersById, expense.payerId, snapshot.signedInMember.id)
        AlertDialog(
            onDismissRequest = { if (!isDeleting) showDeleteConfirm = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            title = { Text("Delete purchase?") },
            text = {
                Text(
                    "Delete \"${expense.description}\" (${PaiseMath.formatPaiseToRupees(expense.amountPaise)} on ${expense.purchaseDateIso}, paid by $payerName)? Totals and balances will recalculate automatically."
                )
            },
            confirmButton = {
                SpringButton(
                    onClick = {
                        scope.launch(Dispatchers.Main.immediate) {
                            isDeleting = true
                            actionError = null
                            onDeleteExpense(snapshot.household.id, snapshot.signedInMember.id, expense.id)
                                .onSuccess {
                                    isDeleting = false
                                    showDeleteConfirm = false
                                    onDeleted()
                                }
                                .onFailure { err ->
                                    isDeleting = false
                                    showDeleteConfirm = false
                                    actionError = err.message ?: "Unable to delete purchase."
                                }
                        }
                    },
                    enabled = !isDeleting,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text(if (isDeleting) "Deleting…" else "Delete")
                }
            },
            dismissButton = {
                PressTextButton(
                    onClick = { showDeleteConfirm = false },
                    enabled = !isDeleting
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Surface(color = MaterialTheme.colorScheme.background) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = AutoSplitSpacing.ScreenHorizontal, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    PressIconButton(onClick = onBack, enabled = !isDeleting) {
                        FaIcon(
                            icon = FaSolidIcon.ARROW_LEFT,
                            contentDescription = "Back",
                            size = 18.dp,
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    Text(
                        text = "Purchase details",
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            when (ledgerState) {
                is LoadState.Loading -> {
                    Text(
                        text = "Loading purchase…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(24.dp)
                    )
                }

                is LoadState.Error -> {
                    Box(modifier = Modifier.padding(AutoSplitSpacing.ScreenHorizontal)) {
                        LedgerErrorCard(
                            title = "Could not load purchase",
                            message = ledgerState.message,
                            onRetry = onRetryLoad
                        )
                    }
                }

                is LoadState.Ready -> {
                    val data = ledgerState.data
                    if (expense == null) {
                        Column(
                            modifier = Modifier
                                .widthIn(max = AutoSplitSpacing.MaxContentWidth)
                                .fillMaxWidth()
                                .padding(AutoSplitSpacing.ScreenHorizontal, 24.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Text(
                                text = "This purchase is no longer available.",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            SpringOutlinedButton(onClick = onBack) {
                                Text("Go back")
                            }
                        }
                    } else {
                        val payerName = detailMemberName(membersById, expense.payerId, data.signedInMember.id)
                        val recorderName = detailMemberName(membersById, expense.recordedById, data.signedInMember.id)
                        val canManage = expense.recordedById == data.signedInMember.id

                        Column(
                            modifier = Modifier
                                .widthIn(max = AutoSplitSpacing.MaxContentWidth)
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = AutoSplitSpacing.ScreenHorizontal, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            if (actionError != null) {
                                LedgerErrorCard(
                                    title = "Unable to update purchase",
                                    message = actionError.orEmpty(),
                                    onRetry = { showDeleteConfirm = true }
                                )
                            }

                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                Column(
                                    modifier = Modifier.padding(18.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = expense.description,
                                        style = MaterialTheme.typography.titleLarge,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = PaiseMath.formatPaiseToRupees(expense.amountPaise),
                                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = "${expense.purchaseDateIso} · Paid by $payerName",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    val contrib = expense.effectivePayerContributions()
                                    if (contrib.size > 1) {
                                        val breakdown = contrib.entries.sortedBy { it.key }.joinToString(", ") { (uid, amt) ->
                                            "${detailMemberName(membersById, uid, data.signedInMember.id)}: ${PaiseMath.formatPaiseToRupees(amt)}"
                                        }
                                        Text(
                                            text = "Payers: $breakdown",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        text = "Split: ${expense.splitMode.label} · Category: ${expense.category}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (!expense.notes.isNullOrBlank()) {
                                        Text(
                                            text = "Note: ${expense.notes}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        text = "Recorded by $recorderName",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (expense.syncStatus != SyncStatus.SYNCED) {
                                        SyncStatusBadge(
                                            syncStatus = expense.syncStatus,
                                            modifier = Modifier.padding(top = 4.dp)
                                        )
                                    }
                                }
                            }

                            if (expense.syncStatus == SyncStatus.SYNC_FAILED) {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.errorContainer,
                                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = "Sync failed",
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                                        )
                                        Text(
                                            text = expense.syncError ?: "Unable to upload this entry automatically.",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            SpringButton(
                                                onClick = { onRetryFailedExpense(expense.id) },
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Text("Retry upload")
                                            }
                                            SpringOutlinedButton(
                                                onClick = {
                                                    onDiscardFailedExpense(expense.id)
                                                    onDeleted()
                                                },
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Text("Discard")
                                            }
                                        }
                                    }
                                }
                            }

                            if (expense.conflictInfo != null) {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.errorContainer,
                                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = "Edit conflict detected",
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                                        )
                                        Text(
                                            text = expense.conflictInfo.message,
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                        Text(
                                            text = "Your pending edit: ${expense.conflictInfo.localDescription} · ${
                                                PaiseMath.formatPaiseToRupees(expense.conflictInfo.localAmountPaise)
                                            } (${expense.conflictInfo.localPurchaseDateIso})",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                }
                            }

                            if (expense.splitDetails != null && expense.splitDetails.items.isNotEmpty()) {
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = "Itemised breakdown",
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        expense.splitDetails.items.forEach { item ->
                                            val who = item.memberWeights.keys.joinToString(", ") { uid ->
                                                detailMemberName(membersById, uid, data.signedInMember.id)
                                            }
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = if (item.quantity > 1) "${item.name} × ${item.quantity}" else item.name,
                                                        style = MaterialTheme.typography.bodyMedium
                                                    )
                                                    Text(
                                                        text = who,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                                Text(
                                                    text = PaiseMath.formatPaiseToRupees(item.lineTotalPaise),
                                                    style = MaterialTheme.typography.titleSmall
                                                )
                                            }
                                        }
                                        val det = expense.splitDetails
                                        if (det.taxPaise > 0L) {
                                            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                                                Text("Tax / GST", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                Text(PaiseMath.formatPaiseToRupees(det.taxPaise), style = MaterialTheme.typography.bodySmall)
                                            }
                                        }
                                        if (det.deliveryPaise > 0L) {
                                            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                                                Text("Delivery", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                Text(PaiseMath.formatPaiseToRupees(det.deliveryPaise), style = MaterialTheme.typography.bodySmall)
                                            }
                                        }
                                        if (det.tipPaise > 0L) {
                                            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                                                Text("Tip", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                Text(PaiseMath.formatPaiseToRupees(det.tipPaise), style = MaterialTheme.typography.bodySmall)
                                            }
                                        }
                                        if (det.discountPaise > 0L) {
                                            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                                                Text("Discount", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                Text("-${PaiseMath.formatPaiseToRupees(det.discountPaise)}", style = MaterialTheme.typography.bodySmall)
                                            }
                                        }
                                    }
                                }
                            }

                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                        Text(
                                            text = "Shares",
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        expense.participantShares.forEach { (uid, share) ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text(
                                                    text = detailMemberName(membersById, uid, data.signedInMember.id),
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                                Text(
                                                    text = PaiseMath.formatPaiseToRupees(share),
                                                    style = MaterialTheme.typography.titleSmall,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                        }
                                    }
                                }

                            if (expense.evidenceRefs.isNotEmpty()) {
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = "Linked evidence & receipts",
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        expense.evidenceRefs.forEachIndexed { idx, ref ->
                                            if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                            Text(
                                                text = "${ref.sourceType.name.replace('_', ' ')} · ${ref.summary}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            ref.reference?.let { ext ->
                                                Text(
                                                    text = "Ref: $ext",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            if (expense.editHistory.isNotEmpty()) {
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = "Edit history",
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        expense.editHistory.forEachIndexed { idx, h ->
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

                            if (canManage) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    SpringButton(
                                        onClick = { onEditExpense(expense.id) },
                                        enabled = !isDeleting,
                                        shape = RoundedCornerShape(50),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 50.dp)
                                    ) {
                                        FaIcon(icon = FaSolidIcon.PEN_TO_SQUARE, contentDescription = null, size = 14.dp)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Edit purchase", style = MaterialTheme.typography.labelLarge)
                                    }
                                    SpringOutlinedButton(
                                        onClick = { showDeleteConfirm = true },
                                        enabled = !isDeleting,
                                        shape = RoundedCornerShape(50),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 50.dp)
                                    ) {
                                        FaIcon(
                                            icon = FaSolidIcon.TRASH,
                                            contentDescription = null,
                                            size = 14.dp,
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "Delete",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun detailMemberName(
    membersById: Map<String, Member>,
    memberId: String,
    signedInMemberId: String
): String {
    val member = membersById[memberId] ?: return "Former member (${memberId.take(4)})"
    return if (member.id == signedInMemberId) "You" else member.displayName
}
