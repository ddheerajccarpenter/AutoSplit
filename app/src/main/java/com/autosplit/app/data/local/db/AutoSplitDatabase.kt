package com.autosplit.app.data.local.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        HouseholdEntity::class,
        MemberEntity::class,
        ExpenseEntity::class,
        ExpenseShareEntity::class,
        ExpenseEditHistoryEntity::class,
        RepaymentEntity::class,
        MonthlyRentStatusEntity::class,
        QueuedOperationEntity::class,
        SyncCursorEntity::class,
        SplitRuleEntity::class,
        ImportedDraftEntity::class,
        AutomationRuleEntity::class,
        GroupEntity::class,
        GroupMessageEntity::class,
        RecurringBillEntity::class,
        BillOccurrenceEntity::class,
        MealPollEntity::class,
        TripPoolTxnEntity::class,
        PersonalTxnEntity::class,
        BudgetEntity::class,
        CustomCategoryEntity::class
    ],
    version = 7,
    exportSchema = true
)
abstract class AutoSplitDatabase : RoomDatabase() {
    abstract fun autoSplitDao(): AutoSplitDao

    companion object {
        /**
         * Preserves cached household data, sessions, and offline records when upgrading from v1.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `households_v2` (
                        `cacheKey` TEXT NOT NULL,
                        `ownerUserId` TEXT NOT NULL,
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `currency` TEXT NOT NULL,
                        `timezone` TEXT NOT NULL,
                        `memberCapacity` INTEGER NOT NULL,
                        `monthlyRentPerPersonPaise` INTEGER NOT NULL,
                        `monthlyRentTotalPaise` INTEGER NOT NULL,
                        PRIMARY KEY(`cacheKey`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_households_v2_ownerUserId` ON `households_v2` (`ownerUserId`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_households_v2_ownerUserId_id` ON `households_v2` (`ownerUserId`, `id`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `members_v2` (
                        `cacheKey` TEXT NOT NULL,
                        `ownerUserId` TEXT NOT NULL,
                        `id` TEXT NOT NULL,
                        `householdId` TEXT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `contact` TEXT NOT NULL,
                        `sortOrder` INTEGER NOT NULL,
                        `isSignedInUser` INTEGER NOT NULL,
                        `upiId` TEXT,
                        `qrStoragePath` TEXT,
                        PRIMARY KEY(`cacheKey`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_members_v2_ownerUserId` ON `members_v2` (`ownerUserId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_members_v2_householdId` ON `members_v2` (`householdId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `expenses_v2` (
                        `cacheKey` TEXT NOT NULL,
                        `ownerUserId` TEXT NOT NULL,
                        `id` TEXT NOT NULL,
                        `clientOperationId` TEXT NOT NULL,
                        `householdId` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `amountPaise` INTEGER NOT NULL,
                        `payerId` TEXT NOT NULL,
                        `recordedById` TEXT NOT NULL,
                        `purchaseDateIso` TEXT NOT NULL,
                        `version` INTEGER NOT NULL,
                        `createdAtMillis` INTEGER NOT NULL,
                        `syncStatus` TEXT NOT NULL,
                        `syncError` TEXT,
                        `conflictJson` TEXT,
                        PRIMARY KEY(`cacheKey`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_expenses_v2_ownerUserId` ON `expenses_v2` (`ownerUserId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_expenses_v2_householdId` ON `expenses_v2` (`householdId`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_expenses_v2_ownerUserId_clientOperationId` ON `expenses_v2` (`ownerUserId`, `clientOperationId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `expense_shares_v2` (
                        `expenseCacheKey` TEXT NOT NULL,
                        `memberId` TEXT NOT NULL,
                        `sharePaise` INTEGER NOT NULL,
                        PRIMARY KEY(`expenseCacheKey`, `memberId`),
                        FOREIGN KEY(`expenseCacheKey`) REFERENCES `expenses_v2`(`cacheKey`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_expense_shares_v2_expenseCacheKey` ON `expense_shares_v2` (`expenseCacheKey`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_expense_shares_v2_memberId` ON `expense_shares_v2` (`memberId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `expense_edit_history_v2` (
                        `id` TEXT NOT NULL,
                        `expenseCacheKey` TEXT NOT NULL,
                        `ownerUserId` TEXT NOT NULL,
                        `editedByUserId` TEXT NOT NULL,
                        `previousVersion` INTEGER NOT NULL,
                        `previousDescription` TEXT NOT NULL,
                        `previousAmountPaise` INTEGER NOT NULL,
                        `previousPayerId` TEXT NOT NULL,
                        `previousPurchaseDateIso` TEXT NOT NULL,
                        `previousSharesJson` TEXT NOT NULL,
                        `editedAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`expenseCacheKey`) REFERENCES `expenses_v2`(`cacheKey`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_expense_edit_history_v2_expenseCacheKey` ON `expense_edit_history_v2` (`expenseCacheKey`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `repayments_v2` (
                        `cacheKey` TEXT NOT NULL,
                        `ownerUserId` TEXT NOT NULL,
                        `id` TEXT NOT NULL,
                        `clientOperationId` TEXT NOT NULL,
                        `householdId` TEXT NOT NULL,
                        `fromMemberId` TEXT NOT NULL,
                        `toMemberId` TEXT NOT NULL,
                        `amountPaise` INTEGER NOT NULL,
                        `createdAtMillis` INTEGER NOT NULL,
                        `paymentProvider` TEXT NOT NULL,
                        `externalReference` TEXT,
                        `confirmationStatus` TEXT NOT NULL,
                        `confirmedAtMillis` INTEGER,
                        `confirmedByUserId` TEXT,
                        `syncStatus` TEXT NOT NULL,
                        `syncError` TEXT,
                        PRIMARY KEY(`cacheKey`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_repayments_v2_ownerUserId` ON `repayments_v2` (`ownerUserId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_repayments_v2_householdId` ON `repayments_v2` (`householdId`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_repayments_v2_ownerUserId_clientOperationId` ON `repayments_v2` (`ownerUserId`, `clientOperationId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `monthly_rent_status_v2` (
                        `cacheKey` TEXT NOT NULL,
                        `ownerUserId` TEXT NOT NULL,
                        `householdId` TEXT NOT NULL,
                        `memberId` TEXT NOT NULL,
                        `yearMonth` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `amountPaise` INTEGER NOT NULL,
                        `paidAtMillis` INTEGER,
                        `popupDismissed` INTEGER NOT NULL,
                        `syncStatus` TEXT NOT NULL,
                        PRIMARY KEY(`cacheKey`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_monthly_rent_status_v2_ownerUserId` ON `monthly_rent_status_v2` (`ownerUserId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_monthly_rent_status_v2_householdId` ON `monthly_rent_status_v2` (`householdId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `queued_operations_v2` (
                        `operationId` TEXT NOT NULL,
                        `originatingUserId` TEXT NOT NULL,
                        `householdId` TEXT NOT NULL,
                        `operationType` TEXT NOT NULL,
                        `targetRecordId` TEXT NOT NULL,
                        `payloadJson` TEXT NOT NULL,
                        `createdAtMillis` INTEGER NOT NULL,
                        `lastError` TEXT,
                        PRIMARY KEY(`operationId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_queued_operations_v2_originatingUserId` ON `queued_operations_v2` (`originatingUserId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_queued_operations_v2_createdAtMillis` ON `queued_operations_v2` (`createdAtMillis`)")
            }
        }

        /**
         * Preserves Phase 2 expenses, shares, repayments, rent states, and queued offline operations
         * while adding monotonic expense sync cursors and blocked-operation tracking.
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `expenses_v2` ADD COLUMN `syncSeq` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `queued_operations_v2` ADD COLUMN `isBlocked` INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `sync_cursors_v3` (
                        `cacheKey` TEXT NOT NULL,
                        `ownerUserId` TEXT NOT NULL,
                        `householdId` TEXT NOT NULL,
                        `lastExpenseSeq` INTEGER NOT NULL,
                        PRIMARY KEY(`cacheKey`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_sync_cursors_v3_ownerUserId` ON `sync_cursors_v3` (`ownerUserId`)")
            }
        }

        /**
         * Preserves existing local expenses, shares, edit histories, repayments, rent states,
         * cursors, and queued operations while adding local soft-delete tombstone tracking.
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `expenses_v2` ADD COLUMN `isDeleted` INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * Preserves v4 expenses, shares, edit histories, repayments, rent states, cursors, and queued
         * operations while adding multi-payer, split mode, itemised split details, category/notes,
         * and reusable room-based split rule presets.
         */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `expenses_v2` ADD COLUMN `splitMode` TEXT NOT NULL DEFAULT 'EQUAL'")
                db.execSQL("ALTER TABLE `expenses_v2` ADD COLUMN `payerContributionsJson` TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE `expenses_v2` ADD COLUMN `splitDetailsJson` TEXT")
                db.execSQL("ALTER TABLE `expenses_v2` ADD COLUMN `category` TEXT NOT NULL DEFAULT 'General'")
                db.execSQL("ALTER TABLE `expenses_v2` ADD COLUMN `merchant` TEXT")
                db.execSQL("ALTER TABLE `expenses_v2` ADD COLUMN `notes` TEXT")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `split_rules_v5` (
                        `cacheKey` TEXT NOT NULL,
                        `ownerUserId` TEXT NOT NULL,
                        `id` TEXT NOT NULL,
                        `householdId` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `splitMode` TEXT NOT NULL,
                        `configJson` TEXT NOT NULL,
                        `createdAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`cacheKey`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_split_rules_v5_ownerUserId` ON `split_rules_v5` (`ownerUserId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_split_rules_v5_householdId` ON `split_rules_v5` (`householdId`)")
            }
        }

        /**
         * Adds strictly private imported transaction inbox, cross-source evidence refs, and opt-in
         * automation rules while preserving all prior household data and offline writes.
         */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `expenses_v2` ADD COLUMN `evidenceRefsJson` TEXT NOT NULL DEFAULT '[]'")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `imported_drafts_v6` (
                        `cacheKey` TEXT NOT NULL,
                        `ownerUserId` TEXT NOT NULL,
                        `id` TEXT NOT NULL,
                        `sourceType` TEXT NOT NULL,
                        `sourceApp` TEXT,
                        `merchant` TEXT,
                        `description` TEXT NOT NULL,
                        `amountPaise` INTEGER,
                        `direction` TEXT NOT NULL,
                        `transactionDateIso` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `externalReference` TEXT,
                        `evidenceUri` TEXT,
                        `rawText` TEXT NOT NULL,
                        `splitDetailsJson` TEXT,
                        `uncertainFieldsCsv` TEXT NOT NULL,
                        `reconciliationDiffPaise` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `linkedExpenseId` TEXT,
                        `appliedRuleId` TEXT,
                        `previousCategoryBeforeRule` TEXT,
                        `createdAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`cacheKey`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_imported_drafts_v6_ownerUserId` ON `imported_drafts_v6` (`ownerUserId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_imported_drafts_v6_status` ON `imported_drafts_v6` (`status`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_imported_drafts_v6_createdAtMillis` ON `imported_drafts_v6` (`createdAtMillis`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `automation_rules_v6` (
                        `cacheKey` TEXT NOT NULL,
                        `ownerUserId` TEXT NOT NULL,
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `merchantContains` TEXT NOT NULL,
                        `sourceContains` TEXT,
                        `minAmountPaise` INTEGER,
                        `maxAmountPaise` INTEGER,
                        `targetCategory` TEXT NOT NULL,
                        `suggestHouseholdShare` INTEGER NOT NULL,
                        `enabled` INTEGER NOT NULL,
                        `createdAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`cacheKey`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_automation_rules_v6_ownerUserId` ON `automation_rules_v6` (`ownerUserId`)")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `expenses_v2` ADD COLUMN `groupId` TEXT")
                db.execSQL("ALTER TABLE `expenses_v2` ADD COLUMN `collectionName` TEXT")
                db.execSQL("ALTER TABLE `expenses_v2` ADD COLUMN `currencyCode` TEXT NOT NULL DEFAULT 'INR'")
                db.execSQL("ALTER TABLE `expenses_v2` ADD COLUMN `originalAmountMinor` INTEGER")
                db.execSQL("ALTER TABLE `expenses_v2` ADD COLUMN `fxRateMicros` INTEGER")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `groups_v7` (
                        `cacheKey` TEXT NOT NULL,
                        `ownerUserId` TEXT NOT NULL,
                        `id` TEXT NOT NULL,
                        `householdId` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `type` TEXT NOT NULL,
                        `inviteCode` TEXT,
                        `createdByUserId` TEXT NOT NULL,
                        `memberIdsCsv` TEXT NOT NULL,
                        `memberRolesJson` TEXT NOT NULL,
                        `collectionsJson` TEXT NOT NULL,
                        `createdAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`cacheKey`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_groups_v7_ownerUserId` ON `groups_v7` (`ownerUserId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_groups_v7_householdId` ON `groups_v7` (`householdId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `group_messages_v7` (
                        `cacheKey` TEXT NOT NULL,
                        `ownerUserId` TEXT NOT NULL,
                        `id` TEXT NOT NULL,
                        `groupId` TEXT NOT NULL,
                        `senderUserId` TEXT NOT NULL,
                        `senderName` TEXT NOT NULL,
                        `body` TEXT NOT NULL,
                        `collectionTag` TEXT,
                        `createdAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`cacheKey`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_group_messages_v7_ownerUserId` ON `group_messages_v7` (`ownerUserId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_group_messages_v7_groupId` ON `group_messages_v7` (`groupId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_group_messages_v7_createdAtMillis` ON `group_messages_v7` (`createdAtMillis`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `recurring_bills_v7` (
                        `cacheKey` TEXT NOT NULL,
                        `ownerUserId` TEXT NOT NULL,
                        `id` TEXT NOT NULL,
                        `householdId` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `amountPaise` INTEGER NOT NULL,
                        `cadence` TEXT NOT NULL,
                        `customIntervalDays` INTEGER NOT NULL,
                        `nextDueDateIso` TEXT NOT NULL,
                        `actionMode` TEXT NOT NULL,
                        `paidByMemberId` TEXT NOT NULL,
                        `participantIdsCsv` TEXT NOT NULL,
                        `reminderDaysCsv` TEXT NOT NULL,
                        `remindersEnabled` INTEGER NOT NULL,
                        `createdAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`cacheKey`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_recurring_bills_v7_ownerUserId` ON `recurring_bills_v7` (`ownerUserId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_recurring_bills_v7_householdId` ON `recurring_bills_v7` (`householdId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `bill_occurrences_v7` (
                        `cacheKey` TEXT NOT NULL,
                        `ownerUserId` TEXT NOT NULL,
                        `id` TEXT NOT NULL,
                        `billId` TEXT NOT NULL,
                        `householdId` TEXT NOT NULL,
                        `occurrenceKey` TEXT NOT NULL,
                        `dueDateIso` TEXT NOT NULL,
                        `amountPaise` INTEGER NOT NULL,
                        `statusByMemberJson` TEXT NOT NULL,
                        `linkedExpenseId` TEXT,
                        `createdAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`cacheKey`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_bill_occurrences_v7_ownerUserId` ON `bill_occurrences_v7` (`ownerUserId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_bill_occurrences_v7_billId` ON `bill_occurrences_v7` (`billId`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_bill_occurrences_v7_ownerUserId_billId_occurrenceKey` ON `bill_occurrences_v7` (`ownerUserId`, `billId`, `occurrenceKey`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `meal_polls_v7` (
                        `cacheKey` TEXT NOT NULL,
                        `ownerUserId` TEXT NOT NULL,
                        `id` TEXT NOT NULL,
                        `householdId` TEXT NOT NULL,
                        `pollDateIso` TEXT NOT NULL,
                        `slot` TEXT NOT NULL,
                        `memberId` TEXT NOT NULL,
                        `attending` INTEGER NOT NULL,
                        `note` TEXT,
                        `updatedAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`cacheKey`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_meal_polls_v7_ownerUserId` ON `meal_polls_v7` (`ownerUserId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_meal_polls_v7_householdId` ON `meal_polls_v7` (`householdId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_meal_polls_v7_pollDateIso` ON `meal_polls_v7` (`pollDateIso`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `trip_pool_txns_v7` (
                        `cacheKey` TEXT NOT NULL,
                        `ownerUserId` TEXT NOT NULL,
                        `id` TEXT NOT NULL,
                        `groupId` TEXT NOT NULL,
                        `householdId` TEXT NOT NULL,
                        `type` TEXT NOT NULL,
                        `memberId` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `amountPaise` INTEGER NOT NULL,
                        `txnDateIso` TEXT NOT NULL,
                        `currencyCode` TEXT NOT NULL,
                        `originalAmountMinor` INTEGER,
                        `fxRateMicros` INTEGER,
                        `createdAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`cacheKey`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_trip_pool_txns_v7_ownerUserId` ON `trip_pool_txns_v7` (`ownerUserId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_trip_pool_txns_v7_groupId` ON `trip_pool_txns_v7` (`groupId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_trip_pool_txns_v7_householdId` ON `trip_pool_txns_v7` (`householdId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `personal_txns_v7` (
                        `cacheKey` TEXT NOT NULL,
                        `ownerUserId` TEXT NOT NULL,
                        `id` TEXT NOT NULL,
                        `accountName` TEXT NOT NULL,
                        `accountType` TEXT NOT NULL,
                        `direction` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `amountPaise` INTEGER NOT NULL,
                        `txnDateIso` TEXT NOT NULL,
                        `notes` TEXT,
                        `createdAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`cacheKey`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_personal_txns_v7_ownerUserId` ON `personal_txns_v7` (`ownerUserId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_personal_txns_v7_txnDateIso` ON `personal_txns_v7` (`txnDateIso`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `budgets_v7` (
                        `cacheKey` TEXT NOT NULL,
                        `ownerUserId` TEXT NOT NULL,
                        `id` TEXT NOT NULL,
                        `monthKey` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `limitPaise` INTEGER NOT NULL,
                        `createdAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`cacheKey`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_budgets_v7_ownerUserId` ON `budgets_v7` (`ownerUserId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_budgets_v7_monthKey` ON `budgets_v7` (`monthKey`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `custom_categories_v7` (
                        `cacheKey` TEXT NOT NULL,
                        `ownerUserId` TEXT NOT NULL,
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `colorHex` TEXT NOT NULL,
                        `createdAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`cacheKey`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_custom_categories_v7_ownerUserId` ON `custom_categories_v7` (`ownerUserId`)")
            }
        }
    }
}
