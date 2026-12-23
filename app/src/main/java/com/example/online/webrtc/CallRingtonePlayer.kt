package com.example.online.webrtc

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Plays the device's real default system ringtone (and vibration) for incoming Online Calls,
 * and standard ringback tone for outgoing calls.
 */
class CallRingtonePlayer(
    private val context: Context,
    private val scope: CoroutineScope
) {
    private val lock = Any()
    private var activeRingtone: Ringtone? = null
    private var toneGenerator: ToneGenerator? = null
    private var toneJob: Job? = null

    fun startIncomingRingtone() {
        stop()
        val appCtx = context.applicationContext
        val am = appCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val ringerMode = am?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL
        if (ringerMode == AudioManager.RINGER_MODE_SILENT) return

        if (ringerMode == AudioManager.RINGER_MODE_NORMAL) {
            runCatching {
                val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                if (uri != null) {
                    val ringtone = RingtoneManager.getRingtone(appCtx, uri)
                    if (ringtone != null) {
                        ringtone.audioAttributes = AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                            ringtone.isLooping = true
                        }
                        synchronized(lock) {
                            activeRingtone = ringtone
                        }
                        ringtone.play()
                        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
                            toneJob = scope.launch(Dispatchers.Main) {
                                while (isActive) {
                                    delay(3500L)
                                    val current = synchronized(lock) { activeRingtone } ?: break
                                    if (!current.isPlaying) {
                                        runCatching { current.play() }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        startIncomingVibration(appCtx)
    }

    fun startOutgoingRingback() {
        stop()
        toneJob = scope.launch(Dispatchers.IO) {
            val tg = runCatching {
                ToneGenerator(AudioManager.STREAM_VOICE_CALL, 48)
            }.getOrNull() ?: return@launch
            synchronized(lock) {
                toneGenerator = tg
            }
            try {
                while (isActive) {
                    tg.startTone(ToneGenerator.TONE_SUP_RINGTONE, 1800)
                    delay(4000L)
                }
            } catch (_: Exception) {
            }
        }
    }

    fun stop() {
        toneJob?.cancel()
        toneJob = null
        synchronized(lock) {
            runCatching { activeRingtone?.stop() }
            activeRingtone = null
            runCatching {
                toneGenerator?.stopTone()
                toneGenerator?.release()
            }
            toneGenerator = null
        }
        stopVibration(context.applicationContext)
    }

    @Suppress("DEPRECATION")
    private fun startIncomingVibration(appCtx: Context) {
        runCatching {
            val pattern = longArrayOf(0L, 700L, 900L)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = appCtx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator?.vibrate(VibrationEffect.createWaveform(pattern, 0))
            } else {
                val v = appCtx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    v?.vibrate(VibrationEffect.createWaveform(pattern, 0))
                } else {
                    v?.vibrate(pattern, 0)
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun stopVibration(appCtx: Context) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = appCtx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator?.cancel()
            } else {
                val v = appCtx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                v?.cancel()
            }
        }
    }
}
