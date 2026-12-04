package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private const val TAG = "VideoProcessor"
private const val MAX_STORED_VIDEO_BYTES = 50L * 1024L * 1024L // 50 MB local playback archive limit
private const val MAX_INLINE_VIDEO_BYTES = 3_500_000 // 3.5 MB cap for fast mobile uploads (falls back to key frames if larger)
private const val KEY_FRAME_MAX_DIM = 480
private const val KEY_FRAME_JPEG_QUALITY = 72

/**
 * Single crisp, full-height key frame sent individually to Gemini alongside its exact timestamp
 * and biomechanical phase hint (avoiding tiny multi-panel contact sheet downscaling).
 */
data class AnalysisKeyFrame(
    val index: Int,
    val timeMs: Long,
    val phaseLabel: String,
    val jpegBytes: ByteArray
) {
    val timeSec: Double
        get() = timeMs / 1000.0
}

/**
 * High-resolution side-by-side visual comparison card (LEFT = Pinned Baseline, RIGHT = New Swing)
 * for one biomechanical phase so Gemini can inspect exact body-geometry differences pixel-by-pixel.
 */
data class PhaseComparisonPair(
    val phaseKey: String,
    val phaseTitle: String,
    val jpegBytes: ByteArray
)

data class PreparedSwingVideo(
    val persistedFilePath: String?,
    val durationMs: Long,
    val mimeType: String,
    val keyFrames: List<AnalysisKeyFrame>,
    val frameTimestampsSeconds: List<Double>,
    val phasePreviewFrames: List<Bitmap>,
    val detectedPhases: DetectedSwingPhases,
    val trimmedVideoClipBytes: ByteArray? = null,
    val trimmedClipStartSec: Double? = null,
    val trimmedClipEndSec: Double? = null
) {
    val phaseTimestampsMs: List<Long>
        get() = detectedPhases.phaseTimestampsMs
}

class VideoProcessor(private val context: Context) {

    suspend fun copyAndInspectVideo(
        sourceUri: Uri,
        requestedStroke: String = "Auto-Detect",
        isRightHanded: Boolean = true
    ): PreparedSwingVideo = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val mimeType = resolver.getType(sourceUri) ?: "video/mp4"

        // Persist a local copy in app filesDir/swings so historical slow-mo playback & re-analysis stay reliable
        val swingsDir = File(context.filesDir, "swings").apply { mkdirs() }
        val destFile = File(swingsDir, "swing_${System.currentTimeMillis()}.mp4")
        var copiedSize = 0L

