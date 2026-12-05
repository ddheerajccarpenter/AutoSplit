package com.autosplit.app.ui.capture

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.autosplit.app.core.currency.PaiseMath
import com.autosplit.app.core.ui.FaIcon
import com.autosplit.app.core.ui.FaSolidIcon
import com.autosplit.app.core.ui.PressIconButton
import com.autosplit.app.core.ui.PressTextButton
import com.autosplit.app.core.ui.SpringButton
import com.autosplit.app.core.ui.SpringFilterChip
import com.autosplit.app.core.ui.SpringOutlinedButton
import com.autosplit.app.core.ui.SpringSegmentedControl
import com.autosplit.app.data.capture.AndroidDocumentExtractor
import com.autosplit.app.data.capture.PdfExtractResult
import com.autosplit.app.domain.capture.SmartCaptureParsers
import com.autosplit.app.domain.capture.StatementRowDraft
import com.autosplit.app.domain.model.AutomationRuleRecord
import com.autosplit.app.domain.model.CaptureSourceType
import com.autosplit.app.domain.model.EvidenceAttachment
import com.autosplit.app.domain.model.HouseholdLedgerSnapshot
import com.autosplit.app.domain.model.ImportedDraftRecord
import com.autosplit.app.domain.model.ImportedDraftStatus
import com.autosplit.app.domain.model.LoadState
import com.autosplit.app.domain.model.TransactionDirection
import com.autosplit.app.ui.theme.AutoSplitSpacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.UUID

