package com.extra.han.musictouch

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.net.Uri
import android.provider.Settings
import org.musictouch.core.Words
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executor
import kotlin.concurrent.thread

/**
 * Replaces the app with the latest published version, only when asked: one press looks for it and
 * says what there is, the next one installs it. Android refuses an APK signed with another key.
 * It closes the app to replace it, and does not let it open again by itself.
 *
 * Everything but the network runs on the main thread. [say] is for what the person should hear.
 */
class Updater(
    private val activity: Activity,
    private val main: Executor,
    private val words: Words,
    private val log: SessionLog,
    private val say: (String) -> Unit,
) {
    private sealed interface State {
        data object Idle : State
        /** The next press opens Android's setting. */
        data object NeedsPermission : State
        data object Looking : State
        data class Offered(val release: Release) : State
        data object Installing : State
    }

    private var state: State = State.Idle
    @Volatile private var percent = 0
    @Volatile private var closed = false
    private val installer = activity.packageManager.packageInstaller

    /** Android's news of the installation. Success is never heard: the app is gone by then. */
    private val news = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
            log.line("update: status $status ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
            when (status) {
                PackageInstaller.STATUS_SUCCESS -> {}
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    // Android wants a confirmation after all: its own dialog, read by the screen reader.
                    @Suppress("DEPRECATION") val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                    if (confirm == null) failed("no confirmation to show") else activity.startActivity(confirm)
                }
                else -> failed("refused")
            }
        }
    }

    init {
        activity.registerReceiver(news, IntentFilter(ACTION), RECEIVER_NOT_EXPORTED_FLAG)
    }

    fun press() {
        when (val s = state) {
            State.Looking -> say(words.lookingForUpdate())
            State.Installing -> say(words.downloaded(percent))
            is State.Offered -> install(s.release)
            State.NeedsPermission -> if (activity.packageManager.canRequestPackageInstalls()) look() else {
                state = State.Idle
                activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}")))
            }
            // Asked for first, so that it is settled once, at the first try, with or without an update.
            State.Idle -> if (activity.packageManager.canRequestPackageInstalls()) look() else {
                state = State.NeedsPermission
                say(words.allowUpdates())
            }
        }
    }

    fun close() {
        closed = true
        activity.unregisterReceiver(news)
    }

    private fun look() {
        state = State.Looking
        say(words.lookingForUpdate())
        inBackground {
            val found = try {
                open("version.properties").use { c -> Release.parse(c.inputStream.use { it.readBytes() }.decodeToString()) }
            } catch (e: IOException) {
                log.line("update: $e")
                null
            }
            log.line("update: found $found")
            onMain {
                state = if (found != null && found.code > BuildConfig.VERSION_CODE) State.Offered(found) else State.Idle
                say(
                    when {
                        found == null -> words.cannotCheckUpdate()
                        state is State.Offered -> words.updateAvailable(found.name)
                        else -> words.upToDate(BuildConfig.VERSION_NAME)
                    },
                )
            }
        }
    }

    private fun install(release: Release) {
        state = State.Installing
        percent = 0
        say(words.updating())
        inBackground {
            var id = -1
            try {
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                    setAppPackageName(activity.packageName)
                    setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                }
                id = installer.createSession(params)
                installer.openSession(id).use { session ->
                    download(session)
                    log.line("update: ${release.name} downloaded, installing")
                    val answer = Intent(ACTION).setPackage(activity.packageName)
                    session.commit(PendingIntent.getBroadcast(activity, id, answer, PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT).intentSender)
                }
            } catch (e: Exception) {
                if (id != -1) runCatching { installer.abandonSession(id) }
                onMain { failed(e.toString()) }
            }
        }
    }

    private fun download(session: PackageInstaller.Session) = open("music-touch.apk").use { c ->
        val size = c.contentLengthLong
        session.openWrite("music-touch.apk", 0, size).use { out ->
            val buffer = ByteArray(1 shl 16)
            var done = 0L
            c.inputStream.use { input ->
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    if (closed) throw IOException("the app was closed")
                    out.write(buffer, 0, n)
                    done += n
                    if (size > 0) percent = (100 * done / size).toInt()
                }
            }
            if (size >= 0 && done != size) throw IOException("$done bytes of $size")
            session.fsync(out)
        }
    }

    private fun failed(why: String) {
        log.line("update: FAILED, $why")
        state = State.Idle
        say(words.updateFailed())
    }

    private fun open(file: String): Connection {
        val c = URL(BuildConfig.UPDATE_URL + file).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        c.useCaches = false
        if (c.responseCode != 200) { c.disconnect(); throw IOException("$file: answer ${c.responseCode}") }
        return Connection(c)
    }

    private class Connection(private val c: HttpURLConnection) : AutoCloseable {
        val inputStream get() = c.inputStream
        val contentLengthLong get() = c.contentLengthLong
        override fun close() = c.disconnect()
    }

    private fun inBackground(action: () -> Unit) { thread(name = "update", block = action) }

    private fun onMain(action: () -> Unit) = main.execute { if (!closed) action() }

    private companion object {
        const val ACTION = "com.extra.han.musictouch.INSTALLED"
        const val RECEIVER_NOT_EXPORTED_FLAG = 4 // Context.RECEIVER_NOT_EXPORTED, named only since Android 13
    }
}
