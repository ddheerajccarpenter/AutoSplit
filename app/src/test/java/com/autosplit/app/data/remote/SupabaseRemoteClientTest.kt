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
}
