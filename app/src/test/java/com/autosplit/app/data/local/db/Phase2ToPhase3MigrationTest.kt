package com.autosplit.app.data.local.db

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class Phase2ToPhase3MigrationTest {

    @Test
    fun upgradeFromPhase2Database_preservesUnsyncedExpensesAndQueue() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_v2_v3_test_${System.nanoTime()}.db"
        context.deleteDatabase(dbName)

        try {
            // Create a real v2 SQLite database with Phase 2 tables and an unsynced purchase
            val factory = FrameworkSQLiteOpenHelperFactory()
            val helper = factory.create(
                SupportSQLiteOpenHelper.Configuration.builder(context)
                    .name(dbName)
                    .callback(object : SupportSQLiteOpenHelper.Callback(2) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            // Use AutoSplitDatabase.MIGRATION_1_2 to materialize exact v2 schema
                            AutoSplitDatabase.MIGRATION_1_2.migrate(db)
                        }

                        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                    })
                    .build()
            )
            val rawDb = helper.writableDatabase
            rawDb.execSQL(
                """
                INSERT INTO households_v2 VALUES ('u1:hh1', 'u1', 'hh1', 'Flat 402', 'INR', 'Asia/Kolkata', 3, 550000, 1650000)
                """.trimIndent()
            )
            rawDb.execSQL(
                """
                INSERT INTO expenses_v2 VALUES (
                    'u1:exp-offline-1', 'u1', 'exp-offline-1', 'op-offline-1', 'hh1',
                    'Phase 2 Unsynced', 1500, 'u1', 'u1', '2026-12-03', 1, 1700000000000,
                    'WAITING_TO_SYNC', NULL, NULL
                )
                """.trimIndent()
            )
            rawDb.execSQL("INSERT INTO expense_shares_v2 VALUES ('u1:exp-offline-1', 'u1', 500)")
            rawDb.execSQL("INSERT INTO expense_shares_v2 VALUES ('u1:exp-offline-1', 'u2', 500)")
            rawDb.execSQL("INSERT INTO expense_shares_v2 VALUES ('u1:exp-offline-1', 'u3', 500)")
            rawDb.execSQL(
                """
                INSERT INTO queued_operations_v2 VALUES (
                    'op-offline-1', 'u1', 'hh1', 'CREATE_EXPENSE', 'exp-offline-1',
                    '{"expenseId":"exp-offline-1"}', 1700000000000, NULL
                )
                """.trimIndent()
            )
            rawDb.close()
            helper.close()

            // Reopen with Room v6 + MIGRATION_2_3..MIGRATION_5_6
            val roomDb = Room.databaseBuilder(context, AutoSplitDatabase::class.java, dbName)
                .addMigrations(
                    AutoSplitDatabase.MIGRATION_1_2,
                    AutoSplitDatabase.MIGRATION_2_3,
                    AutoSplitDatabase.MIGRATION_3_4,
                    AutoSplitDatabase.MIGRATION_4_5,
                    AutoSplitDatabase.MIGRATION_5_6,
                    AutoSplitDatabase.MIGRATION_6_7
                )
                .allowMainThreadQueries()
                .build()

            val dao = roomDb.autoSplitDao()
            val expenses = dao.observeExpensesWithShares("u1", "hh1").first()
            assertEquals(1, expenses.size)
            val migrated = expenses.single()
            assertEquals("Phase 2 Unsynced", migrated.expense.description)
            assertEquals(1500L, migrated.expense.amountPaise)
            assertEquals("WAITING_TO_SYNC", migrated.expense.syncStatus)
            assertEquals(0L, migrated.expense.syncSeq)
            assertFalse(migrated.expense.isDeleted)
            assertEquals(3, migrated.shares.size)

            val queue = dao.getUnblockedQueuedOperationsForUser("u1")
            assertEquals(1, queue.size)
            assertEquals("op-offline-1", queue.single().operationId)
            assertFalse(queue.single().isBlocked)

            // Confirm sync_cursors_v3 table exists and is writable
            dao.upsertSyncCursor(SyncCursorEntity("u1:hh1", "u1", "hh1", 0L))
            assertNotNull(dao.getSyncCursor("u1:hh1"))

            roomDb.close()
        } finally {
            context.deleteDatabase(dbName)
        }
    }
}
