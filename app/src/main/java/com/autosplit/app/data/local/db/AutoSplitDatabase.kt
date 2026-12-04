package com.autosplit.app.data.local.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        HouseholdEntity::class,
        MemberEntity::class,
        ExpenseEntity::class,
        ExpenseShareEntity::class,
        RepaymentEntity::class
    ],
    version = 1,
    exportSchema = true
)
abstract class AutoSplitDatabase : RoomDatabase() {
    abstract fun autoSplitDao(): AutoSplitDao
}
