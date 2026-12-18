package com.extra.han.musictouch.probe

import android.content.ContentValues
import android.content.Context
import android.provider.MediaStore
import android.util.Log
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Everything the probe learns, timed, to logcat (`adb logcat -s MusicTouchProbe`) and to a text
 * file in the Download folder, which the person helping can send back without a computer.
 */
class ProbeLog(context: Context, private val show: (String) -> Unit) {
    private val start = System.currentTimeMillis()
    private val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date(start))
    val fileName = "music-touch-probe-$stamp.txt"

    private val file: OutputStream? = try {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, "text/plain")
        }
        val resolver = context.contentResolver
        resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)?.let { resolver.openOutputStream(it, "wa") }
    } catch (e: Exception) {
        Log.w(TAG, "no log file", e)
        null
    }

    @Synchronized
    fun line(text: String) {
        val t = "%7.3f".format(Locale.ROOT, (System.currentTimeMillis() - start) / 1000.0)
        val line = "$t  $text"
        Log.i(TAG, text)
        try {
            file?.write((line + "\n").toByteArray())
            file?.flush()
        } catch (_: Exception) {
        }
        show(line)
    }

    fun close() = try { file?.close() } catch (_: Exception) { }

    companion object {
        const val TAG = "MusicTouchProbe"
    }
}
