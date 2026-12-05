package com.autosplit.app.ui.addexpense

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.autosplit.app.core.currency.PaiseMath
import com.autosplit.app.core.motion.AutoSplitMotion
import com.autosplit.app.core.motion.PressWeight
import com.autosplit.app.core.motion.elasticClickable
import com.autosplit.app.core.ui.FaIcon
import com.autosplit.app.core.ui.FaSolidIcon
import com.autosplit.app.core.ui.PressIconButton
import com.autosplit.app.core.ui.PressTextButton
import com.autosplit.app.core.ui.SpringFilterChip
import com.autosplit.app.core.ui.SpringOutlinedButton
import com.autosplit.app.core.ui.SpringSegmentedControl
import com.autosplit.app.domain.model.Member
import com.autosplit.app.domain.model.SplitMode
import com.autosplit.app.domain.model.SplitRulePreset
import java.math.BigDecimal
import java.util.UUID

data class EditableLineItem(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val quantityText: String = "1",
    val priceText: String = "",
    val assignedMemberIds: List<String> = emptyList()
)

internal fun parsePercentageToBps(raw: String): Long? {
    val cleaned = raw.trim().replace("%", "")
    if (cleaned.isEmpty()) return 0L
    if (!Regex("^\\d+(\\.\\d{1,2})?$").matches(cleaned)) return null
    return runCatching {
        val bps = BigDecimal(cleaned).movePointRight(2).toLong()
        if (bps < 0L || bps > 10_000L) null else bps
    }.getOrNull()
}

