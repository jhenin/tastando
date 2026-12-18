package com.extra.han.musictouch

import android.content.ContentValues
import android.content.Context
import android.provider.MediaStore
import android.util.Log
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * What the device sends and what the app does, timed, to logcat (`adb logcat -s MusicTouch`) and to
 * a text file in the Download folder, which the person helping can send back.
 */
class SessionLog(context: Context) {
    private val start = System.currentTimeMillis()
    val fileName = "music-touch-log-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date(start))}.txt"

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

    @Synchronized fun line(text: String) {
        Log.i(TAG, text)
        try {
            file?.write("%8.3f  %s\n".format(Locale.ROOT, (System.currentTimeMillis() - start) / 1000.0, text).toByteArray())
            file?.flush()
        } catch (_: Exception) {
        }
    }

    @Synchronized fun close() = try { file?.close() } catch (_: Exception) { }

    private companion object { const val TAG = "MusicTouch" }
}
