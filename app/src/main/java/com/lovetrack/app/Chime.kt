package com.lovetrack.app

import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper

/** Short two-note chime for "thinking of you". Uses the system tone generator, so no audio files are bundled. */
object Chime {
    private val handler = Handler(Looper.getMainLooper())

    fun play() {
        try {
            val tone = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 90)
            tone.startTone(ToneGenerator.TONE_PROP_BEEP, 180)
            handler.postDelayed({ tone.startTone(ToneGenerator.TONE_PROP_ACK, 260) }, 220)
            handler.postDelayed({ tone.release() }, 800)
        } catch (e: RuntimeException) {
            // No audio output available; the heart animation still shows.
        }
    }
}