enum class ImportsTab(val label: String) {
    INBOX("Inbox"),
    STATEMENT("Import"),
    RULES("Rules"),
    CONNECTORS("Connectors")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ImportsScreen(
    ledgerState: LoadState<HouseholdLedgerSnapshot>,
    privateInbox: List<ImportedDraftRecord>,
    automationRules: List<AutomationRuleRecord>,
    initialFileUri: Uri? = null,
    initialSharedText: String? = null,
    onConsumeInitialPayload: () -> Unit = {},
    onBack: () -> Unit,
    onPromoteDraftToExpense: (ImportedDraftRecord) -> Unit,
    onSaveStatementRows: suspend (signedInMemberId: String, rows: List<StatementRowDraft>, sourceLabel: String) -> Int,
    onSaveSingleDraft: suspend (signedInMemberId: String, draft: ImportedDraftRecord) -> ImportedDraftRecord,
    onLinkEvidenceToExpense: suspend (
        signedInMemberId: String,
        expenseId: String,
        attachment: EvidenceAttachment,
        draftIdToResolve: String?
    ) -> Result<Unit>,
    onDismissDraft: suspend (signedInMemberId: String, draftId: String) -> Unit,
    onSaveAutomationRule: suspend (signedInMemberId: String, rule: AutomationRuleRecord) -> Int,
    onToggleAutomationRule: suspend (signedInMemberId: String, ruleId: String, enabled: Boolean) -> Unit,
    onUndoAutomationRule: suspend (signedInMemberId: String, ruleId: String) -> Int,
    onDeleteAutomationRule: suspend (signedInMemberId: String, ruleId: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snapshot = (ledgerState as? LoadState.Ready)?.data
    val signedInId = snapshot?.signedInMember?.id.orEmpty()

    var selectedTab by rememberSaveable { mutableStateOf(ImportsTab.INBOX) }
    var previewRows by remember { mutableStateOf<List<StatementRowDraft>>(emptyList()) }
    var previewSourceLabel by remember { mutableStateOf("Statement") }
    var pendingPasswordPdfUri by remember { mutableStateOf<Uri?>(null) }
    var pdfPasswordInput by remember { mutableStateOf("") }
    var pdfPasswordError by remember { mutableStateOf<String?>(null) }
    var pastedText by rememberSaveable { mutableStateOf("") }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    // Rule builder state
    var ruleName by rememberSaveable { mutableStateOf("") }
    var ruleMerchant by rememberSaveable { mutableStateOf("") }
    var ruleSource by rememberSaveable { mutableStateOf("") }
    var ruleCategory by rememberSaveable { mutableStateOf("Utilities") }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        focusedBorderColor = MaterialTheme.colorScheme.primary,
        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
    )

    suspend fun handleSelectedDocumentUri(uri: Uri, password: String? = null) {
        val mime = context.contentResolver.getType(uri).orEmpty()
        val isPdf = mime.contains("pdf", ignoreCase = true) ||
            uri.toString().endsWith(".pdf", ignoreCase = true)
        if (isPdf) {
            when (val res = AndroidDocumentExtractor.extractTextFromPdfUri(context, uri, password)) {
                is PdfExtractResult.PasswordRequired -> {
                    pendingPasswordPdfUri = uri
                    pdfPasswordError = if (password != null) "Incorrect password. Try again." else null
                }
                is PdfExtractResult.Error -> {
                    statusBanner = res.message
                }
                is PdfExtractResult.Success -> {
                    // Never store or keep the PDF password after extraction
                    pendingPasswordPdfUri = null
                    pdfPasswordInput = ""
                    pdfPasswordError = null
                    val rows = SmartCaptureParsers.parseStatementText(res.text)
                    if (rows.isNotEmpty()) {
                        previewRows = rows
                        previewSourceLabel = "PDF Statement"
                        selectedTab = ImportsTab.STATEMENT
                        statusBanner = "Detected ${rows.size} statement row(s). Review and approve import."
                    } else {
                        val invoice = SmartCaptureParsers.parseReceiptOrInvoiceText(
                            rawText = res.text,
                            defaultMemberIds = snapshot?.members?.map { it.id }.orEmpty()
                        )
                        val draft = ImportedDraftRecord(
                            id = UUID.randomUUID().toString(),
                            sourceType = invoice.sourceType,
                            sourceApp = invoice.sourceApp,
                            merchant = invoice.merchant,
                            description = invoice.description,
                            amountPaise = invoice.amountPaise,
                            direction = invoice.direction,
                            transactionDateIso = invoice.transactionDateIso ?: java.time.LocalDate.now().toString(),
                            externalReference = invoice.externalReference,
                            rawText = res.text,
                            uncertainFields = invoice.uncertainFields,
                            reconciliationDiffPaise = invoice.reconciliationDiffPaise
                        )
                        if (signedInId.isNotBlank()) {
                            onSaveSingleDraft(signedInId, draft)
                            selectedTab = ImportsTab.INBOX
                            statusBanner = "Added PDF invoice draft to your Private Inbox."
                        }
                    }
                }
            }
        } else {
            AndroidDocumentExtractor.readPlainTextUri(context, uri)
                .onSuccess { text ->
                    val rows = SmartCaptureParsers.parseStatementText(text)
                    if (rows.isNotEmpty()) {
                        previewRows = rows
                        previewSourceLabel = "CSV / Text Statement"
                        selectedTab = ImportsTab.STATEMENT
                        statusBanner = "Detected ${rows.size} row(s). Review debits, credits & transfers."
                    } else {
                        val parsed = SmartCaptureParsers.parseReceiptOrInvoiceText(
                            rawText = text,
                            defaultMemberIds = snapshot?.members?.map { it.id }.orEmpty()
                        )
                        if (signedInId.isNotBlank()) {
                            onSaveSingleDraft(
                                signedInId,
                                ImportedDraftRecord(
                                    id = UUID.randomUUID().toString(),
                                    sourceType = parsed.sourceType,
                                    sourceApp = parsed.sourceApp,
                                    merchant = parsed.merchant,
                                    description = parsed.description,
                                    amountPaise = parsed.amountPaise,
                                    direction = parsed.direction,
                                    transactionDateIso = parsed.transactionDateIso ?: java.time.LocalDate.now().toString(),
                                    externalReference = parsed.externalReference,
                                    rawText = text,
                                    uncertainFields = parsed.uncertainFields,
                                    reconciliationDiffPaise = parsed.reconciliationDiffPaise
                                )
                            )
                            selectedTab = ImportsTab.INBOX
                            statusBanner = "Added parsed invoice to your Private Inbox."
                        }
                    }
                }
                .onFailure { statusBanner = it.message ?: "Unable to read file." }
        }
    }

    LaunchedEffect(initialFileUri, initialSharedText, signedInId) {
        if (signedInId.isNotBlank()) {
            if (initialFileUri != null) {
                selectedTab = ImportsTab.STATEMENT
                handleSelectedDocumentUri(initialFileUri)
                onConsumeInitialPayload()
            } else if (!initialSharedText.isNullOrBlank()) {
                selectedTab = ImportsTab.STATEMENT
                pastedText = initialSharedText
                val rows = SmartCaptureParsers.parseStatementText(initialSharedText)
                if (rows.isNotEmpty()) {
                    previewRows = rows
                    previewSourceLabel = "Shared text"
                }
                onConsumeInitialPayload()
            }
        }
    }

    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch(Dispatchers.Main.immediate) {
                handleSelectedDocumentUri(uri)
            }
        }
    }

    if (pendingPasswordPdfUri != null) {
        AlertDialog(
            onDismissRequest = {
                pendingPasswordPdfUri = null
                pdfPasswordInput = ""
                pdfPasswordError = null
            },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            title = { Text("Encrypted PDF statement") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Enter the PDF password to extract transactions in memory. Auto Split never saves your password.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = pdfPasswordInput,
                        onValueChange = { pdfPasswordInput = it },
                        label = { Text("PDF password") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        shape = RoundedCornerShape(14.dp),
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (pdfPasswordError != null) {
                        Text(
                            text = pdfPasswordError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                PressTextButton(
                    onClick = {
                        val target = pendingPasswordPdfUri ?: return@PressTextButton
                        val pw = pdfPasswordInput
                        pdfPasswordInput = ""
                        scope.launch(Dispatchers.Main.immediate) {
                            handleSelectedDocumentUri(target, pw)
                        }
                    },
                    enabled = pdfPasswordInput.isNotEmpty()
                ) {
                    Text("Unlock & preview")
                }
            },
            dismissButton = {
                PressTextButton(
                    onClick = {
                        pendingPasswordPdfUri = null
                        pdfPasswordInput = ""
                        pdfPasswordError = null
                    }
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
                    PressIconButton(onClick = onBack) {
                        FaIcon(
                            icon = FaSolidIcon.ARROW_LEFT,
                            contentDescription = "Back",
                            size = 18.dp,
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    Text(
                        text = "Imports & inbox",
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
                .navigationBarsPadding()
                .imePadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = AutoSplitSpacing.MaxContentWidth)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = AutoSplitSpacing.ScreenHorizontal, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                SpringSegmentedControl(
                    options = ImportsTab.entries,
                    selectedOption = selectedTab,
                    optionLabel = { it.label },
                    onSelectOption = { selectedTab = it }
                )

                if (statusBanner != null) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = statusBanner.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            PressTextButton(onClick = { statusBanner = null }) {
                                Text("OK")
                            }
                        }
                    }
                }

                when (selectedTab) {
                    ImportsTab.INBOX -> {
                        val activeInbox = privateInbox.filter { it.status == ImportedDraftStatus.PRIVATE_INBOX }
                        Text(
                            text = "Imported transactions stay strictly private on your account until you assign one to a shared group.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (activeInbox.isEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Your private import inbox is empty. Share a UPI screen, scan a receipt, or import a statement.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(18.dp)
                                )
                            }
                        } else {
                            activeInbox.forEach { draft ->
                                val duplicates = if (draft.amountPaise != null && snapshot != null) {
                                    SmartCaptureParsers.findLikelyDuplicates(
                                        amountPaise = draft.amountPaise,
                                        dateIso = draft.transactionDateIso,
                                        merchantOrDesc = "${draft.merchant.orEmpty()} ${draft.description}",
                                        externalReference = draft.externalReference,
                                        existingExpenses = snapshot.expenses
                                    )
                                } else emptyList()

                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "${draft.sourceType.label} · ${draft.direction.label}",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            Text(
                                                text = draft.amountPaise?.let(PaiseMath::formatPaiseToRupees) ?: "Amount?",
                                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                                            )
                                        }
                                        Text(
                                            text = draft.description,
                                            style = MaterialTheme.typography.titleSmall
                                        )
                                        Text(
                                            text = "${draft.transactionDateIso} · Category: ${draft.category}" +
                                                (draft.externalReference?.let { " · Ref: $it" } ?: ""),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        if (duplicates.isNotEmpty()) {
                                            val topMatch = duplicates.first()
                                            Surface(
                                                shape = RoundedCornerShape(12.dp),
                                                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Column(
                                                    modifier = Modifier.padding(10.dp),
                                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Text(
                                                        text = "Possible match: \"${topMatch.expense.description}\" (${topMatch.reason})",
                                                        style = MaterialTheme.typography.bodySmall
                                                    )
                                                    SpringOutlinedButton(
                                                        onClick = {
                                                            scope.launch(Dispatchers.Main.immediate) {
                                                                onLinkEvidenceToExpense(
                                                                    signedInId,
                                                                    topMatch.expense.id,
                                                                    EvidenceAttachment(
                                                                        id = UUID.randomUUID().toString(),
                                                                        sourceType = draft.sourceType,
                                                                        reference = draft.externalReference,
                                                                        uri = draft.evidenceUri,
                                                                        summary = "${draft.sourceType.label}: ${draft.description} (${draft.transactionDateIso})",
                                                                        attachedAtMillis = System.currentTimeMillis()
                                                                    ),
                                                                    draft.id
                                                                )
                                                                statusBanner = "Linked evidence to \"${topMatch.expense.description}\"."
                                                            }
                                                        }
                                                    ) {
                                                        Text("Link as evidence to existing")
                                                    }
                                                }
                                            }
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            SpringButton(
                                                onClick = { onPromoteDraftToExpense(draft) },
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Text("Assign to group")
                                            }
                                            SpringOutlinedButton(
                                                onClick = {
                                                    scope.launch(Dispatchers.Main.immediate) {
                                                        onDismissDraft(signedInId, draft.id)
                                                    }
                                                }
                                            ) {
                                                Text("Dismiss")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    ImportsTab.STATEMENT -> {
                        SpringButton(
                            onClick = {
                                filePicker.launch(
                                    arrayOf(
                                        "application/pdf",
                                        "text/csv",
                                        "text/comma-separated-values",
                                        "text/plain",
                                        "text/html"
                                    )
                                )
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            FaIcon(icon = FaSolidIcon.CLOUD_ARROW_DOWN, contentDescription = null, size = 14.dp)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Select CSV, PDF statement, or order invoice")
                        }

                        OutlinedTextField(
                            value = pastedText,
                            onValueChange = { pastedText = it },
                            label = { Text("Or paste bank SMS, UPI alert, or Swiggy/Zomato/Blinkit/Zepto/Instamart text") },
                            minLines = 3,
                            maxLines = 6,
                            shape = RoundedCornerShape(14.dp),
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )

                        SpringOutlinedButton(
                            onClick = {
                                val rows = SmartCaptureParsers.parseStatementText(pastedText)
                                if (rows.isNotEmpty()) {
                                    previewRows = rows
                                    previewSourceLabel = "Pasted statement"
                                    statusBanner = "Detected ${rows.size} row(s)."
                                } else {
                                    val parsed = SmartCaptureParsers.parseUpiOrSmsText(pastedText, sourceAppHint = "SMS")
                                    if (signedInId.isNotBlank()) {
                                        scope.launch(Dispatchers.Main.immediate) {
                                            onSaveSingleDraft(
                                                signedInId,
                                                ImportedDraftRecord(
                                                    id = UUID.randomUUID().toString(),
                                                    sourceType = parsed.sourceType,
                                                    sourceApp = parsed.sourceApp,
                                                    merchant = parsed.merchant,
                                                    description = parsed.description,
                                                    amountPaise = parsed.amountPaise,
                                                    direction = parsed.direction,
                                                    transactionDateIso = parsed.transactionDateIso ?: java.time.LocalDate.now().toString(),
                                                    externalReference = parsed.externalReference,
                                                    rawText = pastedText,
                                                    uncertainFields = parsed.uncertainFields
                                                )
                                            )
                                            pastedText = ""
                                            selectedTab = ImportsTab.INBOX
                                            statusBanner = "Saved alert draft to your Private Inbox."
                                        }
                                    }
                                }
                            },
                            enabled = pastedText.isNotBlank(),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Parse pasted text")
                        }

                        if (previewRows.isNotEmpty()) {
                            HorizontalDivider()
                            Text(
                                text = "Preview (${previewRows.count { it.selected }} of ${previewRows.size} selected)",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                            )
                            previewRows.forEach { row ->
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Checkbox(
                                            checked = row.selected,
                                            onCheckedChange = { checked ->
                                                previewRows = previewRows.map {
                                                    if (it.id == row.id) it.copy(selected = checked) else it
                                                }
                                            }
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(row.narration, style = MaterialTheme.typography.bodyMedium)
                                            Text(
                                                text = "${row.dateIso} · ${row.direction.label} · ${row.categoryGuess}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Text(
                                            text = PaiseMath.formatPaiseToRupees(row.amountPaise),
                                            style = MaterialTheme.typography.titleSmall
                                        )
                                    }
                                }
                            }
                            SpringButton(
                                onClick = {
                                    scope.launch(Dispatchers.Main.immediate) {
                                        val count = onSaveStatementRows(signedInId, previewRows, previewSourceLabel)
                                        previewRows = emptyList()
                                        selectedTab = ImportsTab.INBOX
                                        statusBanner = "Imported $count transaction(s) into Private Inbox."
                                    }
                                },
                                enabled = previewRows.any { it.selected } && signedInId.isNotBlank(),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Approve import to Private Inbox")
                            }
                        }
                    }

                    ImportsTab.RULES -> {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "Create opt-in automation rule",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                                )
                                OutlinedTextField(
                                    value = ruleName,
                                    onValueChange = { ruleName = it },
                                    label = { Text("Rule name (e.g. Blinkit Groceries)") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = fieldColors,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = ruleMerchant,
                                    onValueChange = { ruleMerchant = it },
                                    label = { Text("Merchant / text contains") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = fieldColors,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = ruleSource,
                                    onValueChange = { ruleSource = it },
                                    label = { Text("Source app contains (optional)") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = fieldColors,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    listOf("Groceries", "Food", "Utilities", "Travel", "Shopping").forEach { cat ->
                                        SpringFilterChip(
                                            label = cat,
                                            selected = ruleCategory == cat,
                                            onClick = { ruleCategory = cat }
                                        )
                                    }
                                }
                                val previewRule = AutomationRuleRecord(
                                    id = "preview",
                                    name = ruleName,
                                    merchantContains = ruleMerchant.trim(),
                                    sourceContains = ruleSource.trim().takeIf { it.isNotBlank() },
                                    targetCategory = ruleCategory
                                )
                                val matchCount = if (ruleMerchant.isNotBlank() || ruleSource.isNotBlank()) {
                                    SmartCaptureParsers.applyAutomationRulesPreview(
                                        privateInbox.filter { it.status == ImportedDraftStatus.PRIVATE_INBOX },
                                        previewRule
                                    ).size
                                } else 0
                                Text(
                                    text = "Preview: affects $matchCount item(s) currently in your Private Inbox.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                SpringButton(
                                    onClick = {
                                        scope.launch(Dispatchers.Main.immediate) {
                                            val newRule = AutomationRuleRecord(
                                                id = UUID.randomUUID().toString(),
                                                name = ruleName.trim().ifBlank { ruleMerchant.trim() },
                                                merchantContains = ruleMerchant.trim(),
                                                sourceContains = ruleSource.trim().takeIf { it.isNotBlank() },
                                                targetCategory = ruleCategory
                                            )
                                            val updated = onSaveAutomationRule(signedInId, newRule)
                                            ruleName = ""
                                            ruleMerchant = ""
                                            ruleSource = ""
                                            statusBanner = "Rule saved and applied to $updated inbox item(s)."
                                        }
                                    },
                                    enabled = (ruleMerchant.isNotBlank() || ruleSource.isNotBlank()) && signedInId.isNotBlank(),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Enable rule")
                                }
                            }
                        }

                        automationRules.forEach { rule ->
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(rule.name, style = MaterialTheme.typography.titleSmall)
                                            Text(
                                                text = "If \"${rule.merchantContains}\" → ${rule.targetCategory}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Switch(
                                            checked = rule.enabled,
                                            onCheckedChange = { enabled ->
                                                scope.launch(Dispatchers.Main.immediate) {
                                                    onToggleAutomationRule(signedInId, rule.id, enabled)
                                                }
                                            }
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        SpringOutlinedButton(
                                            onClick = {
                                                scope.launch(Dispatchers.Main.immediate) {
                                                    val reverted = onUndoAutomationRule(signedInId, rule.id)
                                                    statusBanner = "Undid rule on $reverted item(s) and disabled it."
                                                }
                                            }
                                        ) {
                                            Text("Undo & disable")
                                        }
                                        SpringOutlinedButton(
                                            onClick = {
                                                scope.launch(Dispatchers.Main.immediate) {
                                                    onDeleteAutomationRule(signedInId, rule.id)
                                                }
                                            }
                                        ) {
                                            Text("Delete")
                                        }
                                    }
                                }
                            }
                        }
                    }

                    ImportsTab.CONNECTORS -> {
                        ConnectorStatusCard(
                            title = "UPI payment share (PhonePe, GPay, Paytm, BHIM)",
                            status = "Active",
                            detail = "Use Android Share from any UPI app to open an editable draft (Purchase or Repayment). Screenshots never auto-confirm settlements."
                        )
                        ConnectorStatusCard(
                            title = "On-device receipt & bill scanner (ML Kit OCR)",
                            status = "Active",
                            detail = "Photographs or picks receipts, parses items/taxes/totals offline, and flags mismatches before saving."
                        )
                        ConnectorStatusCard(
                            title = "Bank / Card / UPI statement import (CSV & PDF)",
                            status = "Active",
                            detail = "Supports CSV, TSV, text, and password-protected PDFs without storing your password."
                        )
                        ConnectorStatusCard(
                            title = "Swiggy, Zomato, Blinkit, Zepto & Instamart invoices",
                            status = "Share / File Import Active",
                            detail = "Share or select downloaded order invoice PDF/HTML/text/screenshot for itemised splitting. Direct automatic account fetching is Blocked (requires official vendor OAuth/API)."
                        )
                        ConnectorStatusCard(
                            title = "Background Bank SMS (READ_SMS)",
                            status = "Restricted on Google Play",
                            detail = "Google Play restricts READ_SMS permission. Auto Split preserves Play Store eligibility using explicit Share or Paste SMS instead."
                        )
                        ConnectorStatusCard(
                            title = "Direct Email Inbox Sync (Gmail OAuth)",
                            status = "Blocked externally",
                            detail = "Requires Google OAuth app verification and backend mail ingestion. Forward/share order text or PDFs directly instead."
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ConnectorStatusCard(
    title: String,
    status: String,
    detail: String
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = status,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
