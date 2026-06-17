package com.remotedesktop

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class WebSocketManager(
    private val url: String,
    private val pin: String,
    private val onReady: (screenWidth: Int, screenHeight: Int) -> Unit,
    private val onAuthFail: () -> Unit,
    private val onDisconnect: (String?) -> Unit,
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private var ws: WebSocket? = null

    fun connect() {
        val request = Request.Builder().url(url).build()
        ws = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                // Authenticate immediately
                send(JSONObject().put("type", "auth").put("pin", pin))
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val json = JSONObject(text)
                when (json.optString("type")) {
                    "auth_ok" -> {
                        val w = json.optInt("width", 1920)
                        val h = json.optInt("height", 1080)
                        onReady(w, h)
                    }
                    "auth_fail" -> onAuthFail()
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                onDisconnect(t.message)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                onDisconnect(reason.ifEmpty { null })
            }
        })
    }

    fun disconnect() {
        ws?.close(1000, "User disconnected")
        ws = null
    }

    // ── Input event helpers ───────────────────────────────────────────────────

    fun sendMouseMove(nx: Float, ny: Float) =
        send(JSONObject().put("type", "mousemove").put("x", nx).put("y", ny))

    fun sendClick(nx: Float, ny: Float, button: String = "left") =
        send(JSONObject().put("type", "click").put("x", nx).put("y", ny).put("button", button))

    fun sendDoubleClick(nx: Float, ny: Float) =
        send(JSONObject().put("type", "doubleclick").put("x", nx).put("y", ny))

    fun sendRightClick(nx: Float, ny: Float) =
        send(JSONObject().put("type", "rightclick").put("x", nx).put("y", ny))

    fun sendMouseDown(nx: Float, ny: Float, button: String = "left") =
        send(JSONObject().put("type", "mousedown").put("x", nx).put("y", ny).put("button", button))

    fun sendMouseUp(nx: Float, ny: Float, button: String = "left") =
        send(JSONObject().put("type", "mouseup").put("x", nx).put("y", ny).put("button", button))

    fun sendScroll(clicks: Int) =
        send(JSONObject().put("type", "scroll").put("clicks", clicks))

    fun sendKeyPress(key: String) =
        send(JSONObject().put("type", "keypress").put("key", key))

    fun sendHotkey(vararg keys: String) =
        send(JSONObject().put("type", "hotkey").put("keys", keys.toList()))

    fun sendText(text: String) =
        send(JSONObject().put("type", "type").put("text", text))

    private fun send(json: JSONObject) {
        ws?.send(json.toString())
    }
}
