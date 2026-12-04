package com.autosplit.app.ui.addexpense

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import com.autosplit.app.core.ui.PressIconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import com.autosplit.app.core.ui.PressTextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.autosplit.app.core.currency.PaiseMath
import com.autosplit.app.core.motion.AutoSplitMotion
import com.autosplit.app.core.motion.PressWeight
import com.autosplit.app.core.motion.elasticClickable
import com.autosplit.app.core.motion.rememberReducedMotionEnabled
import com.autosplit.app.core.time.PeriodFilter
import com.autosplit.app.core.ui.FaIcon
import com.autosplit.app.core.ui.FaSolidIcon
import com.autosplit.app.core.ui.LedgerErrorCard
import com.autosplit.app.core.ui.SpringButton
import com.autosplit.app.domain.model.HouseholdLedgerSnapshot
import com.autosplit.app.domain.model.LoadState
import com.autosplit.app.domain.model.Member
import com.autosplit.app.ui.theme.AutoSplitSpacing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun AddExpenseScreen(
    ledgerState: LoadState<HouseholdLedgerSnapshot>,
    editingExpenseId: String? = null,
    focusAmountOnEntry: Boolean = false,
    shakePulseTrigger: Int = 0,
    onBack: () -> Unit,
    onRetryLoad: () -> Unit,
    onSaveExpense: suspend (
        householdId: String,
        signedInMemberId: String,
        clientOperationId: String,
        description: String,
        amountPaise: Long,
        payerId: String,
        purchaseDateIso: String,
        orderedParticipantIds: List<String>
    ) -> Result<Boolean>,
    onEditExpense: suspend (
        householdId: String,
        signedInMemberId: String,
        expenseId: String,
        newDescription: String,
        newAmountPaise: Long,
        newPayerId: String,
        newPurchaseDateIso: String,
        orderedParticipantIds: List<String>
    ) -> Result<Unit> = { _, _, _, _, _, _, _, _ -> Result.success(Unit) },
    onDeleteExpense: suspend (
        householdId: String,
        signedInMemberId: String,
        expenseId: String
    ) -> Result<Unit> = { _, _, _ -> Result.success(Unit) },
    onSaved: () -> Unit,
    onDeleted: () -> Unit = onSaved,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val clientOperationId = rememberSaveable { UUID.randomUUID().toString() }
    val amountFocusRequester = remember { FocusRequester() }
    val amountPulseAnim = remember { Animatable(1f) }
    val reducedMotion = rememberReducedMotionEnabled()

    LaunchedEffect(focusAmountOnEntry, shakePulseTrigger) {
        if (focusAmountOnEntry || shakePulseTrigger > 0) {
            runCatching { amountFocusRequester.requestFocus() }
            if (!reducedMotion) {
                amountPulseAnim.snapTo(0.92f)
                amountPulseAnim.animateTo(
                    1f,
                    animationSpec = spring(
                        dampingRatio = 0.42f,
                        stiffness = Spring.StiffnessMediumLow
                    )
                )
            }
        }
    }

    val snapshot = (ledgerState as? LoadState.Ready)?.data
    val existingExpense = remember(snapshot, editingExpenseId) {
        if (editingExpenseId == null) null
        else snapshot?.expenses?.firstOrNull { it.id == editingExpenseId }
    }

    // Description and amount start strictly blank on new expense; preserved across rotation
    var description by rememberSaveable { mutableStateOf("") }
    var amountInput by rememberSaveable { mutableStateOf("") }
    var selectedPayerId by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedParticipantIds by rememberSaveable { mutableStateOf<List<String>?>(null) }
    var purchaseDateIso by rememberSaveable { mutableStateOf<String?>(null) }
    var initializedFromEdit by rememberSaveable { mutableStateOf(false) }

    var payerExpanded by rememberSaveable { mutableStateOf(false) }
    var participantsExpanded by rememberSaveable { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showDiscardDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(snapshot?.household?.id, snapshot?.members, existingExpense?.id) {
        if (snapshot != null) {
            if (existingExpense != null && !initializedFromEdit) {
                initializedFromEdit = true
                description = existingExpense.description
                amountInput = BigDecimal(existingExpense.amountPaise)
                    .movePointLeft(2)
                    .stripTrailingZeros()
                    .toPlainString()
                selectedPayerId = existingExpense.payerId
                selectedParticipantIds = existingExpense.participantShares.keys.toList()
                purchaseDateIso = existingExpense.purchaseDateIso
            } else if (existingExpense == null && editingExpenseId == null) {
                if (selectedPayerId == null) {
                    selectedPayerId = snapshot.signedInMember.id
                }
                if (selectedParticipantIds == null) {
                    selectedParticipantIds = snapshot.members.sortedBy { it.sortOrder }.map { it.id }
                }
                if (purchaseDateIso == null) {
                    purchaseDateIso = PeriodFilter.todayInHousehold(
                        timezoneId = snapshot.household.timezone
                    ).toString()
                }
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

    val defaultParticipantIds = remember(orderedMembers) { orderedMembers.map { it.id } }
    val defaultDateIso = remember(snapshot?.household?.timezone) {
        PeriodFilter.todayInHousehold(
            timezoneId = snapshot?.household?.timezone ?: com.autosplit.app.domain.model.HouseholdDefaults.TIMEZONE
        ).toString()
    }
    val initialEditAmountText = remember(existingExpense?.id, existingExpense?.amountPaise) {
        existingExpense?.let {
            BigDecimal(it.amountPaise).movePointLeft(2).stripTrailingZeros().toPlainString()
        }
    }
    val initialEditParticipantIds = remember(existingExpense?.id, orderedMembers) {
        existingExpense?.let { exp ->
            orderedMembers.map { it.id }.filter { exp.participantShares.containsKey(it) }
        }
    }

    val effectivePayerId = selectedPayerId ?: snapshot?.signedInMember?.id
    val effectiveDateIso = purchaseDateIso ?: defaultDateIso

    val hasUnsavedChanges = when {
        snapshot == null -> false
        editingExpenseId != null && existingExpense != null && initializedFromEdit -> {
            description != existingExpense.description ||
                amountInput != (initialEditAmountText ?: "") ||
                effectivePayerId != existingExpense.payerId ||
                activeParticipantIds != initialEditParticipantIds.orEmpty() ||
                effectiveDateIso != existingExpense.purchaseDateIso
        }
        editingExpenseId == null -> {
            description.isNotBlank() ||
                amountInput.isNotBlank() ||
                (selectedPayerId != null && selectedPayerId != snapshot.signedInMember.id) ||
                (selectedParticipantIds != null && activeParticipantIds != defaultParticipantIds) ||
                (purchaseDateIso != null && purchaseDateIso != defaultDateIso)
        }
        else -> false
    }

    fun requestBackNavigation() {
        if (isSaving) return
        if (hasUnsavedChanges) {
            showDiscardDialog = true
        } else {
            onBack()
        }
    }

    var predictiveBackProgress by remember { mutableFloatStateOf(0f) }

    // Defer to NavHost's native predictive-back preview when clean; show subtle progressive peel when dirty.
    PredictiveBackHandler(enabled = hasUnsavedChanges && !isSaving) { progress ->
        try {
            progress.collect { backEvent ->
                predictiveBackProgress = if (reducedMotion) 0f else backEvent.progress.coerceIn(0f, 1f)
            }
            predictiveBackProgress = 0f
            showDiscardDialog = true
        } catch (_: CancellationException) {
            // Canceled halfway: restore screen smoothly and leave editor and draft intact
            predictiveBackProgress = 0f
        }
    }

    val backRestScale by animateFloatAsState(
        targetValue = 1f - 0.045f * predictiveBackProgress,
        animationSpec = if (predictiveBackProgress > 0f || reducedMotion) snap() else AutoSplitMotion.buttonReleaseSpring(),
        label = "dirtyBackScale"
    )
    val backCornerDp = (24f * predictiveBackProgress).dp

    val parsedPaise = remember(amountInput) { PaiseMath.parseRupeesToPaise(amountInput) }
    val amountHasInvalidFormat = amountInput.isNotBlank() && parsedPaise == null

    val calculatedShares = remember(parsedPaise, activeParticipantIds) {
        if (parsedPaise != null && activeParticipantIds.isNotEmpty()) {
            PaiseMath.splitEquallyInPaise(parsedPaise, activeParticipantIds)
        } else {
            emptyMap()
        }
    }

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

        scope.launch(Dispatchers.Main.immediate) {
            isSaving = true
            saveError = null
            val res = if (existingExpense != null) {
                onEditExpense(
                    currentSnapshot.household.id,
                    currentSnapshot.signedInMember.id,
                    existingExpense.id,
                    description,
                    amount,
                    payer,
                    effectiveDateIso,
                    activeParticipantIds
                ).map { true }
            } else {
                onSaveExpense(
                    currentSnapshot.household.id,
                    currentSnapshot.signedInMember.id,
                    clientOperationId,
                    description,
                    amount,
                    payer,
                    effectiveDateIso,
                    activeParticipantIds
                )
            }
            res.onSuccess {
                onSaved()
            }.onFailure { err ->
                saveError = err.message ?: "Could not save expense."
                isSaving = false
            }
        }
    }

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            title = { Text("Discard changes?") },
            text = {
                Text(
                    if (existingExpense != null) "Your unsaved edits will be lost."
                    else "Your unsaved expense draft will be cleared."
                )
            },
            confirmButton = {
                PressTextButton(
                    onClick = {
                        showDiscardDialog = false
                        onBack()
                    }
                ) {
                    Text("Discard", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                PressTextButton(onClick = { showDiscardDialog = false }) {
                    Text("Keep editing")
                }
            }
        )
    }

    if (showDeleteConfirm && snapshot != null && existingExpense != null) {
        AlertDialog(
            onDismissRequest = { if (!isSaving) showDeleteConfirm = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            title = { Text("Delete purchase?") },
            text = {
                Text(
                    "Delete \"${existingExpense.description}\" (${PaiseMath.formatPaiseToRupees(existingExpense.amountPaise)} on ${existingExpense.purchaseDateIso})? Totals and balances will update automatically."
                )
            },
            confirmButton = {
                SpringButton(
                    onClick = {
                        scope.launch(Dispatchers.Main.immediate) {
                            isSaving = true
                            saveError = null
                            onDeleteExpense(
                                snapshot.household.id,
                                snapshot.signedInMember.id,
                                existingExpense.id
                            ).onSuccess {
                                showDeleteConfirm = false
                                isSaving = false
                                onDeleted()
                            }.onFailure { err ->
                                showDeleteConfirm = false
                                isSaving = false
                                saveError = err.message ?: "Could not delete purchase."
                            }
                        }
                    },
                    enabled = !isSaving,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text(if (isSaving) "Deleting…" else "Delete")
                }
            },
            dismissButton = {
                PressTextButton(
                    onClick = { showDeleteConfirm = false },
                    enabled = !isSaving
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showDatePicker) {
        val initialMillis = runCatching {
            LocalDate.parse(effectiveDateIso).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }.getOrDefault(System.currentTimeMillis())
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                PressTextButton(
                    onClick = {
                        pickerState.selectedDateMillis?.let { millis ->
                            purchaseDateIso = Instant.ofEpochMilli(millis)
                                .atZone(ZoneOffset.UTC)
                                .toLocalDate()
                                .toString()
                        }
                        showDatePicker = false
                    }
                ) {
                    Text("OK")
                }
            },
            dismissButton = {
                PressTextButton(onClick = { showDatePicker = false }) {
                    Text("Cancel")
                }
            }
        ) {
            DatePicker(state = pickerState)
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
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                scaleX = backRestScale
                scaleY = backRestScale
            }
            .clip(RoundedCornerShape(backCornerDp)),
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PressIconButton(onClick = ::requestBackNavigation, enabled = !isSaving) {
                            FaIcon(
                                icon = FaSolidIcon.ARROW_LEFT,
                                contentDescription = "Back",
                                size = 18.dp,
                                tint = MaterialTheme.colorScheme.onBackground
                            )
                        }
                        if (existingExpense != null && snapshot != null && existingExpense.recordedById == snapshot.signedInMember.id) {
                            PressIconButton(
                                onClick = { showDeleteConfirm = true },
                                enabled = !isSaving
                            ) {
                                FaIcon(
                                    icon = FaSolidIcon.TRASH,
                                    contentDescription = "Delete purchase",
                                    size = 16.dp,
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                    Text(
                        text = if (existingExpense != null) "Edit expense" else "Add expense",
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
            }
        },
        bottomBar = {
            if (snapshot != null) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .imePadding()
                    ) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = AutoSplitSpacing.ScreenHorizontal, vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            SpringButton(
                                onClick = ::submitExpense,
                                enabled = isFormValid,
                                shape = RoundedCornerShape(50),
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
                                    text = when {
                                        isSaving -> "Saving…"
                                        existingExpense != null -> "Save changes"
                                        else -> "Save expense"
                                    },
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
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
                    val currentSnapshot = ledgerState.data
                    val selectedPayer = orderedMembers.firstOrNull { it.id == effectivePayerId }
                    val payerSummaryText = when {
                        selectedPayer == null -> "You"
                        selectedPayer.id == currentSnapshot.signedInMember.id -> "You"
                        else -> selectedPayer.displayName
                    }

                    val splitSummaryText = when {
                        activeParticipantIds.isEmpty() -> "Select at least 1 roommate"
                        activeParticipantIds.size == orderedMembers.size ->
                            "All ${orderedMembers.size} roommates"
                        activeParticipantIds.size == 1 -> {
                            val onlyMember = orderedMembers.firstOrNull { it.id == activeParticipantIds.first() }
                            if (onlyMember?.id == currentSnapshot.signedInMember.id) "Only you"
                            else onlyMember?.displayName ?: "1 roommate"
                        }
                        else -> "${activeParticipantIds.size} of ${orderedMembers.size} roommates"
                    }

                    Column(
                        modifier = Modifier
                            .widthIn(max = AutoSplitSpacing.MaxContentWidth)
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(
                                horizontal = AutoSplitSpacing.ScreenHorizontal,
                                vertical = 10.dp
                            ),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        if (saveError != null) {
                            LedgerErrorCard(
                                title = "Unable to save expense",
                                message = saveError.orEmpty(),
                                onRetry = ::submitExpense
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "What was it for?",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            OutlinedTextField(
                                value = description,
                                onValueChange = { description = it },
                                placeholder = { Text("What was it for?") },
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                colors = fieldColors,
                                keyboardOptions = KeyboardOptions(
                                    capitalization = KeyboardCapitalization.Sentences,
                                    imeAction = ImeAction.Next
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Amount (₹)",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            OutlinedTextField(
                                value = amountInput,
                                onValueChange = { next ->
                                    val filtered = next.filter { it.isDigit() || it == '.' }
                                    if (filtered.count { it == '.' } <= 1) {
                                        amountInput = filtered
                                    }
                                },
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
                                shape = RoundedCornerShape(16.dp),
                                colors = fieldColors,
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Decimal,
                                    imeAction = ImeAction.Done
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(amountFocusRequester)
                                    .graphicsLayer {
                                        scaleX = amountPulseAnim.value
                                        scaleY = amountPulseAnim.value
                                    }
                            )
                        }

                        // Paid by selector card (container stays static; dropdown trigger and pills animate)
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "Paid by",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .elasticClickable(
                                            weight = PressWeight.LIGHT,
                                            shape = RoundedCornerShape(14.dp),
                                            role = Role.Button
                                        ) { payerExpanded = !payerExpanded }
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 14.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = payerSummaryText,
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        val payerChevronRot by animateFloatAsState(
                                            targetValue = if (payerExpanded) 180f else 0f,
                                            animationSpec = if (reducedMotion) snap() else AutoSplitMotion.buttonReleaseSpring(),
                                            label = "payerChevron"
                                        )
                                        FaIcon(
                                            icon = FaSolidIcon.CHEVRON_DOWN,
                                            contentDescription = "Choose payer",
                                            size = 14.dp,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.graphicsLayer { rotationZ = payerChevronRot }
                                        )
                                    }
                                }
                                AnimatedVisibility(
                                    visible = payerExpanded,
                                    enter = if (reducedMotion) androidx.compose.animation.EnterTransition.None else {
                                        expandVertically(AutoSplitMotion.expandableSizeSpring()) +
                                            fadeIn(AutoSplitMotion.contentFadeTween())
                                    },
                                    exit = if (reducedMotion) androidx.compose.animation.ExitTransition.None else {
                                        shrinkVertically(AutoSplitMotion.expandableSizeSpring()) +
                                            fadeOut(AutoSplitMotion.contentFadeTween(130))
                                    }
                                ) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        orderedMembers.forEach { member ->
                                            MemberSelectionPill(
                                                member = member,
                                                isSignedIn = member.id == currentSnapshot.signedInMember.id,
                                                isSelected = member.id == effectivePayerId,
                                                role = Role.RadioButton,
                                                onClick = {
                                                    selectedPayerId = member.id
                                                    payerExpanded = false
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Split between selector card (container stays static; dropdown trigger and pills animate)
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "Split between",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .elasticClickable(
                                            weight = PressWeight.LIGHT,
                                            shape = RoundedCornerShape(14.dp),
                                            role = Role.Button
                                        ) {
                                            participantsExpanded = !participantsExpanded
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 14.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = splitSummaryText,
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = if (activeParticipantIds.isEmpty()) {
                                                MaterialTheme.colorScheme.error
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            }
                                        )
                                        val splitChevronRot by animateFloatAsState(
                                            targetValue = if (participantsExpanded) 180f else 0f,
                                            animationSpec = if (reducedMotion) snap() else AutoSplitMotion.buttonReleaseSpring(),
                                            label = "splitChevron"
                                        )
                                        FaIcon(
                                            icon = FaSolidIcon.CHEVRON_DOWN,
                                            contentDescription = "Choose roommates to split with",
                                            size = 14.dp,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.graphicsLayer { rotationZ = splitChevronRot }
                                        )
                                    }
                                }
                                AnimatedVisibility(
                                    visible = participantsExpanded,
                                    enter = if (reducedMotion) androidx.compose.animation.EnterTransition.None else {
                                        expandVertically(AutoSplitMotion.expandableSizeSpring()) +
                                            fadeIn(AutoSplitMotion.contentFadeTween())
                                    },
                                    exit = if (reducedMotion) androidx.compose.animation.ExitTransition.None else {
                                        shrinkVertically(AutoSplitMotion.expandableSizeSpring()) +
                                            fadeOut(AutoSplitMotion.contentFadeTween(130))
                                    }
                                ) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        orderedMembers.forEach { member ->
                                            val isIncluded = member.id in activeParticipantIds
                                            MemberSelectionPill(
                                                member = member,
                                                isSignedIn = member.id == currentSnapshot.signedInMember.id,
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
                                }
                            }
                        }

                        // Compact editable Purchase date row (defaults to today in household timezone)
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .elasticClickable(
                                    weight = PressWeight.LIGHT,
                                    shape = RoundedCornerShape(16.dp),
                                    role = Role.Button
                                ) { showDatePicker = true }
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
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    FaIcon(
                                        icon = FaSolidIcon.CALENDAR_DAYS,
                                        contentDescription = null,
                                        size = 14.dp,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = "Purchase date",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = effectiveDateIso,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    FaIcon(
                                        icon = FaSolidIcon.CHEVRON_DOWN,
                                        contentDescription = "Change purchase date",
                                        size = 13.dp,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        if (calculatedShares.isNotEmpty()) {
                            SharePreviewCard(
                                orderedMembers = orderedMembers,
                                signedInMemberId = currentSnapshot.signedInMember.id,
                                calculatedShares = calculatedShares
                            )
                        }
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
    val reducedMotion = rememberReducedMotionEnabled()
    val colorSpec = if (reducedMotion) snap() else AutoSplitMotion.filterColorSpec()
    val bgColor by animateColorAsState(
        targetValue = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLowest
        },
        animationSpec = colorSpec,
        label = "memberPillBg"
    )
    val fgColor by animateColorAsState(
        targetValue = if (isSelected) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = colorSpec,
        label = "memberPillFg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (isSelected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.outlineVariant
        },
        animationSpec = colorSpec,
        label = "memberPillBorder"
    )
    Surface(
        shape = MaterialTheme.shapes.small,
        color = bgColor,
        contentColor = fgColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .heightIn(min = 48.dp)
            .semantics { selected = isSelected }
            .elasticClickable(
                weight = PressWeight.SUBTLE,
                shape = MaterialTheme.shapes.small,
                highlightColor = fgColor,
                role = role,
                onClick = onClick
            )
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
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Calculated share per person",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface
            )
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
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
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
