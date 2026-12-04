package com.autosplit.app.ui.addexpense

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.autosplit.app.core.currency.PaiseMath
import com.autosplit.app.core.ui.FaIcon
import com.autosplit.app.core.ui.FaSolidIcon
import com.autosplit.app.core.ui.LedgerErrorCard
import com.autosplit.app.core.ui.SpringButton
import com.autosplit.app.domain.model.HouseholdLedgerSnapshot
import com.autosplit.app.domain.model.LoadState
import com.autosplit.app.domain.model.Member
import com.autosplit.app.ui.theme.AutoSplitSpacing
import kotlinx.coroutines.launch
import java.util.UUID

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AddExpenseScreen(
    ledgerState: LoadState<HouseholdLedgerSnapshot>,
    onBack: () -> Unit,
    onRetryLoad: () -> Unit,
    onSaveExpense: suspend (
        householdId: String,
        clientTransactionId: String,
        description: String,
        amountPaise: Long,
        payerId: String,
        orderedParticipantIds: List<String>
    ) -> Result<Boolean>,
    onSaved: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val clientTransactionId = rememberSaveable { UUID.randomUUID().toString() }

    // Description and amount strictly blank on entry
    var description by rememberSaveable { mutableStateOf("") }
    var amountInput by rememberSaveable { mutableStateOf("") }
    var selectedPayerId by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedParticipantIds by rememberSaveable { mutableStateOf<List<String>?>(null) }
    var isSaving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }

    val snapshot = (ledgerState as? LoadState.Ready)?.data

    // Initialize defaults from actual authenticated household members once loaded
    LaunchedEffect(snapshot?.household?.id, snapshot?.members) {
        if (snapshot != null) {
            if (selectedPayerId == null) {
                selectedPayerId = snapshot.signedInMember.id
            }
            if (selectedParticipantIds == null) {
                selectedParticipantIds = snapshot.members.sortedBy { it.sortOrder }.map { it.id }
            }
        }
    }

    val orderedMembers = remember(snapshot?.members) {
        snapshot?.members?.sortedBy { it.sortOrder }.orEmpty()
    }
    val activeParticipantIds = remember(orderedMembers, selectedParticipantIds) {
        val selectedSet = selectedParticipantIds?.toSet().orEmpty()
        orderedMembers.map { it.id }.filter { it in selectedSet }
    }

    val parsedPaise = remember(amountInput) { PaiseMath.parseRupeesToPaise(amountInput) }
    val amountHasInvalidFormat = amountInput.isNotBlank() && parsedPaise == null

    val calculatedShares = remember(parsedPaise, activeParticipantIds) {
        if (parsedPaise != null && activeParticipantIds.isNotEmpty()) {
            PaiseMath.splitEquallyInPaise(parsedPaise, activeParticipantIds)
        } else {
            emptyMap()
        }
    }

    val effectivePayerId = selectedPayerId ?: snapshot?.signedInMember?.id
    val isFormValid = snapshot != null &&
        description.isNotBlank() &&
        parsedPaise != null &&
        effectivePayerId != null &&
        activeParticipantIds.isNotEmpty() &&
        !isSaving

    fun submitExpense() {
        val currentSnapshot = snapshot ?: return
        val amount = parsedPaise ?: return
        val payer = effectivePayerId ?: return
        if (!isFormValid) return

        scope.launch {
            isSaving = true
            saveError = null
            val res = onSaveExpense(
                currentSnapshot.household.id,
                clientTransactionId,
                description,
                amount,
                payer,
                activeParticipantIds
            )
            res.onSuccess {
                onSaved()
            }.onFailure { err ->
                saveError = err.message ?: "Could not save expense."
                isSaving = false
            }
        }
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        focusedBorderColor = MaterialTheme.colorScheme.primary,
        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
    )

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Surface(color = MaterialTheme.colorScheme.background) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        FaIcon(
                            icon = FaSolidIcon.ARROW_LEFT,
                            contentDescription = "Back",
                            size = 18.dp,
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Add expense",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
            }
        },
        bottomBar = {
            if (snapshot != null) {
                Surface(
                    color = MaterialTheme.colorScheme.background,
                    tonalElevation = 0.dp
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .imePadding()
                            .padding(horizontal = AutoSplitSpacing.ScreenHorizontal, vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        SpringButton(
                            onClick = ::submitExpense,
                            enabled = isFormValid,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            modifier = Modifier
                                .widthIn(max = AutoSplitSpacing.MaxContentWidth)
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                        ) {
                            Text(
                                text = if (isSaving) "Saving…" else "Save expense",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            when (ledgerState) {
                is LoadState.Loading -> {
                    Text(
                        text = "Loading household members…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(24.dp)
                    )
                }

                is LoadState.Error -> {
                    Box(modifier = Modifier.padding(AutoSplitSpacing.ScreenHorizontal)) {
                        LedgerErrorCard(
                            title = "Could not load household",
                            message = ledgerState.message,
                            onRetry = onRetryLoad
                        )
                    }
                }

                is LoadState.Ready -> {
                    Column(
                        modifier = Modifier
                            .widthIn(max = AutoSplitSpacing.MaxContentWidth)
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(
                                horizontal = AutoSplitSpacing.ScreenHorizontal,
                                vertical = 8.dp
                            ),
                        verticalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        if (saveError != null) {
                            LedgerErrorCard(
                                title = "Unable to save expense",
                                message = saveError.orEmpty(),
                                onRetry = ::submitExpense
                            )
                        }

                        OutlinedTextField(
                            value = description,
                            onValueChange = { description = it },
                            label = { Text("Description") },
                            placeholder = { Text("Groceries, electricity bill, dinner…") },
                            singleLine = true,
                            colors = fieldColors,
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Sentences,
                                imeAction = ImeAction.Next
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )

                        OutlinedTextField(
                            value = amountInput,
                            onValueChange = { next ->
                                val filtered = next.filter { it.isDigit() || it == '.' }
                                if (filtered.count { it == '.' } <= 1) {
                                    amountInput = filtered
                                }
                            },
                            label = { Text("Amount (₹)") },
                            placeholder = { Text("0.00") },
                            leadingIcon = {
                                FaIcon(
                                    icon = FaSolidIcon.INDIAN_RUPEE,
                                    contentDescription = null,
                                    size = 15.dp,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            },
                            isError = amountHasInvalidFormat,
                            supportingText = if (amountHasInvalidFormat) {
                                { Text("Enter a valid rupee amount up to 2 decimals.") }
                            } else {
                                null
                            },
                            singleLine = true,
                            colors = fieldColors,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Decimal,
                                imeAction = ImeAction.Done
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Paid by",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                orderedMembers.forEach { member ->
                                    val isSelected = member.id == effectivePayerId
                                    MemberSelectionPill(
                                        member = member,
                                        isSignedIn = member.id == snapshot?.signedInMember?.id,
                                        isSelected = isSelected,
                                        role = Role.RadioButton,
                                        onClick = { selectedPayerId = member.id }
                                    )
                                }
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Split between",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "${activeParticipantIds.size} of ${orderedMembers.size} selected",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                orderedMembers.forEach { member ->
                                    val isIncluded = member.id in activeParticipantIds
                                    MemberSelectionPill(
                                        member = member,
                                        isSignedIn = member.id == snapshot?.signedInMember?.id,
                                        isSelected = isIncluded,
                                        role = Role.Checkbox,
                                        onClick = {
                                            val current = activeParticipantIds.toMutableList()
                                            if (isIncluded) {
                                                current.remove(member.id)
                                            } else {
                                                current.add(member.id)
                                            }
                                            selectedParticipantIds = current
                                        }
                                    )
                                }
                            }
                            if (activeParticipantIds.isEmpty()) {
                                Text(
                                    text = "Select at least one roommate who shared this purchase.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }

                        SharePreviewCard(
                            orderedMembers = orderedMembers,
                            signedInMemberId = snapshot?.signedInMember?.id.orEmpty(),
                            calculatedShares = calculatedShares
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MemberSelectionPill(
    member: Member,
    isSignedIn: Boolean,
    isSelected: Boolean,
    role: Role,
    onClick: () -> Unit
) {
    val label = if (isSignedIn) "${member.displayName} (You)" else member.displayName
    Surface(
        shape = MaterialTheme.shapes.small,
        color = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLowest
        },
        contentColor = if (isSelected) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (isSelected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        ),
        modifier = Modifier
            .heightIn(min = 48.dp)
            .semantics { selected = isSelected }
            .clickable(role = role, onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (isSelected) {
                FaIcon(
                    icon = FaSolidIcon.CHECK,
                    contentDescription = null,
                    size = 13.dp
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}

@Composable
private fun SharePreviewCard(
    orderedMembers: List<Member>,
    signedInMemberId: String,
    calculatedShares: Map<String, Long>
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Calculated share preview",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (calculatedShares.isEmpty()) {
                Text(
                    text = "Enter an amount and select roommates to preview each share.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                val includedMembers = orderedMembers.filter { calculatedShares.containsKey(it.id) }
                includedMembers.forEachIndexed { index, member ->
                    val sharePaise = calculatedShares[member.id] ?: 0L
                    val name = if (member.id == signedInMemberId) {
                        "${member.displayName} (You)"
                    } else {
                        member.displayName
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = name,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = PaiseMath.formatPaiseToRupees(sharePaise),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    if (index < includedMembers.lastIndex) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    }
                }
            }
        }
    }
}
