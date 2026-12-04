package com.autosplit.app.data.remote

import com.autosplit.app.BuildConfig
import com.autosplit.app.domain.model.ExpenseFeedPage
import com.autosplit.app.domain.model.ExpenseRecord
import com.autosplit.app.domain.model.HouseholdLedgerSnapshot
import com.autosplit.app.domain.model.MonthlyRentStatus
import com.autosplit.app.domain.model.RepaymentConfirmationStatus
import com.autosplit.app.domain.model.RepaymentRecord

sealed interface RemoteResult<out T> {
    data class Success<T>(val value: T) : RemoteResult<T>
    data class Failure(
        val reason: RemoteFailureReason,
        val message: String
    ) : RemoteResult<Nothing>
}

enum class RemoteFailureReason {
    NOT_CONFIGURED,
    OFFLINE,
    UNAUTHORIZED,
    FORBIDDEN,
    CONFLICT,
    VALIDATION_ERROR,
    SERVER_ERROR
}

data class AuthenticatedAccount(
    val userId: String,
    val householdId: String,
    val email: String,
    val accessToken: String,
    val refreshToken: String?
)

interface AuthRemoteGateway {
    val isConfigured: Boolean
    suspend fun signInWithEmail(email: String, password: String): RemoteResult<AuthenticatedAccount>
    suspend fun recoverPassword(email: String): RemoteResult<Unit>
    suspend fun changePassword(accessToken: String, newPassword: String): RemoteResult<Unit>
    suspend fun claimInviteAndResolveHousehold(accessToken: String, userId: String, inviteCode: String): RemoteResult<String>
    suspend fun refreshSession(refreshToken: String): RemoteResult<AuthenticatedAccount>
}

interface LedgerRemoteGateway {
    val isConfigured: Boolean
    suspend fun fetchHouseholdLedger(accessToken: String, userId: String, householdId: String): RemoteResult<HouseholdLedgerSnapshot>
    suspend fun fetchHouseholdMetadata(
        accessToken: String,
        userId: String,
        householdId: String,
        includeRentStatuses: Boolean = true,
        includeSettlements: Boolean = true
    ): RemoteResult<HouseholdLedgerSnapshot> = fetchHouseholdLedger(accessToken, userId, householdId)

    suspend fun fetchExpensesForDateRange(
        accessToken: String,
        householdId: String,
        startInclusiveIso: String,
        endExclusiveIso: String
    ): RemoteResult<List<ExpenseRecord>> = RemoteResult.Success(emptyList())

    suspend fun pullHouseholdExpensesSince(
        accessToken: String,
        householdId: String,
        afterSeq: Long,
        limit: Int = 50
    ): RemoteResult<ExpenseFeedPage> = RemoteResult.Success(ExpenseFeedPage(emptyList(), afterSeq, false))
    suspend fun createExpenseAtomic(accessToken: String, expense: ExpenseRecord): RemoteResult<ExpenseRecord>
    suspend fun editExpenseAtomic(accessToken: String, expense: ExpenseRecord, expectedVersion: Int): RemoteResult<Int>
    suspend fun deleteExpenseAtomic(accessToken: String, expenseId: String, expectedVersion: Int?): RemoteResult<Unit> =
        RemoteResult.Success(Unit)
    suspend fun reportSettlementAtomic(accessToken: String, repayment: RepaymentRecord): RemoteResult<Unit>
    suspend fun confirmSettlementAtomic(accessToken: String, settlementId: String, received: Boolean): RemoteResult<RepaymentConfirmationStatus>
    suspend fun upsertRentStatus(accessToken: String, rentStatus: MonthlyRentStatus): RemoteResult<Unit>
    suspend fun upsertPaymentDetails(accessToken: String, userId: String, householdId: String, upiId: String?, qrStoragePath: String?): RemoteResult<Unit>
}

data class CashfreeOrderSession(
    val orderId: String,
    val paymentSessionId: String
)

interface CashfreePaymentGateway {
    val isConfigured: Boolean
    suspend fun createPaymentOrder(
        householdId: String,
        fromMemberId: String,
        toMemberId: String,
        amountPaise: Long,
        clientOperationId: String
    ): RemoteResult<CashfreeOrderSession>

    suspend fun verifyPaymentStatus(orderId: String): RemoteResult<RepaymentConfirmationStatus>
}

class UnconfiguredCashfreePaymentGateway : CashfreePaymentGateway {
    override val isConfigured: Boolean =
        BuildConfig.SUPABASE_URL.isNotBlank() && BuildConfig.CASHFREE_APP_ID.isNotBlank()

    override suspend fun createPaymentOrder(
        householdId: String,
        fromMemberId: String,
        toMemberId: String,
        amountPaise: Long,
        clientOperationId: String
    ): RemoteResult<CashfreeOrderSession> {
        return RemoteResult.Failure(
            reason = RemoteFailureReason.NOT_CONFIGURED,
            message = "Cashfree automatic verification is not configured. Use personal UPI settlement and 'I've paid' instead."
        )
    }

    override suspend fun verifyPaymentStatus(orderId: String): RemoteResult<RepaymentConfirmationStatus> {
        return RemoteResult.Failure(
            reason = RemoteFailureReason.NOT_CONFIGURED,
            message = "Cashfree verification endpoint is not configured."
        )
    }
}
