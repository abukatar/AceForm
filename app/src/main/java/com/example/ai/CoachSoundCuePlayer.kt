package com.example.ai

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.ToneGenerator
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

private const val TAG = "CoachSoundCuePlayer"
private const val SAMPLE_RATE = 44_100

/**
 * Synthesizes a crisp ascending coaching chime when real-time drill form locks in.
 * Routes through USAGE_MEDIA so hardware Media volume controls it predictably,
 * streams via MODE_STREAM with a silence tail to avoid buffer cutoff, and falls back
 * to ToneGenerator on STREAM_MUSIC if AudioTrack initialization fails.
 */
class CoachSoundCuePlayer {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val isPlaying = AtomicBoolean(false)

    fun playGoodFormChime() {
        playChimeNotes(
            notesHz = doubleArrayOf(523.25, 659.25, 783.99),
            noteDurSec = 0.115
        )
    }

    fun playSetCompleteChime() {
        // Distinct 4-note ascending celebratory fanfare: C5 -> E5 -> G5 -> C6
        playChimeNotes(
            notesHz = doubleArrayOf(523.25, 659.25, 783.99, 1046.50),
            noteDurSec = 0.145
        )
    }

    private fun playChimeNotes(notesHz: DoubleArray, noteDurSec: Double) {
        if (!isPlaying.compareAndSet(false, true)) return
        scope.launch {
            try {
                playSynthesizedTriad(notesHz = notesHz, noteDurSec = noteDurSec)
            } catch (e: Exception) {
                Log.w(TAG, "AudioTrack chime failed, trying ToneGenerator fallback", e)
                playToneFallback()
            } finally {
                isPlaying.set(false)
            }
        }
    }

    private fun playSynthesizedTriad(notesHz: DoubleArray, noteDurSec: Double) {
        // Ascending bright bell notes + 140ms silence tail for clean DMA flush
        val overlapSec = 0.025
        val soundSec = noteDurSec * notesHz.size - overlapSec * (notesHz.size - 1) + 0.08
        val tailSilenceSec = 0.14
        val totalSamples = ((soundSec + tailSilenceSec) * SAMPLE_RATE).roundToInt()
        val pcm = ShortArray(totalSamples)

        notesHz.forEachIndexed { idx, freq ->
            val startSample = ((idx * (noteDurSec - overlapSec)) * SAMPLE_RATE).roundToInt()
            val noteSamples = ((noteDurSec + 0.07) * SAMPLE_RATE).roundToInt()
            for (i in 0 until noteSamples) {
                val dst = startSample + i
                if (dst >= totalSamples) break
                val t = i.toDouble() / SAMPLE_RATE
                val attack = (t / 0.010).coerceIn(0.0, 1.0)
                val decay = exp(-t * 12.0)
                val wave = (sin(2.0 * PI * freq * t) + 0.30 * sin(2.0 * PI * freq * 2.0 * t)) * attack * decay
                val mixed = pcm[dst] + (wave * 18_500.0).roundToInt()
                pcm[dst] = mixed.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }
        }

        val minBufBytes = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(minBufBytes)
            .build()

        if (track.state != AudioTrack.STATE_INITIALIZED) {
            track.release()
            throw IllegalStateException("AudioTrack not initialized")
        }

        try {
            track.play()
            var offset = 0
            while (offset < pcm.size) {
                val written = track.write(pcm, offset, pcm.size - offset, AudioTrack.WRITE_BLOCKING)
                if (written <= 0) {
                    throw IllegalStateException("AudioTrack write failed: $written")
                }
                offset += written
            }
            track.stop()
        } finally {
            track.release()
        }
    }

    private suspend fun playToneFallback() {
        val tg = runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 100) }.getOrNull() ?: return
        try {
            tg.startTone(ToneGenerator.TONE_PROP_ACK, 260)
            delay(280L)
        } finally {
            runCatching { tg.release() }
        }
    }

    fun release() {
        scope.cancel()
    }
}
