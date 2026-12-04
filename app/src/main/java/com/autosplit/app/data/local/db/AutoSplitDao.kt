package com.autosplit.app.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface AutoSplitDao {

    @Query("SELECT * FROM households_v2 WHERE ownerUserId = :ownerUserId AND id = :householdId LIMIT 1")
    fun observeHousehold(ownerUserId: String, householdId: String): Flow<HouseholdEntity?>

    @Query("SELECT * FROM members_v2 WHERE ownerUserId = :ownerUserId AND householdId = :householdId ORDER BY sortOrder ASC")
    fun observeMembers(ownerUserId: String, householdId: String): Flow<List<MemberEntity>>

    @Transaction
    @Query("SELECT * FROM expenses_v2 WHERE ownerUserId = :ownerUserId AND householdId = :householdId ORDER BY purchaseDateIso DESC, createdAtMillis DESC")
    fun observeExpensesWithShares(ownerUserId: String, householdId: String): Flow<List<ExpenseWithShares>>

    @Query("SELECT * FROM repayments_v2 WHERE ownerUserId = :ownerUserId AND householdId = :householdId ORDER BY createdAtMillis DESC")
    fun observeRepayments(ownerUserId: String, householdId: String): Flow<List<RepaymentEntity>>

    @Query("SELECT * FROM monthly_rent_status_v2 WHERE ownerUserId = :ownerUserId AND householdId = :householdId")
    fun observeRentStatuses(ownerUserId: String, householdId: String): Flow<List<MonthlyRentStatusEntity>>

    @Query("SELECT * FROM monthly_rent_status_v2 WHERE ownerUserId = :ownerUserId AND householdId = :householdId AND memberId = :memberId AND yearMonth = :yearMonth LIMIT 1")
    suspend fun getRentStatus(ownerUserId: String, householdId: String, memberId: String, yearMonth: String): MonthlyRentStatusEntity?

    @Query("SELECT * FROM queued_operations_v2 WHERE originatingUserId = :originatingUserId ORDER BY createdAtMillis ASC")
    fun observeQueuedOperations(originatingUserId: String): Flow<List<QueuedOperationEntity>>

    @Query("SELECT * FROM queued_operations_v2 WHERE originatingUserId = :originatingUserId ORDER BY createdAtMillis ASC")
    suspend fun getQueuedOperationsForUser(originatingUserId: String): List<QueuedOperationEntity>

    @Transaction
    @Query("SELECT * FROM expenses_v2 WHERE ownerUserId = :ownerUserId AND id = :expenseId LIMIT 1")
    suspend fun getExpenseWithSharesById(ownerUserId: String, expenseId: String): ExpenseWithShares?

    @Query("SELECT * FROM repayments_v2 WHERE ownerUserId = :ownerUserId AND id = :repaymentId LIMIT 1")
    suspend fun getRepaymentById(ownerUserId: String, repaymentId: String): RepaymentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHousehold(household: HouseholdEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMembers(members: List<MemberEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertExpenseIgnore(expense: ExpenseEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertExpense(expense: ExpenseEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertExpenseShares(shares: List<ExpenseShareEntity>)

    @Query("DELETE FROM expense_shares_v2 WHERE expenseCacheKey = :expenseCacheKey")
    suspend fun deleteSharesForExpense(expenseCacheKey: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEditHistory(history: List<ExpenseEditHistoryEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRepaymentIgnore(repayment: RepaymentEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRepayment(repayment: RepaymentEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRentStatus(rentStatus: MonthlyRentStatusEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun enqueueOperationIgnore(operation: QueuedOperationEntity): Long

    @Query("UPDATE queued_operations_v2 SET lastError = :lastError WHERE operationId = :operationId")
    suspend fun updateQueuedOperationError(operationId: String, lastError: String?)

    @Query("DELETE FROM queued_operations_v2 WHERE operationId = :operationId")
    suspend fun deleteQueuedOperation(operationId: String)

    @Query("UPDATE expenses_v2 SET syncStatus = :syncStatus, syncError = :syncError, conflictJson = :conflictJson WHERE cacheKey = :cacheKey")
    suspend fun updateExpenseSyncState(cacheKey: String, syncStatus: String, syncError: String?, conflictJson: String?)

    @Query("UPDATE repayments_v2 SET syncStatus = :syncStatus, syncError = :syncError WHERE cacheKey = :cacheKey")
    suspend fun updateRepaymentSyncState(cacheKey: String, syncStatus: String, syncError: String?)

    @Query("UPDATE repayments_v2 SET confirmationStatus = :confirmationStatus, confirmedAtMillis = :confirmedAtMillis, confirmedByUserId = :confirmedByUserId, syncStatus = :syncStatus, syncError = :syncError WHERE cacheKey = :cacheKey")
    suspend fun updateRepaymentConfirmation(
        cacheKey: String,
        confirmationStatus: String,
        confirmedAtMillis: Long?,
        confirmedByUserId: String?,
        syncStatus: String,
        syncError: String?
    )

    @Query("UPDATE members_v2 SET upiId = :upiId, qrStoragePath = :qrStoragePath WHERE ownerUserId = :ownerUserId AND id = :memberId")
    suspend fun updateMemberPaymentDetails(ownerUserId: String, memberId: String, upiId: String?, qrStoragePath: String?)

    @Query("DELETE FROM members_v2 WHERE ownerUserId = :ownerUserId AND householdId = :householdId")
    suspend fun deleteMembersForOwner(ownerUserId: String, householdId: String)

    @Query("DELETE FROM expenses_v2 WHERE ownerUserId = :ownerUserId AND householdId = :householdId AND syncStatus = 'SYNCED'")
    suspend fun deleteSyncedExpensesForOwner(ownerUserId: String, householdId: String)

    @Query("DELETE FROM repayments_v2 WHERE ownerUserId = :ownerUserId AND householdId = :householdId AND syncStatus = 'SYNCED'")
    suspend fun deleteSyncedRepaymentsForOwner(ownerUserId: String, householdId: String)

    @Transaction
    suspend fun setupHouseholdWithMembers(
        household: HouseholdEntity,
        members: List<MemberEntity>
    ) {
        upsertHousehold(household)
        deleteMembersForOwner(household.ownerUserId, household.id)
        upsertMembers(members)
    }

    /**
     * Atomically writes the expense, its exact paise shares, and its queued offline operation
     * in a single SQLite transaction. Idempotent via [ExpenseEntity.clientOperationId].
     */
    @Transaction
    suspend fun saveExpenseWithQueueAtomic(
        expense: ExpenseEntity,
        shares: List<ExpenseShareEntity>,
        queuedOperation: QueuedOperationEntity
    ): Boolean {
        val insertedRowId = insertExpenseIgnore(expense)
        if (insertedRowId == -1L) return false
        insertExpenseShares(shares)
        enqueueOperationIgnore(queuedOperation)
        return true
    }

    @Transaction
    suspend fun editExpenseWithQueueAtomic(
        updatedExpense: ExpenseEntity,
        updatedShares: List<ExpenseShareEntity>,
        historyEntry: ExpenseEditHistoryEntity,
        queuedOperation: QueuedOperationEntity
    ) {
        upsertExpense(updatedExpense)
        deleteSharesForExpense(updatedExpense.cacheKey)
        insertExpenseShares(updatedShares)
        upsertEditHistory(listOf(historyEntry))
        enqueueOperationIgnore(queuedOperation)
    }

    @Transaction
    suspend fun reportRepaymentWithQueueAtomic(
        repayment: RepaymentEntity,
        queuedOperation: QueuedOperationEntity
    ): Boolean {
        val insertedRowId = insertRepaymentIgnore(repayment)
        if (insertedRowId == -1L) return false
        enqueueOperationIgnore(queuedOperation)
        return true
    }

    @Transaction
    suspend fun confirmRepaymentWithQueueAtomic(
        cacheKey: String,
        confirmationStatus: String,
        confirmedAtMillis: Long,
        confirmedByUserId: String,
        queuedOperation: QueuedOperationEntity
    ) {
        updateRepaymentConfirmation(
            cacheKey = cacheKey,
            confirmationStatus = confirmationStatus,
            confirmedAtMillis = confirmedAtMillis,
            confirmedByUserId = confirmedByUserId,
            syncStatus = "WAITING_TO_SYNC",
            syncError = null
        )
        enqueueOperationIgnore(queuedOperation)
    }

    @Transaction
    suspend fun upsertRentStatusWithQueueAtomic(
        rentStatus: MonthlyRentStatusEntity,
        queuedOperation: QueuedOperationEntity?
    ) {
        upsertRentStatus(rentStatus)
        if (queuedOperation != null) {
            enqueueOperationIgnore(queuedOperation)
        }
    }

    @Transaction
    suspend fun reconcileRemoteSnapshot(
        household: HouseholdEntity,
        members: List<MemberEntity>,
        remoteExpenses: List<Triple<ExpenseEntity, List<ExpenseShareEntity>, List<ExpenseEditHistoryEntity>>>,
        remoteRepayments: List<RepaymentEntity>,
        remoteRentStatuses: List<MonthlyRentStatusEntity>
    ) {
        upsertHousehold(household)
        deleteMembersForOwner(household.ownerUserId, household.id)
        upsertMembers(members)

        val pendingIds = getQueuedOperationsForUser(household.ownerUserId)
            .map { it.targetRecordId }
            .toSet()

        deleteSyncedExpensesForOwner(household.ownerUserId, household.id)
        remoteExpenses.forEach { (exp, shares, history) ->
            if (exp.id !in pendingIds) {
                upsertExpense(exp)
                deleteSharesForExpense(exp.cacheKey)
                insertExpenseShares(shares)
                if (history.isNotEmpty()) upsertEditHistory(history)
            }
        }

        deleteSyncedRepaymentsForOwner(household.ownerUserId, household.id)
        remoteRepayments.forEach { rep ->
            if (rep.id !in pendingIds) {
                upsertRepayment(rep)
            }
        }

        remoteRentStatuses.forEach { rent ->
            if (rent.cacheKey !in pendingIds) {
                upsertRentStatus(rent)
            }
        }
    }
}
