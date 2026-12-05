package com.autosplit.app.data.remote

import com.autosplit.app.BuildConfig
import com.autosplit.app.core.time.PeriodFilter
import com.autosplit.app.data.repository.decodePayerContributionsJson
import com.autosplit.app.data.repository.decodeSplitDetailsJson
import com.autosplit.app.data.repository.encodePayerContributionsJson
import com.autosplit.app.data.repository.encodeSplitDetailsJson
import com.autosplit.app.domain.model.ExpenseEditRecord
import com.autosplit.app.domain.model.ExpenseFeedPage
import com.autosplit.app.domain.model.ExpenseRecord
import com.autosplit.app.domain.model.HouseholdConfig
import com.autosplit.app.domain.model.HouseholdDefaults
import com.autosplit.app.domain.model.HouseholdLedgerSnapshot
import com.autosplit.app.domain.model.Member
import com.autosplit.app.domain.model.MonthlyRentStatus
import com.autosplit.app.domain.model.PaymentProvider
import com.autosplit.app.domain.model.RentPaymentStatus
import com.autosplit.app.domain.model.RepaymentConfirmationStatus
import com.autosplit.app.domain.model.RepaymentRecord
import com.autosplit.app.domain.model.SplitMode
import com.autosplit.app.domain.model.SyncStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant

data class HttpResponseData(
    val statusCode: Int,
    val body: String
)

interface HttpTransport {
    suspend fun request(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: String? = null
    ): HttpResponseData
}

class UrlConnectionHttpTransport : HttpTransport {
    override suspend fun request(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: String?
    ): HttpResponseData = withContext(Dispatchers.IO) {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = 20_000
            doInput = true
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
            if (body != null) {
                doOutput = true
                outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
        }
        try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            HttpResponseData(code, text)
        } finally {
            connection.disconnect()
        }
    }
}

