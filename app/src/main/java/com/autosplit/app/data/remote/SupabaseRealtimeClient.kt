package com.autosplit.app.data.remote

import com.autosplit.app.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Lightweight OkHttp WebSocket client for Supabase Realtime Phoenix channels.
 * Subscribes to household expense table changes and emits a debounce-friendly sync signal.
 */
class SupabaseRealtimeClient(
    private val supabaseUrl: String = BuildConfig.SUPABASE_URL,
    private val anonKey: String = BuildConfig.SUPABASE_ANON_KEY
) {
    private val client = OkHttpClient.Builder()
        .pingInterval(25, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _expenseEvents = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val expenseEvents: SharedFlow<String> = _expenseEvents.asSharedFlow()

    private var socket: WebSocket? = null
    private var heartbeatJob: Job? = null
    private var activeHouseholdId: String? = null
    private val refCounter = AtomicInteger(1)

    val isConfigured: Boolean
        get() = supabaseUrl.isNotBlank() && anonKey.isNotBlank()

    fun connect(householdId: String, accessToken: String) {
        if (!isConfigured || accessToken.isBlank()) return
        if (activeHouseholdId == householdId && socket != null) return

        disconnect()
        activeHouseholdId = householdId

        val baseWs = supabaseUrl.trimEnd('/')
            .replaceFirst("https://", "wss://")
            .replaceFirst("http://", "ws://")
        val wsUrl = "$baseWs/realtime/v1/websocket?apikey=$anonKey&vsn=1.0.0"

        val topic = "realtime:public:expenses:household_id=eq.$householdId"
        val req = Request.Builder().url(wsUrl).build()

        socket = client.newWebSocket(
            req,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    val joinPayload = JSONObject()
                        .put("topic", topic)
                        .put("event", "phx_join")
                        .put(
                            "payload",
                            JSONObject()
                                .put(
                                    "config",
                                    JSONObject()
                                        .put("broadcast", JSONObject().put("self", false))
                                        .put("presence", JSONObject().put("key", ""))
                                        .put(
                                            "postgres_changes",
                                            JSONArray().put(
                                                JSONObject()
                                                    .put("event", "*")
                                                    .put("schema", "public")
                                                    .put("table", "expenses")
                                                    .put("filter", "household_id=eq.$householdId")
                                            )
                                        )
                                )
                                .put("access_token", accessToken)
                        )
                        .put("ref", refCounter.getAndIncrement().toString())
                    webSocket.send(joinPayload.toString())

                    heartbeatJob?.cancel()
                    heartbeatJob = scope.launch {
                        while (isActive) {
                            delay(25_000)
                            val hb = JSONObject()
                                .put("topic", "phoenix")
                                .put("event", "heartbeat")
                                .put("payload", JSONObject())
                                .put("ref", refCounter.getAndIncrement().toString())
                            webSocket.send(hb.toString())
                        }
                    }
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    val obj = runCatching { JSONObject(text) }.getOrNull() ?: return
                    val event = obj.optString("event")
                    if (event == "postgres_changes") {
                        _expenseEvents.tryEmit(householdId)
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    heartbeatJob?.cancel()
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    heartbeatJob?.cancel()
                }
            }
        )
    }

    fun disconnect() {
        heartbeatJob?.cancel()
        heartbeatJob = null
        socket?.close(1000, "Switching household or paused")
        socket = null
        activeHouseholdId = null
    }
}
