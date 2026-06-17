package com.remotedesktop

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.remotedesktop.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val prefs by lazy { getSharedPreferences("remotedesktop", Context.MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Restore last-used values
        binding.editHost.setText(prefs.getString("host", ""))
        binding.editPort.setText(prefs.getString("port", "8080"))
        binding.editPin.setText(prefs.getString("pin", "1234"))

        binding.btnConnect.setOnClickListener { connect() }
    }

    private fun connect() {
        val host = binding.editHost.text.toString().trim()
        val port = binding.editPort.text.toString().trim()
        val pin  = binding.editPin.text.toString().trim()

        if (host.isEmpty()) {
            binding.editHost.error = "Required"
            return
        }
        if (port.isEmpty()) {
            binding.editPort.error = "Required"
            return
        }

        // Persist for next launch
        prefs.edit()
            .putString("host", host)
            .putString("port", port)
            .putString("pin", pin)
            .apply()

        val intent = Intent(this, RemoteDesktopActivity::class.java).apply {
            putExtra("host", host)
            putExtra("port", port)
            putExtra("pin", pin)
        }
        startActivity(intent)
    }
}
