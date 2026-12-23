package com.example.online.webrtc

import android.content.Context
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Streams WebRTC PCM call audio frames directly into a standard RIFF WAV file inside app-private storage.
 */
class CallAudioRecorder(private val context: Context) {
    private val lock = Any()

    @Volatile
    var isRecording: Boolean = false
        private set

    private var currentFile: File? = null
    private var output: BufferedOutputStream? = null
    private var sampleRate: Int = 16000
    private var channelCount: Int = 1
    private var bitsPerSample: Int = 16
    private var dataBytesWritten: Long = 0L

    fun start(): Result<File> = runCatching {
        synchronized(lock) {
            if (isRecording && currentFile != null) {
                return@runCatching currentFile!!
            }
            val dir = File(context.applicationContext.filesDir, "call_recordings").apply { mkdirs() }
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val file = File(dir, "OnlineCall_$stamp.wav")
            val stream = BufferedOutputStream(FileOutputStream(file))
            stream.write(ByteArray(44)) // Placeholder RIFF WAV header
            currentFile = file
            output = stream
            sampleRate = 16000
            channelCount = 1
            bitsPerSample = 16
            dataBytesWritten = 0L
            isRecording = true
            file
        }
    }

    fun writePcmFrame(
        samples: ByteArray,
        frameSampleRate: Int,
        frameChannelCount: Int
    ) {
        if (!isRecording || samples.isEmpty()) return
        synchronized(lock) {
            val out = output ?: return
            if (dataBytesWritten == 0L) {
                if (frameSampleRate > 0) sampleRate = frameSampleRate
                if (frameChannelCount > 0) channelCount = frameChannelCount
            }
            runCatching {
                out.write(samples)
                dataBytesWritten += samples.size
            }
        }
    }

    fun stop(): File? {
        synchronized(lock) {
            if (!isRecording && output == null) return null
            isRecording = false
            val file = currentFile
            val out = output
            output = null
            currentFile = null
            runCatching {
                out?.flush()
                out?.close()
            }
            if (file != null && file.exists()) {
                if (dataBytesWritten <= 0L) {
                    runCatching { file.delete() }
                    return null
                }
                patchWavHeader(file, sampleRate, channelCount, bitsPerSample, dataBytesWritten)
                return file
            }
            return null
        }
    }

    private fun patchWavHeader(
        file: File,
        sampleRate: Int,
        channels: Int,
        bitsPerSample: Int,
        totalAudioLen: Long
    ) {
        runCatching {
            val byteRate = sampleRate.toLong() * channels * bitsPerSample / 8L
            val blockAlign = (channels * bitsPerSample / 8).toShort()
            val totalDataLen = totalAudioLen + 36L
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
                put("RIFF".toByteArray(Charsets.US_ASCII))
                putInt(totalDataLen.toInt())
                put("WAVE".toByteArray(Charsets.US_ASCII))
                put("fmt ".toByteArray(Charsets.US_ASCII))
                putInt(16) // PCM subchunk size
                putShort(1.toShort()) // PCM linear quantization
                putShort(channels.toShort())
                putInt(sampleRate)
                putInt(byteRate.toInt())
                putShort(blockAlign)
                putShort(bitsPerSample.toShort())
                put("data".toByteArray(Charsets.US_ASCII))
                putInt(totalAudioLen.toInt())
            }.array()
            RandomAccessFile(file, "rw").use { raf ->
                raf.seek(0L)
                raf.write(header)
            }
        }
    }
}
