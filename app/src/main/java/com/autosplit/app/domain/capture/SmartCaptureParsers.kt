package com.autosplit.app.domain.capture

import com.autosplit.app.core.currency.ExpenseLineItemDraft
import com.autosplit.app.core.currency.PaiseMath
import com.autosplit.app.domain.model.AutomationRuleRecord
import com.autosplit.app.domain.model.CaptureSourceType
import com.autosplit.app.domain.model.ExpenseLineItemRecord
import com.autosplit.app.domain.model.ExpenseRecord
import com.autosplit.app.domain.model.ExpenseSplitDetails
import com.autosplit.app.domain.model.ImportedDraftRecord
import com.autosplit.app.domain.model.TransactionDirection
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

data class ParsedCaptureDraft(
    val sourceType: CaptureSourceType,
    val sourceApp: String?,
    val merchant: String?,
    val description: String,
    val amountPaise: Long?,
    val direction: TransactionDirection,
    val transactionDateIso: String?,
    val externalReference: String?,
    val notes: String?,
    val isLikelyRepayment: Boolean,
    val lineItems: List<ExpenseLineItemRecord> = emptyList(),
    val taxPaise: Long = 0L,
    val deliveryPaise: Long = 0L,
    val tipPaise: Long = 0L,
    val discountPaise: Long = 0L,
    val printedTotalPaise: Long? = null,
    val reconciliationDiffPaise: Long = 0L,
    val uncertainFields: Set<String> = emptySet()
)

data class StatementRowDraft(
    val id: String = UUID.randomUUID().toString(),
    val dateIso: String,
    val narration: String,
    val merchant: String?,
    val amountPaise: Long,
    val direction: TransactionDirection,
    val reference: String?,
    val categoryGuess: String,
    val selected: Boolean = direction == TransactionDirection.DEBIT || direction == TransactionDirection.TRANSFER
)

data class DuplicateCandidate(
    val expense: ExpenseRecord,
    val reason: String,
    val score: Int
)

object SmartCaptureParsers {

    private val rupeeRegex = Regex("""(?:₹|Rs\.?|INR)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""", RegexOption.IGNORE_CASE)
    private val plainDecimalRegex = Regex("""\b([1-9][0-9,]*(?:\.[0-9]{1,2})?)\b""")
    private val utrRegex = Regex("""(?:UTR|UPI\s*Ref(?:\s*No)?|Ref(?:\s*No)?|Txn\s*ID|Transaction\s*ID)[:\s#-]*([A-Za-z0-9]{8,24})""", RegexOption.IGNORE_CASE)
    private val twelveDigitUtrRegex = Regex("""\b(\d{12})\b""")

    private val isoDateRegex = Regex("""\b(20\d{2})[-/](\d{1,2})[-/](\d{1,2})\b""")
    private val dmyNumericRegex = Regex("""\b(\d{1,2})[-/](\d{1,2})[-/](20\d{2}|\d{2})\b""")
    private val dmyTextMonthRegex = Regex(
        """\b(\d{1,2})\s+(Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Sept|Oct|Nov|Dec)[a-z]*[\s,]+(20\d{2})\b""",
        RegexOption.IGNORE_CASE
    )

    private val vendorKeywords = listOf("swiggy", "zomato", "blinkit", "zepto", "instamart")

