package com.example.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.example.data.local.ProjectWithDetails
import com.example.data.local.TextOverlayEntity
import com.example.data.local.TimelineClipEntity
import com.example.domain.MotionPreset
import com.example.domain.OverlayPosition
import com.example.domain.TimecodeFormatter
import com.example.domain.TransitionType
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Deterministic Canvas frame renderer shared between the live cinema preview monitor
 * and the on-device MediaCodec H.264 MP4 exporter.
 */
object FrameCompositor {

    private const val TRANSITION_WINDOW_MS = 650L

    fun drawFrame(
        canvas: Canvas,
        width: Float,
        height: Float,
        timeMs: Long,
        details: ProjectWithDetails,
        loadedAssets: Map<String, Bitmap>,
        showTimecodeHud: Boolean = false
    ) {
        val visuals = details.visualClips
        if (visuals.isEmpty()) {
            canvas.drawColor(Color.parseColor("#0B0C10"))
            return
        }

        val activeIndex = visuals.indexOfLast { timeMs >= it.startMs }.coerceAtLeast(0)
        val activeClip = visuals[activeIndex]
        val prevClip = if (activeIndex > 0) visuals[activeIndex - 1] else null

        val localMs = (timeMs - activeClip.startMs).coerceAtLeast(0L)
        val clipProgress = (localMs.toFloat() / activeClip.durationMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
        val transitionType = TransitionType.fromName(activeClip.transitionType)
        val transitionFraction = if (prevClip != null && transitionType != TransitionType.CUT) {
            (localMs.toFloat() / TRANSITION_WINDOW_MS.toFloat()).coerceIn(0f, 1f)
        } else {
            1f
        }

        // Draw incoming / transitioning scene
        if (prevClip != null && transitionFraction < 1f) {
            val prevProgress = 1f
            when (transitionType) {
                TransitionType.CROSSFADE -> {
                    drawVisualScene(canvas, width, height, prevClip, prevProgress, timeMs, loadedAssets, 255)
                    val alpha = (transitionFraction * 255f).toInt().coerceIn(0, 255)
                    val layerId = canvas.saveLayerAlpha(0f, 0f, width, height, alpha)
                    drawVisualScene(canvas, width, height, activeClip, clipProgress, timeMs, loadedAssets, 255)
                    canvas.restoreToCount(layerId)
                }
                TransitionType.SLIDE_LEFT -> {
                    val ease = easeOutCubic(transitionFraction)
                    canvas.save()
                    canvas.translate(-width * ease, 0f)
                    drawVisualScene(canvas, width, height, prevClip, prevProgress, timeMs, loadedAssets, 255)
                    canvas.restore()

                    canvas.save()
                    canvas.translate(width * (1f - ease), 0f)
                    drawVisualScene(canvas, width, height, activeClip, clipProgress, timeMs, loadedAssets, 255)
                    canvas.restore()
                }
                TransitionType.WIPE_RIGHT -> {
                    drawVisualScene(canvas, width, height, prevClip, prevProgress, timeMs, loadedAssets, 255)
                    val ease = easeOutCubic(transitionFraction)
                    canvas.save()
                    canvas.clipRect(0f, 0f, width * ease, height)
                    drawVisualScene(canvas, width, height, activeClip, clipProgress, timeMs, loadedAssets, 255)
                    canvas.restore()
                }
                TransitionType.DIP_TO_BLACK -> {
                    if (transitionFraction < 0.5f) {
                        drawVisualScene(canvas, width, height, prevClip, prevProgress, timeMs, loadedAssets, 255)
                        val blackAlpha = ((transitionFraction * 2f) * 255f).toInt().coerceIn(0, 255)
                        canvas.drawColor(Color.argb(blackAlpha, 5, 6, 9))
                    } else {
                        drawVisualScene(canvas, width, height, activeClip, clipProgress, timeMs, loadedAssets, 255)
                        val blackAlpha = (((1f - transitionFraction) * 2f) * 255f).toInt().coerceIn(0, 255)
                        canvas.drawColor(Color.argb(blackAlpha, 5, 6, 9))
                    }
                }
                TransitionType.CUT -> {
                    drawVisualScene(canvas, width, height, activeClip, clipProgress, timeMs, loadedAssets, 255)
                }
            }
        } else {
            drawVisualScene(canvas, width, height, activeClip, clipProgress, timeMs, loadedAssets, 255)
        }

        // Draw active Code track overlay (C1)
        val activeCodeClip = details.codeClips.firstOrNull {
            timeMs in it.startMs..(it.startMs + it.durationMs)
        }
        if (activeCodeClip != null && activeCodeClip.codeSnippet.isNotBlank()) {
            val codeLocal = (timeMs - activeCodeClip.startMs).coerceAtLeast(0L)
            val codeProgress = (codeLocal.toFloat() / activeCodeClip.durationMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
            drawCodeCard(canvas, width, height, activeCodeClip, codeProgress)
        }

        // Draw active Text Overlays (T1)
        details.sortedOverlays
            .filter { timeMs in it.startMs..(it.startMs + it.durationMs) }
            .forEach { overlay ->
                val ovLocal = (timeMs - overlay.startMs).coerceAtLeast(0L)
                val fadeIn = (ovLocal / 300f).coerceIn(0f, 1f)
                val fadeOut = ((overlay.startMs + overlay.durationMs - timeMs) / 300f).coerceIn(0f, 1f)
                val alphaFactor = min(fadeIn, fadeOut)
                drawTextOverlay(canvas, width, height, overlay, alphaFactor)
            }

        // Subtle bottom progress bar for cinema polish
        val totalProgress = (timeMs.toFloat() / details.totalDurationMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
        val accentColor = safeParseColor(activeClip.accentColorHex, 0xFFF59E0B.toInt())
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(65, 255, 255, 255)
        }
        val barH = (height * 0.008f).coerceAtLeast(3f)
        canvas.drawRect(0f, height - barH, width, height, barPaint)
        barPaint.color = accentColor
        canvas.drawRect(0f, height - barH, width * totalProgress, height, barPaint)

        if (showTimecodeHud) {
            drawTimecodeBadge(canvas, width, height, timeMs, details.totalDurationMs, activeClip.title)
        }
    }

    private fun drawVisualScene(
        canvas: Canvas,
        width: Float,
        height: Float,
        clip: TimelineClipEntity,
        progress: Float,
        globalTimeMs: Long,
        loadedAssets: Map<String, Bitmap>,
        alpha: Int
    ) {
        val bgColor = safeParseColor(clip.backgroundColorHex, 0xFF0D1017.toInt())
        val accentColor = safeParseColor(clip.accentColorHex, 0xFFF59E0B.toInt())

        // 1. Atmospheric gradient backdrop
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, width, height,
                intArrayOf(darken(bgColor, 0.72f), bgColor, blend(bgColor, accentColor, 0.18f)),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, width, height, bgPaint)

        // 2. Animated ambient cinema glow orb
        val phase = (globalTimeMs / 2400.0) * PI
        val orbX = width * (0.25f + 0.5f * ((sin(phase) + 1.0) / 2.0).toFloat())
        val orbY = height * (0.3f + 0.35f * ((cos(phase * 0.7) + 1.0) / 2.0).toFloat())
        val orbRadius = min(width, height) * 0.65f
        val orbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                orbX, orbY, orbRadius,
                intArrayOf(withAlpha(accentColor, 82), withAlpha(accentColor, 18), Color.TRANSPARENT),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(orbX, orbY, orbRadius, orbPaint)

        // 3. Reference image with camera motion preset (if attached)
        val assetBitmap = clip.assetUri?.let { loadedAssets[it] }
        if (assetBitmap != null && !assetBitmap.isRecycled) {
            drawMotionBitmap(canvas, width, height, assetBitmap, MotionPreset.fromName(clip.motionPreset), progress)
            // Cinema vignette scrim so typography pops clearly
            val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, 0f, 0f, height,
                    intArrayOf(Color.argb(135, 8, 10, 15), Color.argb(70, 8, 10, 15), Color.argb(200, 8, 10, 15)),
                    floatArrayOf(0f, 0.45f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, width, height, scrimPaint)
        } else {
            // Subtle architectural studio grid & floating light bars
            drawStudioGrid(canvas, width, height, accentColor, progress)
        }

        // 4. Scene editorial title & visual beat text
        val scale = min(width, height) / 720f
        val padX = width * 0.075f
        val topY = height * 0.14f

        // Accent vertical pill + scene index label
        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(accentColor, alpha)
        }
        canvas.drawRoundRect(
            RectF(padX, topY, padX + 6f * scale, topY + 34f * scale),
            4f * scale, 4f * scale, accentPaint
        )

        val eyebrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(accentColor, alpha)
            textSize = 18f * scale
            typeface = Typeface.MONOSPACE
            letterSpacing = 0.12f
        }
        canvas.drawText(
            "SCENE %02d  •  %s".format(clip.orderIndex + 1, MotionPreset.fromName(clip.motionPreset).label.uppercase()),
            padX + 18f * scale,
            topY + 24f * scale,
            eyebrowPaint
        )

