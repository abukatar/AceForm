package com.example.ai

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.util.Log
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

private const val TAG = "CoachVoicePlayer"

/**
 * Speaks short, real-time coaching corrections on-device via Android TextToSpeech
 * routed over USAGE_MEDIA / STREAM_MUSIC so Media volume controls both voice cues and the chime.
 */
class CoachVoicePlayer(context: Context) {
    private val ready = AtomicBoolean(false)
    private val released = AtomicBoolean(false)
    private var tts: TextToSpeech? = null
    @Volatile
    private var pendingCue: String? = null

    private val speakParams = Bundle().apply {
        putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC)
    }

    init {
        val appContext = context.applicationContext
        runCatching {
            tts = TextToSpeech(appContext) { status ->
                if (released.get()) return@TextToSpeech
                if (status == TextToSpeech.SUCCESS) {
                    runCatching {
                        tts?.setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                .build()
                        )
                        val langResult = tts?.setLanguage(Locale.getDefault())
                        if (langResult == TextToSpeech.LANG_MISSING_DATA ||
                            langResult == TextToSpeech.LANG_NOT_SUPPORTED
                        ) {
                            tts?.setLanguage(Locale.US)
                        }
                        tts?.setSpeechRate(1.06f)
                        ready.set(true)
                        val queued = pendingCue
                        pendingCue = null
                        if (!queued.isNullOrBlank()) {
                            speak(queued, interrupt = true)
                        }
                    }.onFailure { e ->
                        Log.w(TAG, "Failed configuring TextToSpeech", e)
                    }
                } else {
                    Log.w(TAG, "TextToSpeech init failed with status=$status")
                }
            }
        }.onFailure { e ->
            Log.w(TAG, "TextToSpeech unavailable on device", e)
        }
    }

    fun speak(cue: String, interrupt: Boolean = true) {
        if (released.get() || cue.isBlank()) return
        if (!ready.get()) {
            pendingCue = cue
            return
        }
        val queueMode = if (interrupt) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        runCatching {
            tts?.speak(cue, queueMode, speakParams, "aceform_${System.nanoTime()}")
        }.onFailure { e ->
            Log.w(TAG, "Failed speaking cue", e)
        }
    }

    fun stop() {
        pendingCue = null
        if (released.get()) return
        runCatching { tts?.stop() }
    }

    fun release() {
        if (!released.compareAndSet(false, true)) return
        ready.set(false)
        pendingCue = null
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
    }
}