class SupabaseRemoteClient(
    private val supabaseUrl: String = BuildConfig.SUPABASE_URL,
    private val anonKey: String = BuildConfig.SUPABASE_ANON_KEY,
    private val transport: HttpTransport = UrlConnectionHttpTransport()
) : AuthRemoteGateway, LedgerRemoteGateway {

    override val isConfigured: Boolean
        get() = supabaseUrl.isNotBlank() && anonKey.isNotBlank()

    private val baseUrl: String get() = supabaseUrl.trimEnd('/')

    private fun baseHeaders(accessToken: String? = null, extra: Map<String, String> = emptyMap()): Map<String, String> {
        return buildMap {
            put("apikey", anonKey)
            put("Content-Type", "application/json")
            if (!accessToken.isNullOrBlank()) {
                put("Authorization", "Bearer $accessToken")
            }
            putAll(extra)
        }
    }

    override suspend fun signInWithEmail(email: String, password: String): RemoteResult<AuthenticatedAccount> {
        if (!isConfigured) {
            return RemoteResult.Failure(
                RemoteFailureReason.NOT_CONFIGURED,
                "Supabase URL and anon key are not configured in local.properties."
            )
        }
        return try {
            val payload = JSONObject()
                .put("email", email.trim())
                .put("password", password)
                .toString()
            val res = transport.request(
                method = "POST",
                url = "$baseUrl/auth/v1/token?grant_type=password",
                headers = baseHeaders(),
                body = payload
            )
            if (res.statusCode !in 200..299) {
                return mapFailure(res)
            }
            val json = JSONObject(res.body)
            val accessToken = json.getString("access_token")
            val refreshToken = json.optString("refresh_token").takeIf { it.isNotBlank() }
            val userObj = json.getJSONObject("user")
            val userId = userObj.getString("id")
            val userEmail = userObj.optString("email", email.trim())

            val householdId = resolveMembershipHousehold(accessToken, userId)
            when (householdId) {
                is RemoteResult.Success -> RemoteResult.Success(
                    AuthenticatedAccount(
                        userId = userId,
                        householdId = householdId.value,
                        email = userEmail,
                        accessToken = accessToken,
                        refreshToken = refreshToken
                    )
                )
                is RemoteResult.Failure -> householdId
            }
        } catch (e: IOException) {
            RemoteResult.Failure(RemoteFailureReason.OFFLINE, e.message ?: "Network unreachable.")
        } catch (e: Exception) {
            RemoteResult.Failure(RemoteFailureReason.SERVER_ERROR, e.message ?: "Sign-in failed.")
        }
    }

    override suspend fun refreshSession(refreshToken: String): RemoteResult<AuthenticatedAccount> {
        if (!isConfigured) {
            return RemoteResult.Failure(RemoteFailureReason.NOT_CONFIGURED, "Supabase is not configured.")
        }
        return try {
            val payload = JSONObject().put("refresh_token", refreshToken).toString()
            val res = transport.request(
                method = "POST",
                url = "$baseUrl/auth/v1/token?grant_type=refresh_token",
                headers = baseHeaders(),
                body = payload
            )
            if (res.statusCode !in 200..299) return mapFailure(res)
            val json = JSONObject(res.body)
            val accessToken = json.getString("access_token")
            val nextRefresh = json.optString("refresh_token").takeIf { it.isNotBlank() }
            val userObj = json.getJSONObject("user")
            val userId = userObj.getString("id")
            val email = userObj.optString("email", "")
            when (val hRes = resolveMembershipHousehold(accessToken, userId)) {
                is RemoteResult.Success -> RemoteResult.Success(
                    AuthenticatedAccount(userId, hRes.value, email, accessToken, nextRefresh)
                )
                is RemoteResult.Failure -> hRes
            }
        } catch (e: IOException) {
            RemoteResult.Failure(RemoteFailureReason.OFFLINE, e.message ?: "Network unreachable.")
        }
    }


    private suspend fun resolveMembershipHousehold(accessToken: String, userId: String): RemoteResult<String> {
        val res = transport.request(
            method = "GET",
            url = "$baseUrl/rest/v1/memberships?user_id=eq.$userId&select=household_id&limit=1",
            headers = baseHeaders(accessToken)
        )
        if (res.statusCode !in 200..299) return mapFailure(res)
        val arr = JSONArray(res.body)
        if (arr.length() == 0) {
            return RemoteResult.Failure(
                RemoteFailureReason.FORBIDDEN,
                "This account is not assigned to a household yet. Claim an invite code."
            )
        }
        return RemoteResult.Success(arr.getJSONObject(0).getString("household_id"))
    }

    override suspend fun recoverPassword(email: String): RemoteResult<Unit> {
        if (!isConfigured) {
            return RemoteResult.Failure(
                RemoteFailureReason.NOT_CONFIGURED,
                "Supabase is not configured in local.properties."
            )
        }
        return try {
            val res = transport.request(
                method = "POST",
                url = "$baseUrl/auth/v1/recover",
                headers = baseHeaders(),
                body = JSONObject().put("email", email.trim()).toString()
            )
            if (res.statusCode in 200..299) RemoteResult.Success(Unit) else mapFailure(res)
        } catch (e: IOException) {
            RemoteResult.Failure(RemoteFailureReason.OFFLINE, e.message ?: "Network unreachable.")
        }
    }


    override suspend fun changePassword(accessToken: String, newPassword: String): RemoteResult<Unit> {
        if (!isConfigured) {
            return RemoteResult.Failure(RemoteFailureReason.NOT_CONFIGURED, "Supabase is not configured.")
        }
        return try {
            val res = transport.request(
                method = "PUT",
                url = "$baseUrl/auth/v1/user",
                headers = baseHeaders(accessToken),
                body = JSONObject().put("password", newPassword).toString()
            )
            if (res.statusCode in 200..299) RemoteResult.Success(Unit) else mapFailure(res)
        } catch (e: IOException) {
            RemoteResult.Failure(RemoteFailureReason.OFFLINE, e.message ?: "Network unreachable.")
        }
    }


    override suspend fun claimInviteAndResolveHousehold(
        accessToken: String,
        userId: String,
        inviteCode: String
    ): RemoteResult<String> {
        if (!isConfigured) {
            return RemoteResult.Failure(RemoteFailureReason.NOT_CONFIGURED, "Supabase is not configured.")
        }
        return try {
            val res = transport.request(
                method = "POST",
                url = "$baseUrl/rest/v1/rpc/claim_household_invite",
                headers = baseHeaders(accessToken),
                body = JSONObject().put("p_code", inviteCode.trim()).toString()
            )
            if (res.statusCode !in 200..299) return mapFailure(res)
            val householdId = res.body.trim().trim('"')
            RemoteResult.Success(householdId)
        } catch (e: IOException) {
            RemoteResult.Failure(RemoteFailureReason.OFFLINE, e.message ?: "Network unreachable.")
        }
    }


    override suspend fun fetchHouseholdMetadata(
        accessToken: String,
        userId: String,
        householdId: String,
        includeRentStatuses: Boolean,
        includeSettlements: Boolean
    ): RemoteResult<HouseholdLedgerSnapshot> = fetchHouseholdInternal(
        accessToken = accessToken,
        userId = userId,
        householdId = householdId,
        includeAllExpenses = false,
        includeRentStatuses = includeRentStatuses,
        includeSettlements = includeSettlements
    )

    override suspend fun fetchHouseholdLedger(
        accessToken: String,
        userId: String,
        householdId: String
    ): RemoteResult<HouseholdLedgerSnapshot> = fetchHouseholdInternal(
        accessToken = accessToken,
        userId = userId,
        householdId = householdId,
        includeAllExpenses = true,
        includeRentStatuses = true,
        includeSettlements = true
    )

    private suspend fun fetchHouseholdInternal(
        accessToken: String,
        userId: String,
        householdId: String,
        includeAllExpenses: Boolean,
        includeRentStatuses: Boolean,
        includeSettlements: Boolean
    ): RemoteResult<HouseholdLedgerSnapshot> {
        if (!isConfigured) {
            return RemoteResult.Failure(
                RemoteFailureReason.NOT_CONFIGURED,
                "Supabase URL and anon key are not configured."
            )
        }
        return try {
            val hhRes = transport.request(
                "GET",
                "$baseUrl/rest/v1/households?id=eq.$householdId&select=*&limit=1",
                baseHeaders(accessToken)
            )
            if (hhRes.statusCode !in 200..299) return mapFailure(hhRes)
            val hhArr = JSONArray(hhRes.body)
            if (hhArr.length() == 0) {
                return RemoteResult.Failure(RemoteFailureReason.FORBIDDEN, "Household not found or access denied.")
            }
            val hhJson = hhArr.getJSONObject(0)
            val household = HouseholdConfig(
                id = hhJson.getString("id"),
                name = hhJson.getString("name"),
                currency = hhJson.optString("currency", HouseholdDefaults.CURRENCY),
                timezone = hhJson.optString("timezone", HouseholdDefaults.TIMEZONE),
                memberCapacity = hhJson.optInt("member_capacity", HouseholdDefaults.HOUSEHOLD_CAPACITY),
                monthlyRentPerPersonPaise = hhJson.optLong(
                    "monthly_rent_per_person_paise",
                    HouseholdDefaults.MONTHLY_RENT_PER_PERSON_PAISE
                ),
                monthlyRentTotalPaise = hhJson.optLong(
                    "monthly_rent_total_paise",
                    HouseholdDefaults.MONTHLY_RENT_TOTAL_PAISE
                )
            )

            val memRes = transport.request(
                "GET",
                "$baseUrl/rest/v1/memberships?household_id=eq.$householdId&select=user_id,sort_order&order=sort_order.asc",
                baseHeaders(accessToken)
            )
            if (memRes.statusCode !in 200..299) return mapFailure(memRes)
            val profRes = transport.request(
                "GET",
                "$baseUrl/rest/v1/profiles?select=user_id,display_name,email",
                baseHeaders(accessToken)
            )
            if (profRes.statusCode !in 200..299) return mapFailure(profRes)
            val payRes = transport.request(
                "GET",
                "$baseUrl/rest/v1/payment_details?household_id=eq.$householdId&select=user_id,upi_id,qr_storage_path",
                baseHeaders(accessToken)
            )
            if (payRes.statusCode !in 200..299) return mapFailure(payRes)

            val profilesById = mutableMapOf<String, Pair<String, String>>()
            val profArr = JSONArray(profRes.body)
            for (i in 0 until profArr.length()) {
                val p = profArr.getJSONObject(i)
                profilesById[p.getString("user_id")] =
                    p.getString("display_name") to p.optString("email", "")
            }

            val paymentById = mutableMapOf<String, Pair<String?, String?>>()
            val payArr = JSONArray(payRes.body)
            for (i in 0 until payArr.length()) {
                val pd = payArr.getJSONObject(i)
                paymentById[pd.getString("user_id")] =
                    pd.optString("upi_id").takeIf { it.isNotBlank() && it != "null" } to
                        pd.optString("qr_storage_path").takeIf { it.isNotBlank() && it != "null" }
            }

            val members = buildList {
                val memArr = JSONArray(memRes.body)
                for (i in 0 until memArr.length()) {
                    val m = memArr.getJSONObject(i)
                    val uid = m.getString("user_id")
                    val (name, email) = profilesById[uid] ?: ("Member" to "")
                    val (upi, qr) = paymentById[uid] ?: (null to null)
                    add(
                        Member(
                            id = uid,
                            householdId = householdId,
                            displayName = name,
                            contact = email,
                            sortOrder = m.getInt("sort_order"),
                            isSignedInUser = uid == userId,
                            upiId = upi,
                            qrStoragePath = qr
                        )
                    )
                }
            }
            val signedInMember = members.firstOrNull { it.id == userId }
                ?: return RemoteResult.Failure(RemoteFailureReason.FORBIDDEN, "Signed-in user is not in household.")

            val expenses = if (includeAllExpenses) {
                val expRes = transport.request(
                    "GET",
                    "$baseUrl/rest/v1/expenses?household_id=eq.$householdId&deleted_at=is.null&select=*,expense_shares(*),expense_edit_history(*)&order=purchase_date.desc,created_at.desc",
                    baseHeaders(accessToken)
                )
                if (expRes.statusCode !in 200..299) return mapFailure(expRes)
                parseExpenses(JSONArray(expRes.body))
            } else {
                emptyList()
            }

            val repayments = if (includeSettlements) {
                val setRes = transport.request(
                    "GET",
                    "$baseUrl/rest/v1/settlements?household_id=eq.$householdId&select=*&order=created_at.desc",
                    baseHeaders(accessToken)
                )
                if (setRes.statusCode !in 200..299) return mapFailure(setRes)
                parseSettlements(JSONArray(setRes.body))
            } else {
                emptyList()
            }

            val allRentStatuses = if (includeRentStatuses) {
                val rentRes = transport.request(
                    "GET",
                    "$baseUrl/rest/v1/monthly_rent_status?household_id=eq.$householdId&select=*",
                    baseHeaders(accessToken)
                )
                if (rentRes.statusCode !in 200..299) return mapFailure(rentRes)
                parseRentStatuses(JSONArray(rentRes.body))
            } else {
                emptyList()
            }
            val currentYm = PeriodFilter.currentYearMonth(timezoneId = household.timezone)
            val currentRent = allRentStatuses.firstOrNull {
                it.memberId == userId && it.yearMonth == currentYm
            } ?: MonthlyRentStatus(
                householdId = householdId,
                memberId = userId,
                yearMonth = currentYm,
                status = RentPaymentStatus.UNPAID,
                amountPaise = household.monthlyRentPerPersonPaise
            )

            RemoteResult.Success(
                HouseholdLedgerSnapshot(
                    household = household,
                    members = members,
                    signedInMember = signedInMember,
                    expenses = expenses,
                    repayments = repayments,
                    currentMonthRentStatus = currentRent,
                    allRentStatuses = allRentStatuses
                )
            )
        } catch (e: IOException) {
            RemoteResult.Failure(RemoteFailureReason.OFFLINE, e.message ?: "Network unreachable.")
        } catch (e: Exception) {
            RemoteResult.Failure(RemoteFailureReason.SERVER_ERROR, e.message ?: "Failed to sync household ledger.")
        }
    }

    override suspend fun fetchExpensesForDateRange(
        accessToken: String,
        householdId: String,
        startInclusiveIso: String,
        endExclusiveIso: String
    ): RemoteResult<List<ExpenseRecord>> {
        if (!isConfigured) {
            return RemoteResult.Failure(RemoteFailureReason.NOT_CONFIGURED, "Supabase is not configured.")
        }
        return try {
            val url = "$baseUrl/rest/v1/expenses?household_id=eq.$householdId" +
                "&deleted_at=is.null" +
                "&purchase_date=gte.$startInclusiveIso" +
                "&purchase_date=lt.$endExclusiveIso" +
                "&select=*,expense_shares(*),expense_edit_history(*)" +
                "&order=purchase_date.desc,created_at.desc"
            val res = transport.request("GET", url, baseHeaders(accessToken))
            if (res.statusCode !in 200..299) return mapFailure(res)
            RemoteResult.Success(parseExpenses(JSONArray(res.body)))
        } catch (e: IOException) {
            RemoteResult.Failure(RemoteFailureReason.OFFLINE, e.message ?: "Network unreachable.")
        } catch (e: Exception) {
            RemoteResult.Failure(RemoteFailureReason.SERVER_ERROR, e.message ?: "Failed to fetch period expenses.")
        }
    }

    override suspend fun pullHouseholdExpensesSince(
        accessToken: String,
        householdId: String,
        afterSeq: Long,
        limit: Int
    ): RemoteResult<ExpenseFeedPage> {
        if (!isConfigured) {
            return RemoteResult.Failure(RemoteFailureReason.NOT_CONFIGURED, "Supabase is not configured.")
        }
        return try {
            val body = JSONObject()
                .put("p_household_id", householdId)
                .put("p_after_seq", afterSeq)
                .put("p_limit", limit)
                .toString()

            val res = transport.request(
                "POST",
                "$baseUrl/rest/v1/rpc/pull_household_expenses_since",
                baseHeaders(accessToken),
                body
            )
            if (res.statusCode !in 200..299) return mapFailure(res)
            val obj = JSONObject(res.body)
            val items = parseExpenses(obj.optJSONArray("items") ?: JSONArray())
            val nextCursor = obj.optLong("next_cursor", afterSeq)
            val hasMore = obj.optBoolean("has_more", false)
            RemoteResult.Success(ExpenseFeedPage(items = items, nextCursor = nextCursor, hasMore = hasMore))
        } catch (e: IOException) {
            RemoteResult.Failure(RemoteFailureReason.OFFLINE, e.message ?: "Network unreachable.")
        } catch (e: Exception) {
            RemoteResult.Failure(RemoteFailureReason.SERVER_ERROR, e.message ?: "Failed to pull expense feed.")
        }
    }

    override suspend fun createExpenseAtomic(accessToken: String, expense: ExpenseRecord): RemoteResult<ExpenseRecord> {
        if (!isConfigured) {
            return RemoteResult.Failure(RemoteFailureReason.NOT_CONFIGURED, "Supabase is not configured.")
        }
        return try {
            val sharesJson = JSONArray().apply {
                expense.participantShares.forEach { (uid, share) ->
                    put(JSONObject().put("user_id", uid).put("share_paise", share))
                }
            }
            val payersArr = JSONArray(encodePayerContributionsJson(expense.effectivePayerContributions()))
            val detailsObj = expense.splitDetails?.let { JSONObject(encodeSplitDetailsJson(it)) } ?: JSONObject.NULL
            val fullBody = JSONObject()
                .put("p_expense_id", expense.id)
                .put("p_household_id", expense.householdId)
                .put("p_client_operation_id", expense.clientOperationId)
                .put("p_description", expense.description)
                .put("p_amount_paise", expense.amountPaise)
                .put("p_payer_user_id", expense.payerId)
                .put("p_purchase_date", expense.purchaseDateIso)
                .put("p_shares", sharesJson)
                .put("p_split_mode", expense.splitMode.name)
                .put("p_payer_contributions", payersArr)
                .put("p_split_details", detailsObj)
                .put("p_category", expense.category)
                .put("p_merchant", expense.merchant ?: JSONObject.NULL)
                .put("p_notes", expense.notes ?: JSONObject.NULL)
                .toString()

            var res = transport.request(
                "POST",
                "$baseUrl/rest/v1/rpc/create_expense_atomic",
                baseHeaders(accessToken),
                fullBody
            )
            if (res.statusCode == 404 && res.body.contains("PGRST202") &&
                expense.splitMode == SplitMode.EQUAL &&
                expense.payerContributions.size <= 1
            ) {
                val legacyBody = JSONObject()
                    .put("p_expense_id", expense.id)
                    .put("p_household_id", expense.householdId)
                    .put("p_client_operation_id", expense.clientOperationId)
                    .put("p_description", expense.description)
                    .put("p_amount_paise", expense.amountPaise)
                    .put("p_payer_user_id", expense.payerId)
                    .put("p_purchase_date", expense.purchaseDateIso)
                    .put("p_shares", sharesJson)
                    .toString()
                res = transport.request(
                    "POST",
                    "$baseUrl/rest/v1/rpc/create_expense_atomic",
                    baseHeaders(accessToken),
                    legacyBody
                )
            }
            if (res.statusCode !in 200..299) return mapFailure(res)
            val trimmed = res.body.trim()
            val committed = if (trimmed.startsWith("{")) {
                parseExpenseObject(JSONObject(trimmed))
            } else {
                // Compatibility fallback if backend RPC still returns bare UUID string
                expense.copy(syncStatus = SyncStatus.SYNCED)
            }
            RemoteResult.Success(committed)
        } catch (e: IOException) {
            RemoteResult.Failure(RemoteFailureReason.OFFLINE, e.message ?: "Network unreachable.")
        }
    }


    override suspend fun editExpenseAtomic(
        accessToken: String,
        expense: ExpenseRecord,
        expectedVersion: Int
    ): RemoteResult<Int> {
        if (!isConfigured) {
            return RemoteResult.Failure(RemoteFailureReason.NOT_CONFIGURED, "Supabase is not configured.")
        }
        return try {
            val sharesJson = JSONArray().apply {
                expense.participantShares.forEach { (uid, share) ->
                    put(JSONObject().put("user_id", uid).put("share_paise", share))
                }
            }
            val payersArr = JSONArray(encodePayerContributionsJson(expense.effectivePayerContributions()))
            val detailsObj = expense.splitDetails?.let { JSONObject(encodeSplitDetailsJson(it)) } ?: JSONObject.NULL
            val fullBody = JSONObject()
                .put("p_expense_id", expense.id)
                .put("p_expected_version", expectedVersion)
                .put("p_description", expense.description)
                .put("p_amount_paise", expense.amountPaise)
                .put("p_payer_user_id", expense.payerId)
                .put("p_purchase_date", expense.purchaseDateIso)
                .put("p_shares", sharesJson)
                .put("p_split_mode", expense.splitMode.name)
                .put("p_payer_contributions", payersArr)
                .put("p_split_details", detailsObj)
                .put("p_category", expense.category)
                .put("p_merchant", expense.merchant ?: JSONObject.NULL)
                .put("p_notes", expense.notes ?: JSONObject.NULL)
                .toString()
            var res = transport.request(
                "POST",
                "$baseUrl/rest/v1/rpc/edit_expense_atomic",
                baseHeaders(accessToken),
                fullBody
            )
            if (res.statusCode == 404 && res.body.contains("PGRST202") &&
                expense.splitMode == SplitMode.EQUAL &&
                expense.payerContributions.size <= 1
            ) {
                val legacyBody = JSONObject()
                    .put("p_expense_id", expense.id)
                    .put("p_expected_version", expectedVersion)
                    .put("p_description", expense.description)
                    .put("p_amount_paise", expense.amountPaise)
                    .put("p_payer_user_id", expense.payerId)
                    .put("p_purchase_date", expense.purchaseDateIso)
                    .put("p_shares", sharesJson)
                    .toString()
                res = transport.request(
                    "POST",
                    "$baseUrl/rest/v1/rpc/edit_expense_atomic",
                    baseHeaders(accessToken),
                    legacyBody
                )
            }
            if (res.statusCode in 200..299) {
                val version = res.body.trim().toIntOrNull() ?: (expectedVersion + 1)
                RemoteResult.Success(version)
            } else {
                mapFailure(res)
            }
        } catch (e: IOException) {
            RemoteResult.Failure(RemoteFailureReason.OFFLINE, e.message ?: "Network unreachable.")
        }
    }


    override suspend fun reportSettlementAtomic(accessToken: String, repayment: RepaymentRecord): RemoteResult<Unit> {
        if (!isConfigured) {
            return RemoteResult.Failure(RemoteFailureReason.NOT_CONFIGURED, "Supabase is not configured.")
        }
        return try {
            val body = JSONObject()
                .put("p_settlement_id", repayment.id)
                .put("p_household_id", repayment.householdId)
                .put("p_client_operation_id", repayment.clientOperationId)
                .put("p_to_user_id", repayment.toMemberId)
                .put("p_amount_paise", repayment.amountPaise)
                .put("p_external_reference", repayment.externalReference ?: JSONObject.NULL)
                .put("p_payment_provider", repayment.paymentProvider.name)
                .toString()
            var res = transport.request(
                "POST",
                "$baseUrl/rest/v1/rpc/report_settlement_atomic",
                baseHeaders(accessToken),
                body
            )
            if (res.statusCode == 404 && res.body.contains("PGRST202") &&
                repayment.paymentProvider == PaymentProvider.UPI_MANUAL
            ) {
                val legacyBody = JSONObject()
                    .put("p_settlement_id", repayment.id)
                    .put("p_household_id", repayment.householdId)
                    .put("p_client_operation_id", repayment.clientOperationId)
                    .put("p_to_user_id", repayment.toMemberId)
                    .put("p_amount_paise", repayment.amountPaise)
                    .put("p_external_reference", repayment.externalReference ?: JSONObject.NULL)
                    .toString()
                res = transport.request(
                    "POST",
                    "$baseUrl/rest/v1/rpc/report_settlement_atomic",
                    baseHeaders(accessToken),
                    legacyBody
                )
            }
            if (res.statusCode in 200..299) RemoteResult.Success(Unit) else mapFailure(res)
        } catch (e: IOException) {
            RemoteResult.Failure(RemoteFailureReason.OFFLINE, e.message ?: "Network unreachable.")
        }
    }


    override suspend fun confirmSettlementAtomic(
        accessToken: String,
        settlementId: String,
        received: Boolean
    ): RemoteResult<RepaymentConfirmationStatus> {
        if (!isConfigured) {
            return RemoteResult.Failure(RemoteFailureReason.NOT_CONFIGURED, "Supabase is not configured.")
        }
        return try {
            val body = JSONObject()
                .put("p_settlement_id", settlementId)
                .put("p_received", received)
                .toString()
            val res = transport.request(
                "POST",
                "$baseUrl/rest/v1/rpc/confirm_settlement_atomic",
                baseHeaders(accessToken),
                body
            )
            if (res.statusCode !in 200..299) return mapFailure(res)
            val statusStr = res.body.trim().trim('"')
            val status = runCatching { RepaymentConfirmationStatus.valueOf(statusStr) }
                .getOrDefault(if (received) RepaymentConfirmationStatus.CONFIRMED else RepaymentConfirmationStatus.NOT_RECEIVED)
            RemoteResult.Success(status)
        } catch (e: IOException) {
            RemoteResult.Failure(RemoteFailureReason.OFFLINE, e.message ?: "Network unreachable.")
        }
    }


    override suspend fun deleteExpenseAtomic(
        accessToken: String,
        expenseId: String,
        expectedVersion: Int?
    ): RemoteResult<Unit> {
        if (!isConfigured) {
            return RemoteResult.Failure(RemoteFailureReason.NOT_CONFIGURED, "Supabase is not configured.")
        }
        return try {
            val body = JSONObject()
                .put("p_expense_id", expenseId)
                .put("p_expected_version", expectedVersion ?: JSONObject.NULL)
                .toString()
            val res = transport.request(
                "POST",
                "$baseUrl/rest/v1/rpc/delete_expense_atomic",
                baseHeaders(accessToken),
                body
            )
            if (res.statusCode in 200..299) RemoteResult.Success(Unit) else mapFailure(res)
        } catch (e: IOException) {
            RemoteResult.Failure(RemoteFailureReason.OFFLINE, e.message ?: "Network unreachable.")
        }
    }

    override suspend fun upsertRentStatus(accessToken: String, rentStatus: MonthlyRentStatus): RemoteResult<Unit> {
        if (!isConfigured) {
            return RemoteResult.Failure(RemoteFailureReason.NOT_CONFIGURED, "Supabase is not configured.")
        }
        return try {
            val body = JSONObject()
                .put("household_id", rentStatus.householdId)
                .put("user_id", rentStatus.memberId)
                .put("year_month", rentStatus.yearMonth)
                .put("status", rentStatus.status.name)
                .put("amount_paise", rentStatus.amountPaise)
                .put("paid_at", rentStatus.paidAtMillis?.let { Instant.ofEpochMilli(it).toString() } ?: JSONObject.NULL)
                .put("popup_dismissed", rentStatus.popupDismissed)
                .toString()
            val res = transport.request(
                "POST",
                "$baseUrl/rest/v1/monthly_rent_status?on_conflict=household_id,user_id,year_month",
                baseHeaders(accessToken, mapOf("Prefer" to "resolution=merge-duplicates")),
                body
            )
            if (res.statusCode in 200..299) RemoteResult.Success(Unit) else mapFailure(res)
        } catch (e: IOException) {
            RemoteResult.Failure(RemoteFailureReason.OFFLINE, e.message ?: "Network unreachable.")
        }
    }


    override suspend fun upsertPaymentDetails(
        accessToken: String,
        userId: String,
        householdId: String,
        upiId: String?,
        qrStoragePath: String?
    ): RemoteResult<Unit> {
        if (!isConfigured) {
            return RemoteResult.Failure(RemoteFailureReason.NOT_CONFIGURED, "Supabase is not configured.")
        }
        return try {
            val body = JSONObject()
                .put("user_id", userId)
                .put("household_id", householdId)
                .put("upi_id", upiId ?: JSONObject.NULL)
                .put("qr_storage_path", qrStoragePath ?: JSONObject.NULL)
                .toString()
            val res = transport.request(
                "POST",
                "$baseUrl/rest/v1/payment_details?on_conflict=user_id",
                baseHeaders(accessToken, mapOf("Prefer" to "resolution=merge-duplicates")),
                body
            )
            if (res.statusCode in 200..299) RemoteResult.Success(Unit) else mapFailure(res)
        } catch (e: IOException) {
            RemoteResult.Failure(RemoteFailureReason.OFFLINE, e.message ?: "Network unreachable.")
        }
    }


    private fun parseExpenses(arr: JSONArray): List<ExpenseRecord> = buildList {
        for (i in 0 until arr.length()) {
            add(parseExpenseObject(arr.getJSONObject(i)))
        }
    }

    private fun parseExpenseObject(obj: JSONObject): ExpenseRecord {
        val sharesArr = obj.optJSONArray("shares")
            ?: obj.optJSONArray("expense_shares")
            ?: JSONArray()
        val shares = buildMap {
            for (j in 0 until sharesArr.length()) {
                val s = sharesArr.getJSONObject(j)
                put(s.getString("user_id"), s.getLong("share_paise"))
            }
        }
        val historyArr = obj.optJSONArray("expense_edit_history") ?: JSONArray()
        val history = buildList {
            for (j in 0 until historyArr.length()) {
                val h = historyArr.getJSONObject(j)
                val prevSharesArr = h.optJSONArray("previous_shares_json") ?: JSONArray()
                val prevShares = buildMap {
                    for (k in 0 until prevSharesArr.length()) {
                        val ps = prevSharesArr.getJSONObject(k)
                        put(ps.getString("user_id"), ps.getLong("share_paise"))
                    }
                }
                add(
                    ExpenseEditRecord(
                        id = h.getString("id"),
                        editedByUserId = h.getString("edited_by_user_id"),
                        previousVersion = h.getInt("previous_version"),
                        previousDescription = h.getString("previous_description"),
                        previousAmountPaise = h.getLong("previous_amount_paise"),
                        previousPayerId = h.getString("previous_payer_user_id"),
                        previousPurchaseDateIso = h.getString("previous_purchase_date"),
                        previousShares = prevShares,
                        editedAtMillis = parseIsoMillis(h.getString("edited_at"))
                    )
                )
            }
        }.sortedByDescending { it.previousVersion }

        val rawPayers = obj.opt("payer_contributions_json")?.toString().orEmpty()
        val payerContributions = decodePayerContributionsJson(rawPayers)
        val rawSplitDetails = obj.opt("split_details_json")?.toString()
        val splitDetails = rawSplitDetails?.let(::decodeSplitDetailsJson)
        val splitMode = runCatching {
            SplitMode.valueOf(obj.optString("split_mode", "EQUAL"))
        }.getOrDefault(SplitMode.EQUAL)

        return ExpenseRecord(
            id = obj.getString("id"),
            clientOperationId = obj.getString("client_operation_id"),
            householdId = obj.getString("household_id"),
            description = obj.getString("description"),
            amountPaise = obj.getLong("amount_paise"),
            payerId = obj.getString("payer_user_id"),
            recordedById = obj.getString("recorded_by_user_id"),
            purchaseDateIso = obj.getString("purchase_date"),
            participantShares = shares,
            payerContributions = payerContributions,
            splitMode = splitMode,
            splitDetails = splitDetails,
            category = obj.optString("category", "General").ifBlank { "General" },
            merchant = obj.optString("merchant").takeIf { it.isNotBlank() && it != "null" },
            notes = obj.optString("notes").takeIf { it.isNotBlank() && it != "null" },
            version = obj.optInt("version", 1),
            createdAtMillis = parseIsoMillis(obj.getString("created_at")),
            syncStatus = SyncStatus.SYNCED,
            editHistory = history,
            syncSeq = obj.optLong("sync_seq", 0L),
            deletedAtIso = obj.optString("deleted_at").takeIf { it.isNotBlank() && it != "null" }
        )
    }

    private fun parseSettlements(arr: JSONArray): List<RepaymentRecord> = buildList {
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            add(
                RepaymentRecord(
                    id = obj.getString("id"),
                    clientOperationId = obj.getString("client_operation_id"),
                    householdId = obj.getString("household_id"),
                    fromMemberId = obj.getString("from_user_id"),
                    toMemberId = obj.getString("to_user_id"),
                    amountPaise = obj.getLong("amount_paise"),
                    createdAtMillis = parseIsoMillis(obj.getString("created_at")),
                    paymentProvider = runCatching {
                        PaymentProvider.valueOf(obj.optString("payment_provider", "UPI_MANUAL"))
                    }.getOrDefault(PaymentProvider.UPI_MANUAL),
                    externalReference = obj.optString("external_reference").takeIf { it.isNotBlank() && it != "null" },
                    confirmationStatus = runCatching {
                        RepaymentConfirmationStatus.valueOf(obj.getString("status"))
                    }.getOrDefault(RepaymentConfirmationStatus.AWAITING_CONFIRMATION),
                    confirmedAtMillis = obj.optString("confirmed_at")
                        .takeIf { it.isNotBlank() && it != "null" }
                        ?.let(::parseIsoMillis),
                    confirmedByUserId = obj.optString("confirmed_by_user_id")
                        .takeIf { it.isNotBlank() && it != "null" },
                    syncStatus = SyncStatus.SYNCED
                )
            )
        }
    }

    private fun parseRentStatuses(arr: JSONArray): List<MonthlyRentStatus> = buildList {
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            add(
                MonthlyRentStatus(
                    householdId = obj.getString("household_id"),
                    memberId = obj.getString("user_id"),
                    yearMonth = obj.getString("year_month"),
                    status = runCatching { RentPaymentStatus.valueOf(obj.getString("status")) }
                        .getOrDefault(RentPaymentStatus.UNPAID),
                    amountPaise = obj.getLong("amount_paise"),
                    paidAtMillis = obj.optString("paid_at")
                        .takeIf { it.isNotBlank() && it != "null" }
                        ?.let(::parseIsoMillis),
                    popupDismissed = obj.optBoolean("popup_dismissed", false),
                    syncStatus = SyncStatus.SYNCED
                )
            )
        }
    }

    private fun parseIsoMillis(iso: String): Long {
        return runCatching { Instant.parse(iso).toEpochMilli() }.getOrDefault(System.currentTimeMillis())
    }

    private fun mapFailure(res: HttpResponseData): RemoteResult.Failure {
        val msg = runCatching {
            val json = JSONObject(res.body)
            json.optString("msg")
                .ifBlank { json.optString("error_description") }
                .ifBlank { json.optString("message") }
                .ifBlank { res.body }
        }.getOrDefault(res.body.ifBlank { "Request failed (${res.statusCode})" })

        val reason = when {
            msg.contains("CONFLICT:", ignoreCase = true) -> RemoteFailureReason.CONFLICT
            res.statusCode == 401 -> RemoteFailureReason.UNAUTHORIZED
            res.statusCode == 403 || msg.contains("Forbidden", ignoreCase = true) -> RemoteFailureReason.FORBIDDEN
            res.statusCode == 409 -> RemoteFailureReason.CONFLICT
            res.statusCode == 400 || res.statusCode == 422 -> RemoteFailureReason.VALIDATION_ERROR
            else -> RemoteFailureReason.SERVER_ERROR
        }
        return RemoteResult.Failure(reason, msg)
    }
}
