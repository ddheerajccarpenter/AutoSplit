package com.autosplit.app.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface AutoSplitDao {

    @Query("SELECT * FROM households WHERE id = :householdId LIMIT 1")
    fun observeHousehold(householdId: String): Flow<HouseholdEntity?>

    @Query("SELECT * FROM households LIMIT 1")
    suspend fun getAnyHousehold(): HouseholdEntity?

    @Query("SELECT * FROM members WHERE householdId = :householdId ORDER BY sortOrder ASC")
    fun observeMembers(householdId: String): Flow<List<MemberEntity>>

    @Transaction
    @Query("SELECT * FROM expenses WHERE householdId = :householdId ORDER BY createdAtMillis DESC")
    fun observeExpensesWithShares(householdId: String): Flow<List<ExpenseWithShares>>

    @Query("SELECT * FROM repayments WHERE householdId = :householdId ORDER BY createdAtMillis DESC")
    fun observeRepayments(householdId: String): Flow<List<RepaymentEntity>>

    @Query("SELECT * FROM expenses WHERE syncStatus != 'SYNCED'")
    suspend fun getPendingExpenses(): List<ExpenseEntity>

    @Transaction
    @Query("SELECT * FROM expenses WHERE id = :expenseId LIMIT 1")
    suspend fun getExpenseWithSharesById(expenseId: String): ExpenseWithShares?

    @Query("SELECT * FROM repayments WHERE syncStatus != 'SYNCED'")
    suspend fun getPendingRepayments(): List<RepaymentEntity>

    @Query("SELECT id FROM expenses WHERE clientTransactionId = :clientTxId LIMIT 1")
    suspend fun findExpenseIdByClientTransactionId(clientTxId: String): String?

    @Query("SELECT id FROM repayments WHERE clientTransactionId = :clientTxId LIMIT 1")
    suspend fun findRepaymentIdByClientTransactionId(clientTxId: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHousehold(household: HouseholdEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMembers(members: List<MemberEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertExpenseIgnore(expense: ExpenseEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertExpenseShares(shares: List<ExpenseShareEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRepaymentIgnore(repayment: RepaymentEntity): Long

    @Query("UPDATE expenses SET syncStatus = :syncStatus WHERE id = :expenseId")
    suspend fun updateExpenseSyncStatus(expenseId: String, syncStatus: String)

    @Query("UPDATE repayments SET syncStatus = :syncStatus WHERE id = :repaymentId")
    suspend fun updateRepaymentSyncStatus(repaymentId: String, syncStatus: String)

    @Query(
        "UPDATE repayments SET confirmationStatus = :confirmationStatus, paymentReference = :paymentReference, syncStatus = :syncStatus WHERE id = :repaymentId"
    )
    suspend fun updateRepaymentConfirmation(
        repaymentId: String,
        confirmationStatus: String,
        paymentReference: String?,
        syncStatus: String
    )

    @Transaction
    suspend fun setupHouseholdWithMembers(
        household: HouseholdEntity,
        members: List<MemberEntity>
    ) {
        upsertHousehold(household)
        upsertMembers(members)
    }

    /**
     * Inserts an expense and its shares idempotently using [ExpenseEntity.clientTransactionId].
     * Returns true if a new record was inserted, false if it already existed.
     */
    @Transaction
    suspend fun insertExpenseIdempotently(
        expense: ExpenseEntity,
        shares: List<ExpenseShareEntity>
    ): Boolean {
        val insertedRowId = insertExpenseIgnore(expense)
        if (insertedRowId == -1L) {
            return false
        }
        insertExpenseShares(shares)
        return true
    }

    @Transaction
    suspend fun insertRepaymentIdempotently(repayment: RepaymentEntity): Boolean {
        val insertedRowId = insertRepaymentIgnore(repayment)
        return insertedRowId != -1L
    }
}
