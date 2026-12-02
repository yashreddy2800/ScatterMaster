package com.scattermaster.app.capture

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.SystemClock
import android.view.KeyEvent

/**
 * Automatically pauses playing music when a scatterfocus voice capture begins,
 * and cleanly resumes playback when capture finishes.
 */
class MusicFocusController(context: Context) {
    private val audioManager = context.applicationContext.getSystemService(AudioManager::class.java)
    private var focusRequest: AudioFocusRequest? = null
    private var explicitlyPausedMedia = false
    private var musicWasActiveBeforeCapture = false

    fun pauseMusicForCapture(): Boolean {
        val am = audioManager ?: return false
        musicWasActiveBeforeCapture = am.isMusicActive

        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAcceptsDelayedFocusGain(false)
            .setOnAudioFocusChangeListener { }
            .build()

        focusRequest = request
        val result = runCatching { am.requestAudioFocus(request) }.getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_FAILED)

        // Some third-party players ignore transient audio focus; send explicit MEDIA_PAUSE if still playing
        if (musicWasActiveBeforeCapture && am.isMusicActive) {
            dispatchMediaKey(am, KeyEvent.KEYCODE_MEDIA_PAUSE)
            explicitlyPausedMedia = true
        } else {
            explicitlyPausedMedia = false
        }

        return musicWasActiveBeforeCapture && result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    fun releaseAndResumeIfNeeded(shouldResume: Boolean = true) {
        val am = audioManager ?: return
        focusRequest?.let { req ->
            runCatching { am.abandonAudioFocusRequest(req) }
        }
        focusRequest = null

        if (shouldResume && explicitlyPausedMedia && !am.isMusicActive) {
            dispatchMediaKey(am, KeyEvent.KEYCODE_MEDIA_PLAY)
        }
        explicitlyPausedMedia = false
        musicWasActiveBeforeCapture = false
    }

    private fun dispatchMediaKey(am: AudioManager, keyCode: Int) {
        val eventTime = SystemClock.uptimeMillis()
        runCatching {
            am.dispatchMediaKeyEvent(KeyEvent(eventTime, eventTime, KeyEvent.ACTION_DOWN, keyCode, 0))
            am.dispatchMediaKeyEvent(KeyEvent(eventTime, eventTime, KeyEvent.ACTION_UP, keyCode, 0))
        }
    }
}
