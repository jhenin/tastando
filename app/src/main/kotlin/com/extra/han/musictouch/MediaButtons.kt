package com.extra.han.musictouch

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.view.KeyEvent

/**
 * The front buttons when Android sends them to the app that plays, rather than to the window: the
 * app holds a media session and the audio focus while it is in front.
 */
class MediaButtons(context: Context, private val log: SessionLog, onEvent: (KeyEvent) -> Unit) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
        .setOnAudioFocusChangeListener { log.line("audio focus $it") }
        .build()
    private val session = MediaSession(context, "MusicTouch").apply {
        setCallback(object : MediaSession.Callback() {
            override fun onMediaButtonEvent(intent: Intent): Boolean {
                @Suppress("DEPRECATION") val e = intent.getParcelableExtra<KeyEvent>(Intent.EXTRA_KEY_EVENT) ?: return false
                onEvent(e)
                return true
            }
        })
        val actions = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_STOP or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS
        // Always "playing": the buttons go to a session that plays.
        setPlaybackState(PlaybackState.Builder().setActions(actions).setState(PlaybackState.STATE_PLAYING, 0, 1f).build())
    }

    fun claim() { audio.requestAudioFocus(focus); session.isActive = true }
    fun release() { session.isActive = false; audio.abandonAudioFocusRequest(focus) }
    fun close() = session.release()
}
