package com.autosplit.app.ui.addexpense

import android.net.Uri
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.autosplit.app.core.currency.ExpenseLineItemDraft
import com.autosplit.app.core.currency.ItemisedSplitAdjustments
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
import com.autosplit.app.core.ui.SpringFilterChip
import com.autosplit.app.core.ui.SpringOutlinedButton
import com.autosplit.app.core.ui.SpringSegmentedControl
import com.autosplit.app.data.capture.AndroidDocumentExtractor
import com.autosplit.app.domain.capture.ParsedCaptureDraft
import com.autosplit.app.domain.capture.SmartCaptureParsers
import com.autosplit.app.domain.model.CaptureSourceType
import com.autosplit.app.domain.model.EvidenceAttachment
import com.autosplit.app.domain.model.ExpenseLineItemRecord
import com.autosplit.app.domain.model.ExpenseSplitDetails
import com.autosplit.app.domain.model.HouseholdLedgerSnapshot
import com.autosplit.app.domain.model.ImportedDraftRecord
import com.autosplit.app.domain.model.ImportedDraftStatus
import com.autosplit.app.domain.model.LoadState
import com.autosplit.app.domain.model.Member
import com.autosplit.app.domain.model.PaymentProvider
import com.autosplit.app.domain.model.SplitMode
import com.autosplit.app.domain.model.SplitRulePreset
import com.autosplit.app.domain.model.TransactionDirection
import com.autosplit.app.ui.theme.AutoSplitSpacing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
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
    onSaveExpenseDetailed: (suspend (
        householdId: String,
        signedInMemberId: String,
        clientOperationId: String,
        description: String,
        amountPaise: Long,
        payerId: String,
        purchaseDateIso: String,
        orderedParticipantIds: List<String>,
        splitMode: SplitMode,
        customShares: Map<String, Long>?,
        payerContributions: Map<String, Long>,
        splitDetails: ExpenseSplitDetails?,
        category: String,
        merchant: String?,
        notes: String?,
        evidenceRefs: List<EvidenceAttachment>
    ) -> Result<Boolean>)? = null,
    onEditExpenseDetailed: (suspend (
        householdId: String,
        signedInMemberId: String,
        expenseId: String,
        newDescription: String,
        newAmountPaise: Long,
        newPayerId: String,
        newPurchaseDateIso: String,
        orderedParticipantIds: List<String>,
        splitMode: SplitMode,
        customShares: Map<String, Long>?,
        payerContributions: Map<String, Long>,
        splitDetails: ExpenseSplitDetails?,
        category: String,
        merchant: String?,
        notes: String?
    ) -> Result<Unit>)? = null,
    onSaveSplitRule: suspend (
        householdId: String,
        signedInMemberId: String,
        name: String,
        splitMode: SplitMode,
        weightsOrBps: Map<String, Long>,
        excludedMemberIds: Set<String>
    ) -> Result<SplitRulePreset> = { _, _, name, mode, w, ex ->
        Result.success(SplitRulePreset("local", "", name, mode, w, ex))
    },
    onDeleteSplitRule: suspend (signedInMemberId: String, ruleId: String) -> Unit = { _, _ -> },
    initialImportedDraft: ImportedDraftRecord? = null,
    initialSharedText: String? = null,
    initialSharedImageUri: Uri? = null,
    onConsumeInitialCapture: () -> Unit = {},
    onOpenImports: () -> Unit = {},
    onSaveToPrivateInbox: (suspend (signedInMemberId: String, draft: ImportedDraftRecord) -> ImportedDraftRecord)? = null,
    onLinkEvidenceToExpense: (suspend (signedInMemberId: String, expenseId: String, attachment: EvidenceAttachment, draftIdToResolve: String?) -> Result<Unit>)? = null,
    onMarkDraftShared: (suspend (signedInMemberId: String, draftId: String, asRepayment: Boolean, linkedRecordId: String?) -> Unit)? = null,
    onReportRepaymentFromCapture: (suspend (householdId: String, signedInMemberId: String, clientOperationId: String, toMemberId: String, amountPaise: Long, externalReference: String?, paymentProvider: PaymentProvider) -> Result<Boolean>)? = null,
    onSaved: () -> Unit,
    onDeleted: () -> Unit = onSaved,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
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
    var splitOptionsExpanded by rememberSaveable { mutableStateOf(false) }
    var splitMode by rememberSaveable { mutableStateOf(SplitMode.EQUAL) }
    var exactInputs by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var percentInputs by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var shareWeightInputs by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var lineItems by remember { mutableStateOf(listOf(EditableLineItem())) }
    var taxInput by rememberSaveable { mutableStateOf("") }
    var deliveryInput by rememberSaveable { mutableStateOf("") }
    var tipInput by rememberSaveable { mutableStateOf("") }
    var discountInput by rememberSaveable { mutableStateOf("") }
    var itemPreviewOverrideEnabled by rememberSaveable { mutableStateOf(false) }
    var multiPayerEnabled by rememberSaveable { mutableStateOf(false) }
    var payerAmountInputs by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var category by rememberSaveable { mutableStateOf("General") }
    var merchant by rememberSaveable { mutableStateOf("") }
    var notes by rememberSaveable { mutableStateOf("") }
    var appliedRuleName by rememberSaveable { mutableStateOf<String?>(null) }

    var pendingCaptureEvidence by remember { mutableStateOf<EvidenceAttachment?>(null) }
    var activeInboxDraftId by rememberSaveable { mutableStateOf<String?>(null) }
    var draftAsRepayment by rememberSaveable { mutableStateOf(false) }
    var repaymentRecipientId by rememberSaveable { mutableStateOf<String?>(null) }
    var captureReconciliationDiffPaise by remember { mutableStateOf(0L) }
    var capturePrintedTotalPaise by remember { mutableStateOf<Long?>(null) }
    var captureUncertainFields by remember { mutableStateOf<Set<String>>(emptySet()) }
    var captureStatusText by remember { mutableStateOf<String?>(null) }
    var captureDuplicateConfirmedSeparate by remember { mutableStateOf(false) }
    var showRepaymentChoiceRow by rememberSaveable { mutableStateOf(false) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

    var showDatePicker by remember { mutableStateOf(false) }
    var showDiscardDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(snapshot?.household?.id, snapshot?.members, existingExpense?.id) {
        if (snapshot != null) {
            val allIds = snapshot.members.sortedBy { it.sortOrder }.map { it.id }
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
                splitMode = existingExpense.splitMode
                category = existingExpense.category
                notes = existingExpense.notes.orEmpty()
                if (existingExpense.payerContributions.size > 1) {
                    multiPayerEnabled = true
                    payerAmountInputs = existingExpense.payerContributions.mapValues {
                        PaiseMath.paiseToPlainRupeeInput(it.value)
                    }
                }
                when (existingExpense.splitMode) {
                    SplitMode.EXACT -> {
                        exactInputs = existingExpense.participantShares.mapValues {
                            PaiseMath.paiseToPlainRupeeInput(it.value)
                        }
                        splitOptionsExpanded = true
                    }
                    SplitMode.PERCENTAGE -> {
                        val weights = existingExpense.splitDetails?.weightsOrBps.orEmpty()
                        percentInputs = weights.mapValues {
                            BigDecimal(it.value).movePointLeft(2).stripTrailingZeros().toPlainString()
                        }
                        splitOptionsExpanded = true
                    }
                    SplitMode.SHARES -> {
                        val weights = existingExpense.splitDetails?.weightsOrBps.orEmpty()
                        shareWeightInputs = weights.mapValues {
                            BigDecimal(it.value).movePointLeft(2).stripTrailingZeros().toPlainString()
                        }
                        splitOptionsExpanded = true
                    }
                    SplitMode.ITEMISED -> {
                        val det = existingExpense.splitDetails
                        if (det != null && det.items.isNotEmpty()) {
                            lineItems = det.items.map { item ->
                                EditableLineItem(
                                    id = item.id,
                                    name = item.name,
                                    quantityText = item.quantity.toString(),
                                    priceText = PaiseMath.paiseToPlainRupeeInput(item.lineTotalPaise),
                                    assignedMemberIds = item.memberWeights.keys.toList()
                                )
                            }
                            taxInput = if (det.taxPaise > 0L) PaiseMath.paiseToPlainRupeeInput(det.taxPaise) else ""
                            deliveryInput = if (det.deliveryPaise > 0L) PaiseMath.paiseToPlainRupeeInput(det.deliveryPaise) else ""
                            tipInput = if (det.tipPaise > 0L) PaiseMath.paiseToPlainRupeeInput(det.tipPaise) else ""
                            discountInput = if (det.discountPaise > 0L) PaiseMath.paiseToPlainRupeeInput(det.discountPaise) else ""
                        }
                        splitOptionsExpanded = true
                    }
                    SplitMode.EQUAL -> Unit
                }
            } else if (existingExpense == null && editingExpenseId == null) {
                if (selectedPayerId == null) {
                    selectedPayerId = snapshot.signedInMember.id
                }
                if (selectedParticipantIds == null) {
                    selectedParticipantIds = allIds
                }
                if (purchaseDateIso == null) {
                    purchaseDateIso = PeriodFilter.todayInHousehold(
                        timezoneId = snapshot.household.timezone
                    ).toString()
                }
                if (shareWeightInputs.isEmpty()) {
                    shareWeightInputs = allIds.associateWith { "1" }
                }
                if (lineItems.size == 1 && lineItems.first().assignedMemberIds.isEmpty()) {
                    lineItems = listOf(lineItems.first().copy(assignedMemberIds = allIds))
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
                splitMode != SplitMode.EQUAL ||
                multiPayerEnabled ||
                category != "General" ||
                notes.isNotBlank() ||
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

    val itemisedComputation = remember(
        splitMode,
        lineItems,
        taxInput,
        deliveryInput,
        tipInput,
        discountInput
    ) {
        if (splitMode != SplitMode.ITEMISED) return@remember null
        runCatching {
            val drafts = lineItems.map { item ->
                val linePaise = PaiseMath.parseRupeesToPaise(item.priceText) ?: return@runCatching null
                val qty = item.quantityText.toIntOrNull()?.coerceAtLeast(1) ?: 1
                val weights = item.assignedMemberIds.distinct().associateWith { 1L }
                if (weights.isEmpty()) return@runCatching null
                ExpenseLineItemDraft(
                    id = item.id,
                    name = item.name.ifBlank { "Item" },
                    quantity = qty,
                    lineTotalPaise = linePaise,
                    memberWeights = weights
                )
            }
            val adj = ItemisedSplitAdjustments(
                taxPaise = PaiseMath.parseNonNegativeRupeesToPaise(taxInput) ?: 0L,
                deliveryPaise = PaiseMath.parseNonNegativeRupeesToPaise(deliveryInput) ?: 0L,
                tipPaise = PaiseMath.parseNonNegativeRupeesToPaise(tipInput) ?: 0L,
                discountPaise = PaiseMath.parseNonNegativeRupeesToPaise(discountInput) ?: 0L
            )
            PaiseMath.computeItemisedSharesInPaise(drafts, adj) to (drafts to adj)
        }.getOrNull()
    }

    LaunchedEffect(splitMode, itemisedComputation?.first?.grandTotalPaise) {
        if (splitMode == SplitMode.ITEMISED && itemisedComputation != null) {
            val newTotal = PaiseMath.paiseToPlainRupeeInput(itemisedComputation.first.grandTotalPaise)
            if (amountInput != newTotal) {
                amountInput = newTotal
            }
        }
    }

    val parsedPaise = remember(amountInput, splitMode, itemisedComputation) {
        if (splitMode == SplitMode.ITEMISED && itemisedComputation != null) {
            itemisedComputation.first.grandTotalPaise
        } else {
            PaiseMath.parseRupeesToPaise(amountInput)
        }
    }
    val amountHasInvalidFormat = amountInput.isNotBlank() && parsedPaise == null

    val calculatedShares: Map<String, Long> = remember(
        parsedPaise,
        activeParticipantIds,
        splitMode,
        exactInputs,
        percentInputs,
        shareWeightInputs,
        itemisedComputation,
        itemPreviewOverrideEnabled,
        orderedMembers
    ) {
        val total = parsedPaise ?: return@remember emptyMap()
        when (splitMode) {
            SplitMode.EQUAL -> {
                if (activeParticipantIds.isEmpty()) emptyMap()
                else PaiseMath.splitEquallyInPaise(total, activeParticipantIds)
            }
            SplitMode.EXACT -> {
                val map = activeParticipantIds.associateWith { id ->
                    PaiseMath.parseNonNegativeRupeesToPaise(exactInputs[id].orEmpty()) ?: -1L
                }
                if (map.values.any { it < 0L }) emptyMap()
                else runCatching { PaiseMath.validateExactSharesInPaise(total, map) }.getOrDefault(emptyMap())
            }
            SplitMode.PERCENTAGE -> {
                val map = activeParticipantIds.associateWith { id ->
                    parsePercentageToBps(percentInputs[id].orEmpty()) ?: -1L
                }
                if (map.values.any { it < 0L }) emptyMap()
                else runCatching { PaiseMath.splitByPercentagesInPaise(total, map) }.getOrDefault(emptyMap())
            }
            SplitMode.SHARES -> {
                val map = activeParticipantIds.associateWith { id ->
                    parsePositiveWeight(shareWeightInputs[id].orEmpty()) ?: -1L
                }
                if (map.values.any { it < 0L }) emptyMap()
                else runCatching { PaiseMath.splitByWeightsInPaise(total, map) }.getOrDefault(emptyMap())
            }
            SplitMode.ITEMISED -> {
                if (itemPreviewOverrideEnabled) {
                    val map = orderedMembers.map { it.id }.associateWith { id ->
                        PaiseMath.parseNonNegativeRupeesToPaise(exactInputs[id].orEmpty()) ?: -1L
                    }
                    if (map.values.any { it < 0L }) emptyMap()
                    else runCatching { PaiseMath.validateExactSharesInPaise(total, map) }.getOrDefault(emptyMap())
                } else {
                    itemisedComputation?.first?.finalSharesByMember.orEmpty()
                }
            }
        }
    }

    val resolvedPayerContributions: Map<String, Long> = remember(
        multiPayerEnabled,
        payerAmountInputs,
        orderedMembers,
        parsedPaise,
        effectivePayerId
    ) {
        val total = parsedPaise ?: return@remember emptyMap()
        if (!multiPayerEnabled) {
            effectivePayerId?.let { mapOf(it to total) }.orEmpty()
        } else {
            val map = orderedMembers.map { it.id }.associateWith { id ->
                PaiseMath.parseNonNegativeRupeesToPaise(payerAmountInputs[id].orEmpty()) ?: -1L
            }
            if (map.values.any { it < 0L }) emptyMap()
            else {
                val pos = map.filterValues { it > 0L }
                if (pos.values.sum() == total) pos else emptyMap()
            }
        }
    }

    val isRepaymentMode = existingExpense == null && showRepaymentChoiceRow && draftAsRepayment
    val isFormValid = if (isRepaymentMode) {
        snapshot != null &&
            parsedPaise != null &&
            repaymentRecipientId != null &&
            repaymentRecipientId != snapshot.signedInMember.id &&
            !isSaving
    } else {
        snapshot != null &&
            description.isNotBlank() &&
            parsedPaise != null &&
            calculatedShares.isNotEmpty() &&
            calculatedShares.values.sum() == parsedPaise &&
            resolvedPayerContributions.isNotEmpty() &&
            resolvedPayerContributions.values.sum() == parsedPaise &&
            !isSaving
    }

    fun buildSplitDetails(): ExpenseSplitDetails? {
        return when (splitMode) {
            SplitMode.EQUAL, SplitMode.EXACT -> appliedRuleName?.let { ExpenseSplitDetails(ruleName = it) }
            SplitMode.PERCENTAGE -> ExpenseSplitDetails(
                weightsOrBps = activeParticipantIds.associateWith { id ->
                    parsePercentageToBps(percentInputs[id].orEmpty()) ?: 0L
                },
                ruleName = appliedRuleName
            )
            SplitMode.SHARES -> ExpenseSplitDetails(
                weightsOrBps = activeParticipantIds.associateWith { id ->
                    parsePositiveWeight(shareWeightInputs[id].orEmpty()) ?: 0L
                },
                ruleName = appliedRuleName
            )
            SplitMode.ITEMISED -> {
                val comp = itemisedComputation?.second
                if (comp != null) {
                    val (drafts, adj) = comp
                    ExpenseSplitDetails(
                        items = drafts.map {
                            ExpenseLineItemRecord(
                                id = it.id,
                                name = it.name,
                                quantity = it.quantity,
                                lineTotalPaise = it.lineTotalPaise,
                                memberWeights = it.memberWeights
                            )
                        },
                        taxPaise = adj.taxPaise,
                        deliveryPaise = adj.deliveryPaise,
                        tipPaise = adj.tipPaise,
                        discountPaise = adj.discountPaise,
                        ruleName = appliedRuleName
                    )
                } else null
            }
        }
    }

    fun applyParsedCaptureDraft(parsed: ParsedCaptureDraft, attachmentUri: String? = null) {
        val allIds = snapshot?.members?.sortedBy { it.sortOrder }?.map { it.id }.orEmpty()
        description = parsed.description
        parsed.amountPaise?.let { amountInput = PaiseMath.paiseToPlainRupeeInput(it) }
        parsed.transactionDateIso?.let { purchaseDateIso = it }
        merchant = parsed.merchant.orEmpty()
        parsed.notes?.let { notes = it }
        showRepaymentChoiceRow = parsed.isLikelyRepayment || parsed.sourceType == CaptureSourceType.UPI_SHARE || parsed.sourceType == CaptureSourceType.SMS_PASTE
        draftAsRepayment = parsed.isLikelyRepayment
        if (repaymentRecipientId == null && snapshot != null) {
            repaymentRecipientId = snapshot.members.firstOrNull { it.id != snapshot.signedInMember.id }?.id
        }
        captureReconciliationDiffPaise = parsed.reconciliationDiffPaise
        capturePrintedTotalPaise = parsed.printedTotalPaise
        captureUncertainFields = parsed.uncertainFields
        captureDuplicateConfirmedSeparate = false
        pendingCaptureEvidence = EvidenceAttachment(
            id = UUID.randomUUID().toString(),
            sourceType = parsed.sourceType,
            reference = parsed.externalReference,
            uri = attachmentUri,
            summary = parsed.sourceApp?.let { "$it capture" } ?: parsed.description.take(40),
            attachedAtMillis = System.currentTimeMillis()
        )
        if (parsed.lineItems.isNotEmpty() && allIds.isNotEmpty()) {
            splitMode = SplitMode.ITEMISED
            splitOptionsExpanded = true
            lineItems = parsed.lineItems.map { item ->
                EditableLineItem(
                    id = item.id,
                    name = item.name,
                    quantityText = item.quantity.toString(),
                    priceText = PaiseMath.paiseToPlainRupeeInput(item.lineTotalPaise),
                    assignedMemberIds = allIds
                )
            }
            taxInput = if (parsed.taxPaise > 0L) PaiseMath.paiseToPlainRupeeInput(parsed.taxPaise) else ""
            deliveryInput = if (parsed.deliveryPaise > 0L) PaiseMath.paiseToPlainRupeeInput(parsed.deliveryPaise) else ""
            tipInput = if (parsed.tipPaise > 0L) PaiseMath.paiseToPlainRupeeInput(parsed.tipPaise) else ""
            discountInput = if (parsed.discountPaise > 0L) PaiseMath.paiseToPlainRupeeInput(parsed.discountPaise) else ""
        }
    }

    LaunchedEffect(initialImportedDraft?.id, initialSharedText, initialSharedImageUri, snapshot?.household?.id) {
        if (snapshot == null || existingExpense != null) return@LaunchedEffect
        val allIds = snapshot.members.sortedBy { it.sortOrder }.map { it.id }
        if (initialImportedDraft != null) {
            activeInboxDraftId = initialImportedDraft.id
            description = initialImportedDraft.description
            initialImportedDraft.amountPaise?.let { amountInput = PaiseMath.paiseToPlainRupeeInput(it) }
            purchaseDateIso = initialImportedDraft.transactionDateIso
            category = initialImportedDraft.category
            merchant = initialImportedDraft.merchant.orEmpty()
            notes = initialImportedDraft.rawText.take(280)
            showRepaymentChoiceRow = initialImportedDraft.sourceType == CaptureSourceType.UPI_SHARE ||
                initialImportedDraft.sourceType == CaptureSourceType.SMS_PASTE ||
                initialImportedDraft.direction == TransactionDirection.TRANSFER
            draftAsRepayment = initialImportedDraft.direction == TransactionDirection.TRANSFER
            if (repaymentRecipientId == null) {
                repaymentRecipientId = snapshot.members.firstOrNull { it.id != snapshot.signedInMember.id }?.id
            }
            captureReconciliationDiffPaise = initialImportedDraft.reconciliationDiffPaise
            capturePrintedTotalPaise = null
            captureUncertainFields = initialImportedDraft.uncertainFields
            captureDuplicateConfirmedSeparate = false
            pendingCaptureEvidence = EvidenceAttachment(
                id = UUID.randomUUID().toString(),
                sourceType = initialImportedDraft.sourceType,
                reference = initialImportedDraft.externalReference,
                uri = initialImportedDraft.evidenceUri,
                summary = initialImportedDraft.sourceApp ?: initialImportedDraft.description.take(40),
                attachedAtMillis = System.currentTimeMillis()
            )
            val det = initialImportedDraft.splitDetails
            if (det != null && det.items.isNotEmpty() && allIds.isNotEmpty()) {
                splitMode = SplitMode.ITEMISED
                splitOptionsExpanded = true
                lineItems = det.items.map { item ->
                    EditableLineItem(
                        id = item.id,
                        name = item.name,
                        quantityText = item.quantity.toString(),
                        priceText = PaiseMath.paiseToPlainRupeeInput(item.lineTotalPaise),
                        assignedMemberIds = allIds
                    )
                }
                taxInput = if (det.taxPaise > 0L) PaiseMath.paiseToPlainRupeeInput(det.taxPaise) else ""
                deliveryInput = if (det.deliveryPaise > 0L) PaiseMath.paiseToPlainRupeeInput(det.deliveryPaise) else ""
                tipInput = if (det.tipPaise > 0L) PaiseMath.paiseToPlainRupeeInput(det.tipPaise) else ""
                discountInput = if (det.discountPaise > 0L) PaiseMath.paiseToPlainRupeeInput(det.discountPaise) else ""
            }
            captureStatusText = "Loaded from private draft (${initialImportedDraft.sourceType.name.replace('_', ' ')})."
            onConsumeInitialCapture()
        } else if (!initialSharedText.isNullOrBlank()) {
            val todayIso = PeriodFilter.todayInHousehold(timezoneId = snapshot.household.timezone).toString()
            val parsed = if (initialSharedText.contains("qty", true) || initialSharedText.contains("subtotal", true) ||
                initialSharedText.contains("gst", true) || initialSharedText.lines().size >= 4
            ) {
                SmartCaptureParsers.parseReceiptOrInvoiceText(initialSharedText, fallbackDateIso = todayIso)
            } else {
                SmartCaptureParsers.parseUpiOrSmsText(initialSharedText, fallbackDateIso = todayIso)
            }
            applyParsedCaptureDraft(parsed)
            captureStatusText = "Parsed shared text. Review fields before saving."
            onConsumeInitialCapture()
        } else if (initialSharedImageUri != null) {
            captureStatusText = "Scanning shared image with on-device OCR…"
            val todayIso = PeriodFilter.todayInHousehold(timezoneId = snapshot.household.timezone).toString()
            AndroidDocumentExtractor.extractTextFromImageUri(context, initialSharedImageUri)
                .onSuccess { ocrText ->
                    val parsed = if (ocrText.lines().size >= 5 || ocrText.contains("total", true)) {
                        SmartCaptureParsers.parseReceiptOrInvoiceText(ocrText, fallbackDateIso = todayIso)
                    } else {
                        SmartCaptureParsers.parseUpiOrSmsText(ocrText, fallbackDateIso = todayIso)
                    }
                    applyParsedCaptureDraft(parsed, initialSharedImageUri.toString())
                    captureStatusText = if (parsed.amountPaise == null) {
                        "OCR completed; verify total and uncertain fields."
                    } else {
                        "Scanned image via OCR. Review draft before saving."
                    }
                }
                .onFailure { err ->
                    captureStatusText = err.message ?: "Could not extract text from image."
                }
            onConsumeInitialCapture()
        }
    }

    val pickImageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null && snapshot != null) {
            scope.launch(Dispatchers.Main.immediate) {
                captureStatusText = "Scanning selected receipt/screenshot…"
                val todayIso = PeriodFilter.todayInHousehold(timezoneId = snapshot.household.timezone).toString()
                AndroidDocumentExtractor.extractTextFromImageUri(context, uri)
                    .onSuccess { ocrText ->
                        val parsed = if (ocrText.lines().size >= 5 || ocrText.contains("total", true)) {
                            SmartCaptureParsers.parseReceiptOrInvoiceText(ocrText, fallbackDateIso = todayIso)
                        } else {
                            SmartCaptureParsers.parseUpiOrSmsText(ocrText, fallbackDateIso = todayIso)
                        }
                        applyParsedCaptureDraft(parsed, uri.toString())
                        captureStatusText = "Scanned image. Check highlighted fields before saving."
                    }
                    .onFailure {
                        captureStatusText = it.message ?: "Failed to read selected image."
                    }
            }
        }
    }

    val takePhotoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { saved ->
        val uri = pendingCameraUri
        if (saved && uri != null && snapshot != null) {
            scope.launch(Dispatchers.Main.immediate) {
                captureStatusText = "Scanning captured receipt…"
                val todayIso = PeriodFilter.todayInHousehold(timezoneId = snapshot.household.timezone).toString()
                AndroidDocumentExtractor.extractTextFromImageUri(context, uri)
                    .onSuccess { ocrText ->
                        val parsed = SmartCaptureParsers.parseReceiptOrInvoiceText(ocrText, fallbackDateIso = todayIso)
                        applyParsedCaptureDraft(parsed, uri.toString())
                        captureStatusText = "Receipt photographed and scanned. Review fields."
                    }
                    .onFailure {
                        captureStatusText = it.message ?: "Could not scan photo."
                    }
            }
        }
    }

    fun launchReceiptCamera() {
        val receiptsDir = File(context.cacheDir, "receipts").apply { mkdirs() }
        val file = File(receiptsDir, "receipt_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        pendingCameraUri = uri
        takePhotoLauncher.launch(uri)
    }

    fun submitExpense() {
        val currentSnapshot = snapshot ?: return
        val amount = parsedPaise ?: return
        val payer = resolvedPayerContributions.entries.maxByOrNull { it.value }?.key
            ?: effectivePayerId ?: return
        if (!isFormValid) return
        val details = buildSplitDetails()
        val finalParticipants = calculatedShares.keys.toList()
        val customSharesArg = if (splitMode == SplitMode.EQUAL) null else calculatedShares
        val payersArg = if (multiPayerEnabled) resolvedPayerContributions else emptyMap()

        scope.launch(Dispatchers.Main.immediate) {
            isSaving = true
            saveError = null
            if (isRepaymentMode && onReportRepaymentFromCapture != null) {
                val targetId = repaymentRecipientId ?: return@launch
                val res = onReportRepaymentFromCapture(
                    currentSnapshot.household.id,
                    currentSnapshot.signedInMember.id,
                    clientOperationId,
                    targetId,
                    amount,
                    pendingCaptureEvidence?.reference,
                    PaymentProvider.UPI_MANUAL
                )
                res.onSuccess {
                    val dId = activeInboxDraftId
                    if (dId != null) {
                        onMarkDraftShared?.invoke(currentSnapshot.signedInMember.id, dId, true, clientOperationId)
                    }
                    onSaved()
                }.onFailure { err ->
                    saveError = err.message ?: "Could not record repayment."
                    isSaving = false
                }
                return@launch
            }
            val evidenceList = listOfNotNull(pendingCaptureEvidence)
            val res = if (existingExpense != null) {
                if (onEditExpenseDetailed != null) {
                    onEditExpenseDetailed(
                        currentSnapshot.household.id,
                        currentSnapshot.signedInMember.id,
                        existingExpense.id,
                        description,
                        amount,
                        payer,
                        effectiveDateIso,
                        finalParticipants,
                        splitMode,
                        customSharesArg,
                        payersArg,
                        details,
                        category,
                        merchant.takeIf { it.isNotBlank() },
                        notes.takeIf { it.isNotBlank() }
                    ).map { true }
                } else {
                    onEditExpense(
                        currentSnapshot.household.id,
                        currentSnapshot.signedInMember.id,
                        existingExpense.id,
                        description,
                        amount,
                        payer,
                        effectiveDateIso,
                        finalParticipants
                    ).map { true }
                }
            } else {
                if (onSaveExpenseDetailed != null) {
                    onSaveExpenseDetailed(
                        currentSnapshot.household.id,
                        currentSnapshot.signedInMember.id,
                        clientOperationId,
                        description,
                        amount,
                        payer,
                        effectiveDateIso,
                        finalParticipants,
                        splitMode,
                        customSharesArg,
                        payersArg,
                        details,
                        category,
                        merchant.takeIf { it.isNotBlank() },
                        notes.takeIf { it.isNotBlank() },
                        evidenceList
                    )
                } else {
                    onSaveExpense(
                        currentSnapshot.household.id,
                        currentSnapshot.signedInMember.id,
                        clientOperationId,
                        description,
                        amount,
                        payer,
                        effectiveDateIso,
                        finalParticipants
                    )
                }
            }
            res.onSuccess {
                val dId = activeInboxDraftId
                if (existingExpense == null && dId != null) {
                    onMarkDraftShared?.invoke(currentSnapshot.signedInMember.id, dId, false, null)
                }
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
                                        isRepaymentMode -> "Record repayment (unconfirmed)"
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

                        if (existingExpense == null) {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        SpringOutlinedButton(
                                            onClick = ::launchReceiptCamera,
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            FaIcon(icon = FaSolidIcon.QRCODE, contentDescription = null, size = 12.dp)
                                            Spacer(Modifier.width(6.dp))
                                            Text("Scan photo")
                                        }
                                        SpringOutlinedButton(
                                            onClick = { pickImageLauncher.launch("image/*") },
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            FaIcon(icon = FaSolidIcon.RECEIPT, contentDescription = null, size = 12.dp)
                                            Spacer(Modifier.width(6.dp))
                                            Text("Pick image")
                                        }
                                        SpringOutlinedButton(
                                            onClick = onOpenImports,
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            FaIcon(icon = FaSolidIcon.CLOUD_ARROW_DOWN, contentDescription = null, size = 12.dp)
                                            Spacer(Modifier.width(6.dp))
                                            Text("Inbox")
                                        }
                                    }
                                    captureStatusText?.let { msg ->
                                        Text(
                                            text = msg,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    if (captureUncertainFields.isNotEmpty() || captureReconciliationDiffPaise != 0L) {
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(10.dp),
                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                if (captureUncertainFields.isNotEmpty()) {
                                                    Text(
                                                        text = "Uncertain fields detected: ${captureUncertainFields.joinToString(", ")}",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        color = MaterialTheme.colorScheme.onErrorContainer
                                                    )
                                                }
                                                if (captureReconciliationDiffPaise != 0L) {
                                                    Text(
                                                        text = "Line items differ from printed total (${capturePrintedTotalPaise?.let(PaiseMath::formatPaiseToRupees) ?: "—"}) by ${PaiseMath.formatPaiseToRupees(captureReconciliationDiffPaise)}. Adjust items or total before saving.",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onErrorContainer
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    if (showRepaymentChoiceRow) {
                                        Text(
                                            text = "Is this a shared purchase or a roommate repayment?",
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                        SpringSegmentedControl(
                                            options = listOf(false, true),
                                            selectedOption = draftAsRepayment,
                                            optionLabel = { if (it) "Repayment" else "Shared purchase" },
                                            onSelectOption = { draftAsRepayment = it }
                                        )
                                        if (draftAsRepayment) {
                                            Text(
                                                text = "Repayment draft creates an unconfirmed payment transfer until your roommate confirms receipt.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                orderedMembers
                                                    .filter { it.id != currentSnapshot.signedInMember.id }
                                                    .forEach { member ->
                                                        SpringFilterChip(
                                                            label = "Paid ${member.displayName}",
                                                            selected = repaymentRecipientId == member.id,
                                                            onClick = { repaymentRecipientId = member.id }
                                                        )
                                                    }
                                            }
                                        }
                                    }
                                    val dupCandidates = remember(
                                        parsedPaise,
                                        effectiveDateIso,
                                        description,
                                        merchant,
                                        pendingCaptureEvidence?.reference,
                                        currentSnapshot.expenses
                                    ) {
                                        val amt = parsedPaise
                                        if (amt == null || amt <= 0L) emptyList()
                                        else SmartCaptureParsers.findLikelyDuplicates(
                                            amountPaise = amt,
                                            dateIso = effectiveDateIso,
                                            merchantOrDesc = merchant.ifBlank { description },
                                            externalReference = pendingCaptureEvidence?.reference,
                                            existingExpenses = currentSnapshot.expenses
                                        )
                                    }
                                    if (dupCandidates.isNotEmpty() && !captureDuplicateConfirmedSeparate && !draftAsRepayment) {
                                        val top = dupCandidates.first()
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = MaterialTheme.colorScheme.secondaryContainer,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(10.dp),
                                                verticalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    text = "Possible duplicate: ${top.expense.description} (${PaiseMath.formatPaiseToRupees(top.expense.amountPaise)})",
                                                    style = MaterialTheme.typography.labelLarge
                                                )
                                                Text(
                                                    text = top.reason,
                                                    style = MaterialTheme.typography.bodySmall
                                                )
                                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    if (onLinkEvidenceToExpense != null && pendingCaptureEvidence != null) {
                                                        SpringButton(
                                                            onClick = {
                                                                val att = pendingCaptureEvidence ?: return@SpringButton
                                                                scope.launch(Dispatchers.Main.immediate) {
                                                                    onLinkEvidenceToExpense(
                                                                        currentSnapshot.signedInMember.id,
                                                                        top.expense.id,
                                                                        att,
                                                                        activeInboxDraftId
                                                                    )
                                                                    onSaved()
                                                                }
                                                            },
                                                            shape = RoundedCornerShape(50),
                                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                                        ) { Text("Link to existing") }
                                                    }
                                                    SpringOutlinedButton(
                                                        onClick = { captureDuplicateConfirmedSeparate = true }
                                                    ) { Text("Separate purchase") }
                                                }
                                            }
                                        }
                                    }
                                    if (onSaveToPrivateInbox != null && (description.isNotBlank() || parsedPaise != null)) {
                                        PressTextButton(
                                            onClick = {
                                                val draft = ImportedDraftRecord(
                                                    id = activeInboxDraftId ?: UUID.randomUUID().toString(),
                                                    sourceType = pendingCaptureEvidence?.sourceType ?: CaptureSourceType.RECEIPT_OCR,
                                                    sourceApp = pendingCaptureEvidence?.summary,
                                                    merchant = merchant.takeIf { it.isNotBlank() },
                                                    description = description.ifBlank { merchant.ifBlank { "Private draft" } },
                                                    amountPaise = parsedPaise,
                                                    direction = if (draftAsRepayment) TransactionDirection.TRANSFER else TransactionDirection.DEBIT,
                                                    transactionDateIso = effectiveDateIso,
                                                    category = category,
                                                    externalReference = pendingCaptureEvidence?.reference,
                                                    evidenceUri = pendingCaptureEvidence?.uri,
                                                    rawText = notes,
                                                    splitDetails = buildSplitDetails(),
                                                    uncertainFields = captureUncertainFields,
                                                    reconciliationDiffPaise = captureReconciliationDiffPaise,
                                                    status = ImportedDraftStatus.PRIVATE_INBOX
                                                )
                                                scope.launch(Dispatchers.Main.immediate) {
                                                    onSaveToPrivateInbox(currentSnapshot.signedInMember.id, draft)
                                                    captureStatusText = "Saved privately to your Inbox (invisible to roommates)."
                                                }
                                            }
                                        ) {
                                            Text("Keep private in Inbox instead")
                                        }
                                    }
                                }
                            }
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

                        SplitOptionsPanel(
                            expanded = splitOptionsExpanded,
                            onToggleExpanded = { splitOptionsExpanded = !splitOptionsExpanded },
                            splitMode = splitMode,
                            onSelectSplitMode = { mode ->
                                splitMode = mode
                                appliedRuleName = null
                                if (mode == SplitMode.EXACT && exactInputs.isEmpty() && parsedPaise != null && activeParticipantIds.isNotEmpty()) {
                                    val eq = PaiseMath.splitEquallyInPaise(parsedPaise, activeParticipantIds)
                                    exactInputs = eq.mapValues { PaiseMath.paiseToPlainRupeeInput(it.value) }
                                }
                                if (mode == SplitMode.PERCENTAGE && percentInputs.isEmpty() && activeParticipantIds.isNotEmpty()) {
                                    val eqBps = PaiseMath.splitEquallyInPaise(10_000L, activeParticipantIds)
                                    percentInputs = eqBps.mapValues {
                                        BigDecimal(it.value).movePointLeft(2).stripTrailingZeros().toPlainString()
                                    }
                                }
                            },
                            orderedMembers = orderedMembers,
                            signedInMemberId = currentSnapshot.signedInMember.id,
                            activeParticipantIds = activeParticipantIds,
                            totalPaise = parsedPaise,
                            exactInputs = exactInputs,
                            onExactInputChange = { id, value -> exactInputs = exactInputs + (id to value) },
                            percentInputs = percentInputs,
                            onPercentInputChange = { id, value -> percentInputs = percentInputs + (id to value) },
                            shareWeightInputs = shareWeightInputs,
                            onShareWeightInputChange = { id, value -> shareWeightInputs = shareWeightInputs + (id to value) },
                            lineItems = lineItems,
                            onLineItemsChange = { lineItems = it },
                            taxInput = taxInput,
                            onTaxInputChange = { taxInput = it },
                            deliveryInput = deliveryInput,
                            onDeliveryInputChange = { deliveryInput = it },
                            tipInput = tipInput,
                            onTipInputChange = { tipInput = it },
                            discountInput = discountInput,
                            onDiscountInputChange = { discountInput = it },
                            itemPreviewOverrideEnabled = itemPreviewOverrideEnabled,
                            onToggleItemPreviewOverride = { enabled ->
                                itemPreviewOverrideEnabled = enabled
                                if (enabled && calculatedShares.isNotEmpty()) {
                                    exactInputs = calculatedShares.mapValues { PaiseMath.paiseToPlainRupeeInput(it.value) }
                                }
                            },
                            multiPayerEnabled = multiPayerEnabled,
                            onToggleMultiPayer = { enabled ->
                                multiPayerEnabled = enabled
                                if (enabled && payerAmountInputs.isEmpty() && parsedPaise != null && effectivePayerId != null) {
                                    payerAmountInputs = mapOf(effectivePayerId to PaiseMath.paiseToPlainRupeeInput(parsedPaise))
                                }
                            },
                            payerAmountInputs = payerAmountInputs,
                            onPayerAmountInputChange = { id, value -> payerAmountInputs = payerAmountInputs + (id to value) },
                            splitRules = currentSnapshot.splitRules,
                            onApplyRule = { rule ->
                                appliedRuleName = rule.name
                                splitMode = rule.splitMode
                                selectedParticipantIds = orderedMembers.map { it.id }.filterNot { it in rule.excludedMemberIds }
                                when (rule.splitMode) {
                                    SplitMode.PERCENTAGE -> {
                                        percentInputs = rule.weightsOrBps.mapValues {
                                            BigDecimal(it.value).movePointLeft(2).stripTrailingZeros().toPlainString()
                                        }
                                    }
                                    SplitMode.SHARES -> {
                                        shareWeightInputs = rule.weightsOrBps.mapValues {
                                            BigDecimal(it.value).movePointLeft(2).stripTrailingZeros().toPlainString()
                                        }
                                    }
                                    else -> Unit
                                }
                            },
                            onSaveCurrentAsRule = { ruleName ->
                                val weights = when (splitMode) {
                                    SplitMode.PERCENTAGE -> activeParticipantIds.associateWith { id ->
                                        parsePercentageToBps(percentInputs[id].orEmpty()) ?: 0L
                                    }
                                    SplitMode.SHARES -> activeParticipantIds.associateWith { id ->
                                        parsePositiveWeight(shareWeightInputs[id].orEmpty()) ?: 100L
                                    }
                                    else -> activeParticipantIds.associateWith { 100L }
                                }
                                val excluded = orderedMembers.map { it.id }.filterNot { it in activeParticipantIds }.toSet()
                                scope.launch(Dispatchers.Main.immediate) {
                                    onSaveSplitRule(
                                        currentSnapshot.household.id,
                                        currentSnapshot.signedInMember.id,
                                        ruleName,
                                        if (splitMode == SplitMode.EXACT || splitMode == SplitMode.ITEMISED) SplitMode.SHARES else splitMode,
                                        weights,
                                        excluded
                                    )
                                }
                            },
                            onDeleteRule = { ruleId ->
                                scope.launch(Dispatchers.Main.immediate) {
                                    onDeleteSplitRule(currentSnapshot.signedInMember.id, ruleId)
                                }
                            },
                            category = category,
                            onCategoryChange = { category = it },
                            notes = notes,
                            onNotesChange = { notes = it },
                            reducedMotion = reducedMotion
                        )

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
