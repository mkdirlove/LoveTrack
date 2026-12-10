package com.lovetrack.app.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicInteger

/**
 * Supabase Realtime over WebSocket (Phoenix channel protocol, v1).
 *
 * Delivers partner location updates (`members` rows) and new route points (`track_points`)
 * as soon as they're written. Row Level Security still applies, so only this pair's rows arrive.
 * Reconnects automatically, and refreshes the connection before the access token expires.
 */
class RealtimeClient(
    private val scope: CoroutineScope,
    private val projectUrl: String,
    private val anonKey: String,
    private val pairCode: String,
    private val tokenProvider: suspend () -> String,
    private val onMemberChange: (JSONObject) -> Unit,
    private val onTrackInsert: (JSONObject) -> Unit,
    private val onPingInsert: (JSONObject) -> Unit,
) {
    private val http = OkHttpClient()
    private val refs = AtomicInteger(1)
    private val topic = "realtime:lovetrack-$pairCode"
    private var loop: Job? = null

    fun start() {
        if (loop != null) return
        loop = scope.launch {
            while (isActive) {
                runSession()
                delay(RECONNECT_DELAY_MS)
            }
        }
    }

    fun stop() {
        loop?.cancel()
        loop = null
    }

    private suspend fun runSession() {
        val token = try {
            tokenProvider()
        } catch (e: Exception) {
            return // no session yet; the loop retries
        }

        val wsUrl = projectUrl.replaceFirst("https://", "wss://") +
            "/realtime/v1/websocket?apikey=$anonKey&vsn=1.0.0"
        val closed = CompletableDeferred<Unit>()

        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(joinMessage(token))
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handle(text)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                closed.complete(Unit)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                closed.complete(Unit)
            }
        }

        val ws = http.newWebSocket(Request.Builder().url(wsUrl).build(), listener)
        val heartbeat = scope.launch {
            while (isActive) {
                delay(HEARTBEAT_MS)
                ws.send(message("phoenix", "heartbeat", JSONObject()))
            }
        }
        // Reconnect before the access token expires (it lasts about an hour).
        val refresh = scope.launch {
            delay(REFRESH_MS)
            ws.close(1000, "refresh token")
        }

        try {
            closed.await()
        } finally {
            heartbeat.cancel()
            refresh.cancel()
            ws.close(1000, null) // also runs when the loop is stopped
        }
    }

    private fun joinMessage(token: String): String {
        val changes = JSONArray()
            .put(change("*", "members"))
            .put(change("INSERT", "track_points"))
            .put(change("INSERT", "pings"))
        val config = JSONObject()
            .put("broadcast", JSONObject().put("ack", false).put("self", false))
            .put("presence", JSONObject().put("key", ""))
            .put("postgres_changes", changes)
        val payload = JSONObject().put("config", config).put("access_token", token)
        return message(topic, "phx_join", payload)
    }

    private fun change(event: String, table: String): JSONObject =
        JSONObject()
            .put("event", event)
            .put("schema", "public")
            .put("table", table)
            .put("filter", "pair_code=eq.$pairCode")

    private fun message(topic: String, event: String, payload: JSONObject): String =
        JSONObject()
            .put("topic", topic)
            .put("event", event)
            .put("payload", payload)
            .put("ref", refs.getAndIncrement().toString())
            .toString()

    private fun handle(text: String) {
        val msg = runCatching { JSONObject(text) }.getOrNull() ?: return
        if (msg.optString("event") != "postgres_changes") return
        val data = msg.optJSONObject("payload")?.optJSONObject("data") ?: return
        val record = data.optJSONObject("record") ?: return
        when (data.optString("table")) {
            "members" -> onMemberChange(record)
            "track_points" -> onTrackInsert(record)
            "pings" -> onPingInsert(record)
        }
    }

    private companion object {
        const val HEARTBEAT_MS = 25_000L
        const val REFRESH_MS = 45 * 60_000L
        const val RECONNECT_DELAY_MS = 5_000L
    }
}
