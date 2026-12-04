package com.autosplit.app.data.remote

import com.autosplit.app.domain.model.ExpenseRecord
import com.autosplit.app.domain.model.SyncStatus
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SupabaseRemoteClientTest {

    @Test
    fun unconfiguredClient_failsClosedWithNotConfiguredAndNoFakeData() = runTest {
        val client = SupabaseRemoteClient(supabaseUrl = "", anonKey = "")
        assertFalse(client.isConfigured)

        val signIn = client.signInWithEmail("a@test", "secret")
        assertTrue(signIn is RemoteResult.Failure)
        assertEquals(RemoteFailureReason.NOT_CONFIGURED, (signIn as RemoteResult.Failure).reason)

        val ledger = client.fetchHouseholdLedger("tok", "u1", "hh1")
        assertTrue(ledger is RemoteResult.Failure)
        assertEquals(RemoteFailureReason.NOT_CONFIGURED, (ledger as RemoteResult.Failure).reason)
    }

    @Test
    fun confirmSettlement_mapsForbiddenWhenBackendDeniesSenderSelfConfirm() = runTest {
        val mockTransport = object : HttpTransport {
            override suspend fun request(
                method: String,
                url: String,
                headers: Map<String, String>,
                body: String?
            ): HttpResponseData {
                return HttpResponseData(
                    403,
                    """{"message":"Forbidden: only the recipient can confirm or reject receipt"}"""
                )
            }
        }
        val client = SupabaseRemoteClient(
            supabaseUrl = "https://project.supabase.co",
            anonKey = "anon-key",
            transport = mockTransport
        )
        val res = client.confirmSettlementAtomic("tok-sender", "set-1", true)
        assertTrue(res is RemoteResult.Failure)
        assertEquals(RemoteFailureReason.FORBIDDEN, (res as RemoteResult.Failure).reason)
    }

    @Test
    fun editExpense_mapsConflictOnStaleVersion() = runTest {
        val mockTransport = object : HttpTransport {
            override suspend fun request(
                method: String,
                url: String,
                headers: Map<String, String>,
                body: String?
            ): HttpResponseData {
                return HttpResponseData(
                    400,
                    """{"message":"CONFLICT: Expense was modified by another device"}"""
                )
            }
        }
        val client = SupabaseRemoteClient(
            supabaseUrl = "https://project.supabase.co",
            anonKey = "anon-key",
            transport = mockTransport
        )
        val exp = ExpenseRecord(
            id = "e1",
            clientOperationId = "op1",
            householdId = "h1",
            description = "Milk",
            amountPaise = 1500L,
            payerId = "u1",
            recordedById = "u1",
            purchaseDateIso = "2026-12-04",
            participantShares = mapOf("u1" to 500L, "u2" to 500L, "u3" to 500L),
            createdAtMillis = 1000L,
            syncStatus = SyncStatus.WAITING_TO_SYNC
        )
        val res = client.editExpenseAtomic("tok", exp, expectedVersion = 1)
        assertTrue(res is RemoteResult.Failure)
        assertEquals(RemoteFailureReason.CONFLICT, (res as RemoteResult.Failure).reason)
    }

    @Test
    fun createExpenseAtomic_parsesJsonbRecordWithSyncSeqAndShares() = runTest {
        val mockTransport = object : HttpTransport {
            override suspend fun request(method: String, url: String, headers: Map<String, String>, body: String?): HttpResponseData {
                return HttpResponseData(
                    200,
                    """
                    {
                      "id": "e1",
                      "household_id": "h1",
                      "client_operation_id": "op1",
                      "description": "Milk",
                      "amount_paise": 1500,
                      "payer_user_id": "u1",
                      "recorded_by_user_id": "u1",
                      "purchase_date": "2026-12-04",
                      "version": 1,
                      "sync_seq": 42,
                      "created_at": "2026-12-04T06:00:00Z",
                      "shares": [
                        {"user_id": "u1", "share_paise": 500},
                        {"user_id": "u2", "share_paise": 500},
                        {"user_id": "u3", "share_paise": 500}
                      ]
                    }
                    """.trimIndent()
                )
            }
        }
        val client = SupabaseRemoteClient("https://project.supabase.co", "anon-key", mockTransport)
        val exp = ExpenseRecord(
            id = "e1",
            clientOperationId = "op1",
            householdId = "h1",
            description = "Milk",
            amountPaise = 1500L,
            payerId = "u1",
            recordedById = "u1",
            purchaseDateIso = "2026-12-04",
            participantShares = mapOf("u1" to 500L, "u2" to 500L, "u3" to 500L),
            createdAtMillis = 1000L,
            syncStatus = SyncStatus.WAITING_TO_SYNC
        )
        val res = client.createExpenseAtomic("tok", exp)
        assertTrue(res is RemoteResult.Success)
        val committed = (res as RemoteResult.Success).value
        assertEquals(42L, committed.syncSeq)
        assertEquals(SyncStatus.SYNCED, committed.syncStatus)
        assertEquals(3, committed.participantShares.size)
    }

    @Test
    fun pullHouseholdExpensesSince_parsesCursorPageAndMapsValidationErrors() = runTest {
        val mockTransport = object : HttpTransport {
            override suspend fun request(method: String, url: String, headers: Map<String, String>, body: String?): HttpResponseData {
                return if (url.contains("pull_household_expenses_since")) {
                    HttpResponseData(
                        200,
                        """
                        {
                          "items": [
                            {
                              "id": "e9",
                              "household_id": "h1",
                              "client_operation_id": "op9",
                              "description": "Rice",
                              "amount_paise": 10000,
                              "payer_user_id": "u1",
                              "recorded_by_user_id": "u2",
                              "purchase_date": "2026-12-04",
                              "version": 1,
                              "sync_seq": 9,
                              "created_at": "2026-12-04T07:00:00Z",
                              "expense_shares": [
                                {"user_id": "u1", "share_paise": 3334},
                                {"user_id": "u2", "share_paise": 3333},
                                {"user_id": "u3", "share_paise": 3333}
                              ],
                              "expense_edit_history": []
                            }
                          ],
                          "next_cursor": 9,
                          "has_more": false
                        }
                        """.trimIndent()
                    )
                } else {
                    HttpResponseData(400, """{"message":"Share total does not equal expense amount"}""")
                }
            }
        }
        val client = SupabaseRemoteClient("https://project.supabase.co", "anon-key", mockTransport)
        val pageRes = client.pullHouseholdExpensesSince("tok", "h1", afterSeq = 5L, limit = 50)
        assertTrue(pageRes is RemoteResult.Success)
        val page = (pageRes as RemoteResult.Success).value
        assertEquals(9L, page.nextCursor)
        assertFalse(page.hasMore)
        assertEquals(1, page.items.size)
        assertEquals(3334L, page.items.single().participantShares["u1"])

        val invalidExp = page.items.single()
        val valRes = client.createExpenseAtomic("tok", invalidExp)
        assertTrue(valRes is RemoteResult.Failure)
        assertEquals(RemoteFailureReason.VALIDATION_ERROR, (valRes as RemoteResult.Failure).reason)
    }

    @Test
    fun homeDayFetch_and_deleteExpenseAtomic_useExactDateRangeAndSkipRent() = runTest {
        val requestedUrls = mutableListOf<String>()
        val mockTransport = object : HttpTransport {
            override suspend fun request(method: String, url: String, headers: Map<String, String>, body: String?): HttpResponseData {
                requestedUrls.add("$method $url")
                return when {
                    url.contains("/rest/v1/households") -> HttpResponseData(200, """[{"id":"h1","name":"Flat","currency":"INR","timezone":"Asia/Kolkata","member_capacity":3,"monthly_rent_per_person_paise":550000,"monthly_rent_total_paise":1650000}]""")
                    url.contains("/rest/v1/memberships") -> HttpResponseData(200, """[{"user_id":"u1","sort_order":0}]""")
                    url.contains("/rest/v1/profiles") -> HttpResponseData(200, """[{"user_id":"u1","display_name":"You","email":"u1@split.com"}]""")
                    url.contains("/rest/v1/payment_details") -> HttpResponseData(200, """[]""")
                    url.contains("/rest/v1/expenses") -> HttpResponseData(200, """[]""")
                    url.contains("/rest/v1/rpc/delete_expense_atomic") -> HttpResponseData(200, """{"id":"e1","deleted_at":"2026-12-04T10:00:00Z"}""")
                    else -> HttpResponseData(500, "{}")
                }
            }
        }
        val client = SupabaseRemoteClient("https://project.supabase.co", "anon-key", mockTransport)
        val metaRes = client.fetchHouseholdMetadata("tok", "u1", "h1", includeRentStatuses = false, includeSettlements = false)
        assertTrue(metaRes is RemoteResult.Success)
        assertTrue(requestedUrls.none { it.contains("monthly_rent_status") })
        assertTrue(requestedUrls.none { it.contains("settlements") })

        val dayRes = client.fetchExpensesForDateRange("tok", "h1", "2026-12-04", "2026-12-05")
        assertTrue(dayRes is RemoteResult.Success)
        val expQuery = requestedUrls.last()
        assertTrue(expQuery.contains("purchase_date=gte.2026-12-04"))
        assertTrue(expQuery.contains("purchase_date=lt.2026-12-05"))
        assertTrue(expQuery.contains("deleted_at=is.null"))

        val delRes = client.deleteExpenseAtomic("tok", "e1", expectedVersion = 2)
        assertTrue(delRes is RemoteResult.Success)
        assertTrue(requestedUrls.last().contains("rpc/delete_expense_atomic"))
    }
}