    fun parseUpiOrSmsText(
        rawText: String,
        sourceAppHint: String? = null,
        fallbackDateIso: String = LocalDate.now().toString()
    ): ParsedCaptureDraft {
        val clean = rawText.trim()
        val amountPaise = extractPrimaryAmountPaise(clean)
        val dateIso = extractDateIso(clean)
        val utr = extractReference(clean)
        val direction = detectDirection(clean)
        val detectedApp = sourceAppHint ?: detectUpiOrOrderApp(clean)

        val merchant = extractMerchantOrPayee(clean)
        val uncertain = buildSet {
            if (amountPaise == null) add("amount")
            if (dateIso == null) add("date")
            if (merchant.isNullOrBlank()) add("merchant")
        }

        val hasSentToTarget = Regex("""\b(?:sent|transferred)\b.{0,24}\bto\b""", RegexOption.IGNORE_CASE)
            .containsMatchIn(clean) && !vendorKeywords.any { clean.contains(it, ignoreCase = true) }
        val isLikelyRepayment = hasSentToTarget ||
            clean.contains("repayment", ignoreCase = true) ||
            clean.contains("settled with", ignoreCase = true) ||
            (clean.contains("@", ignoreCase = false) && !vendorKeywords.any { clean.contains(it, ignoreCase = true) })

        val desc = when {
            !merchant.isNullOrBlank() -> merchant
            !detectedApp.isNullOrBlank() -> "$detectedApp payment"
            else -> clean.lineSequence().firstOrNull { it.isNotBlank() }?.take(48) ?: "UPI payment"
        }

        return ParsedCaptureDraft(
            sourceType = if (sourceAppHint == "SMS") CaptureSourceType.SMS_PASTE else CaptureSourceType.UPI_SHARE,
            sourceApp = detectedApp,
            merchant = merchant,
            description = desc,
            amountPaise = amountPaise,
            direction = direction,
            transactionDateIso = dateIso ?: fallbackDateIso,
            externalReference = utr,
            notes = clean.take(280),
            isLikelyRepayment = isLikelyRepayment,
            uncertainFields = uncertain
        )
    }