        try {
            resolver.openInputStream(sourceUri)?.use { input ->
                FileOutputStream(destFile).use { output ->
                    val buffer = ByteArray(8192)
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        copiedSize += read
                        if (copiedSize > MAX_STORED_VIDEO_BYTES) {
                            break
                        }
                        output.write(buffer, 0, read)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed copying video to local storage", e)
        }

        val usableLocalFile = if (destFile.exists() && copiedSize in 1..MAX_STORED_VIDEO_BYTES) {
            destFile
        } else {
            destFile.delete()
            null
        }

        inspectVideoInternal(
            localFilePath = usableLocalFile?.absolutePath,
            fallbackUri = sourceUri,
            mimeType = if (mimeType.startsWith("video/")) mimeType else "video/mp4",
            requestedStroke = requestedStroke,
            isRightHanded = isRightHanded
        )
    }

    /**
     * Re-inspects an already persisted local swing video (used for Re-analyze on saved clips).
     * When [focusAnchorMs] is provided, locks the pose scan around that user-scrubbed timestamp.
     */
    suspend fun inspectPersistedVideo(
        videoPath: String,
        requestedStroke: String = "Auto-Detect",
        isRightHanded: Boolean = true,
        focusAnchorMs: Long? = null
    ): PreparedSwingVideo = withContext(Dispatchers.IO) {
        val file = File(videoPath)
        if (!file.exists()) {
            throw IllegalStateException("The saved video clip is no longer available on this device.")
        }
        inspectVideoInternal(
            localFilePath = file.absolutePath,
            fallbackUri = null,
            mimeType = "video/mp4",
            requestedStroke = requestedStroke,
            isRightHanded = isRightHanded,
            focusAnchorMs = focusAnchorMs
        )
    }

    private suspend fun inspectVideoInternal(
        localFilePath: String?,
        fallbackUri: Uri?,
        mimeType: String,
        requestedStroke: String,
        isRightHanded: Boolean,
        focusAnchorMs: Long? = null
    ): PreparedSwingVideo {
        val retriever = MediaMetadataRetriever()
        val phaseFrames = mutableListOf<Bitmap>()
        val timestamps = mutableListOf<Double>()

        try {
            if (!localFilePath.isNullOrBlank()) {
                retriever.setDataSource(localFilePath)
            } else if (fallbackUri != null) {
                retriever.setDataSource(context, fallbackUri)
            } else {
                throw IllegalStateException("No video source provided.")
            }

            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?.coerceAtLeast(1000L)
                ?: 3000L
            val safeMaxUs = (durationMs * 1000L - 80_000L).coerceAtLeast(0L)

            // Stage 1: Automatic active-swing window & 5-phase detection using on-device ML Kit Pose
            val detectedPhases = detectSwingPhasesOnVideo(
                retriever = retriever,
                durationMs = durationMs,
                safeMaxUs = safeMaxUs,
                requestedStroke = requestedStroke,
                isRightHanded = isRightHanded,
                focusAnchorMs = focusAnchorMs
            )

            // Stage 2: Extract 5 UI phase thumbnails at the EXACT detected phase timestamps
            for (phaseMs in detectedPhases.phaseTimestampsMs) {
                val rawFrame = extractFrameSafe(retriever, phaseMs * 1000L, safeMaxUs, targetMaxDim = 420)
                if (rawFrame != null) {
                    val scaled = scaleBitmap(rawFrame, maxDimension = 420)
                    if (scaled !== rawFrame) {
                        rawFrame.recycle()
                    }
                    phaseFrames.add(scaled)
                }
            }

            // Stage 3: Extract 10 crisp, separate full-height high-res key frames across the active swing window
            val keyFrameSlots = buildKeyFrameSlots(
                detectedPhases = detectedPhases,
                durationMs = durationMs
            )

            val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(210, 10, 25, 18)
            }
            val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(204, 255, 0)
                textSize = 22f
                isFakeBoldText = true
            }

            val keyFrames = mutableListOf<AnalysisKeyFrame>()
            for ((idx, slot) in keyFrameSlots.withIndex()) {
                val (timeMs, phaseLabel) = slot
                val rawFrame = extractFrameSafe(
                    retriever = retriever,
                    requestedTimeUs = timeMs * 1000L,
                    safeMaxUs = safeMaxUs,
                    targetMaxDim = KEY_FRAME_MAX_DIM
                ) ?: continue

                val scaled = scaleBitmap(rawFrame, maxDimension = KEY_FRAME_MAX_DIM)
                if (scaled !== rawFrame) rawFrame.recycle()

                // Draw crisp frame index + timestamp pill directly on a mutable copy (preserving 100% vertical height)
                val annotated = scaled.copy(Bitmap.Config.ARGB_8888, true)
                scaled.recycle()

                val canvas = Canvas(annotated)
                val label = String.format(Locale.US, "#%d • %.2fs", idx + 1, timeMs / 1000.0)
                val badgeWidth = badgeTextPaint.measureText(label) + 22f
                val badgeRect = RectF(10f, 10f, 10f + badgeWidth, 44f)
                canvas.drawRoundRect(badgeRect, 9f, 9f, badgeBgPaint)
                canvas.drawText(label, 21f, 34f, badgeTextPaint)

                val jpegStream = ByteArrayOutputStream()
                annotated.compress(Bitmap.CompressFormat.JPEG, KEY_FRAME_JPEG_QUALITY, jpegStream)
                annotated.recycle()

                val bytes = jpegStream.toByteArray()
                timestamps.add(timeMs / 1000.0)
                keyFrames.add(
                    AnalysisKeyFrame(
                        index = idx + 1,
                        timeMs = timeMs,
                        phaseLabel = phaseLabel,
                        jpegBytes = bytes
                    )
                )
            }

            if (keyFrames.isEmpty()) {
                throw IllegalStateException("Could not extract any video frames from this clip.")
            }

            val rotationDegrees = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull()
                ?: 0

            // Stage 4: Losslessly trim the active swing window (~3-4s) into a compact MP4 clip so Gemini
            // can watch real continuous motion without stalling mobile uploads
            val clipStartMs = (detectedPhases.readyMs - 550L).coerceAtLeast(0L)
            val clipEndMs = (detectedPhases.finishMs + 650L).coerceAtMost(durationMs)
            val trimmedClipBytes = trimActiveSwingVideoClip(
                localFilePath = localFilePath,
                fallbackUri = fallbackUri,
                startMs = clipStartMs,
                endMs = clipEndMs,
                rotationDegrees = rotationDegrees
            )

            val totalKb = keyFrames.sumOf { it.jpegBytes.size } / 1024
            val clipKb = (trimmedClipBytes?.size ?: 0) / 1024
            Log.d(
                TAG,
                "Prepared ${keyFrames.size} individual high-res key frames ($totalKb KB) + " +
                    "trimmed MP4 clip (${clipKb} KB, ${clipStartMs}..${clipEndMs}ms), " +
                    "window=${detectedPhases.windowStartMs}..${detectedPhases.windowEndMs}ms, " +
                    "pose=${detectedPhases.usedPoseDetection}, phases=${detectedPhases.phaseTimestampsMs} for ${durationMs}ms clip"
            )

            return PreparedSwingVideo(
                persistedFilePath = localFilePath,
                durationMs = durationMs,
                mimeType = mimeType,
                keyFrames = keyFrames,
                frameTimestampsSeconds = timestamps,
                phasePreviewFrames = phaseFrames,
                detectedPhases = detectedPhases,
                trimmedVideoClipBytes = trimmedClipBytes,
                trimmedClipStartSec = if (trimmedClipBytes != null) clipStartMs / 1000.0 else null,
                trimmedClipEndSec = if (trimmedClipBytes != null) clipEndMs / 1000.0 else null
            )
        } finally {
            runCatching { retriever.release() }
        }
    }

    /**
     * Losslessly trims the video track around the active swing window using MediaExtractor + MediaMuxer
     * (preserving rotation metadata). Returns null gracefully if trimming fails or exceeds [MAX_INLINE_VIDEO_BYTES].
     */
    private fun trimActiveSwingVideoClip(
        localFilePath: String?,
        fallbackUri: Uri?,
        startMs: Long,
        endMs: Long,
        rotationDegrees: Int
    ): ByteArray? {
        if (endMs <= startMs + 300L) return null
        val tempOut = File(context.cacheDir, "swing_trim_${System.currentTimeMillis()}.mp4")
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        return try {
            if (!localFilePath.isNullOrBlank()) {
                extractor.setDataSource(localFilePath)
            } else if (fallbackUri != null) {
                extractor.setDataSource(context, fallbackUri, null)
            } else {
                return null
            }

            var videoTrackIndex = -1
            var videoFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/")) {
                    videoTrackIndex = i
                    videoFormat = fmt
                    break
                }
            }
            if (videoTrackIndex < 0 || videoFormat == null) return null

            extractor.selectTrack(videoTrackIndex)
            val startUs = startMs * 1000L
            val endUs = endMs * 1000L
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            muxer = MediaMuxer(tempOut.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val orientation = if (videoFormat.containsKey(MediaFormat.KEY_ROTATION)) {
                videoFormat.getInteger(MediaFormat.KEY_ROTATION)
            } else {
                rotationDegrees
            }
            muxer.setOrientationHint(orientation)
            val dstTrackIndex = muxer.addTrack(videoFormat)
            muxer.start()
            muxerStarted = true

            val maxInputSize = runCatching { videoFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) }
                .getOrDefault(1024 * 1024)
                .coerceIn(256 * 1024, 4 * 1024 * 1024)
            val buffer = ByteBuffer.allocate(maxInputSize)
            val bufferInfo = MediaCodec.BufferInfo()
            var firstSampleTimeUs = -1L
            var writtenBytes = 0L

            while (true) {
                bufferInfo.offset = 0
                val sampleSize = extractor.readSampleData(buffer, 0)
                if (sampleSize < 0) break

                val sampleTimeUs = extractor.sampleTime
                if (sampleTimeUs < 0L) break
                if (sampleTimeUs > endUs && firstSampleTimeUs >= 0L) {
                    break
                }
                if (firstSampleTimeUs < 0L) {
                    firstSampleTimeUs = sampleTimeUs
                }

                writtenBytes += sampleSize
                if (writtenBytes > MAX_INLINE_VIDEO_BYTES) {
                    Log.d(TAG, "Trimmed MP4 exceeded ${MAX_INLINE_VIDEO_BYTES / (1024 * 1024)} MB cap; falling back to key frames only")
                    return null
                }

                bufferInfo.size = sampleSize
                bufferInfo.presentationTimeUs = (sampleTimeUs - firstSampleTimeUs).coerceAtLeast(0L)
                bufferInfo.flags = if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                    MediaCodec.BUFFER_FLAG_KEY_FRAME
                } else {
                    0
                }
                muxer.writeSampleData(dstTrackIndex, buffer, bufferInfo)
                extractor.advance()
            }

            muxer.stop()
            muxerStarted = false

            if (tempOut.exists() && tempOut.length() in 1..MAX_INLINE_VIDEO_BYTES.toLong()) {
                tempOut.readBytes()
            } else {
                null
            }
        } catch (e: Exception) {
            Log.w(TAG, "Unable to trim active-swing MP4 clip; using high-res key frames only", e)
            null
        } finally {
            if (muxerStarted) {
                runCatching { muxer?.stop() }
            }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
            runCatching { tempOut.delete() }
        }
    }

    /**
     * Two-stage pose scan:
     * 1. Coarse scan across full clip (~14-36 frames) to locate the active full-body swing peak and strip camera setup/walk-in.
     * 2. Dual-density fine scan strictly inside the detected active window (or around user [focusAnchorMs]) to pinpoint all 5 phases.
     */
    private suspend fun detectSwingPhasesOnVideo(
        retriever: MediaMetadataRetriever,
        durationMs: Long,
        safeMaxUs: Long,
        requestedStroke: String,
        isRightHanded: Boolean,
        focusAnchorMs: Long? = null
    ): DetectedSwingPhases {
        // If user explicitly anchored a timestamp (e.g. scrubbed to 7.5s), skip full-clip coarse search
        // and scan densely right around the user-chosen swing moment!
        if (focusAnchorMs != null) {
            val anchor = focusAnchorMs.coerceIn(0L, durationMs)
            val preStart = (anchor - 2900L).coerceAtLeast(0L)
            val preEnd = (anchor - 580L).coerceAtLeast(preStart + 100L).coerceAtMost(durationMs)
            val anchoredTimes = mutableListOf<Long>()
            if (preEnd > preStart + 120L) {
                val preCount = 10
                for (i in 0 until preCount) {
                    anchoredTimes.add(
                        (preStart + ((preEnd - preStart) * i) / (preCount - 1).toDouble()).roundToLong()
                            .coerceIn(0L, durationMs)
                    )
                }
            }
            val coreStart = (anchor - 540L).coerceAtLeast(0L)
            val coreEnd = (anchor + 380L).coerceAtMost(durationMs)
            val coreSpan = (coreEnd - coreStart).coerceAtLeast(360L)
            val coreCount = 18
            for (i in 0 until coreCount) {
                anchoredTimes.add(
                    (coreStart + (coreSpan * i) / (coreCount - 1).toDouble()).roundToLong()
                        .coerceIn(0L, durationMs)
                )
            }
            val postStart = (anchor + 440L).coerceAtMost(durationMs)
            val postEnd = (anchor + 1150L).coerceAtMost(durationMs)
            if (postEnd > postStart + 80L) {
                val postCount = 8
                for (i in 0 until postCount) {
                    anchoredTimes.add(
                        (postStart + ((postEnd - postStart) * i) / (postCount - 1).toDouble()).roundToLong()
                            .coerceIn(0L, durationMs)
                    )
                }
            }
            val anchoredFrames = mutableListOf<Pair<Long, Bitmap>>()
            try {
                for (tMs in anchoredTimes.distinct().sorted()) {
                    val bmp = extractFrameSafe(retriever, tMs * 1000L, safeMaxUs, targetMaxDim = 320)
                    if (bmp != null) {
                        val scaled = scaleBitmap(bmp, maxDimension = 320)
                        if (scaled !== bmp) bmp.recycle()
                        anchoredFrames.add(tMs to scaled)
                    }
                }
                val samples = SwingPhaseDetector.extractPoseSamples(anchoredFrames, isRightHanded)
                if (samples.count { it.bodyVisible && it.domWristVisible } >= 3) {
                    return SwingPhaseDetector.detectPhasesFromSamples(
                        samples = samples,
                        durationMs = durationMs,
                        requestedStroke = requestedStroke
                    )
                }
            } finally {
                anchoredFrames.forEach { (_, bmp) -> runCatching { bmp.recycle() } }
            }
        }

        val coarseCount = when {
            durationMs <= 3000L -> 14
            durationMs <= 7000L -> 22
            durationMs <= 11000L -> 30
            else -> 36
        }
        val coarseFrames = mutableListOf<Pair<Long, Bitmap>>()
        try {
            for (i in 0 until coarseCount) {
                val frac = (i + 0.5) / coarseCount.toDouble()
                val timeMs = (durationMs * frac).roundToLong().coerceIn(0L, durationMs)
                val bmp = extractFrameSafe(retriever, timeMs * 1000L, safeMaxUs, targetMaxDim = 320)
                if (bmp != null) {
                    val scaled = scaleBitmap(bmp, maxDimension = 320)
                    if (scaled !== bmp) bmp.recycle()
                    coarseFrames.add(timeMs to scaled)
                }
            }

            if (coarseFrames.size < 3) {
                return SwingPhaseDetector.fallbackPhases(durationMs, requestedStroke)
            }

            val coarseSamples = SwingPhaseDetector.extractPoseSamples(coarseFrames, isRightHanded)
            val visibleCoarse = coarseSamples.count { it.bodyVisible && it.domWristVisible }

            if (visibleCoarse < 3) {
                // Fallback to motion-energy peak detection before giving up on pose
                val energy = SwingPhaseDetector.computeFrameDifferenceEnergy(coarseFrames)
                return SwingPhaseDetector.detectPhasesFromMotionEnergy(energy, durationMs, requestedStroke)
            }

            val coarsePhases = SwingPhaseDetector.detectPhasesFromSamples(
                samples = coarseSamples,
                durationMs = durationMs,
                requestedStroke = requestedStroke
            )

            // If clip is short (<= 3.5s), coarse sampling (~180-220ms) is already dense enough
            if (durationMs <= 3500L) {
                return coarsePhases
            }

            // Stage 2: 3-zone fine scan covering the ENTIRE swing without truncating Ready or Finish:
            // (A) Pre-toss & Trophy scan (10 frames over ~2.35s before drop) so true Pre-Toss Ready & full Trophy hold are captured
            // (B) Ultra-dense Drop -> Launch -> Contact -> Pronation scan (18 frames ~53ms apart)
            // (C) Full Follow-Through & Landing scan (8 frames from +440ms to +1150ms post-contact) so Finish is NEVER cut off!
            val fineTimesMs = mutableListOf<Long>()
            val preStart = (coarsePhases.contactMs - 2900L).coerceAtLeast(0L)
            val preEnd = (coarsePhases.contactMs - 550L).coerceAtLeast(preStart + 100L).coerceAtMost(durationMs)
            if (preEnd > preStart + 120L) {
                val preCount = 10
                for (i in 0 until preCount) {
                    val tMs = (preStart + ((preEnd - preStart) * i) / (preCount - 1).toDouble()).roundToLong()
                        .coerceIn(0L, durationMs)
                    fineTimesMs.add(tMs)
                }
            }
            val coreStart = (coarsePhases.contactMs - 520L).coerceAtLeast(0L)
            val coreEnd = (coarsePhases.contactMs + 380L).coerceAtMost(durationMs)
            val coreSpan = (coreEnd - coreStart).coerceAtLeast(360L)
            val coreCount = 18
            for (i in 0 until coreCount) {
                val tMs = (coreStart + (coreSpan * i) / (coreCount - 1).toDouble()).roundToLong()
                    .coerceIn(0L, durationMs)
                fineTimesMs.add(tMs)
            }
            val postStart = (coarsePhases.contactMs + 440L).coerceAtMost(durationMs)
            val postEnd = (coarsePhases.contactMs + 1150L).coerceAtMost(durationMs)
            if (postEnd > postStart + 80L) {
                val postCount = 8
                for (i in 0 until postCount) {
                    val tMs = (postStart + ((postEnd - postStart) * i) / (postCount - 1).toDouble()).roundToLong()
                        .coerceIn(0L, durationMs)
                    fineTimesMs.add(tMs)
                }
            }
            val uniqueFineTimes = fineTimesMs.distinct().sorted()

            val fineFrames = mutableListOf<Pair<Long, Bitmap>>()
            try {
                for (timeMs in uniqueFineTimes) {
                    val bmp = extractFrameSafe(retriever, timeMs * 1000L, safeMaxUs, targetMaxDim = 320)
                    if (bmp != null) {
                        val scaled = scaleBitmap(bmp, maxDimension = 320)
                        if (scaled !== bmp) bmp.recycle()
                        fineFrames.add(timeMs to scaled)
                    }
                }
                val fineSamples = SwingPhaseDetector.extractPoseSamples(fineFrames, isRightHanded)
                return if (fineSamples.count { it.bodyVisible && it.domWristVisible } >= 4) {
                    SwingPhaseDetector.detectPhasesFromSamples(
                        samples = fineSamples,
                        durationMs = durationMs,
                        requestedStroke = requestedStroke
                    )
                } else {
                    coarsePhases
                }
            } finally {
                fineFrames.forEach { (_, bmp) -> runCatching { bmp.recycle() } }
            }
        } finally {
            coarseFrames.forEach { (_, bmp) -> runCatching { bmp.recycle() } }
        }
    }

    /**
     * Generates 12 (serve) or 10 (groundstroke) acceleration-weighted (timestampMs, phaseLabel) key frame slots
     * covering the ENTIRE swing cleanly while keeping total image payload fast (~350-450 KB).
     */
    internal fun buildKeyFrameSlots(
        detectedPhases: DetectedSwingPhases,
        durationMs: Long
    ): List<Pair<Long, String>> {
        fun lerpMs(a: Long, b: Long, f: Double): Long =
            (a + (b - a) * f).roundToLong().coerceIn(0L, durationMs)

        val r = detectedPhases.readyMs.coerceIn(0L, durationMs)
        val c = detectedPhases.coilMs.coerceIn(r, durationMs)
        val l = detectedPhases.lagMs.coerceIn(c, durationMs)
        val k = detectedPhases.contactMs.coerceIn(l, durationMs)
        val f = detectedPhases.finishMs.coerceIn(k, durationMs)

        val landingMs = (max(f, k + 650L) + 220L).coerceAtMost(durationMs)

        val rawSlots = if (detectedPhases.detectedServeLike) {
            val dropEarlyMs = (k - 320L).coerceIn(c, k)
            val dropPeakMs = (k - 220L).coerceIn(dropEarlyMs, k)
            val launchMs = (k - 130L).coerceIn(dropPeakMs, k)
            val preContactMs = (k - 65L).coerceIn(launchMs, k)
            val pronationMs = (k + 90L).coerceIn(k, durationMs)
            val earlyFinishMs = (k + 230L).coerceIn(pronationMs, durationMs)
            val midWrapMs = max(f, k + 420L).coerceAtMost(durationMs)
            listOf(
                r to "Pre-Toss Ready",
                lerpMs(r, c, 0.55) to "Early Trophy & Toss Lift",
                c to "Peak Trophy & Knee Load",
                dropEarlyMs to "Early Racket Drop",
                dropPeakMs to "Deep Racket Drop / Lag",
                launchMs to "Leg Drive & Upward Launch",
                preContactMs to "Pre-Contact Whip",
                k to "Overhead Contact",
                pronationMs to "Pronation & Release",
                earlyFinishMs to "Early Follow-Through",
                midWrapMs to "Cross-Body Wrap & Finish",
                landingMs to "Landing & Recovery"
            )
        } else {
            val preContactMs = (k - 60L).coerceIn(l, k)
            val postContactMs = (k + 100L).coerceIn(k, f)
            listOf(
                r to "Ready Stance",
                lerpMs(r, c, 0.50) to "Split Step & Early Turn",
                c to "Unit Turn / Coil",
                l to "Racket Lag Slot",
                lerpMs(l, k, 0.45) to "Hip Uncoil & Pull",
                preContactMs to "Pre-Contact Acceleration",
                k to "Ball Contact",
                postContactMs to "Extension Through Ball",
                f to "Follow-Through Finish",
                landingMs to "Balanced Recovery"
            )
        }

        // Preserve chronological ordering cleanly even on very short/fast swings
        return rawSlots.sortedBy { it.first }
    }

    suspend fun extractPhaseFrames(
        videoPath: String?,
        phaseTimestampsMs: List<Long> = emptyList()
    ): List<Bitmap> = withContext(Dispatchers.IO) {
        if (videoPath.isNullOrBlank()) return@withContext emptyList()
        val file = File(videoPath)
        if (!file.exists()) return@withContext emptyList()

        val retriever = MediaMetadataRetriever()
        val frames = mutableListOf<Bitmap>()
        try {
            retriever.setDataSource(file.absolutePath)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?.coerceAtLeast(1000L)
                ?: 3000L
            val safeMaxUs = (durationMs * 1000L - 80_000L).coerceAtLeast(0L)

            val targetTimesMs = if (phaseTimestampsMs.size == 5) {
                phaseTimestampsMs.map { it.coerceIn(0L, durationMs) }
            } else {
                listOf(0.10, 0.30, 0.50, 0.70, 0.90).map { (durationMs * it).roundToLong() }
            }

            for (timeMs in targetTimesMs) {
                val rawFrame = extractFrameSafe(retriever, timeMs * 1000L, safeMaxUs, targetMaxDim = 420)
                if (rawFrame != null) {
                    val scaled = scaleBitmap(rawFrame, maxDimension = 420)
                    if (scaled !== rawFrame) {
                        rawFrame.recycle()
                    }
                    frames.add(scaled)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Unable to extract phase frames from $videoPath", e)
        } finally {
            runCatching { retriever.release() }
        }
        frames
    }

    /**
     * Renders 4 crisp 720x480 side-by-side JPEG comparison pairs (COIL, LAG, CONTACT, FINISH) with
     * LEFT = Pinned Baseline and RIGHT = New Swing (each half 356x480 portrait — over 2x sharper than a 5-panel strip)
     * so Gemini can visually inspect hitting-arm bend, racket drop depth, contact height, and finish lean directly.
     */
    suspend fun buildPhaseComparisonPairs(
        anchorVideoPath: String?,
        anchorPhaseTimestampsMs: List<Long>,
        newPhaseFrames: List<Bitmap>,
        newPhaseTimestampsMs: List<Long>
    ): List<PhaseComparisonPair> = withContext(Dispatchers.IO) {
        if (anchorVideoPath.isNullOrBlank() || newPhaseFrames.size < 5) return@withContext emptyList()
        val anchorFrames = extractPhaseFrames(anchorVideoPath, anchorPhaseTimestampsMs)
        if (anchorFrames.size < 5) {
            anchorFrames.forEach { runCatching { it.recycle() } }
            return@withContext emptyList()
        }

        val panelW = 356
        val panelH = 480
        val dividerW = 8
        val totalW = panelW * 2 + dividerW

        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(204, 255, 0)
        }
        val leftBadgeBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(225, 92, 48, 12)
        }
        val leftBadgeText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(255, 214, 153)
            textSize = 20f
            isFakeBoldText = true
        }
        val rightBadgeBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(225, 14, 46, 28)
        }
        val rightBadgeText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(204, 255, 0)
            textSize = 20f
            isFakeBoldText = true
        }

        val specs = listOf(
            Triple(1, "coil", "COIL / TROPHY"),
            Triple(2, "lag", "RACKET DROP / LAG"),
            Triple(3, "contact", "CONTACT"),
            Triple(4, "finish", "FINISH")
        )

        val pairs = mutableListOf<PhaseComparisonPair>()
        try {
            for ((idx, key, title) in specs) {
                val leftBmp = anchorFrames.getOrNull(idx) ?: continue
                val rightBmp = newPhaseFrames.getOrNull(idx) ?: continue
                if (leftBmp.isRecycled || rightBmp.isRecycled) continue

                val composite = Bitmap.createBitmap(totalW, panelH, Bitmap.Config.ARGB_8888)
                try {
                    val canvas = Canvas(composite)
                    canvas.drawColor(Color.rgb(12, 18, 15))

                    val leftCell = RectF(0f, 0f, panelW.toFloat(), panelH.toFloat())
                    val rightStart = (panelW + dividerW).toFloat()
                    val rightCell = RectF(rightStart, 0f, totalW.toFloat(), panelH.toFloat())

                    canvas.drawBitmap(leftBmp, null, fitInsideDstRect(leftBmp.width, leftBmp.height, leftCell), null)
                    canvas.drawBitmap(rightBmp, null, fitInsideDstRect(rightBmp.width, rightBmp.height, rightCell), null)

                    // Crisp high-contrast center divider separating LEFT (Baseline) and RIGHT (New Swing)
                    canvas.drawRect(panelW.toFloat(), 0f, rightStart, panelH.toFloat(), dividerPaint)

                    val anchorSec = anchorPhaseTimestampsMs.getOrNull(idx)?.let {
                        String.format(Locale.US, " %.1fs", it / 1000.0)
                    }.orEmpty()
                    val newSec = newPhaseTimestampsMs.getOrNull(idx)?.let {
                        String.format(Locale.US, " %.1fs", it / 1000.0)
                    }.orEmpty()

                    val leftLabel = "LEFT: BASELINE$anchorSec"
                    val leftW = leftBadgeText.measureText(leftLabel) + 20f
                    canvas.drawRoundRect(RectF(8f, 8f, 8f + leftW, 40f), 8f, 8f, leftBadgeBg)
                    canvas.drawText(leftLabel, 18f, 31f, leftBadgeText)

                    val rightLabel = "RIGHT: NEW SWING$newSec"
                    val rightW = rightBadgeText.measureText(rightLabel) + 20f
                    canvas.drawRoundRect(RectF(rightStart + 8f, 8f, rightStart + 8f + rightW, 40f), 8f, 8f, rightBadgeBg)
                    canvas.drawText(rightLabel, rightStart + 18f, 31f, rightBadgeText)

                    val out = ByteArrayOutputStream()
                    composite.compress(Bitmap.CompressFormat.JPEG, 78, out)
                    pairs.add(
                        PhaseComparisonPair(
                            phaseKey = key,
                            phaseTitle = title,
                            jpegBytes = out.toByteArray()
                        )
                    )
                } finally {
                    composite.recycle()
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to render side-by-side phase comparison pairs", e)
        } finally {
            anchorFrames.forEach { runCatching { it.recycle() } }
        }
        pairs
    }

    private fun extractFrameSafe(
        retriever: MediaMetadataRetriever,
        requestedTimeUs: Long,
        safeMaxUs: Long,
        targetMaxDim: Int = 480
    ): Bitmap? {
        val clampedUs = requestedTimeUs.coerceIn(0L, safeMaxUs)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            runCatching {
                retriever.getScaledFrameAtTime(
                    clampedUs,
                    MediaMetadataRetriever.OPTION_CLOSEST,
                    targetMaxDim,
                    targetMaxDim
                )
            }.getOrNull()?.let { return it }
        }
        return retriever.getFrameAtTime(clampedUs, MediaMetadataRetriever.OPTION_CLOSEST)
            ?: retriever.getFrameAtTime(clampedUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            ?: retriever.getFrameAtTime((clampedUs - 250_000L).coerceAtLeast(0L), MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            ?: retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
    }

    fun deleteLocalVideo(videoPath: String?) {
        if (!videoPath.isNullOrBlank()) {
            runCatching { File(videoPath).delete() }
        }
    }

    /**
     * Aspect-ratio-preserving fit inside [dstCell] so portrait videos NEVER lose the overhead racket or knees/feet.
     */
    private fun fitInsideDstRect(srcW: Int, srcH: Int, dstCell: RectF): RectF {
        val safeSrcW = srcW.coerceAtLeast(1).toFloat()
        val safeSrcH = srcH.coerceAtLeast(1).toFloat()
        val scale = min(dstCell.width() / safeSrcW, dstCell.height() / safeSrcH)
        val drawW = safeSrcW * scale
        val drawH = safeSrcH * scale
        val dx = dstCell.left + (dstCell.width() - drawW) * 0.5f
        val dy = dstCell.top + (dstCell.height() - drawH) * 0.5f
        return RectF(dx, dy, dx + drawW, dy + drawH)
    }

    private fun scaleBitmap(source: Bitmap, maxDimension: Int): Bitmap {
        val width = source.width
        val height = source.height
        val longest = max(width, height)
        if (longest <= maxDimension) return source
        val scale = maxDimension.toFloat() / longest.toFloat()
        val targetWidth = (width * scale).roundToInt().coerceAtLeast(1)
        val targetHeight = (height * scale).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, targetWidth, targetHeight, true)
    }
}
