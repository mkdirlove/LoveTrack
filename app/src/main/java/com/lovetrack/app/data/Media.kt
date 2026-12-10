package com.lovetrack.app.data

import android.content.Context
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import java.io.File

/** Largest file the free-tier storage accepts per upload. */
const val MAX_MEDIA_BYTES = 50L * 1024 * 1024

/** Copies a picked file into the app cache so it can be uploaded (or played) from a real file. */
fun copyUriToCache(ctx: Context, uri: Uri, ext: String): File {
    val out = File(ctx.cacheDir, "upload-${System.currentTimeMillis()}.$ext")
    val input = ctx.contentResolver.openInputStream(uri) ?: throw IllegalArgumentException("Can't open that file")
    input.use { source -> out.outputStream().use { source.copyTo(it) } }
    if (out.length() > MAX_MEDIA_BYTES) {
        out.delete()
        throw IllegalArgumentException("That file is larger than 50 MB")
    }
    return out
}

/** A finished voice note: the audio file and how long it runs. */
class VoiceNote(val file: File, val durationMs: Int)

/** Records a voice note with the phone's microphone, AAC in an MP4 container, up to one minute. */
class VoiceRecorder(private val ctx: Context) {
    private var recorder: MediaRecorder? = null
    private var file: File? = null
    private var startedAt = 0L

    /** Starts recording. Returns false if the microphone can't be used right now. */
    fun start(): Boolean {
        val out = File(ctx.cacheDir, "voice-${System.currentTimeMillis()}.m4a")
        val rec = (if (Build.VERSION.SDK_INT >= 31) MediaRecorder(ctx) else @Suppress("DEPRECATION") MediaRecorder())
        return try {
            rec.setAudioSource(MediaRecorder.AudioSource.MIC)
            rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            rec.setAudioEncodingBitRate(64_000)
            rec.setAudioSamplingRate(44_100)
            rec.setMaxDuration(MAX_VOICE_MS)
            rec.setOutputFile(out.absolutePath)
            rec.prepare()
            rec.start()
            recorder = rec
            file = out
            startedAt = System.currentTimeMillis()
            true
        } catch (e: Exception) {
            rec.release()
            out.delete()
            false
        }
    }

    /** Stops and returns the note, or null if it was too short to keep. */
    fun stop(): VoiceNote? {
        val rec = recorder ?: return null
        val out = file
        val duration = (System.currentTimeMillis() - startedAt).toInt()
        recorder = null
        file = null
        runCatching { rec.stop() }
        rec.release()
        if (out == null) return null
        if (duration < MIN_VOICE_MS || out.length() == 0L) {
            out.delete()
            return null
        }
        return VoiceNote(out, duration.coerceAtMost(MAX_VOICE_MS))
    }

    companion object {
        const val MAX_VOICE_MS = 60_000
        const val MIN_VOICE_MS = 800
    }
}
