package com.autosplit.app.ui.activity

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.autosplit.app.core.currency.PaiseMath
import com.autosplit.app.core.motion.AutoSplitMotion
import com.autosplit.app.core.motion.PressWeight
import com.autosplit.app.core.motion.elasticClickable
import com.autosplit.app.core.time.PeriodFilter
import com.autosplit.app.core.time.SpendingPeriod
import com.autosplit.app.core.ui.FaIcon
import com.autosplit.app.core.ui.FaSolidIcon
import com.autosplit.app.core.ui.LedgerErrorCard
import com.autosplit.app.core.ui.PressIconButton
import com.autosplit.app.core.ui.PressTextButton
import com.autosplit.app.core.ui.SpringButton
import com.autosplit.app.core.ui.SpringFilterChip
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
import java.time.Instant

enum class ActivityTypeFilter(val label: String) {
    ALL("All"),
    PURCHASES("Purchases"),
    REPAYMENTS("Repayments")
}

enum class ActivityDateFilter(val label: String) {
    ALL_TIME("All time"),
    TODAY("Today"),
    THIS_WEEK("This week"),
    THIS_MONTH("This month")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActivityScreen(
    activityState: LoadState<ActivityUiData>,
    syncBannerState: SyncBannerState = SyncBannerState.Idle,
    onRetry: () -> Unit,
    onDismissSyncBanner: () -> Unit = {},
    onSignInAgain: () -> Unit = {},
    onOpenExpenseDetail: (String) -> Unit = {},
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
    val listState = rememberLazyListState()
    var typeFilter by rememberSaveable { mutableStateOf(ActivityTypeFilter.ALL) }
    var dateFilter by rememberSaveable { mutableStateOf(ActivityDateFilter.ALL_TIME) }
    var selectedRepayment by remember { mutableStateOf<ActivityEntry.Repayment?>(null) }
    var actionBusy by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .widthIn(max = AutoSplitSpacing.MaxContentWidth)
                .fillMaxSize(),
            contentPadding = PaddingValues(
                top = 14.dp,
                bottom = AutoSplitSpacing.ListBottomClearance
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "activity_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = AutoSplitSpacing.ScreenHorizontal),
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
                    PressIconButton(onClick = onRetry) {
                        FaIcon(
                            icon = FaSolidIcon.ROTATE_RIGHT,
                            contentDescription = "Refresh activity",
                            size = 14.dp,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item(key = "activity_filters") {
                val filterRowPadding = PaddingValues(horizontal = AutoSplitSpacing.ScreenHorizontal)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    LazyRow(
                        contentPadding = filterRowPadding,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(ActivityTypeFilter.entries, key = { it.name }) { option ->
                            SpringFilterChip(
                                label = option.label,
                                selected = option == typeFilter,
                                onClick = { typeFilter = option }
                            )
                        }
                    }
                    LazyRow(
                        contentPadding = filterRowPadding,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(ActivityDateFilter.entries, key = { it.name }) { option ->
                            SpringFilterChip(
                                label = option.label,
                                selected = option == dateFilter,
                                onClick = { dateFilter = option }
                            )
                        }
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
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = AutoSplitSpacing.ScreenHorizontal)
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
                                PressTextButton(onClick = onSignInAgain) {
                                    Text("Sign in")
                                }
                            } else {
                                PressTextButton(onClick = onRetry) {
                                    Text("Retry")
                                }
                                PressTextButton(onClick = onDismissSyncBanner) {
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
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = AutoSplitSpacing.ScreenHorizontal),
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
                            onRetry = onRetry,
                            modifier = Modifier.padding(horizontal = AutoSplitSpacing.ScreenHorizontal)
                        )
                    }
                }

                is LoadState.Ready -> {
                    val data = activityState.data
                    val dateRange = when (dateFilter) {
                        ActivityDateFilter.ALL_TIME -> null
                        ActivityDateFilter.TODAY -> PeriodFilter.dateRangeFor(
                            SpendingPeriod.DAY, 0, timezoneId = data.timezoneId
                        )
                        ActivityDateFilter.THIS_WEEK -> PeriodFilter.dateRangeFor(
                            SpendingPeriod.WEEK, 0, timezoneId = data.timezoneId
                        )
                        ActivityDateFilter.THIS_MONTH -> PeriodFilter.dateRangeFor(
                            SpendingPeriod.MONTH, 0, timezoneId = data.timezoneId
                        )
                    }
                    val zone = PeriodFilter.householdZone(data.timezoneId)
                    val filteredEntries = data.entries.filter { entry ->
                        val typeMatch = when (typeFilter) {
                            ActivityTypeFilter.ALL -> true
                            ActivityTypeFilter.PURCHASES -> entry is ActivityEntry.Purchase
                            ActivityTypeFilter.REPAYMENTS -> entry is ActivityEntry.Repayment
                        }
                        val dateMatch = if (dateRange == null) {
                            true
                        } else {
                            val dateIso = when (entry) {
                                is ActivityEntry.Purchase -> entry.expense.purchaseDateIso
                                is ActivityEntry.Repayment -> Instant.ofEpochMilli(entry.repayment.createdAtMillis)
                                    .atZone(zone)
                                    .toLocalDate()
                                    .toString()
                            }
                            dateIso in dateRange
                        }
                        typeMatch && dateMatch
                    }

                    if (filteredEntries.isEmpty()) {
                        item(key = "activity_empty") {
                            val hasActiveFilters = typeFilter != ActivityTypeFilter.ALL ||
                                dateFilter != ActivityDateFilter.ALL_TIME
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .animateItem()
                                    .padding(horizontal = AutoSplitSpacing.ScreenHorizontal),
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                AnimatedContent(
                                    targetState = data.entries.isEmpty(),
                                    transitionSpec = {
                                        fadeIn(AutoSplitMotion.contentFadeTween()) togetherWith
                                            fadeOut(AutoSplitMotion.contentFadeTween(120))
                                    },
                                    label = "activityEmptyFade"
                                ) { completelyEmpty ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 18.dp, vertical = 16.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = if (completelyEmpty) "No activity yet" else "No matching activity",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (!completelyEmpty && hasActiveFilters) {
                                            PressTextButton(
                                                onClick = {
                                                    typeFilter = ActivityTypeFilter.ALL
                                                    dateFilter = ActivityDateFilter.ALL_TIME
                                                }
                                            ) {
                                                Text("Reset filters")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        items(
                            items = filteredEntries,
                            key = { it.id }
                        ) { entry ->
                            Box(
                                modifier = Modifier
                                    .animateItem()
                                    .padding(horizontal = AutoSplitSpacing.ScreenHorizontal)
                            ) {
                                when (entry) {
                                    is ActivityEntry.Purchase -> PurchaseActivityCard(
                                        entry = entry,
                                        membersById = data.membersById,
                                        signedInMemberId = data.signedInMemberId,
                                        onClick = { onOpenExpenseDetail(entry.expense.id) },
                                        onDirectEdit = { onEditExpense(entry.expense.id) }
                                    )
                                    is ActivityEntry.Repayment -> RepaymentActivityCard(
                                        entry = entry,
                                        membersById = data.membersById,
                                        signedInMemberId = data.signedInMemberId,
                                        onClick = { selectedRepayment = entry }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val repaymentEntry = selectedRepayment
    val readyData = (activityState as? LoadState.Ready)?.data
    if (repaymentEntry != null && readyData != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { if (!actionBusy) selectedRepayment = null },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = AutoSplitSpacing.ScreenHorizontal)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                val rep = repaymentEntry.repayment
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
                                    selectedRepayment = null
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
                                    selectedRepayment = null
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

@Composable
private fun PurchaseActivityCard(
    entry: ActivityEntry.Purchase,
    membersById: Map<String, Member>,
    signedInMemberId: String,
    onClick: () -> Unit,
    onDirectEdit: () -> Unit
) {
    val expense = entry.expense
    val contrib = expense.effectivePayerContributions()
    val payerName = if (contrib.size > 1) {
        contrib.keys.sorted().joinToString(" & ") { uid ->
            memberDisplay(membersById, uid, signedInMemberId)
        }
    } else {
        memberDisplay(membersById, expense.payerId, signedInMemberId)
    }
    val myShare = expense.participantShares[signedInMemberId] ?: 0L
    val canEdit = expense.recordedById == signedInMemberId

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
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = PaiseMath.formatPaiseToRupees(expense.amountPaise),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (canEdit) {
                        PressIconButton(
                            onClick = onDirectEdit,
                            modifier = Modifier.size(36.dp)
                        ) {
                            FaIcon(
                                icon = FaSolidIcon.PEN_TO_SQUARE,
                                contentDescription = "Edit ${expense.description}",
                                size = 13.dp,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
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
