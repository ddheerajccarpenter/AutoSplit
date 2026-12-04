package com.autosplit.app.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.autosplit.app.core.currency.PaiseMath
import com.autosplit.app.core.time.SpendingPeriod
import com.autosplit.app.core.ui.FaIcon
import com.autosplit.app.core.ui.FaSolidIcon
import com.autosplit.app.core.ui.LedgerErrorCard
import com.autosplit.app.core.ui.SyncStatusBadge
import com.autosplit.app.data.repository.SyncBannerState
import com.autosplit.app.domain.model.ExpenseRecord
import com.autosplit.app.domain.model.HouseholdDefaults
import com.autosplit.app.domain.model.LoadState
import com.autosplit.app.domain.model.Member
import com.autosplit.app.ui.HomeUiData
import com.autosplit.app.ui.theme.AutoSplitSpacing
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun HomeScreen(
    homeState: LoadState<HomeUiData>,
    selectedPeriod: SpendingPeriod,
    syncBannerState: SyncBannerState,
    onSelectPeriod: (SpendingPeriod) -> Unit,
    onRetry: () -> Unit,
    onDismissSyncBanner: () -> Unit,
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
            verticalArrangement = Arrangement.spacedBy(AutoSplitSpacing.SectionGap)
        ) {
            item(key = "header") {
                val householdTitle = (homeState as? LoadState.Ready)?.data?.household?.name ?: "Auto Split"
                val memberSubtitle = (homeState as? LoadState.Ready)?.data?.signedInMember?.displayName
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = householdTitle,
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (memberSubtitle != null) {
                            Text(
                                text = "Signed in as $memberSubtitle · 3 roommates",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(onClick = onRetry) {
                        FaIcon(
                            icon = FaSolidIcon.ROTATE_RIGHT,
                            contentDescription = "Refresh household ledger",
                            size = 18.dp,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (syncBannerState is SyncBannerState.Error) {
                item(key = "sync_error") {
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
                                text = syncBannerState.message,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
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

            item(key = "period_selector") {
                PeriodSegmentedSelector(
                    selectedPeriod = selectedPeriod,
                    onSelectPeriod = onSelectPeriod
                )
            }

            when (homeState) {
                is LoadState.Loading -> {
                    item(key = "loading_overview") {
                        OverviewAmountsCard(
                            roomSpendingText = "—",
                            myShareText = "—",
                            periodLabel = selectedPeriod.label
                        )
                    }
                    item(key = "loading_rent") {
                        MonthlyRentCard(
                            perPersonPaise = HouseholdDefaults.MONTHLY_RENT_PER_PERSON_PAISE,
                            totalPaise = HouseholdDefaults.MONTHLY_RENT_TOTAL_PAISE,
                            memberCount = HouseholdDefaults.HOUSEHOLD_CAPACITY
                        )
                    }
                    item(key = "loading_recent") {
                        Text(
                            text = "Recent expenses",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Loading expenses…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                is LoadState.Error -> {
                    item(key = "error_overview") {
                        LedgerErrorCard(
                            title = "Could not load household ledger",
                            message = homeState.message,
                            onRetry = onRetry
                        )
                    }
                }

                is LoadState.Ready -> {
                    val data = homeState.data
                    item(key = "amounts_card") {
                        OverviewAmountsCard(
                            roomSpendingText = PaiseMath.formatPaiseToRupees(data.overview.roomSpendingPaise),
                            myShareText = PaiseMath.formatPaiseToRupees(data.overview.mySharePaise),
                            periodLabel = selectedPeriod.label
                        )
                    }

                    item(key = "rent_card") {
                        MonthlyRentCard(
                            perPersonPaise = data.household.monthlyRentPerPersonPaise,
                            totalPaise = data.household.monthlyRentTotalPaise,
                            memberCount = data.household.memberCapacity
                        )
                    }

                    item(key = "recent_header") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Recent expenses",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Text(
                                text = selectedPeriod.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (data.overview.recentExpenses.isEmpty()) {
                        item(key = "empty_expenses") {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                Text(
                                    text = "No expenses yet",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 20.dp)
                                )
                            }
                        }
                    } else {
                        items(
                            items = data.overview.recentExpenses,
                            key = { it.id }
                        ) { expense ->
                            RecentExpenseRow(
                                expense = expense,
                                membersById = data.membersById,
                                signedInMemberId = data.signedInMember.id
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PeriodSegmentedSelector(
    selectedPeriod: SpendingPeriod,
    onSelectPeriod: (SpendingPeriod) -> Unit
) {
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        SpendingPeriod.entries.forEachIndexed { index, period ->
            SegmentedButton(
                selected = period == selectedPeriod,
                onClick = { onSelectPeriod(period) },
                shape = SegmentedButtonDefaults.itemShape(
                    index = index,
                    count = SpendingPeriod.entries.size
                ),
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    activeContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    inactiveContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            ) {
                Text(
                    text = period.label,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun OverviewAmountsCard(
    roomSpendingText: String,
    myShareText: String,
    periodLabel: String
) {
    // Solid high-contrast surface for primary financial amounts; Room spending gets strongest visual weight
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Room spending ($periodLabel)",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = roomSpendingText,
                    style = MaterialTheme.typography.displayMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "My share",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = myShareText,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
private fun MonthlyRentCard(
    perPersonPaise: Long,
    totalPaise: Long,
    memberCount: Int
) {
    // Quieter container; always displays configured monthly amounts without recording an expense
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                FaIcon(
                    icon = FaSolidIcon.BUILDING,
                    contentDescription = null,
                    size = 17.dp,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Monthly rent",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${PaiseMath.formatPaiseToRupees(perPersonPaise)} / person · $memberCount roommates",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = PaiseMath.formatPaiseToRupees(totalPaise),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun RecentExpenseRow(
    expense: ExpenseRecord,
    membersById: Map<String, Member>,
    signedInMemberId: String
) {
    val payerName = membersById[expense.payerId]?.let {
        if (it.id == signedInMemberId) "${it.displayName} (You)" else it.displayName
    } ?: "Roommate"
    val myShare = expense.participantShares[signedInMemberId] ?: 0L
    val dateLabel = remember(expense.createdAtMillis) {
        formatShortTimestamp(expense.createdAtMillis)
    }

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
            verticalAlignment = Alignment.Top
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = expense.description,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Paid by $payerName · $dateLabel",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (expense.syncStatus != com.autosplit.app.domain.model.SyncStatus.SYNCED) {
                    SyncStatusBadge(
                        syncStatus = expense.syncStatus,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = PaiseMath.formatPaiseToRupees(expense.amountPaise),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = if (myShare > 0L) "Your share ${PaiseMath.formatPaiseToRupees(myShare)}" else "Not included",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private val shortDateTimeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("d MMM, h:mm a", Locale.getDefault())

internal fun formatShortTimestamp(epochMillis: Long): String {
    return Instant.ofEpochMilli(epochMillis)
        .atZone(ZoneId.systemDefault())
        .format(shortDateTimeFormatter)
}
