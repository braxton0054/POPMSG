package com.example.online.util

import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import java.io.File

/**
 * Lightweight on-device voice note recorder/player using standard Android MediaRecorder/MediaPlayer.
 * Writes AAC-LC (.m4a) clips directly into the app's private cache/voice_notes directory.
 */
class VoiceNoteRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null
    private var startedAtMs: Long = 0L

    val isRecording: Boolean get() = recorder != null

    fun start(): Result<File> = runCatching {
        cancel()
        val dir = File(context.filesDir, "voice_notes").apply { mkdirs() }
        val file = File(dir, "voice_${System.currentTimeMillis()}.m4a")
        val r = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        r.setAudioSource(MediaRecorder.AudioSource.MIC)
        r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        r.setAudioEncodingBitRate(64_000)
        r.setAudioSamplingRate(24_000)
        r.setOutputFile(file.absolutePath)
        r.prepare()
        r.start()
        recorder = r
        outputFile = file
        startedAtMs = System.currentTimeMillis()
        file
    }

    fun stop(): Result<Pair<File, Int>> = runCatching {
        val r = recorder ?: error("No active recording")
        val file = outputFile ?: error("Missing output file")
        val durationSec = (((System.currentTimeMillis() - startedAtMs) + 500L) / 1000L)
            .toInt()
            .coerceAtLeast(1)
        try {
            r.stop()
        } finally {
            runCatching { r.reset() }
            runCatching { r.release() }
            recorder = null
            outputFile = null
            startedAtMs = 0L
        }
        file to durationSec
    }

    fun cancel() {
        recorder?.let { r ->
            runCatching { r.stop() }
            runCatching { r.reset() }
            runCatching { r.release() }
        }
        outputFile?.let { runCatching { it.delete() } }
        recorder = null
        outputFile = null
        startedAtMs = 0L
    }
}

object VoiceNotePlayer {
    private var player: MediaPlayer? = null
    private var currentPath: String? = null

    fun playOrStop(
        filePath: String,
        onCompleted: () -> Unit,
        onError: (String) -> Unit
    ): Boolean {
        if (currentPath == filePath && player?.isPlaying == true) {
            stop()
            return false
        }
        stop()
        val file = File(filePath)
        if (!file.exists()) {
            onError("Voice note file is not available on this device.")
            return false
        }
        return try {
            val mp = MediaPlayer().apply {
                setDataSource(file.absolutePath)
                setOnCompletionListener {
                    stop()
                    onCompleted()
                }
                setOnErrorListener { _, _, _ ->
                    stop()
                    onError("Unable to play voice note.")
                    true
                }
                prepare()
                start()
            }
            player = mp
            currentPath = filePath
            true
        } catch (_: Exception) {
            stop()
            onError("Unable to play voice note.")
            false
        }
    }

    fun stop() {
        player?.let { mp ->
            runCatching { if (mp.isPlaying) mp.stop() }
            runCatching { mp.reset() }
            runCatching { mp.release() }
        }
        player = null
        currentPath = null
    }
}
