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
        SyncCursorEntity::class
    ],
    version = 4,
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
    }
}
