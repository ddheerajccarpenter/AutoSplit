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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.autosplit.app.core.currency.PaiseMath
import com.autosplit.app.core.ui.FaIcon
import com.autosplit.app.core.ui.FaSolidIcon
import com.autosplit.app.core.ui.LedgerErrorCard
import com.autosplit.app.core.ui.SyncStatusBadge
import com.autosplit.app.domain.model.ActivityEntry
import com.autosplit.app.domain.model.LoadState
import com.autosplit.app.domain.model.Member
import com.autosplit.app.domain.model.PaymentProvider
import com.autosplit.app.domain.model.RepaymentConfirmationStatus
import com.autosplit.app.domain.model.SyncStatus
import com.autosplit.app.ui.ActivityUiData
import com.autosplit.app.ui.home.formatShortTimestamp
import com.autosplit.app.ui.theme.AutoSplitSpacing

@Composable
fun ActivityScreen(
    activityState: LoadState<ActivityUiData>,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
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
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Activity",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Chronological record of shared purchases and repayments",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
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
                                    signedInMemberId = data.signedInMemberId
                                )
                                is ActivityEntry.Repayment -> RepaymentActivityCard(
                                    entry = entry,
                                    membersById = data.membersById,
                                    signedInMemberId = data.signedInMemberId
                                )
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
    signedInMemberId: String
) {
    val expense = entry.expense
    val payerName = membersById[expense.payerId]?.let {
        if (it.id == signedInMemberId) "${it.displayName} (You)" else it.displayName
    } ?: "Roommate"
    val myShare = expense.participantShares[signedInMemberId] ?: 0L
    val dateLabel = remember(expense.createdAtMillis) { formatShortTimestamp(expense.createdAtMillis) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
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
                    text = "Paid by $payerName · $dateLabel",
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

            if (expense.syncStatus != SyncStatus.SYNCED) {
                SyncStatusBadge(syncStatus = expense.syncStatus)
            }
        }
    }
}

@Composable
private fun RepaymentActivityCard(
    entry: ActivityEntry.Repayment,
    membersById: Map<String, Member>,
    signedInMemberId: String
) {
    val repayment = entry.repayment
    val fromName = membersById[repayment.fromMemberId]?.let {
        if (it.id == signedInMemberId) "You" else it.displayName
    } ?: "Roommate"
    val toName = membersById[repayment.toMemberId]?.let {
        if (it.id == signedInMemberId) "You" else it.displayName
    } ?: "Roommate"
    val dateLabel = remember(repayment.createdAtMillis) { formatShortTimestamp(repayment.createdAtMillis) }

    val statusText = when (repayment.confirmationStatus) {
        RepaymentConfirmationStatus.CONFIRMED -> "Confirmed"
        RepaymentConfirmationStatus.PENDING_VERIFICATION -> "Pending verification"
        RepaymentConfirmationStatus.FAILED -> "Payment failed"
    }
    val providerSuffix = if (repayment.paymentProvider == PaymentProvider.CASHFREE) {
        " · Cashfree"
    } else {
        ""
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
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

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "$statusText$providerSuffix · $dateLabel",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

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