    fun parseReceiptOrInvoiceText(
        rawText: String,
        sourceAppHint: String? = null,
        defaultMemberIds: List<String> = emptyList(),
        fallbackDateIso: String = LocalDate.now().toString()
    ): ParsedCaptureDraft {
        val text = if (rawText.contains("<html", ignoreCase = true) || rawText.contains("<tr", ignoreCase = true)) {
            stripHtml(rawText)
        } else {
            rawText
        }
        val lines = text.lines().map { it.trim() }.filter { it.isNotBlank() }
        val detectedApp = sourceAppHint ?: detectUpiOrOrderApp(text)
        val sourceType = if (detectedApp != null && vendorKeywords.any { detectedApp.contains(it, ignoreCase = true) }) {
            CaptureSourceType.ORDER_INVOICE
        } else {
            CaptureSourceType.RECEIPT_OCR
        }

        val merchant = extractInvoiceMerchant(lines, detectedApp)
        val dateIso = extractDateIso(text)
        val utr = extractReference(text)

        var taxPaise = 0L
        var deliveryPaise = 0L
        var tipPaise = 0L
        var discountPaise = 0L
        var printedTotalPaise: Long? = null
        val items = mutableListOf<ExpenseLineItemRecord>()

        val priceAtEndRegex = Regex("""^(.*?)\s+(?:₹|Rs\.?|INR)?\s*(-?[0-9][0-9,]*(?:\.[0-9]{1,2})?)\s*$""", RegexOption.IGNORE_CASE)
        val qtyPrefixRegex = Regex("""^(\d+)\s*[xX×]\s*(.+)$""")
        val qtySuffixRegex = Regex("""^(.+?)\s*[xX×]\s*(\d+)$""")

        for (line in lines) {
            val lower = line.lowercase(Locale.ROOT)
            val m = priceAtEndRegex.matchEntire(line) ?: continue
            val labelRaw = m.groupValues[1].trim()
            val priceRaw = m.groupValues[2].replace("-", "")
            val linePaise = PaiseMath.parseRupeesToPaise(priceRaw) ?: continue

            when {
                lower.contains("grand total") ||
                    lower.contains("total payable") ||
                    lower.contains("amount payable") ||
                    lower.contains("bill total") ||
                    lower.contains("net amount") ||
                    lower == "total" ||
                    lower.startsWith("total ") -> {
                    printedTotalPaise = linePaise
                }
                lower.contains("subtotal") || lower.contains("item total") || lower.contains("sub total") -> {
                    // Ignore subtotal lines when collecting items
                }
                lower.contains("gst") || lower.contains("cgst") || lower.contains("sgst") || lower.contains("tax") -> {
                    taxPaise += linePaise
                }
                lower.contains("delivery") || lower.contains("packing") || lower.contains("packaging") ||
                    lower.contains("handling") || lower.contains("platform fee") || lower.contains("convenience") -> {
                    deliveryPaise += linePaise
                }
                lower.contains("tip") -> {
                    tipPaise += linePaise
                }
                lower.contains("discount") || lower.contains("coupon") || lower.contains("promo") || lower.contains("savings") -> {
                    discountPaise += linePaise
                }
                else -> {
                    // Treat as line item if label contains letters and isn't a phone/order ID
                    if (labelRaw.any { it.isLetter() } &&
                        !lower.contains("order id") &&
                        !lower.contains("invoice") &&
                        !lower.contains("gstin") &&
                        !lower.contains("phone") &&
                        !lower.contains("fssai")
                    ) {
                        var itemName = labelRaw
                        var qty = 1
                        qtyPrefixRegex.matchEntire(labelRaw)?.let { qm ->
                            qty = qm.groupValues[1].toIntOrNull()?.coerceAtLeast(1) ?: 1
                            itemName = qm.groupValues[2].trim()
                        } ?: qtySuffixRegex.matchEntire(labelRaw)?.let { qm ->
                            itemName = qm.groupValues[1].trim()
                            qty = qm.groupValues[2].toIntOrNull()?.coerceAtLeast(1) ?: 1
                        }
                        val weights = if (defaultMemberIds.isNotEmpty()) {
                            defaultMemberIds.associateWith { 1L }
                        } else emptyMap()
                        items += ExpenseLineItemRecord(
                            id = UUID.randomUUID().toString(),
                            name = itemName.take(80),
                            quantity = qty,
                            lineTotalPaise = linePaise,
                            memberWeights = weights
                        )
                    }
                }
            }
        }

        val computedTotal = if (items.isNotEmpty()) {
            (items.sumOf { it.lineTotalPaise } + taxPaise + deliveryPaise + tipPaise - discountPaise).coerceAtLeast(0L)
        } else {
            printedTotalPaise ?: extractPrimaryAmountPaise(text) ?: 0L
        }

        val effectivePrintedTotal = printedTotalPaise ?: extractPrimaryAmountPaise(text)
        val diffPaise = if (items.isNotEmpty() && effectivePrintedTotal != null) {
            effectivePrintedTotal - computedTotal
        } else {
            0L
        }

        val uncertain = buildSet {
            if (merchant.isNullOrBlank()) add("merchant")
            if (dateIso == null) add("date")
            if ((effectivePrintedTotal ?: computedTotal) <= 0L) add("amount")
            if (items.isEmpty()) add("items")
            if (diffPaise != 0L) add("reconciliation")
        }

        val desc = buildString {
            if (!detectedApp.isNullOrBlank() && merchant != null && !merchant.contains(detectedApp, ignoreCase = true)) {
                append("$detectedApp · $merchant")
            } else {
                append(merchant ?: detectedApp ?: "Scanned receipt")
            }
        }

        return ParsedCaptureDraft(
            sourceType = sourceType,
            sourceApp = detectedApp,
            merchant = merchant,
            description = desc,
            amountPaise = (effectivePrintedTotal ?: computedTotal).takeIf { it > 0L },
            direction = TransactionDirection.DEBIT,
            transactionDateIso = dateIso ?: fallbackDateIso,
            externalReference = utr,
            notes = null,
            isLikelyRepayment = false,
            lineItems = items,
            taxPaise = taxPaise,
            deliveryPaise = deliveryPaise,
            tipPaise = tipPaise,
            discountPaise = discountPaise,
            printedTotalPaise = effectivePrintedTotal,
            reconciliationDiffPaise = diffPaise,
            uncertainFields = uncertain
        )
    }

