package com.example.online.webrtc

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

/**
 * Speaks clear carrier-style voice prompts when an Online Call cannot reach an offline peer
 * or times out with no answer after 60 seconds.
 */
class CallVoiceAnnouncer(
    private val context: Context,
    private val scope: CoroutineScope
) {
    private val lock = Any()
    private var tts: TextToSpeech? = null
    private var speechJob: Job? = null
    private var activeUtteranceId: String? = null
    private var activeOnFinished: (() -> Unit)? = null

    fun speak(message: String, maxWaitMs: Long = 5200L, onFinished: () -> Unit) {
        stop(invokePendingCallback = false)
        val utteranceId = "popmsg_tts_${UUID.randomUUID().toString().replace("-", "").take(10)}"
        val appCtx = context.applicationContext

        synchronized(lock) {
            activeUtteranceId = utteranceId
            activeOnFinished = onFinished
        }

        // Safety timer guarantees UI always clears even if TTS engine is missing/busy
        val guardJob = scope.launch(Dispatchers.Main) {
            delay(maxWaitMs)
            completeUtterance(utteranceId)
        }
        synchronized(lock) {
            speechJob = guardJob
        }

        scope.launch(Dispatchers.Main) {
            var created: TextToSpeech? = null
            try {
                created = TextToSpeech(appCtx) { status ->
                    val currentId = synchronized(lock) { activeUtteranceId }
                    if (currentId != utteranceId) {
                        runCatching { created?.stop(); created?.shutdown() }
                        return@TextToSpeech
                    }
                    if (status != TextToSpeech.SUCCESS) {
                        playFallbackToneAndFinish(utteranceId)
                        return@TextToSpeech
                    }
                    val engine = synchronized(lock) { tts } ?: created ?: return@TextToSpeech
                    runCatching {
                        val langResult = engine.setLanguage(Locale.getDefault())
                        if (langResult == TextToSpeech.LANG_MISSING_DATA ||
                            langResult == TextToSpeech.LANG_NOT_SUPPORTED
                        ) {
                            engine.language = Locale.US
                        }
                        engine.setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                .build()
                        )
                        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                            override fun onStart(id: String?) {}
                            override fun onDone(id: String?) {
                                if (id == utteranceId) {
                                    scope.launch(Dispatchers.Main) {
                                        delay(350L)
                                        completeUtterance(utteranceId)
                                    }
                                }
                            }

                            @Deprecated("Deprecated in Java")
                            override fun onError(id: String?) {
                                if (id == utteranceId) {
                                    playFallbackToneAndFinish(utteranceId)
                                }
                            }

                            override fun onError(id: String?, errorCode: Int) {
                                if (id == utteranceId) {
                                    playFallbackToneAndFinish(utteranceId)
                                }
                            }
                        })
                        val params = Bundle().apply {
                            putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC)
                        }
                        val speakResult = engine.speak(message, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
                        if (speakResult != TextToSpeech.SUCCESS) {
                            playFallbackToneAndFinish(utteranceId)
                        }
                    }.onFailure {
                        playFallbackToneAndFinish(utteranceId)
                    }
                }
                val stillActive = synchronized(lock) {
                    if (activeUtteranceId == utteranceId) {
                        tts = created
                        true
                    } else {
                        false
                    }
                }
                if (!stillActive) {
                    runCatching { created.stop(); created.shutdown() }
                }
            } catch (_: Exception) {
                runCatching { created?.shutdown() }
                playFallbackToneAndFinish(utteranceId)
            }
        }
    }

    private fun playFallbackToneAndFinish(utteranceId: String) {
        scope.launch(Dispatchers.IO) {
            runCatching {
                val tg = ToneGenerator(AudioManager.STREAM_VOICE_CALL, 55)
                tg.startTone(ToneGenerator.TONE_PROP_BEEP2, 500)
                delay(700L)
                tg.stopTone()
                tg.release()
            }
            scope.launch(Dispatchers.Main) {
                completeUtterance(utteranceId)
            }
        }
    }

    private fun completeUtterance(utteranceId: String) {
        val callback: (() -> Unit)?
        val oldTts: TextToSpeech?
        synchronized(lock) {
            if (activeUtteranceId != utteranceId) return
            activeUtteranceId = null
            callback = activeOnFinished
            activeOnFinished = null
            speechJob?.cancel()
            speechJob = null
            oldTts = tts
            tts = null
        }
        runCatching {
            oldTts?.stop()
            oldTts?.shutdown()
        }
        callback?.invoke()
    }

    fun stop(invokePendingCallback: Boolean = false) {
        val callback: (() -> Unit)?
        val oldTts: TextToSpeech?
        synchronized(lock) {
            activeUtteranceId = null
            speechJob?.cancel()
            speechJob = null
            callback = if (invokePendingCallback) activeOnFinished else null
            activeOnFinished = null
            oldTts = tts
            tts = null
        }
        runCatching {
            oldTts?.stop()
            oldTts?.shutdown()
        }
        callback?.invoke()
    }
}
