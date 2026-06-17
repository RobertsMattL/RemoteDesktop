package com.remotedesktop

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.concurrent.TimeUnit

/**
 * Connects to an MJPEG HTTP stream and decodes frames by scanning for
 * JPEG SOI (0xFF 0xD8) / EOI (0xFF 0xD9) markers in the raw byte stream.
 */
class MjpegStreamDecoder(
    private val url: String,
    private val onFrame: (Bitmap) -> Unit,
    private val onError: (String) -> Unit,
) {
    private val client = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .connectTimeout(10, TimeUnit.SECONDS)
        .build()

    @Volatile private var running = false
    private var call: Call? = null

    fun start() {
        running = true
        Thread(::streamLoop, "mjpeg-decoder").start()
    }

    fun stop() {
        running = false
        call?.cancel()
    }

    private fun streamLoop() {
        val request = Request.Builder().url(url).build()
        call = client.newCall(request)
        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    onError("HTTP ${response.code}")
                    return
                }
                val body = response.body ?: run { onError("Empty body"); return }
                parseStream(body.byteStream())
            }
        } catch (e: Exception) {
            if (running) onError(e.message ?: "Stream error")
        }
    }

    private fun parseStream(stream: InputStream) {
        val buf = ByteArray(8192)
        val frame = ByteArrayOutputStream(65536)
        var inFrame = false
        var prevByte = -1

        while (running) {
            val n = stream.read(buf)
            if (n < 0) break

            for (i in 0 until n) {
                val b = buf[i].toInt() and 0xFF

                if (!inFrame) {
                    // Look for JPEG SOI marker: FF D8
                    if (prevByte == 0xFF && b == 0xD8) {
                        inFrame = true
                        frame.reset()
                        frame.write(0xFF)
                        frame.write(0xD8)
                    }
                } else {
                    frame.write(b)
                    // Look for JPEG EOI marker: FF D9
                    if (prevByte == 0xFF && b == 0xD9) {
                        inFrame = false
                        val bytes = frame.toByteArray()
                        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        if (bmp != null) onFrame(bmp)
                    }
                }
                prevByte = b
            }
        }
    }
}