    fun parseStatementText(
        rawText: String,
        fallbackYear: Int = LocalDate.now().year
    ): List<StatementRowDraft> {
        val lines = rawText.lines().map { it.trim() }.filter { it.isNotBlank() }
        if (lines.isEmpty()) return emptyList()

        // Try CSV / TSV header parsing first
        val csvRows = parseCsvStatement(lines)
        if (csvRows.isNotEmpty()) return csvRows

        // Fallback: line-by-line bank/UPI PDF statement row extraction
        val results = mutableListOf<StatementRowDraft>()
        for (line in lines) {
            val dateIso = extractDateIso(line, fallbackYear) ?: continue
            val amounts = rupeeRegex.findAll(line).mapNotNull { PaiseMath.parseRupeesToPaise(it.groupValues[1]) }.toList()
                .ifEmpty {
                    // Match trailing decimal amounts like 1,240.00
                    Regex("""\b([0-9][0-9,]*\.[0-9]{2})\b""").findAll(line)
                        .mapNotNull { PaiseMath.parseRupeesToPaise(it.groupValues[1]) }
                        .toList()
                }
            val amountPaise = amounts.firstOrNull() ?: continue
            val direction = detectDirection(line)
            val narration = line
                .replace(Regex("""^(20\d{2}[-/]\d{1,2}[-/]\d{1,2}|\d{1,2}[-/]\d{1,2}[-/](?:20)?\d{2})"""), "")
                .trim()
                .take(120)
                .ifBlank { "Bank transaction" }
            val merchant = extractMerchantOrPayee(narration) ?: narration.split(" ", "/", "-").firstOrNull { it.length > 2 }
            results += StatementRowDraft(
                dateIso = dateIso,
                narration = narration,
                merchant = merchant,
                amountPaise = amountPaise,
                direction = direction,
                reference = extractReference(line),
                categoryGuess = guessCategory("$narration ${merchant.orEmpty()}")
            )
        }
        return results
    }

    private fun parseCsvStatement(lines: List<String>): List<StatementRowDraft> {
        if (lines.size < 2) return emptyList()
        val sep = if (lines.first().count { it == '\t' } > lines.first().count { it == ',' }) '\t' else ','
        val header = splitCsvLine(lines.first(), sep).map { it.lowercase(Locale.ROOT).trim() }
        val dateIdx = header.indexOfFirst { it.contains("date") }
        val descIdx = header.indexOfFirst {
            it.contains("narration") || it.contains("description") || it.contains("particular") ||
                it.contains("remark") || it.contains("merchant") || it.contains("details")
        }
        if (dateIdx == -1 || descIdx == -1) return emptyList()

        val debitIdx = header.indexOfFirst { it.contains("debit") || it.contains("withdrawal") || it == "dr" }
        val creditIdx = header.indexOfFirst { it.contains("credit") || it.contains("deposit") || it == "cr" }
        val amtIdx = header.indexOfFirst { it == "amount" || it.contains("amount") }
        val typeIdx = header.indexOfFirst { it == "type" || it.contains("dr/cr") }
        val refIdx = header.indexOfFirst { it.contains("ref") || it.contains("utr") || it.contains("chq") }

        return lines.drop(1).mapNotNull { row ->
            val cols = splitCsvLine(row, sep)
            if (cols.size <= maxOf(dateIdx, descIdx)) return@mapNotNull null
            val dateIso = extractDateIso(cols[dateIdx]) ?: return@mapNotNull null
            val narration = cols[descIdx].trim().ifBlank { return@mapNotNull null }

            var direction = detectDirection(narration)
            var amountPaise: Long? = null

            val debitAmt = debitIdx.takeIf { it in cols.indices }?.let { PaiseMath.parseRupeesToPaise(cols[it]) }
            val creditAmt = creditIdx.takeIf { it in cols.indices }?.let { PaiseMath.parseRupeesToPaise(cols[it]) }

            if (debitAmt != null) {
                amountPaise = debitAmt
                if (direction == TransactionDirection.CREDIT) direction = TransactionDirection.DEBIT
            } else if (creditAmt != null) {
                amountPaise = creditAmt
                direction = TransactionDirection.CREDIT
            } else if (amtIdx in cols.indices) {
                val rawAmt = cols[amtIdx].trim()
                val isNeg = rawAmt.startsWith("-")
                amountPaise = PaiseMath.parseRupeesToPaise(rawAmt.removePrefix("-").removePrefix("+"))
                val typeStr = typeIdx.takeIf { it in cols.indices }?.let { cols[it].lowercase(Locale.ROOT) }.orEmpty()
                direction = when {
                    typeStr.contains("cr") || typeStr.contains("credit") || (!isNeg && rawAmt.startsWith("+")) -> TransactionDirection.CREDIT
                    typeStr.contains("transfer") -> TransactionDirection.TRANSFER
                    isNeg || typeStr.contains("dr") || typeStr.contains("debit") -> TransactionDirection.DEBIT
                    else -> detectDirection(narration)
                }
            }

            val resolvedAmt = amountPaise ?: return@mapNotNull null
            val ref = refIdx.takeIf { it in cols.indices }?.let { cols[it].trim().takeIf(String::isNotBlank) }
                ?: extractReference(narration)
            val merchant = extractMerchantOrPayee(narration)
            StatementRowDraft(
                dateIso = dateIso,
                narration = narration,
                merchant = merchant,
                amountPaise = resolvedAmt,
                direction = direction,
                reference = ref,
                categoryGuess = guessCategory(narration)
            )
        }
    }

