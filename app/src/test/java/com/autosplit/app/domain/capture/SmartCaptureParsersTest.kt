package com.autosplit.app.domain.capture

import com.autosplit.app.domain.model.AutomationRuleRecord
import com.autosplit.app.domain.model.CaptureSourceType
import com.autosplit.app.domain.model.ExpenseRecord
import com.autosplit.app.domain.model.ImportedDraftRecord
import com.autosplit.app.domain.model.SplitMode
import com.autosplit.app.domain.model.SyncStatus
import com.autosplit.app.domain.model.TransactionDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartCaptureParsersTest {

    @Test
    fun parseUpiOrSmsText_extractsAmountDateMerchantAndRepaymentIntent() {
        val text = "Sent ₹1,250.50 to Rahul via PhonePe on 04 Dec 2026 UPI Ref: 432198765432"
        val parsed = SmartCaptureParsers.parseUpiOrSmsText(text)
        assertEquals(125_050L, parsed.amountPaise)
        assertEquals("2026-12-04", parsed.transactionDateIso)
        assertEquals("PhonePe", parsed.sourceApp)
        assertEquals("432198765432", parsed.externalReference)
        assertTrue(parsed.isLikelyRepayment)
    }

    @Test
    fun parseReceiptOrInvoiceText_detectsReconciliationDiffAndVendorItems() {
        val invoice = """
            Swiggy Tax Invoice
            Date: 2026-12-04
            Masala Dosa x 1 ₹180.00
            Filter Coffee x 2 ₹120.00
            Delivery Fee ₹30.00
            Discount ₹20.00
            Grand Total ₹330.00
        """.trimIndent()

        // Computed = 180 + 120 + 30 - 20 = 310 -> Printed 330 -> diff = +2000 paise (₹20)
        val parsed = SmartCaptureParsers.parseReceiptOrInvoiceText(
            rawText = invoice,
            defaultMemberIds = listOf("u1", "u2")
        )
        assertEquals(CaptureSourceType.ORDER_INVOICE, parsed.sourceType)
        assertEquals("Swiggy", parsed.sourceApp)
        assertEquals("2026-12-04", parsed.transactionDateIso)
        assertEquals(2, parsed.lineItems.size)
        assertEquals(33_000L, parsed.printedTotalPaise)
        assertEquals(2_000L, parsed.reconciliationDiffPaise)
        assertTrue(parsed.uncertainFields.contains("reconciliation"))
    }

    @Test
    fun parseStatementText_distinguishesDebitsCreditsAndTransfers() {
        val csv = """
            Date,Narration,Debit,Credit,Ref
            01/12/2026,UPI/Blinkit Groceries,645.00,,UTR111222333
            02/12/2026,NEFT SALARY ACME,,55000.00,SAL998877
            03/12/2026,Sent to Priya UPI Self Transfer,500.00,,UTR444555666
        """.trimIndent()

        val rows = SmartCaptureParsers.parseStatementText(csv)
        assertEquals(3, rows.size)
        assertEquals(TransactionDirection.DEBIT, rows[0].direction)
        assertEquals(64_500L, rows[0].amountPaise)
        assertEquals("Groceries", rows[0].categoryGuess)

        assertEquals(TransactionDirection.CREDIT, rows[1].direction)
        assertEquals(5_500_000L, rows[1].amountPaise)
        assertFalse(rows[1].selected)

        assertEquals(TransactionDirection.TRANSFER, rows[2].direction)
        assertEquals(50_000L, rows[2].amountPaise)
    }

    @Test
    fun findLikelyDuplicates_matchesSameAmountWithinTwoDays() {
        val existing = ExpenseRecord(
            id = "e1",
            clientOperationId = "op1",
            householdId = "hh1",
            description = "Blinkit groceries",
            amountPaise = 64_500L,
            payerId = "u1",
            recordedById = "u1",
            purchaseDateIso = "2026-12-04",
            participantShares = mapOf("u1" to 21_500L, "u2" to 21_500L, "u3" to 21_500L),
            splitMode = SplitMode.EQUAL,
            merchant = "Blinkit",
            notes = "Ref UTR111222333",
            createdAtMillis = 1L,
            syncStatus = SyncStatus.SYNCED
        )

        val candidates = SmartCaptureParsers.findLikelyDuplicates(
            amountPaise = 64_500L,
            dateIso = "2026-12-04",
            merchantOrDesc = "Blinkit order",
            externalReference = "UTR111222333",
            existingExpenses = listOf(existing)
        )
        assertEquals(1, candidates.size)
        assertTrue(candidates.first().reason.contains("matching reference"))
    }

    @Test
    fun applyAutomationRulesPreview_filtersMatchingDraftsOnly() {
        val rule = AutomationRuleRecord(
            id = "r1",
            name = "Blinkit groceries",
            merchantContains = "Blinkit",
            targetCategory = "Groceries",
            enabled = true
        )
        val drafts = listOf(
            ImportedDraftRecord(
                id = "d1",
                sourceType = CaptureSourceType.STATEMENT_ROW,
                sourceApp = "HDFC",
                merchant = "Blinkit",
                description = "UPI Blinkit",
                amountPaise = 42_000L,
                direction = TransactionDirection.DEBIT,
                transactionDateIso = "2026-12-04"
            ),
            ImportedDraftRecord(
                id = "d2",
                sourceType = CaptureSourceType.STATEMENT_ROW,
                sourceApp = "HDFC",
                merchant = "BESCOM",
                description = "Electricity",
                amountPaise = 85_000L,
                direction = TransactionDirection.DEBIT,
                transactionDateIso = "2026-12-04"
            )
        )
        val affected = SmartCaptureParsers.applyAutomationRulesPreview(drafts, rule)
        assertEquals(1, affected.size)
        assertEquals("d1", affected.single().id)
    }
}