        // Scene Headline with gentle entrance offset
        val enterEase = easeOutCubic((progress * 4.5f).coerceIn(0f, 1f))
        val slideY = (1f - enterEase) * 20f * scale
        val headlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(Color.WHITE, (alpha * enterEase).toInt())
            textSize = (if (width < height) 44f else 48f) * scale
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val titleLines = wrapText(clip.title, headlinePaint, width - padX * 2f).take(2)
        var cursorY = topY + 86f * scale + slideY
        titleLines.forEach { line ->
            canvas.drawText(line, padX, cursorY, headlinePaint)
            cursorY += headlinePaint.textSize * 1.18f
        }

        // Narration / Visual Beat subtext (placed cleanly below title when no code card covers center)
        val beatText = clip.narrationLine.ifBlank { clip.visualPrompt }
        if (beatText.isNotBlank()) {
            val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = withAlpha(Color.parseColor("#CBD5E1"), (alpha * enterEase).toInt())
                textSize = 23f * scale
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            }
            val subLines = wrapText(beatText, subPaint, width - padX * 2f).take(2)
            cursorY += 10f * scale
            subLines.forEach { line ->
                canvas.drawText(line, padX, cursorY, subPaint)
                cursorY += subPaint.textSize * 1.32f
            }
        }
    }

    private fun drawMotionBitmap(
        canvas: Canvas,
        width: Float,
        height: Float,
        bitmap: Bitmap,
        preset: MotionPreset,
        progress: Float
    ) {
        val imgRatio = bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1)
        val viewRatio = width / height.coerceAtLeast(1f)
        val baseScale = if (imgRatio > viewRatio) {
            height / bitmap.height.toFloat()
        } else {
            width / bitmap.width.toFloat()
        }

        val (zoom, panXFrac, panYFrac) = when (preset) {
            MotionPreset.KEN_BURNS -> Triple(1.04f + 0.12f * progress, -0.03f + 0.06f * progress, -0.02f + 0.04f * progress)
            MotionPreset.ZOOM_IN -> Triple(1.0f + 0.16f * progress, 0f, 0f)
            MotionPreset.PAN_LEFT -> Triple(1.14f, 0.05f - 0.10f * progress, 0f)
            MotionPreset.CODE_TYPEWRITER -> Triple(1.05f, 0f, 0f)
            MotionPreset.STATIC -> Triple(1.0f, 0f, 0f)
        }

        val drawW = bitmap.width * baseScale * zoom
        val drawH = bitmap.height * baseScale * zoom
        val left = (width - drawW) / 2f + panXFrac * width
        val top = (height - drawH) / 2f + panYFrac * height

        val dst = RectF(left, top, left + drawW, top + drawH)
        val src = Rect(0, 0, bitmap.width, bitmap.height)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(bitmap, src, dst, paint)
    }

    private fun drawStudioGrid(
        canvas: Canvas,
        width: Float,
        height: Float,
        accentColor: Int,
        progress: Float
    ) {
        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(Color.WHITE, 14)
            strokeWidth = 1.5f
        }
        val step = min(width, height) / 9f
        var x = (progress * step) % step
        while (x < width) {
            canvas.drawLine(x, 0f, x, height, gridPaint)
            x += step
        }
        var y = 0f
        while (y < height) {
            canvas.drawLine(0f, y, width, y, gridPaint)
            y += step
        }

        // Animated cinema waveform accents along the right/bottom edge
        val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(accentColor, 55)
            strokeWidth = 3f
            strokeCap = Paint.Cap.ROUND
        }
        val barCount = 28
        val startX = width * 0.08f
        val spanW = width * 0.84f
        val baseY = height * 0.86f
        for (i in 0 until barCount) {
            val bx = startX + (spanW / barCount) * i
            val amp = (sin((i * 0.55 + progress * 6.0)) * 0.5 + 0.5).toFloat()
            val bh = (8f + amp * 34f) * (min(width, height) / 720f)
            canvas.drawLine(bx, baseY - bh, bx, baseY + bh * 0.4f, wavePaint)
        }
    }

    private fun drawCodeCard(
        canvas: Canvas,
        width: Float,
        height: Float,
        clip: TimelineClipEntity,
        progress: Float
    ) {
        val scale = min(width, height) / 720f
        val cardW = width * 0.85f
        val cardH = height * 0.42f
        val left = (width - cardW) / 2f
        val top = height * 0.37f
        val rect = RectF(left, top, left + cardW, top + cardH)
        val radius = 18f * scale

        // Card shadow & glass body
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(228, 12, 16, 26)
        }
        canvas.drawRoundRect(rect, radius, radius, bgPaint)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(170, 56, 189, 248)
            style = Paint.Style.STROKE
            strokeWidth = 2f * scale
        }
        canvas.drawRoundRect(rect, radius, radius, borderPaint)

        // Header bar with terminal dots + language tag
        val headerH = 40f * scale
        val headerRect = RectF(left, top, left + cardW, top + headerH)
        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(245, 22, 27, 41)
        }
        canvas.drawRoundRect(headerRect, radius, radius, headerPaint)
        canvas.drawRect(left, top + headerH / 2f, left + cardW, top + headerH, headerPaint)

        val dotY = top + headerH / 2f
        val dotR = 5.5f * scale
        val dotColors = intArrayOf(0xFFEF4444.toInt(), 0xFFF59E0B.toInt(), 0xFF10B981.toInt())
        dotColors.forEachIndexed { i, c ->
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c }
            canvas.drawCircle(left + (22f + i * 18f) * scale, dotY, dotR, p)
        }

        val langPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#38BDF8")
            textSize = 15f * scale
            typeface = Typeface.MONOSPACE
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText(clip.codeLanguage.uppercase(), left + cardW - 18f * scale, dotY + 5f * scale, langPaint)

        // Typewriter progressive reveal
        val fullCode = clip.codeSnippet.trimEnd()
        val revealChars = (fullCode.length * (progress / 0.78f).coerceIn(0f, 1f)).toInt()
        val visibleCode = fullCode.take(revealChars)
        val lines = visibleCode.split("\n").take(9)

        val lineNumPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#475569")
            textSize = 17f * scale
            typeface = Typeface.MONOSPACE
        }
        val codePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 17f * scale
            typeface = Typeface.MONOSPACE
        }

        canvas.save()
        canvas.clipRect(left + 12f * scale, top + headerH + 6f * scale, left + cardW - 12f * scale, top + cardH - 10f * scale)
        var cy = top + headerH + 30f * scale
        val lineStep = 25f * scale
        lines.forEachIndexed { idx, line ->
            canvas.drawText("%2d".format(idx + 1), left + 18f * scale, cy, lineNumPaint)
            val trimmedLine = line.take(54)
            codePaint.color = when {
                trimmedLine.trimStart().startsWith("//") || trimmedLine.trimStart().startsWith("#") ->
                    Color.parseColor("#64748B")
                trimmedLine.contains("fun ") || trimmedLine.contains("def ") ||
                    trimmedLine.contains("function ") || trimmedLine.contains("suspend ") ->
                    Color.parseColor("#38BDF8")
                trimmedLine.contains("return") || trimmedLine.contains("emit") || trimmedLine.contains("val ") ->
                    Color.parseColor("#F59E0B")
                else -> Color.parseColor("#E2E8F0")
            }
            val displayText = if (idx == lines.lastIndex && revealChars < fullCode.length) "$trimmedLine▌" else trimmedLine
            canvas.drawText(displayText, left + 54f * scale, cy, codePaint)
            cy += lineStep
        }
        canvas.restore()
    }

    private fun drawTextOverlay(
        canvas: Canvas,
        width: Float,
        height: Float,
        overlay: TextOverlayEntity,
        alphaFactor: Float
    ) {
        if (alphaFactor <= 0.01f) return
        val alpha = (alphaFactor * 255f).toInt().coerceIn(0, 255)
        val scale = min(width, height) / 720f
        val accentColor = safeParseColor(overlay.accentHex, 0xFFF59E0B.toInt())

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(Color.WHITE, alpha)
            textSize = 26f * scale
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(Color.parseColor("#CBD5E1"), alpha)
            textSize = 17f * scale
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }

        val maxTextW = width * 0.78f
        val textW = maxOf(
            titlePaint.measureText(overlay.text.take(48)),
            if (overlay.subtitle.isNotBlank()) subPaint.measureText(overlay.subtitle.take(64)) else 0f
        ).coerceAtMost(maxTextW)

        val pillPadX = 24f * scale
        val pillPadY = 16f * scale
        val pillW = (textW + pillPadX * 2f + 12f * scale).coerceAtLeast(width * 0.34f)
        val pillH = if (overlay.subtitle.isNotBlank()) 82f * scale else 56f * scale

        val left = when (OverlayPosition.fromName(overlay.position)) {
            OverlayPosition.CENTER -> (width - pillW) / 2f
            OverlayPosition.TOP, OverlayPosition.LOWER_THIRD -> width * 0.075f
        }
        val top = when (OverlayPosition.fromName(overlay.position)) {
            OverlayPosition.TOP -> height * 0.05f
            OverlayPosition.CENTER -> (height - pillH) / 2f
            OverlayPosition.LOWER_THIRD -> height * 0.81f - pillH * 0.3f
        }

        val rect = RectF(left, top, left + pillW, top + pillH)
        val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb((alpha * 0.86f).toInt(), 14, 17, 25)
        }
        canvas.drawRoundRect(rect, 14f * scale, 14f * scale, pillPaint)

        // Left cinema accent bar
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(accentColor, alpha)
        }
        canvas.drawRoundRect(
            RectF(left + 8f * scale, top + 10f * scale, left + 14f * scale, top + pillH - 10f * scale),
            3f * scale, 3f * scale, barPaint
        )

        val textX = left + 26f * scale
        canvas.drawText(overlay.text.take(48), textX, top + pillPadY + 20f * scale, titlePaint)
        if (overlay.subtitle.isNotBlank()) {
            canvas.drawText(overlay.subtitle.take(64), textX, top + pillPadY + 46f * scale, subPaint)
        }
    }

    private fun drawTimecodeBadge(
        canvas: Canvas,
        width: Float,
        height: Float,
        timeMs: Long,
        totalMs: Long,
        sceneTitle: String
    ) {
        val scale = min(width, height) / 720f
        val text = "${TimecodeFormatter.formatTimecode(timeMs)} / ${TimecodeFormatter.formatTimecode(totalMs)}"
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F59E0B")
            textSize = 15f * scale
            typeface = Typeface.MONOSPACE
            textAlign = Paint.Align.RIGHT
        }
        val tw = paint.measureText(text)
        val rect = RectF(
            width - tw - 32f * scale,
            16f * scale,
            width - 14f * scale,
            44f * scale
        )
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(180, 10, 12, 18)
        }
        canvas.drawRoundRect(rect, 8f * scale, 8f * scale, bg)
        canvas.drawText(text, width - 22f * scale, 35f * scale, paint)
    }

    private fun wrapText(text: String, paint: Paint, maxWidth: Float): List<String> {
        val words = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val lines = mutableListOf<String>()
        var current = StringBuilder()
        for (word in words) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (paint.measureText(candidate) <= maxWidth) {
                current = StringBuilder(candidate)
            } else {
                if (current.isNotEmpty()) lines.add(current.toString())
                current = StringBuilder(word)
            }
        }
        if (current.isNotEmpty()) lines.add(current.toString())
        return lines
    }

    private fun easeOutCubic(t: Float): Float {
        val inv = 1f - t.coerceIn(0f, 1f)
        return 1f - inv * inv * inv
    }

    private fun safeParseColor(hex: String, fallback: Int): Int =
        runCatching { Color.parseColor(hex) }.getOrDefault(fallback)

    private fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    private fun darken(color: Int, factor: Float): Int = Color.rgb(
        (Color.red(color) * factor).toInt().coerceIn(0, 255),
        (Color.green(color) * factor).toInt().coerceIn(0, 255),
        (Color.blue(color) * factor).toInt().coerceIn(0, 255)
    )

    private fun blend(c1: Int, c2: Int, ratio: Float): Int {
        val inv = 1f - ratio
        return Color.rgb(
            (Color.red(c1) * inv + Color.red(c2) * ratio).toInt().coerceIn(0, 255),
            (Color.green(c1) * inv + Color.green(c2) * ratio).toInt().coerceIn(0, 255),
            (Color.blue(c1) * inv + Color.blue(c2) * ratio).toInt().coerceIn(0, 255)
        )
    }
}