    fun splitCsvLine(line: String, separator: Char = ','): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        cur.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                c == separator && !inQuotes -> {
                    out += cur.toString().trim()
                    cur.clear()
                }
                else -> cur.append(c)
            }
            i++
        }
        out += cur.toString().trim()
        return out
    }

    fun findLikelyDuplicates(
        amountPaise: Long,
        dateIso: String,
        merchantOrDesc: String,
        externalReference: String?,
        existingExpenses: List<ExpenseRecord>
    ): List<DuplicateCandidate> {
        if (amountPaise <= 0L) return emptyList()
        val targetDate = runCatching { LocalDate.parse(dateIso) }.getOrNull()
        val needleTokens = tokenize(merchantOrDesc)

        return existingExpenses.mapNotNull { exp ->
            if (exp.amountPaise != amountPaise) return@mapNotNull null
            val expDate = runCatching { LocalDate.parse(exp.purchaseDateIso) }.getOrNull()
            val dayDiff = if (targetDate != null && expDate != null) {
                abs(ChronoUnit.DAYS.between(targetDate, expDate))
            } else {
                99L
            }
            if (dayDiff > 2L) return@mapNotNull null

            val expTokens = tokenize("${exp.description} ${exp.merchant.orEmpty()}")
            val overlap = needleTokens.intersect(expTokens).size
            val refMatch = !externalReference.isNullOrBlank() &&
                (exp.notes?.contains(externalReference, ignoreCase = true) == true)

            val score = (if (dayDiff == 0L) 50 else 30) + overlap * 20 + (if (refMatch) 40 else 0)
            val reason = buildString {
                append("Same amount (${PaiseMath.formatPaiseToRupees(amountPaise)})")
                if (dayDiff == 0L) append(" on same date") else append(" within $dayDiff day(s)")
                if (refMatch) append(" · matching reference")
            }
            DuplicateCandidate(expense = exp, reason = reason, score = score)
        }.sortedByDescending { it.score }
    }

    fun matchAutomationRule(
        merchantOrDesc: String,
        sourceApp: String?,
        amountPaise: Long,
        rules: List<AutomationRuleRecord>
    ): AutomationRuleRecord? {
        return rules.firstOrNull { rule ->
            if (!rule.enabled) return@firstOrNull false
            val merchantOk = rule.merchantContains.isBlank() ||
                merchantOrDesc.contains(rule.merchantContains, ignoreCase = true)
            val sourceOk = rule.sourceContains.isNullOrBlank() ||
                (sourceApp?.contains(rule.sourceContains, ignoreCase = true) == true)
            val minOk = rule.minAmountPaise == null || amountPaise >= rule.minAmountPaise
            val maxOk = rule.maxAmountPaise == null || amountPaise <= rule.maxAmountPaise
            merchantOk && sourceOk && minOk && maxOk
        }
    }

    fun applyAutomationRulesPreview(
        drafts: List<ImportedDraftRecord>,
        rule: AutomationRuleRecord
    ): List<ImportedDraftRecord> {
        return drafts.filter { d ->
            val amt = d.amountPaise ?: 0L
            matchAutomationRule("${d.merchant.orEmpty()} ${d.description}", d.sourceApp, amt, listOf(rule)) != null
        }
    }

    fun guessCategory(text: String): String {
        val lower = text.lowercase(Locale.ROOT)
        return when {
            lower.contains("blinkit") || lower.contains("zepto") || lower.contains("instamart") ||
                lower.contains("bigbasket") || lower.contains("milk") || lower.contains("grocer") ||
                lower.contains("dmart") -> "Groceries"
            lower.contains("swiggy") || lower.contains("zomato") || lower.contains("restaurant") ||
                lower.contains("biryani") || lower.contains("cafe") || lower.contains("coffee") ||
                lower.contains("dinner") || lower.contains("lunch") -> "Food"
            lower.contains("bescom") || lower.contains("bbmp") || lower.contains("electricity") ||
                lower.contains("water") || lower.contains("wifi") || lower.contains("airtel") ||
                lower.contains("jio") || lower.contains("gas") -> "Utilities"
            lower.contains("uber") || lower.contains("ola") || lower.contains("rapido") ||
                lower.contains("indigo") || lower.contains("irctc") || lower.contains("metro") ||
                lower.contains("petrol") || lower.contains("fuel") -> "Travel"
            lower.contains("amazon") || lower.contains("flipkart") || lower.contains("myntra") -> "Shopping"
            else -> "General"
        }
    }

    private fun extractPrimaryAmountPaise(text: String): Long? {
        val explicit = rupeeRegex.findAll(text)
            .mapNotNull { PaiseMath.parseRupeesToPaise(it.groupValues[1]) }
            .toList()
        if (explicit.isNotEmpty()) return explicit.maxOrNull()

        return plainDecimalRegex.findAll(text)
            .mapNotNull { PaiseMath.parseRupeesToPaise(it.groupValues[1]) }
            .firstOrNull { it in 100L..100_000_000L }
    }

    private fun extractDateIso(text: String, fallbackYear: Int = LocalDate.now().year): String? {
        isoDateRegex.find(text)?.let { m ->
            val y = m.groupValues[1].toInt()
            val mo = m.groupValues[2].toInt()
            val d = m.groupValues[3].toInt()
            runCatching { return LocalDate.of(y, mo, d).toString() }
        }
        dmyNumericRegex.find(text)?.let { m ->
            val d = m.groupValues[1].toInt()
            val mo = m.groupValues[2].toInt()
            val yRaw = m.groupValues[3].toInt()
            val y = if (yRaw < 100) 2000 + yRaw else yRaw
            runCatching { return LocalDate.of(y, mo, d).toString() }
        }
        dmyTextMonthRegex.find(text)?.let { m ->
            val d = m.groupValues[1].padStart(2, '0')
            val mon = m.groupValues[2].take(3).lowercase(Locale.ROOT)
                .replaceFirstChar { it.uppercase(Locale.ROOT) }
            val y = m.groupValues[3]
            val parsed = runCatching {
                LocalDate.parse("$d $mon $y", DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH))
            }.getOrNull()
            if (parsed != null) return parsed.toString()
        }
        // Handle short "dd MMM" without year
        Regex("""\b(\d{1,2})\s+(Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)\b""", RegexOption.IGNORE_CASE)
            .find(text)?.let { m ->
                val d = m.groupValues[1].padStart(2, '0')
                val mon = m.groupValues[2].lowercase(Locale.ROOT).replaceFirstChar { it.uppercase(Locale.ROOT) }
                runCatching {
                    return LocalDate.parse("$d $mon $fallbackYear", DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH)).toString()
                }
            }
        return null
    }

    private fun extractReference(text: String): String? {
        utrRegex.find(text)?.let { return it.groupValues[1] }
        twelveDigitUtrRegex.find(text)?.let { return it.groupValues[1] }
        return null
    }

    private fun detectDirection(text: String): TransactionDirection {
        val lower = text.lowercase(Locale.ROOT)
        return when {
            lower.contains("credited") || lower.contains("received from") ||
                lower.contains("refund") || lower.contains("salary") || lower.contains("deposit") ->
                TransactionDirection.CREDIT
            lower.contains("self transfer") || lower.contains("transferred to") ||
                lower.contains("cc payment") || lower.contains("sent to") ->
                TransactionDirection.TRANSFER
            else -> TransactionDirection.DEBIT
        }
    }

    private fun detectUpiOrOrderApp(text: String): String? {
        val lower = text.lowercase(Locale.ROOT)
        return when {
            lower.contains("instamart") -> "Instamart"
            lower.contains("swiggy") -> "Swiggy"
            lower.contains("zomato") -> "Zomato"
            lower.contains("blinkit") -> "Blinkit"
            lower.contains("zepto") -> "Zepto"
            lower.contains("phonepe") -> "PhonePe"
            lower.contains("google pay") || lower.contains("gpay") -> "Google Pay"
            lower.contains("paytm") -> "Paytm"
            lower.contains("bhim") -> "BHIM"
            else -> null
        }
    }

    private fun extractMerchantOrPayee(text: String): String? {
        val patterns = listOf(
            Regex("""(?:paid to|sent to|to|at|merchant[:\s]+)\s*([A-Za-z0-9 &.'_-]{2,36})""", RegexOption.IGNORE_CASE),
            Regex("""UPI[-/](?:CR|DR)?[-/]?[0-9]+[-/]([A-Za-z0-9 &.'_-]{2,32})""", RegexOption.IGNORE_CASE)
        )
        for (p in patterns) {
            val m = p.find(text) ?: continue
            val candidate = m.groupValues[1].trim()
                .substringBefore("\n")
                .substringBefore(" via ")
                .substringBefore(" on ")
                .trim()
            if (candidate.isNotBlank() && candidate.any { it.isLetter() }) return candidate
        }
        return detectUpiOrOrderApp(text)
    }

    private fun extractInvoiceMerchant(lines: List<String>, detectedApp: String?): String? {
        for (line in lines.take(6)) {
            val lower = line.lowercase(Locale.ROOT)
            if (lower.contains("tax invoice") || lower.contains("receipt") || lower.contains("order summary")) continue
            if (line.length in 3..48 && line.any { it.isLetter() }) {
                return line
            }
        }
        return detectedApp
    }

    private fun stripHtml(html: String): String {
        return html
            .replace(Regex("<script[^>]*>.*?</script>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)), " ")
            .replace(Regex("<style[^>]*>.*?</style>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)), " ")
            .replace(Regex("</(tr|p|div|li|h[1-6]|br)>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("<[^>]+>"), " ")
            .replace("&amp;", "&")
            .replace("&#8377;", "₹")
            .replace("&nbsp;", " ")
    }

    private fun tokenize(text: String): Set<String> {
        return text.lowercase(Locale.ROOT)
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 3 }
            .toSet()
    }
}
