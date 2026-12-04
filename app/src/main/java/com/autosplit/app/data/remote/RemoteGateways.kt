package com.autosplit.app.data.remote

import com.autosplit.app.BuildConfig
import com.autosplit.app.domain.model.ExpenseRecord
import com.autosplit.app.domain.model.HouseholdLedgerSnapshot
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
    SERVER_ERROR
}

interface AuthRemoteGateway {
    val isConfigured: Boolean
    suspend fun signInWithAccount(identifier: String, credential: String): RemoteResult<AuthenticatedAccount>
    suspend fun joinHouseholdByCode(inviteCode: String, memberName: String, contact: String): RemoteResult<HouseholdLedgerSnapshot>
}

data class AuthenticatedAccount(
    val memberId: String,
    val householdId: String,
    val authToken: String
)

interface LedgerRemoteGateway {
    val isConfigured: Boolean
    suspend fun fetchHouseholdLedger(householdId: String): RemoteResult<HouseholdLedgerSnapshot>
    suspend fun pushExpenseIdempotently(expense: ExpenseRecord): RemoteResult<Unit>
    suspend fun pushRepaymentIdempotently(repayment: RepaymentRecord): RemoteResult<Unit>
}

data class CashfreeOrderSession(
    val orderId: String,
    val paymentSessionId: String
)

interface CashfreePaymentGateway {
    val isConfigured: Boolean

    /**
     * Requests a server-created Cashfree order session. Never marks payment as confirmed locally.
     */
    suspend fun createPaymentOrder(
        householdId: String,
        fromMemberId: String,
        toMemberId: String,
        amountPaise: Long,
        clientTransactionId: String
    ): RemoteResult<CashfreeOrderSession>

    /**
     * Queries authoritative backend verification for an existing Cashfree order.
     * Only server-verified PAID status should return [RepaymentConfirmationStatus.CONFIRMED].
     */
    suspend fun verifyPaymentStatus(orderId: String): RemoteResult<RepaymentConfirmationStatus>
}

/**
 * Empty remote gateways until real backend URLs, auth provider, and Cashfree keys are supplied.
 * Never returns invented or fallback data.
 */
class UnconfiguredAuthRemoteGateway : AuthRemoteGateway {
    override val isConfigured: Boolean = BuildConfig.API_BASE_URL.isNotBlank()

    override suspend fun signInWithAccount(
        identifier: String,
        credential: String
    ): RemoteResult<AuthenticatedAccount> {
        return RemoteResult.Failure(
            reason = RemoteFailureReason.NOT_CONFIGURED,
            message = "Remote authentication is not configured yet. Connect your backend endpoint to sign in."
        )
    }

    override suspend fun joinHouseholdByCode(
        inviteCode: String,
        memberName: String,
        contact: String
    ): RemoteResult<HouseholdLedgerSnapshot> {
        return RemoteResult.Failure(
            reason = RemoteFailureReason.NOT_CONFIGURED,
            message = "Remote household lookup is not configured yet. Create your household locally or connect your backend."
        )
    }
}

class UnconfiguredLedgerRemoteGateway : LedgerRemoteGateway {
    override val isConfigured: Boolean = BuildConfig.API_BASE_URL.isNotBlank()

    override suspend fun fetchHouseholdLedger(householdId: String): RemoteResult<HouseholdLedgerSnapshot> {
        return RemoteResult.Failure(
            reason = RemoteFailureReason.NOT_CONFIGURED,
            message = "Remote sync endpoint is not configured yet."
        )
    }

    override suspend fun pushExpenseIdempotently(expense: ExpenseRecord): RemoteResult<Unit> {
        return RemoteResult.Failure(
            reason = RemoteFailureReason.NOT_CONFIGURED,
            message = "Remote sync endpoint is not configured yet."
        )
    }

    override suspend fun pushRepaymentIdempotently(repayment: RepaymentRecord): RemoteResult<Unit> {
        return RemoteResult.Failure(
            reason = RemoteFailureReason.NOT_CONFIGURED,
            message = "Remote sync endpoint is not configured yet."
        )
    }
}

class UnconfiguredCashfreePaymentGateway : CashfreePaymentGateway {
    override val isConfigured: Boolean =
        BuildConfig.API_BASE_URL.isNotBlank() && BuildConfig.CASHFREE_APP_ID.isNotBlank()

    override suspend fun createPaymentOrder(
        householdId: String,
        fromMemberId: String,
        toMemberId: String,
        amountPaise: Long,
        clientTransactionId: String
    ): RemoteResult<CashfreeOrderSession> {
        return RemoteResult.Failure(
            reason = RemoteFailureReason.NOT_CONFIGURED,
            message = "Cashfree Payments is not configured yet. Connect your Cashfree order backend before starting an online payment."
        )
    }

    override suspend fun verifyPaymentStatus(orderId: String): RemoteResult<RepaymentConfirmationStatus> {
        return RemoteResult.Failure(
            reason = RemoteFailureReason.NOT_CONFIGURED,
            message = "Cashfree payment verification is not configured yet."
        )
    }
}
