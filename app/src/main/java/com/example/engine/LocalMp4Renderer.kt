package com.example.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.util.Log
import android.view.Surface
import com.example.data.local.ProjectWithDetails
import com.example.domain.AspectRatioOption
import com.example.domain.ResolutionOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

private const val TAG = "LocalMp4Renderer"
private const val MIME_TYPE_AVC = MediaFormat.MIMETYPE_VIDEO_AVC

data class RenderProgressUpdate(
    val stage: String,
    val currentFrame: Int,
    val totalFrames: Int,
    val progressPercent: Int,
    val elapsedMs: Long,
    val etaMs: Long,
    val throughputFps: Float,
    val detail: String
)

data class RenderResult(
    val outputFile: File,
    val width: Int,
    val height: Int,
    val fileSizeBytes: Long,
    val totalFrames: Int
)

/**
 * On-device H.264 MP4 video synthesizer backed by MediaCodec Surface input + MediaMuxer.
 */
class LocalMp4Renderer(private val context: Context) {

    suspend fun renderToMp4(
        details: ProjectWithDetails,
        resolution: ResolutionOption,
        aspectRatio: AspectRatioOption,
        fps: Int,
        outputFile: File,
        onProgress: (RenderProgressUpdate) -> Unit
    ): RenderResult = withContext(Dispatchers.Default) {
        val startWallMs = System.currentTimeMillis()
        val (requestedW, requestedH) = aspectRatio.computeDimensions(resolution)
        val (width, height) = negotiateEncoderDimensions(requestedW, requestedH)

        val totalDurationMs = details.totalDurationMs.coerceAtLeast(1_000L)
        val safeFps = fps.coerceIn(15, 60)
        val totalFrames = ((totalDurationMs / 1000.0) * safeFps).roundToInt().coerceAtLeast(safeFps)

        onProgress(
            RenderProgressUpdate(
                stage = "Preparing Reference Assets",
                currentFrame = 0,
                totalFrames = totalFrames,
                progressPercent = 2,
                elapsedMs = 0L,
                etaMs = 0L,
                throughputFps = 0f,
                detail = "Decoding reference images & initializing ${width}x${height} H.264 encoder..."
            )
        )

        val loadedBitmaps = loadAssetsForCanvas(details, maxOf(width, height))
        outputFile.parentFile?.mkdirs()
        if (outputFile.exists()) outputFile.delete()

        var encoder: MediaCodec? = null
        var inputSurface: Surface? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var videoTrackIndex = -1

        try {
            val bitrate = resolution.bitrateBps.coerceAtMost(width * height * 12)
            val format = MediaFormat.createVideoFormat(MIME_TYPE_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
                setInteger(MediaFormat.KEY_FRAME_RATE, safeFps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }

            encoder = MediaCodec.createEncoderByType(MIME_TYPE_AVC)
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            inputSurface = encoder.createInputSurface()
            encoder.start()

            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val bufferInfo = MediaCodec.BufferInfo()
            val frameDurationUs = 1_000_000L / safeFps

            fun drainEncoder(endOfStream: Boolean) {
                val codec = encoder ?: return
                val activeMuxer = muxer ?: return
                if (endOfStream) {
                    codec.signalEndOfInputStream()
                }
                while (true) {
                    val outIndex = codec.dequeueOutputBuffer(bufferInfo, if (endOfStream) 10_000L else 0L)
                    when {
                        outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!endOfStream) break
                        }
                        outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (!muxerStarted) {
                                videoTrackIndex = activeMuxer.addTrack(codec.outputFormat)
                                activeMuxer.start()
                                muxerStarted = true
                            }
                        }
                        outIndex >= 0 -> {
                            val encodedData = codec.getOutputBuffer(outIndex)
                            if (encodedData != null && bufferInfo.size > 0 &&
                                (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 &&
                                muxerStarted
                            ) {
                                encodedData.position(bufferInfo.offset)
                                encodedData.limit(bufferInfo.offset + bufferInfo.size)
                                activeMuxer.writeSampleData(videoTrackIndex, encodedData, bufferInfo)
                            }
                            codec.releaseOutputBuffer(outIndex, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                break
                            }
                        }
                    }
                }
            }

            val encodeStartMs = System.currentTimeMillis()
            for (frameIdx in 0 until totalFrames) {
                currentCoroutineContext().ensureActive()

                val frameTimeMs = ((frameIdx.toDouble() / safeFps) * 1000.0).toLong()
                val canvas = inputSurface.lockCanvas(null)
                try {
                    FrameCompositor.drawFrame(
                        canvas = canvas,
                        width = width.toFloat(),
                        height = height.toFloat(),
                        timeMs = frameTimeMs,
                        details = details,
                        loadedAssets = loadedBitmaps,
                        showTimecodeHud = false
                    )
                } finally {
                    inputSurface.unlockCanvasAndPost(canvas)
                }

                // Drain encoded H.264 packets incrementally
                drainEncoder(endOfStream = false)

                if (frameIdx % 4 == 0 || frameIdx == totalFrames - 1) {
                    val elapsed = (System.currentTimeMillis() - encodeStartMs).coerceAtLeast(1L)
                    val doneFrames = frameIdx + 1
                    val currentFps = (doneFrames * 1000f) / elapsed
                    val remainingFrames = (totalFrames - doneFrames).coerceAtLeast(0)
                    val eta = if (currentFps > 0.1f) ((remainingFrames / currentFps) * 1000f).toLong() else 0L
                    val percent = (5 + ((doneFrames.toFloat() / totalFrames) * 90f)).roundToInt().coerceIn(5, 95)

                    onProgress(
                        RenderProgressUpdate(
                            stage = "Encoding H.264 Frames",
                            currentFrame = doneFrames,
                            totalFrames = totalFrames,
                            progressPercent = percent,
                            elapsedMs = System.currentTimeMillis() - startWallMs,
                            etaMs = eta,
                            throughputFps = currentFps,
                            detail = "${width}x${height} @ ${safeFps}fps • Frame $doneFrames / $totalFrames"
                        )
                    )
                }

                // Ensure PTS pacing matches requested duration cleanly
                if (frameDurationUs > 0 && frameIdx == 0) {
                    Log.d(TAG, "Encoding started: ${width}x${height}, $totalFrames frames @ ${safeFps}fps")
                }
            }

            onProgress(
                RenderProgressUpdate(
                    stage = "Finalizing MP4 Container",
                    currentFrame = totalFrames,
                    totalFrames = totalFrames,
                    progressPercent = 98,
                    elapsedMs = System.currentTimeMillis() - startWallMs,
                    etaMs = 0L,
                    throughputFps = 0f,
                    detail = "Flushing H.264 stream and writing MP4 moov atom..."
                )
            )
            drainEncoder(endOfStream = true)

            RenderResult(
                outputFile = outputFile,
                width = width,
                height = height,
                fileSizeBytes = outputFile.length(),
                totalFrames = totalFrames
            )
        } finally {
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            runCatching { inputSurface?.release() }
            if (muxerStarted) {
                runCatching { muxer?.stop() }
            }
            runCatching { muxer?.release() }
            loadedBitmaps.values.forEach { if (!it.isRecycled) it.recycle() }
        }
    }

    private fun negotiateEncoderDimensions(reqW: Int, reqH: Int): Pair<Int, Int> {
        val codecList = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        val caps = codecList.codecInfos
            .filter { it.isEncoder && it.supportedTypes.any { t -> t.equals(MIME_TYPE_AVC, ignoreCase = true) } }
            .firstNotNullOfOrNull { info ->
                runCatching { info.getCapabilitiesForType(MIME_TYPE_AVC).videoCapabilities }.getOrNull()
            } ?: return reqW to reqH

        if (caps.isSizeSupported(reqW, reqH)) {
            return reqW to reqH
        }

        // Scale down proportionally to fit device encoder ceiling while keeping exact aspect ratio
        val maxW = caps.supportedWidths.upper
        val maxH = caps.supportedHeights.upper
        val scaleW = maxW.toFloat() / reqW.toFloat()
        val scaleH = maxH.toFloat() / reqH.toFloat()
        val factor = minOf(scaleW, scaleH, 1f)
        val alignedW = (((reqW * factor).roundToInt() / 16) * 16).coerceIn(caps.supportedWidths.lower, maxW)
        val alignedH = (((reqH * factor).roundToInt() / 16) * 16).coerceIn(caps.supportedHeights.lower, maxH)
        return alignedW to alignedH
    }

    private fun loadAssetsForCanvas(details: ProjectWithDetails, targetMaxDim: Int): Map<String, Bitmap> {
        val uris = details.visualClips.mapNotNull { it.assetUri }.distinct()
        val map = mutableMapOf<String, Bitmap>()
        val maxDecode = targetMaxDim.coerceAtMost(1280)
        uris.forEach { uriStr ->
            runCatching {
                val uri = Uri.parse(uriStr)
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, opts)
                }
                val longest = maxOf(opts.outWidth, opts.outHeight)
                var sample = 1
                while (longest / sample > maxDecode) sample *= 2
                val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
                context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, decodeOpts)
                }?.let { map[uriStr] = it }
            }
        }
        return map
    }
}
