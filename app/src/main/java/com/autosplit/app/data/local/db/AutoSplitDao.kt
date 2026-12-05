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
    @Query("SELECT * FROM expenses_v2 WHERE ownerUserId = :ownerUserId AND householdId = :householdId AND isDeleted = 0 ORDER BY purchaseDateIso DESC, createdAtMillis DESC, id ASC")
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

    @Query("SELECT * FROM queued_operations_v2 WHERE originatingUserId = :originatingUserId AND isBlocked = 0 ORDER BY createdAtMillis ASC")
    suspend fun getUnblockedQueuedOperationsForUser(originatingUserId: String): List<QueuedOperationEntity>

    @Query("SELECT * FROM sync_cursors_v3 WHERE cacheKey = :cacheKey LIMIT 1")
    suspend fun getSyncCursor(cacheKey: String): SyncCursorEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSyncCursor(cursor: SyncCursorEntity)

    @Query("SELECT * FROM split_rules_v5 WHERE ownerUserId = :ownerUserId AND householdId = :householdId ORDER BY createdAtMillis DESC")
    fun observeSplitRules(ownerUserId: String, householdId: String): Flow<List<SplitRuleEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSplitRule(rule: SplitRuleEntity)

    @Query("DELETE FROM split_rules_v5 WHERE cacheKey = :cacheKey")
    suspend fun deleteSplitRuleByCacheKey(cacheKey: String)

    @Query("SELECT * FROM imported_drafts_v6 WHERE ownerUserId = :ownerUserId ORDER BY createdAtMillis DESC")
    fun observeImportedDrafts(ownerUserId: String): Flow<List<ImportedDraftEntity>>

    @Query("SELECT * FROM imported_drafts_v6 WHERE ownerUserId = :ownerUserId ORDER BY createdAtMillis DESC")
    suspend fun getImportedDrafts(ownerUserId: String): List<ImportedDraftEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertImportedDraft(draft: ImportedDraftEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertImportedDrafts(drafts: List<ImportedDraftEntity>)

    @Query("UPDATE imported_drafts_v6 SET status = :status, linkedExpenseId = :linkedExpenseId WHERE cacheKey = :cacheKey")
    suspend fun updateImportedDraftStatus(cacheKey: String, status: String, linkedExpenseId: String?)

    @Query("DELETE FROM imported_drafts_v6 WHERE cacheKey = :cacheKey")
    suspend fun deleteImportedDraft(cacheKey: String)

    @Query("UPDATE expenses_v2 SET evidenceRefsJson = :evidenceRefsJson WHERE cacheKey = :cacheKey")
    suspend fun updateExpenseEvidenceRefs(cacheKey: String, evidenceRefsJson: String)

    @Query("SELECT * FROM automation_rules_v6 WHERE ownerUserId = :ownerUserId ORDER BY createdAtMillis DESC")
    fun observeAutomationRules(ownerUserId: String): Flow<List<AutomationRuleEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAutomationRule(rule: AutomationRuleEntity)

    @Query("UPDATE automation_rules_v6 SET enabled = :enabled WHERE cacheKey = :cacheKey")
    suspend fun setAutomationRuleEnabled(cacheKey: String, enabled: Boolean)

    @Query("DELETE FROM automation_rules_v6 WHERE cacheKey = :cacheKey")
    suspend fun deleteAutomationRule(cacheKey: String)

    // --- Release 3 & 4 Queries ---
    @Query("SELECT * FROM groups_v7 WHERE ownerUserId = :ownerUserId AND householdId = :householdId ORDER BY createdAtMillis ASC")
    fun observeGroups(ownerUserId: String, householdId: String): Flow<List<GroupEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertGroup(group: GroupEntity)

    @Query("DELETE FROM groups_v7 WHERE cacheKey = :cacheKey")
    suspend fun deleteGroup(cacheKey: String)

    @Query("SELECT * FROM group_messages_v7 WHERE ownerUserId = :ownerUserId ORDER BY createdAtMillis ASC")
    fun observeGroupMessages(ownerUserId: String): Flow<List<GroupMessageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertGroupMessage(message: GroupMessageEntity)

    @Query("SELECT * FROM recurring_bills_v7 WHERE ownerUserId = :ownerUserId AND householdId = :householdId ORDER BY nextDueDateIso ASC")
    fun observeRecurringBills(ownerUserId: String, householdId: String): Flow<List<RecurringBillEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecurringBill(bill: RecurringBillEntity)

    @Query("DELETE FROM recurring_bills_v7 WHERE cacheKey = :cacheKey")
    suspend fun deleteRecurringBill(cacheKey: String)

    @Query("SELECT * FROM bill_occurrences_v7 WHERE ownerUserId = :ownerUserId AND householdId = :householdId ORDER BY dueDateIso DESC, createdAtMillis DESC")
    fun observeBillOccurrences(ownerUserId: String, householdId: String): Flow<List<BillOccurrenceEntity>>

    @Query("SELECT * FROM bill_occurrences_v7 WHERE ownerUserId = :ownerUserId AND billId = :billId AND occurrenceKey = :occurrenceKey LIMIT 1")
    suspend fun getBillOccurrence(ownerUserId: String, billId: String, occurrenceKey: String): BillOccurrenceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBillOccurrence(occurrence: BillOccurrenceEntity)

    @Query("SELECT * FROM meal_polls_v7 WHERE ownerUserId = :ownerUserId AND householdId = :householdId ORDER BY pollDateIso DESC, updatedAtMillis DESC")
    fun observeMealPolls(ownerUserId: String, householdId: String): Flow<List<MealPollEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMealPoll(vote: MealPollEntity)

    @Query("SELECT * FROM trip_pool_txns_v7 WHERE ownerUserId = :ownerUserId AND householdId = :householdId ORDER BY txnDateIso DESC, createdAtMillis DESC")
    fun observeTripPoolTxns(ownerUserId: String, householdId: String): Flow<List<TripPoolTxnEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTripPoolTxn(txn: TripPoolTxnEntity)

    @Query("SELECT * FROM personal_txns_v7 WHERE ownerUserId = :ownerUserId ORDER BY txnDateIso DESC, createdAtMillis DESC")
    fun observePersonalTxns(ownerUserId: String): Flow<List<PersonalTxnEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPersonalTxn(txn: PersonalTxnEntity)

    @Query("DELETE FROM personal_txns_v7 WHERE cacheKey = :cacheKey")
    suspend fun deletePersonalTxn(cacheKey: String)

    @Query("SELECT * FROM budgets_v7 WHERE ownerUserId = :ownerUserId ORDER BY monthKey DESC, category ASC")
    fun observeBudgets(ownerUserId: String): Flow<List<BudgetEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBudget(budget: BudgetEntity)

    @Query("DELETE FROM budgets_v7 WHERE cacheKey = :cacheKey")
    suspend fun deleteBudget(cacheKey: String)

    @Query("SELECT * FROM custom_categories_v7 WHERE ownerUserId = :ownerUserId ORDER BY name ASC")
    fun observeCustomCategories(ownerUserId: String): Flow<List<CustomCategoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCustomCategory(category: CustomCategoryEntity)

    @Query("DELETE FROM custom_categories_v7 WHERE cacheKey = :cacheKey")
    suspend fun deleteCustomCategory(cacheKey: String)

    @Transaction
    @Query("SELECT * FROM expenses_v2 WHERE ownerUserId = :ownerUserId AND id = :expenseId AND isDeleted = 0 LIMIT 1")
    suspend fun getExpenseWithSharesById(ownerUserId: String, expenseId: String): ExpenseWithShares?

    @Transaction
    @Query("SELECT * FROM expenses_v2 WHERE ownerUserId = :ownerUserId AND id = :expenseId LIMIT 1")
    suspend fun getExpenseAnyStateWithSharesById(ownerUserId: String, expenseId: String): ExpenseWithShares?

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

    @Query("UPDATE queued_operations_v2 SET isBlocked = 1, lastError = :lastError WHERE operationId = :operationId")
    suspend fun markQueuedOperationBlocked(operationId: String, lastError: String?)

    @Query("UPDATE queued_operations_v2 SET isBlocked = 0, lastError = NULL WHERE operationId = :operationId")
    suspend fun unblockQueuedOperation(operationId: String)

    @Query("DELETE FROM queued_operations_v2 WHERE operationId = :operationId")
    suspend fun deleteQueuedOperation(operationId: String)

    @Query("DELETE FROM queued_operations_v2 WHERE originatingUserId = :originatingUserId AND targetRecordId = :targetRecordId")
    suspend fun deleteQueuedOperationsForTarget(originatingUserId: String, targetRecordId: String)

    @Query("DELETE FROM expense_edit_history_v2 WHERE id = :historyId")
    suspend fun deleteEditHistoryById(historyId: String)

    @Query("DELETE FROM expenses_v2 WHERE cacheKey = :cacheKey")
    suspend fun deleteExpenseByCacheKey(cacheKey: String)

    @Query("UPDATE expenses_v2 SET isDeleted = 1, syncStatus = :syncStatus, syncError = NULL WHERE cacheKey = :cacheKey")
    suspend fun markExpenseSoftDeleted(cacheKey: String, syncStatus: String = "WAITING_TO_SYNC")

    @Query("UPDATE expenses_v2 SET isDeleted = 0, syncStatus = :syncStatus, syncError = NULL WHERE cacheKey = :cacheKey")
    suspend fun restoreSoftDeletedExpense(cacheKey: String, syncStatus: String)

    @Query("SELECT * FROM expenses_v2 WHERE ownerUserId = :ownerUserId AND clientOperationId = :clientOperationId LIMIT 1")
    suspend fun getExpenseByOperationId(ownerUserId: String, clientOperationId: String): ExpenseEntity?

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

    @Query("DELETE FROM expenses_v2 WHERE ownerUserId = :ownerUserId AND householdId = :householdId AND syncStatus = 'SYNCED' AND isDeleted = 0")
    suspend fun deleteSyncedExpensesForOwner(ownerUserId: String, householdId: String)

    @Query(
        "DELETE FROM expenses_v2 WHERE ownerUserId = :ownerUserId AND householdId = :householdId " +
            "AND syncStatus = 'SYNCED' AND isDeleted = 0 " +
            "AND purchaseDateIso >= :startInclusiveIso AND purchaseDateIso < :endExclusiveIso"
    )
    suspend fun deleteSyncedExpensesInDateRange(
        ownerUserId: String,
        householdId: String,
        startInclusiveIso: String,
        endExclusiveIso: String
    )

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

    /**
     * Merges a server-acknowledged purchase into the existing local Room row using its
     * stable record identity ([ExpenseEntity.cacheKey]) without creating a second copy.
     */
    @Transaction
    suspend fun mergeCommittedExpenseAtomic(
        operationId: String,
        committed: ExpenseEntity,
        shares: List<ExpenseShareEntity>
    ) {
        val existingByOp = getExpenseByOperationId(committed.ownerUserId, committed.clientOperationId)
        if (existingByOp != null && existingByOp.cacheKey != committed.cacheKey) {
            deleteExpenseByCacheKey(existingByOp.cacheKey)
        }
        upsertExpense(committed)
        deleteSharesForExpense(committed.cacheKey)
        insertExpenseShares(shares)
        deleteQueuedOperation(operationId)
    }

    @Transaction
    suspend fun markExpenseSyncRejectedAtomic(
        operationId: String,
        cacheKey: String,
        errorMessage: String,
        conflictJson: String?
    ) {
        markQueuedOperationBlocked(operationId, errorMessage)
        updateExpenseSyncState(
            cacheKey = cacheKey,
            syncStatus = "SYNC_FAILED",
            syncError = errorMessage,
            conflictJson = conflictJson
        )
    }

    @Transaction
    suspend fun resetQueuedExpenseForRetryAtomic(
        operationId: String,
        cacheKey: String
    ) {
        unblockQueuedOperation(operationId)
        updateExpenseSyncState(
            cacheKey = cacheKey,
            syncStatus = "WAITING_TO_SYNC",
            syncError = null,
            conflictJson = null
        )
    }

    @Transaction
    suspend fun discardPendingExpenseAtomic(
        operationId: String,
        cacheKey: String
    ) {
        deleteQueuedOperation(operationId)
        deleteExpenseByCacheKey(cacheKey)
    }

    /**
     * Commits one page of downloaded expenses alongside the monotonic cursor in a single
     * Room transaction so interrupted multi-page syncs resume cleanly from the last committed cursor.
     */
    @Transaction
    suspend fun applyExpensePageWithCursorAtomic(
        ownerUserId: String,
        householdId: String,
        cursorCacheKey: String,
        newCursorSeq: Long,
        expensesPage: List<Triple<ExpenseEntity, List<ExpenseShareEntity>, List<ExpenseEditHistoryEntity>>>
    ) {
        val pendingIds = getQueuedOperationsForUser(ownerUserId)
            .map { it.targetRecordId }
            .toSet()

        val deletedIds = getQueuedOperationsForUser(ownerUserId)
            .filter { it.operationType == "DELETE_EXPENSE" }
            .map { it.targetRecordId }
            .toSet()

        expensesPage.forEach { (exp, shares, history) ->
            if (exp.isDeleted) {
                if (exp.id !in pendingIds || exp.id in deletedIds) {
                    deleteExpenseByCacheKey(exp.cacheKey)
                }
            } else if (exp.id !in pendingIds) {
                upsertExpense(exp)
                deleteSharesForExpense(exp.cacheKey)
                insertExpenseShares(shares)
                if (history.isNotEmpty()) upsertEditHistory(history)
            }
        }
        upsertSyncCursor(
            SyncCursorEntity(
                cacheKey = cursorCacheKey,
                ownerUserId = ownerUserId,
                householdId = householdId,
                lastExpenseSeq = newCursorSeq
            )
        )
    }

    @Transaction
    suspend fun softDeleteExpenseWithQueueAtomic(
        cacheKey: String,
        queuedOperation: QueuedOperationEntity
    ) {
        markExpenseSoftDeleted(cacheKey, "WAITING_TO_SYNC")
        enqueueOperationIgnore(queuedOperation)
    }

    @Transaction
    suspend fun deleteExpenseAndOperationsAtomic(
        originatingUserId: String,
        expenseId: String,
        cacheKey: String
    ) {
        deleteQueuedOperationsForTarget(originatingUserId, expenseId)
        deleteExpenseByCacheKey(cacheKey)
    }

    @Transaction
    suspend fun rollbackEditExpenseAtomic(
        previousExpense: ExpenseEntity,
        previousShares: List<ExpenseShareEntity>,
        historyIdToRemove: String,
        operationIdToRemove: String
    ) {
        deleteQueuedOperation(operationIdToRemove)
        deleteEditHistoryById(historyIdToRemove)
        upsertExpense(previousExpense)
        deleteSharesForExpense(previousExpense.cacheKey)
        insertExpenseShares(previousShares)
    }

    @Transaction
    suspend fun rollbackSoftDeleteAtomic(
        cacheKey: String,
        previousSyncStatus: String,
        operationIdToRemove: String
    ) {
        deleteQueuedOperation(operationIdToRemove)
        restoreSoftDeletedExpense(cacheKey, previousSyncStatus)
    }

    @Transaction
    suspend fun reconcileHouseholdAndPeriodExpensesAtomic(
        household: HouseholdEntity,
        members: List<MemberEntity>,
        startInclusiveIso: String,
        endExclusiveIso: String,
        periodExpenses: List<Triple<ExpenseEntity, List<ExpenseShareEntity>, List<ExpenseEditHistoryEntity>>>
    ) {
        upsertHousehold(household)
        deleteMembersForOwner(household.ownerUserId, household.id)
        upsertMembers(members)

        val pendingIds = getQueuedOperationsForUser(household.ownerUserId)
            .map { it.targetRecordId }
            .toSet()

        deleteSyncedExpensesInDateRange(
            ownerUserId = household.ownerUserId,
            householdId = household.id,
            startInclusiveIso = startInclusiveIso,
            endExclusiveIso = endExclusiveIso
        )
        periodExpenses.forEach { (exp, shares, history) ->
            if (!exp.isDeleted && exp.id !in pendingIds) {
                upsertExpense(exp)
                deleteSharesForExpense(exp.cacheKey)
                insertExpenseShares(shares)
                if (history.isNotEmpty()) upsertEditHistory(history)
            }
        }
    }

    /**
     * Reconciles household metadata, members, repayments, and rent status without wiping
     * synced expenses cached across incremental cursor pages.
     */
    @Transaction
    suspend fun reconcileHouseholdMetadataAndAuxiliary(
        household: HouseholdEntity,
        members: List<MemberEntity>,
        remoteRepayments: List<RepaymentEntity>,
        remoteRentStatuses: List<MonthlyRentStatusEntity>
    ) {
        upsertHousehold(household)
        deleteMembersForOwner(household.ownerUserId, household.id)
        upsertMembers(members)

        val pendingIds = getQueuedOperationsForUser(household.ownerUserId)
            .map { it.targetRecordId }
            .toSet()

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
