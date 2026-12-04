package com.autosplit.app.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import com.autosplit.app.core.ui.PressIconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import com.autosplit.app.core.ui.PressCard
import androidx.compose.material3.Text
import com.autosplit.app.core.ui.PressTextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.autosplit.app.BuildConfig
import com.autosplit.app.core.currency.PaiseMath
import com.autosplit.app.core.motion.PressWeight
import com.autosplit.app.core.motion.elasticClickable
import com.autosplit.app.core.time.PeriodFilter
import com.autosplit.app.core.time.SpendingPeriod
import com.autosplit.app.core.ui.FaIcon
import com.autosplit.app.core.ui.FaSolidIcon
import com.autosplit.app.core.ui.LedgerErrorCard
import com.autosplit.app.core.ui.SyncStatusBadge
import com.autosplit.app.data.repository.SyncBannerState
import com.autosplit.app.domain.model.ExpenseRecord
import com.autosplit.app.domain.model.LoadState
import com.autosplit.app.domain.model.Member
import com.autosplit.app.domain.model.SyncStatus
import com.autosplit.app.ui.HomeUiData
import com.autosplit.app.ui.theme.AutoSplitSpacing
import com.autosplit.app.ui.theme.LocalAutoSplitExtendedColors
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun HomeScreen(
    homeState: LoadState<HomeUiData>,
    selectedPeriod: SpendingPeriod,
    periodOffset: Int,
    syncBannerState: SyncBannerState,
    onSelectPeriod: (SpendingPeriod) -> Unit,
    onShiftPeriod: (Int) -> Unit,
    onRetry: () -> Unit,
    onDismissSyncBanner: () -> Unit,
    onSignInAgain: () -> Unit = {},
    onOpenAccount: () -> Unit = {},
    onOpenExpenseDetail: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val readyData = (homeState as? LoadState.Ready)?.data
    val listState = rememberLazyListState()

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
                start = AutoSplitSpacing.ScreenHorizontal,
                end = AutoSplitSpacing.ScreenHorizontal,
                top = 12.dp,
                bottom = AutoSplitSpacing.ListBottomClearance
            ),
            verticalArrangement = Arrangement.spacedBy(AutoSplitSpacing.SectionGap)
        ) {
            item(key = "header") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Auto Split",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (BuildConfig.IS_DEBUG_BUILD) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.tertiaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                                ) {
                                    Text(
                                        text = "DEBUG",
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            PressIconButton(
                                onClick = onRetry,
                                modifier = Modifier.size(44.dp)
                            ) {
                                FaIcon(
                                    icon = FaSolidIcon.ROTATE_RIGHT,
                                    contentDescription = "Sync household ledger",
                                    size = 14.dp,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            PressIconButton(
                                onClick = onOpenAccount,
                                modifier = Modifier.size(48.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surfaceContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    FaIcon(
                                        icon = FaSolidIcon.USER,
                                        contentDescription = "Account and payment details",
                                        size = 15.dp,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        text = "Overview",
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
            }

            if (syncBannerState is SyncBannerState.Error || syncBannerState is SyncBannerState.AuthExpired) {
                val bannerMsg = when (syncBannerState) {
                    is SyncBannerState.Error -> syncBannerState.message
                    is SyncBannerState.AuthExpired -> syncBannerState.message
                    else -> ""
                }
                item(key = "sync_error") {
                    PressCard(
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
                                text = bannerMsg,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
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
            }

            item(key = "period_selector") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PeriodPillSelector(
                        selectedPeriod = selectedPeriod,
                        onSelectPeriod = onSelectPeriod
                    )
                    val periodLabel = readyData?.overview?.periodLabel
                        ?: PeriodFilter.dateRangeFor(selectedPeriod, periodOffset).displayLabel
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PressIconButton(
                            onClick = { onShiftPeriod(-1) },
                            modifier = Modifier.size(40.dp)
                        ) {
                            FaIcon(
                                icon = FaSolidIcon.ARROW_LEFT,
                                contentDescription = "Previous ${selectedPeriod.label.lowercase()}",
                                size = 13.dp,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = periodLabel,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        PressIconButton(
                            onClick = { onShiftPeriod(1) },
                            enabled = periodOffset < 0,
                            modifier = Modifier.size(40.dp)
                        ) {
                            FaIcon(
                                icon = FaSolidIcon.ARROW_RIGHT,
                                contentDescription = "Next ${selectedPeriod.label.lowercase()}",
                                size = 13.dp,
                                tint = if (periodOffset < 0) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant
                                }
                            )
                        }
                    }
                }
            }

            when (homeState) {
                is LoadState.Loading -> {
                    item(key = "loading_overview") {
                        OverviewHeroSpendingCard(
                            roomSpendingText = "—",
                            myShareText = "—"
                        )
                    }
                    item(key = "loading_recent") {
                        RecentExpensesHeader()
                        Spacer(modifier = Modifier.height(8.dp))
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
                        OverviewHeroSpendingCard(
                            roomSpendingText = PaiseMath.formatPaiseToRupees(data.overview.roomSpendingPaise),
                            myShareText = PaiseMath.formatPaiseToRupees(data.overview.mySharePaise)
                        )
                    }

                    item(key = "recent_header") {
                        RecentExpensesHeader()
                    }

                    if (data.overview.recentExpenses.isEmpty()) {
                        item(key = "empty_expenses") {
                            PressCard(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow
                            ) {
                                Text(
                                    text = "No expenses yet",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 18.dp, vertical = 18.dp)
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
                                signedInMemberId = data.signedInMember.id,
                                onClick = { onOpenExpenseDetail(expense.id) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PeriodPillSelector(
    selectedPeriod: SpendingPeriod,
    onSelectPeriod: (SpendingPeriod) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SpendingPeriod.entries.forEach { period ->
                val isSelected = period == selectedPeriod
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 44.dp)
                        .semantics { selected = isSelected }
                        .elasticClickable(
                            weight = PressWeight.LIGHT,
                            shape = RoundedCornerShape(50),
                            role = Role.Tab,
                            onClick = { onSelectPeriod(period) }
                        )
                        .clip(RoundedCornerShape(50))
                        .background(
                            if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                Color.Transparent
                            }
                        )
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = period.label,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                        ),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun OverviewHeroSpendingCard(
    roomSpendingText: String,
    myShareText: String
) {
    val extended = LocalAutoSplitExtendedColors.current
    PressCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = extended.heroSurface,
        border = if (extended.heroBorder != Color.Transparent) {
            BorderStroke(1.dp, extended.heroBorder)
        } else {
            null
        }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp, vertical = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.Top
        ) {
            Column(
                modifier = Modifier.weight(1.1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Room spending",
                    style = MaterialTheme.typography.titleSmall,
                    color = extended.onHeroSurfaceMuted
                )
                Text(
                    text = roomSpendingText,
                    style = MaterialTheme.typography.displayMedium,
                    color = extended.onHeroSurface
                )
            }
            Column(
                modifier = Modifier.weight(0.9f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "My share",
                    style = MaterialTheme.typography.titleSmall,
                    color = extended.onHeroSurfaceMuted
                )
                Text(
                    text = myShareText,
                    style = MaterialTheme.typography.headlineMedium,
                    color = extended.onHeroSurface
                )
            }
        }
    }
}

@Composable
private fun RecentExpensesHeader() {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FaIcon(
            icon = FaSolidIcon.RECEIPT,
            contentDescription = null,
            size = 16.dp,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = "Recent expenses",
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onBackground
        )
    }
}

@Composable
private fun RecentExpenseRow(
    expense: ExpenseRecord,
    membersById: Map<String, Member>,
    signedInMemberId: String,
    onClick: () -> Unit
) {
    val payerName = membersById[expense.payerId]?.let {
        if (it.id == signedInMemberId) "${it.displayName} (You)" else it.displayName
    } ?: "Former member (${expense.payerId.take(4)})"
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
                    text = "Paid by $payerName · ${expense.purchaseDateIso}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (expense.recordedById != expense.payerId) {
                    val recorder = membersById[expense.recordedById]?.displayName
                        ?: "Former member (${expense.recordedById.take(4)})"
                    Text(
                        text = "Recorded by $recorder",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (expense.syncStatus != SyncStatus.SYNCED) {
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

private val monthYearFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())

internal fun formatShortTimestamp(epochMillis: Long): String {
    return Instant.ofEpochMilli(epochMillis)
        .atZone(ZoneId.systemDefault())
        .format(shortDateTimeFormatter)
}

internal fun formatYearMonthLabel(yearMonth: String): String {
    return runCatching { YearMonth.parse(yearMonth).format(monthYearFormatter) }
        .getOrDefault(yearMonth)
}