internal fun parsePositiveWeight(raw: String): Long? {
    val cleaned = raw.trim()
    if (cleaned.isEmpty()) return 0L
    if (!Regex("^\\d+(\\.\\d{1,2})?$").matches(cleaned)) return null
    return runCatching {
        BigDecimal(cleaned).movePointRight(2).toLong().takeIf { it >= 0L }
    }.getOrNull()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SplitOptionsPanel(
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    splitMode: SplitMode,
    onSelectSplitMode: (SplitMode) -> Unit,
    orderedMembers: List<Member>,
    signedInMemberId: String,
    activeParticipantIds: List<String>,
    totalPaise: Long?,
    exactInputs: Map<String, String>,
    onExactInputChange: (String, String) -> Unit,
    percentInputs: Map<String, String>,
    onPercentInputChange: (String, String) -> Unit,
    shareWeightInputs: Map<String, String>,
    onShareWeightInputChange: (String, String) -> Unit,
    lineItems: List<EditableLineItem>,
    onLineItemsChange: (List<EditableLineItem>) -> Unit,
    taxInput: String,
    onTaxInputChange: (String) -> Unit,
    deliveryInput: String,
    onDeliveryInputChange: (String) -> Unit,
    tipInput: String,
    onTipInputChange: (String) -> Unit,
    discountInput: String,
    onDiscountInputChange: (String) -> Unit,
    itemPreviewOverrideEnabled: Boolean,
    onToggleItemPreviewOverride: (Boolean) -> Unit,
    multiPayerEnabled: Boolean,
    onToggleMultiPayer: (Boolean) -> Unit,
    payerAmountInputs: Map<String, String>,
    onPayerAmountInputChange: (String, String) -> Unit,
    splitRules: List<SplitRulePreset>,
    onApplyRule: (SplitRulePreset) -> Unit,
    onSaveCurrentAsRule: (String) -> Unit,
    onDeleteRule: (String) -> Unit,
    category: String,
    onCategoryChange: (String) -> Unit,
    notes: String,
    onNotesChange: (String) -> Unit,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier
) {
    var showSaveRuleDialog by remember { mutableStateOf(false) }
    var newRuleName by remember { mutableStateOf("") }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        focusedBorderColor = MaterialTheme.colorScheme.primary,
        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
    )

    if (showSaveRuleDialog) {
        AlertDialog(
            onDismissRequest = { showSaveRuleDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            title = { Text("Save room split rule") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Reuse this participant selection and ${splitMode.label.lowercase()} allocation on future bills.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = newRuleName,
                        onValueChange = { newRuleName = it },
                        label = { Text("Rule name (e.g. Room 2:1:1)") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = fieldColors,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                PressTextButton(
                    onClick = {
                        if (newRuleName.isNotBlank()) {
                            onSaveCurrentAsRule(newRuleName.trim())
                            newRuleName = ""
                            showSaveRuleDialog = false
                        }
                    },
                    enabled = newRuleName.isNotBlank()
                ) {
                    Text("Save rule")
                }
            },
            dismissButton = {
                PressTextButton(onClick = { showSaveRuleDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
                    .elasticClickable(
                        weight = PressWeight.LIGHT,
                        shape = RoundedCornerShape(12.dp),
                        role = Role.Button,
                        onClick = onToggleExpanded
                    )
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FaIcon(
                        icon = FaSolidIcon.SLIDERS,
                        contentDescription = null,
                        size = 14.dp,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column {
                        Text(
                            text = "Split options",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        val modeSummary = buildString {
                            append(splitMode.label)
                            if (multiPayerEnabled) append(" · Multiple payers")
                            if (category != "General") append(" · $category")
                        }
                        Text(
                            text = modeSummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                FaIcon(
                    icon = FaSolidIcon.CHEVRON_DOWN,
                    contentDescription = if (expanded) "Collapse split options" else "Expand split options",
                    size = 13.dp,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = if (reducedMotion) androidx.compose.animation.EnterTransition.None else {
                    expandVertically(AutoSplitMotion.expandableSizeSpring()) + fadeIn(AutoSplitMotion.contentFadeTween())
                },
                exit = if (reducedMotion) androidx.compose.animation.ExitTransition.None else {
                    shrinkVertically(AutoSplitMotion.expandableSizeSpring()) + fadeOut(AutoSplitMotion.contentFadeTween(130))
                }
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    // Reusable room rules
                    if (splitRules.isNotEmpty() || splitMode == SplitMode.PERCENTAGE || splitMode == SplitMode.SHARES || activeParticipantIds.size < orderedMembers.size) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Room allocation rules",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                PressTextButton(onClick = { showSaveRuleDialog = true }) {
                                    Text("Save rule")
                                }
                            }
                            if (splitRules.isNotEmpty()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    splitRules.forEach { rule ->
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            SpringFilterChip(
                                                label = rule.name,
                                                selected = false,
                                                onClick = { onApplyRule(rule) }
                                            )
                                            PressIconButton(
                                                onClick = { onDeleteRule(rule.id) },
                                                modifier = Modifier.size(32.dp)
                                            ) {
                                                FaIcon(
                                                    icon = FaSolidIcon.TRASH,
                                                    contentDescription = "Delete rule ${rule.name}",
                                                    size = 11.dp,
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Split mode selector
                    SpringSegmentedControl(
                        options = SplitMode.entries,
                        selectedOption = splitMode,
                        optionLabel = { it.label },
                        onSelectOption = onSelectSplitMode,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    )

                    // Mode-specific inputs
                    when (splitMode) {
                        SplitMode.EQUAL -> {
                            Text(
                                text = "Splits equally across selected roommates with deterministic ₹0.01 remainder handling.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        SplitMode.EXACT -> {
                            val included = orderedMembers.filter { it.id in activeParticipantIds }
                            val enteredSum = included.sumOf { m ->
                                PaiseMath.parseNonNegativeRupeesToPaise(exactInputs[m.id].orEmpty()) ?: 0L
                            }
                            val diff = (totalPaise ?: 0L) - enteredSum
                            included.forEach { member ->
                                val label = if (member.id == signedInMemberId) "${member.displayName} (You)" else member.displayName
                                OutlinedTextField(
                                    value = exactInputs[member.id].orEmpty(),
                                    onValueChange = { raw ->
                                        val f = raw.filter { it.isDigit() || it == '.' }
                                        if (f.count { it == '.' } <= 1) onExactInputChange(member.id, f)
                                    },
                                    label = { Text("$label (₹)") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    colors = fieldColors,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            if (totalPaise != null) {
                                Text(
                                    text = when {
                                        diff == 0L -> "Exact shares match bill total (${PaiseMath.formatPaiseToRupees(totalPaise)})."
                                        diff > 0L -> "Remaining to allocate: ${PaiseMath.formatPaiseToRupees(diff)}"
                                        else -> "Over-allocated by ${PaiseMath.formatPaiseToRupees(-diff)}"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (diff == 0L) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                )
                            }
                        }

                        SplitMode.PERCENTAGE -> {
                            val included = orderedMembers.filter { it.id in activeParticipantIds }
                            val totalBps = included.sumOf { m ->
                                parsePercentageToBps(percentInputs[m.id].orEmpty()) ?: 0L
                            }
                            included.forEach { member ->
                                val label = if (member.id == signedInMemberId) "${member.displayName} (You)" else member.displayName
                                OutlinedTextField(
                                    value = percentInputs[member.id].orEmpty(),
                                    onValueChange = { raw ->
                                        val f = raw.filter { it.isDigit() || it == '.' }
                                        if (f.count { it == '.' } <= 1) onPercentInputChange(member.id, f)
                                    },
                                    label = { Text("$label (%)") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    colors = fieldColors,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            val pctText = BigDecimal(totalBps).movePointLeft(2).stripTrailingZeros().toPlainString()
                            Text(
                                text = if (totalBps == 10_000L) "Total: 100% (valid)" else "Total: $pctText% (must equal 100%)",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (totalBps == 10_000L) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                            )
                        }

                        SplitMode.SHARES -> {
                            val included = orderedMembers.filter { it.id in activeParticipantIds }
                            included.forEach { member ->
                                val label = if (member.id == signedInMemberId) "${member.displayName} (You)" else member.displayName
                                OutlinedTextField(
                                    value = shareWeightInputs[member.id].orEmpty(),
                                    onValueChange = { raw ->
                                        val f = raw.filter { it.isDigit() || it == '.' }
                                        if (f.count { it == '.' } <= 1) onShareWeightInputChange(member.id, f)
                                    },
                                    label = { Text("$label (shares, e.g. 1 or 2)") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    colors = fieldColors,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }

                        SplitMode.ITEMISED -> {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                lineItems.forEachIndexed { idx, item ->
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "Item ${idx + 1}",
                                                    style = MaterialTheme.typography.labelLarge
                                                )
                                                if (lineItems.size > 1) {
                                                    PressIconButton(
                                                        onClick = {
                                                            onLineItemsChange(lineItems.filterNot { it.id == item.id })
                                                        },
                                                        modifier = Modifier.size(32.dp)
                                                    ) {
                                                        FaIcon(
                                                            icon = FaSolidIcon.TRASH,
                                                            contentDescription = "Remove item ${idx + 1}",
                                                            size = 12.dp,
                                                            tint = MaterialTheme.colorScheme.error
                                                        )
                                                    }
                                                }
                                            }
                                            OutlinedTextField(
                                                value = item.name,
                                                onValueChange = { nextName ->
                                                    onLineItemsChange(
                                                        lineItems.map { if (it.id == item.id) it.copy(name = nextName) else it }
                                                    )
                                                },
                                                label = { Text("Item name") },
                                                singleLine = true,
                                                shape = RoundedCornerShape(12.dp),
                                                colors = fieldColors,
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                OutlinedTextField(
                                                    value = item.quantityText,
                                                    onValueChange = { raw ->
                                                        val digits = raw.filter { it.isDigit() }
                                                        onLineItemsChange(
                                                            lineItems.map { if (it.id == item.id) it.copy(quantityText = digits) else it }
                                                        )
                                                    },
                                                    label = { Text("Qty") },
                                                    singleLine = true,
                                                    shape = RoundedCornerShape(12.dp),
                                                    colors = fieldColors,
                                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                                    modifier = Modifier.weight(0.32f)
                                                )
                                                OutlinedTextField(
                                                    value = item.priceText,
                                                    onValueChange = { raw ->
                                                        val f = raw.filter { it.isDigit() || it == '.' }
                                                        if (f.count { it == '.' } <= 1) {
                                                            onLineItemsChange(
                                                                lineItems.map { if (it.id == item.id) it.copy(priceText = f) else it }
                                                            )
                                                        }
                                                    },
                                                    label = { Text("Line total (₹)") },
                                                    singleLine = true,
                                                    shape = RoundedCornerShape(12.dp),
                                                    colors = fieldColors,
                                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                    modifier = Modifier.weight(0.68f)
                                                )
                                            }
                                            Text(
                                                text = "Assign to",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                orderedMembers.forEach { member ->
                                                    val assigned = member.id in item.assignedMemberIds
                                                    SpringFilterChip(
                                                        label = if (member.id == signedInMemberId) "You" else member.displayName,
                                                        selected = assigned,
                                                        onClick = {
                                                            val nextAssigned = if (assigned) {
                                                                item.assignedMemberIds.filterNot { it == member.id }
                                                            } else {
                                                                item.assignedMemberIds + member.id
                                                            }
                                                            onLineItemsChange(
                                                                lineItems.map {
                                                                    if (it.id == item.id) it.copy(assignedMemberIds = nextAssigned)
                                                                    else it
                                                                }
                                                            )
                                                        }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                SpringOutlinedButton(
                                    onClick = {
                                        onLineItemsChange(
                                            lineItems + EditableLineItem(
                                                assignedMemberIds = orderedMembers.map { it.id }
                                            )
                                        )
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    FaIcon(icon = FaSolidIcon.PLUS, contentDescription = null, size = 12.dp)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Add item")
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = taxInput,
                                        onValueChange = { raw ->
                                            val f = raw.filter { it.isDigit() || it == '.' }
                                            if (f.count { it == '.' } <= 1) onTaxInputChange(f)
                                        },
                                        label = { Text("Tax/GST (₹)") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(12.dp),
                                        colors = fieldColors,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        modifier = Modifier.weight(1f)
                                    )
                                    OutlinedTextField(
                                        value = deliveryInput,
                                        onValueChange = { raw ->
                                            val f = raw.filter { it.isDigit() || it == '.' }
                                            if (f.count { it == '.' } <= 1) onDeliveryInputChange(f)
                                        },
                                        label = { Text("Delivery (₹)") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(12.dp),
                                        colors = fieldColors,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = tipInput,
                                        onValueChange = { raw ->
                                            val f = raw.filter { it.isDigit() || it == '.' }
                                            if (f.count { it == '.' } <= 1) onTipInputChange(f)
                                        },
                                        label = { Text("Tip (₹)") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(12.dp),
                                        colors = fieldColors,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        modifier = Modifier.weight(1f)
                                    )
                                    OutlinedTextField(
                                        value = discountInput,
                                        onValueChange = { raw ->
                                            val f = raw.filter { it.isDigit() || it == '.' }
                                            if (f.count { it == '.' } <= 1) onDiscountInputChange(f)
                                        },
                                        label = { Text("Discount (₹)") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(12.dp),
                                        colors = fieldColors,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        modifier = Modifier.weight(1f)
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Edit final shares manually",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Switch(
                                        checked = itemPreviewOverrideEnabled,
                                        onCheckedChange = onToggleItemPreviewOverride
                                    )
                                }
                                if (itemPreviewOverrideEnabled) {
                                    orderedMembers.forEach { member ->
                                        val label = if (member.id == signedInMemberId) "${member.displayName} (You)" else member.displayName
                                        OutlinedTextField(
                                            value = exactInputs[member.id].orEmpty(),
                                            onValueChange = { raw ->
                                                val f = raw.filter { it.isDigit() || it == '.' }
                                                if (f.count { it == '.' } <= 1) onExactInputChange(member.id, f)
                                            },
                                            label = { Text("Override $label share (₹)") },
                                            singleLine = true,
                                            shape = RoundedCornerShape(12.dp),
                                            colors = fieldColors,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

                    // Multiple payers toggle + inputs
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Multiple payers",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                            )
                            Text(
                                text = "Split who paid upfront at checkout",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = multiPayerEnabled,
                            onCheckedChange = onToggleMultiPayer
                        )
                    }

                    if (multiPayerEnabled) {
                        val paidSum = orderedMembers.sumOf { m ->
                            PaiseMath.parseNonNegativeRupeesToPaise(payerAmountInputs[m.id].orEmpty()) ?: 0L
                        }
                        orderedMembers.forEach { member ->
                            val label = if (member.id == signedInMemberId) "${member.displayName} (You)" else member.displayName
                            OutlinedTextField(
                                value = payerAmountInputs[member.id].orEmpty(),
                                onValueChange = { raw ->
                                    val f = raw.filter { it.isDigit() || it == '.' }
                                    if (f.count { it == '.' } <= 1) onPayerAmountInputChange(member.id, f)
                                },
                                label = { Text("$label paid (₹)") },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                colors = fieldColors,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (totalPaise != null) {
                            val payerDiff = totalPaise - paidSum
                            Text(
                                text = when {
                                    payerDiff == 0L -> "Payer contributions match bill total (${PaiseMath.formatPaiseToRupees(totalPaise)})."
                                    payerDiff > 0L -> "Remaining paid amount: ${PaiseMath.formatPaiseToRupees(payerDiff)}"
                                    else -> "Paid total exceeds bill by ${PaiseMath.formatPaiseToRupees(-payerDiff)}"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (payerDiff == 0L) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

                    // Category & Notes
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Category",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val defaultCats = listOf("General", "Groceries", "Food", "Utilities", "Travel", "Shopping", "Other")
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            defaultCats.forEach { cat ->
                                SpringFilterChip(
                                    label = cat,
                                    selected = category == cat,
                                    onClick = { onCategoryChange(cat) }
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = notes,
                        onValueChange = onNotesChange,
                        label = { Text("Note (optional)") },
                        singleLine = false,
                        maxLines = 3,
                        shape = RoundedCornerShape(14.dp),
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}
