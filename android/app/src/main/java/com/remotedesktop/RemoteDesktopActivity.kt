package com.remotedesktop

import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.remotedesktop.databinding.ActivityRemoteDesktopBinding

class RemoteDesktopActivity : AppCompatActivity() {

    private lateinit var binding: ActivityRemoteDesktopBinding
    private lateinit var ws: WebSocketManager
    private lateinit var stream: MjpegStreamDecoder
    private var toolbarVisible = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityRemoteDesktopBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Full-screen immersive
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemUI()

        val host = intent.getStringExtra("host") ?: return
        val port = intent.getStringExtra("port") ?: return
        val pin  = intent.getStringExtra("pin")  ?: ""

        val wsUrl     = "ws://$host:$port/ws"
        val streamUrl = "http://$host:$port/stream?pin=$pin"

        // ── WebSocket ─────────────────────────────────────────────────────────
        ws = WebSocketManager(
            url        = wsUrl,
            pin        = pin,
            onReady    = { w, h ->
                runOnUiThread {
                    binding.tvStatus.text = "Connected  ${w}x${h}"
                    binding.remoteView.wsManager = ws
                }
            },
            onAuthFail = {
                runOnUiThread {
                    Toast.makeText(this, "Wrong PIN", Toast.LENGTH_LONG).show()
                    finish()
                }
            },
            onDisconnect = { reason ->
                runOnUiThread {
                    if (!isFinishing) {
                        val msg = reason ?: "Connection lost"
                        AlertDialog.Builder(this)
                            .setTitle("Disconnected")
                            .setMessage(msg)
                            .setPositiveButton("OK") { _, _ -> finish() }
                            .show()
                    }
                }
            },
        )
        ws.connect()

        // ── MJPEG stream ──────────────────────────────────────────────────────
        stream = MjpegStreamDecoder(
            url     = streamUrl,
            onFrame = { bmp -> runOnUiThread { binding.remoteView.updateFrame(bmp) } },
            onError = { err -> runOnUiThread { binding.tvStatus.text = "Stream: $err" } },
        )
        stream.start()

        // ── Toolbar buttons ───────────────────────────────────────────────────
        binding.btnToggleToolbar.setOnClickListener { toggleToolbar() }
        binding.btnKeyboard.setOnClickListener { showKeyboard() }
        binding.btnScrollUp.setOnClickListener { ws.sendScroll(5) }
        binding.btnScrollDown.setOnClickListener { ws.sendScroll(-5) }
        binding.btnDisconnect.setOnClickListener { confirmDisconnect() }

        // Hidden text field captures keyboard input from soft keyboard
        binding.hiddenInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                val text = binding.hiddenInput.text.toString()
                if (text.isNotEmpty()) {
                    ws.sendText(text)
                    binding.hiddenInput.setText("")
                }
                true
            } else false
        }

        binding.hiddenInput.setOnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN) {
                val key = mapKey(keyCode)
                if (key != null) {
                    ws.sendKeyPress(key)
                    return@setOnKeyListener true
                }
            }
            false
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        ws.disconnect()
        stream.stop()
    }

    // ── Toolbar toggle ────────────────────────────────────────────────────────

    private fun toggleToolbar() {
        toolbarVisible = !toolbarVisible
        val vis = if (toolbarVisible) View.VISIBLE else View.GONE
        binding.toolbar.visibility = vis
    }

    // ── Keyboard ──────────────────────────────────────────────────────────────

    private fun showKeyboard() {
        binding.hiddenInput.visibility = View.VISIBLE
        binding.hiddenInput.requestFocus()
        val imm = getSystemService(InputMethodManager::class.java)
        imm.showSoftInput(binding.hiddenInput, InputMethodManager.SHOW_FORCED)
    }

    // ── Disconnect ────────────────────────────────────────────────────────────

    private fun confirmDisconnect() {
        AlertDialog.Builder(this)
            .setTitle("Disconnect")
            .setMessage("Disconnect from remote desktop?")
            .setPositiveButton("Disconnect") { _, _ -> finish() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private fun hideSystemUI() {
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            or View.SYSTEM_UI_FLAG_FULLSCREEN
            or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        )
    }

    /** Maps Android KeyEvent keycodes to pyautogui key names. */
    private fun mapKey(keyCode: Int): String? = when (keyCode) {
        KeyEvent.KEYCODE_ENTER       -> "enter"
        KeyEvent.KEYCODE_DEL         -> "backspace"
        KeyEvent.KEYCODE_FORWARD_DEL -> "delete"
        KeyEvent.KEYCODE_TAB         -> "tab"
        KeyEvent.KEYCODE_ESCAPE      -> "escape"
        KeyEvent.KEYCODE_DPAD_UP     -> "up"
        KeyEvent.KEYCODE_DPAD_DOWN   -> "down"
        KeyEvent.KEYCODE_DPAD_LEFT   -> "left"
        KeyEvent.KEYCODE_DPAD_RIGHT  -> "right"
        KeyEvent.KEYCODE_MOVE_HOME   -> "home"
        KeyEvent.KEYCODE_MOVE_END    -> "end"
        KeyEvent.KEYCODE_PAGE_UP     -> "pageup"
        KeyEvent.KEYCODE_PAGE_DOWN   -> "pagedown"
        else -> null
    }
}
