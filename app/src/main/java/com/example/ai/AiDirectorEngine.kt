package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import com.example.data.local.TextOverlayEntity
import com.example.data.local.TimelineClipEntity
import com.example.domain.AspectRatioOption
import com.example.domain.ClipTrackType
import com.example.domain.MotionPreset
import com.example.domain.OverlayPosition
import com.example.domain.TransitionType
import com.example.domain.VisualStylePreset
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import kotlin.math.roundToLong

private const val TAG = "AiDirectorEngine"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

data class DirectorProgressUpdate(
    val stepIndex: Int,
    val totalSteps: Int,
    val stageTitle: String,
    val detail: String,
    val progress: Float
)

data class DirectedStoryboardResult(
    val projectTitle: String,
    val directorSummary: String,
    val visualClips: List<TimelineClipEntity>,
    val codeClips: List<TimelineClipEntity>,
    val overlays: List<TextOverlayEntity>
)

data class RemixedSceneResult(
    val title: String,
    val visualPrompt: String,
    val narrationLine: String,
    val codeSnippet: String,
    val motionPreset: String,
    val transitionType: String,
    val backgroundColorHex: String,
    val accentColorHex: String
)

class AiDirectorEngine(private val appContext: Context) {

    private val storyboardSchema: Schema = Schema.obj(
        properties = mapOf(
            "projectTitle" to Schema.string(description = "Concise cinematic video title (2 to 6 words)"),
            "directorSummary" to Schema.string(description = "One-sentence creative direction summary"),
            "scenes" to Schema.array(
                description = "Ordered sequential visual scenes covering the requested video duration",
                items = Schema.obj(
                    properties = mapOf(
                        "title" to Schema.string(description = "Short punchy scene title"),
                        "visualPrompt" to Schema.string(description = "Cinematic visual direction for the frame"),
                        "narrationLine" to Schema.string(description = "Concise voiceover or headline beat"),
                        "durationSeconds" to Schema.double(description = "Scene duration in seconds"),
                        "codeSnippet" to Schema.string(description = "Optional short focused code snippet (3 to 8 lines) relevant to this scene, or empty string if none"),
                        "transitionType" to Schema.enumeration(
                            values = TransitionType.entries.map { it.name },
                            description = "Transition entering this scene"
                        ),
                        "motionPreset" to Schema.enumeration(
                            values = MotionPreset.entries.map { it.name },
                            description = "Camera or code motion style"
                        ),
                        "backgroundColorHex" to Schema.string(description = "Dark cinema hex color like #0D1017"),
                        "accentColorHex" to Schema.string(description = "Vibrant accent hex color like #F59E0B or #38BDF8"),
                        "useReferenceAssetIndex" to Schema.integer(description = "0-based index of attached reference image to showcase, or -1 for none")
                    ),
                    optionalProperties = listOf("codeSnippet", "useReferenceAssetIndex")
                )
            ),
            "overlays" to Schema.array(
                description = "Timed kinetic title or lower-third caption overlays across the video",
                items = Schema.obj(
                    properties = mapOf(
                        "text" to Schema.string(description = "Primary overlay headline"),
                        "subtitle" to Schema.string(description = "Short supporting sub-label"),
                        "startSeconds" to Schema.double(description = "Start timestamp in seconds"),
                        "durationSeconds" to Schema.double(description = "Display duration in seconds"),
                        "position" to Schema.enumeration(
                            values = OverlayPosition.entries.map { it.name },
                            description = "Screen placement"
                        ),
                        "accentHex" to Schema.string(description = "Accent hex color like #F59E0B")
                    ),
                    optionalProperties = listOf("subtitle")
                )
            )
        )
    )

    private val remixSceneSchema: Schema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string(description = "Fresh punchy scene title"),
            "visualPrompt" to Schema.string(description = "Updated visual direction"),
            "narrationLine" to Schema.string(description = "Updated narration beat"),
            "codeSnippet" to Schema.string(description = "Optional short code snippet or empty string"),
            "transitionType" to Schema.enumeration(values = TransitionType.entries.map { it.name }),
            "motionPreset" to Schema.enumeration(values = MotionPreset.entries.map { it.name }),
            "backgroundColorHex" to Schema.string(description = "Dark hex background color"),
            "accentColorHex" to Schema.string(description = "Accent hex color")
        ),
        optionalProperties = listOf("codeSnippet")
    )

    private fun storyboardConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = storyboardSchema
        maxOutputTokens = 8192
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private fun remixConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = remixSceneSchema
        maxOutputTokens = 2048
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryDirectorModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = storyboardConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackDirectorModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = storyboardConfig(ThinkingLevel.MINIMAL)
        )
    }

    private val primaryRemixModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = remixConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackRemixModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = remixConfig(ThinkingLevel.MINIMAL)
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { it in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun generateStoryboard(
        prompt: String,
        codeInput: String,
        codeLanguage: String,
        referenceAssetUris: List<String>,
        targetDurationSec: Int,
        aspectRatio: AspectRatioOption,
        style: VisualStylePreset,
        onProgress: (DirectorProgressUpdate) -> Unit
    ): DirectedStoryboardResult {
        val clampedDurationSec = targetDurationSec.coerceIn(5, 600)
        val targetDurationMs = clampedDurationSec * 1000L
        val idealSceneCount = when {
            clampedDurationSec <= 12 -> 3
            clampedDurationSec <= 30 -> 5
            clampedDurationSec <= 75 -> 7
            clampedDurationSec <= 180 -> 9
            else -> 12
        }

        onProgress(
            DirectorProgressUpdate(
                stepIndex = 1,
                totalSteps = 4,
                stageTitle = "Parsing Multimodal Inputs",
                detail = "Preparing prompt, ${if (codeInput.isNotBlank()) "${codeInput.lines().size} lines of $codeLanguage code" else "story beats"}, and ${referenceAssetUris.size} reference asset(s)...",
                progress = 0.14f
            )
        )

        val bitmaps = loadScaledBitmaps(referenceAssetUris.take(3))

        onProgress(
            DirectorProgressUpdate(
                stepIndex = 2,
                totalSteps = 4,
                stageTitle = "Gemini AI Directing Scenes",
                detail = "Choreographing $idealSceneCount scenes for ${clampedDurationSec}s (${aspectRatio.label}) in ${style.label} style...",
                progress = 0.30f
            )
        )

        val trimmedCode = codeInput.trim().take(6000)
        val systemPrompt = buildString {
            appendLine("You are OpenReel's AI Video Director creating a frame-accurate multi-track video storyboard.")
            appendLine("Target exact total duration: $clampedDurationSec seconds.")
            appendLine("Aspect ratio: ${aspectRatio.label} (${aspectRatio.subtitle}).")
            appendLine("Visual style preset: ${style.label} — ${style.description}. Default bg ${style.defaultBgHex}, accent ${style.defaultAccentHex}.")
            appendLine("Produce exactly $idealSceneCount sequential scenes whose durationSeconds sum closely to $clampedDurationSec.")
            appendLine("Create 3 to ${minOf(idealSceneCount, 6)} crisp kinetic overlays positioned across the timeline.")
            if (trimmedCode.isNotEmpty()) {
                appendLine("The user provided $codeLanguage source code. Break meaningful excerpts (3 to 7 lines each) into scene codeSnippet fields and use CODE_TYPEWRITER motion where appropriate.")
            }
            if (bitmaps.isNotEmpty()) {
                appendLine("The user attached ${bitmaps.size} reference image(s) indexed 0..${bitmaps.lastIndex}. Assign useReferenceAssetIndex on relevant scenes to showcase them with KEN_BURNS or ZOOM_IN motion.")
            }
            appendLine("Keep backgroundColorHex dark/cinematic (#080A0F to #1E2433) and accentColorHex high-contrast.")
            appendLine()
            appendLine("USER CONCEPT / PROMPT:")
            appendLine(prompt.ifBlank { "Create a polished visual technical showcase video explaining the attached code and assets." })
            if (trimmedCode.isNotEmpty()) {
                appendLine()
                appendLine("USER CODE ($codeLanguage):")
                appendLine(trimmedCode)
            }
        }

        val multimodalInput = content {
            text(systemPrompt)
            bitmaps.forEach { bmp -> image(bmp) }
        }

        val jsonText = try {
            runWithFallback(primaryDirectorModel, fallbackDirectorModel) { model ->
                val buffer = StringBuilder()
                var chunks = 0
                model.generateContentStream(multimodalInput).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        buffer.append(delta)
                        chunks++
                        val streamProgress = (0.32f + (chunks * 0.025f)).coerceAtMost(0.76f)
                        onProgress(
                            DirectorProgressUpdate(
                                stepIndex = 2,
                                totalSteps = 4,
                                stageTitle = "Streaming AI Storyboard",
                                detail = "Receiving scene graph (${buffer.length} chars)...",
                                progress = streamProgress
                            )
                        )
                    }
                }
                buffer.toString()
            }
        } finally {
            bitmaps.forEach { if (!it.isRecycled) it.recycle() }
        }

        if (jsonText.isBlank()) {
            throw IllegalStateException("AI Director returned an empty response. Please try again.")
        }

        onProgress(
            DirectorProgressUpdate(
                stepIndex = 3,
                totalSteps = 4,
                stageTitle = "Assembling Multi-Track Timeline",
                detail = "Normalizing frame-accurate scene timings to ${clampedDurationSec}s...",
                progress = 0.86f
            )
        )

        val result = parseStoryboardJson(
            rawJson = jsonText,
            targetDurationMs = targetDurationMs,
            codeLanguage = codeLanguage,
            referenceAssetUris = referenceAssetUris,
            style = style
        )

        onProgress(
            DirectorProgressUpdate(
                stepIndex = 4,
                totalSteps = 4,
                stageTitle = "Caching to Room Database",
                detail = "Prepared ${result.visualClips.size} visual scenes, ${result.codeClips.size} code tracks, and ${result.overlays.size} overlays.",
                progress = 0.96f
            )
        )

        return result
    }

    suspend fun remixScene(
        projectPrompt: String,
        clip: TimelineClipEntity,
        style: VisualStylePreset
    ): RemixedSceneResult {
        val remixPrompt = buildString {
            appendLine("Remix this single video scene to make it sharper, more cinematic, and more engaging.")
            appendLine("Project concept: $projectPrompt")
            appendLine("Visual style: ${style.label} (${style.description})")
            appendLine("Current scene title: ${clip.title}")
            appendLine("Current visual direction: ${clip.visualPrompt}")
            appendLine("Current narration: ${clip.narrationLine}")
            if (clip.codeSnippet.isNotBlank()) {
                appendLine("Current code (${clip.codeLanguage}):\n${clip.codeSnippet}")
            }
        }

        val jsonText = runWithFallback(primaryRemixModel, fallbackRemixModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(remixPrompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }

        if (jsonText.isBlank()) {
            throw IllegalStateException("AI returned an empty scene remix.")
        }

        val obj = JSONObject(jsonText)
        return RemixedSceneResult(
            title = obj.optString("title", clip.title).ifBlank { clip.title },
            visualPrompt = obj.optString("visualPrompt", clip.visualPrompt).ifBlank { clip.visualPrompt },
            narrationLine = obj.optString("narrationLine", clip.narrationLine),
            codeSnippet = obj.optString("codeSnippet", clip.codeSnippet),
            motionPreset = MotionPreset.fromName(obj.optString("motionPreset", clip.motionPreset)).name,
            transitionType = TransitionType.fromName(obj.optString("transitionType", clip.transitionType)).name,
            backgroundColorHex = sanitizeHex(obj.optString("backgroundColorHex"), style.defaultBgHex),
            accentColorHex = sanitizeHex(obj.optString("accentColorHex"), style.defaultAccentHex)
        )
    }

    private fun parseStoryboardJson(
        rawJson: String,
        targetDurationMs: Long,
        codeLanguage: String,
        referenceAssetUris: List<String>,
        style: VisualStylePreset
    ): DirectedStoryboardResult {
        val root = JSONObject(rawJson)
        val projectTitle = root.optString("projectTitle", "Untitled Reel").ifBlank { "Untitled Reel" }
        val summary = root.optString("directorSummary", "AI-directed multi-track timeline.")
        val scenesArray = root.optJSONArray("scenes")

        val rawScenes = mutableListOf<JSONObject>()
        if (scenesArray != null) {
            for (i in 0 until scenesArray.length()) {
                scenesArray.optJSONObject(i)?.let { rawScenes.add(it) }
            }
        }
        if (rawScenes.isEmpty()) {
            throw IllegalStateException("AI Director response did not include any scenes.")
        }

        // Normalize scene durations proportionally so total matches targetDurationMs cleanly
        val rawDurations = rawScenes.map { it.optDouble("durationSeconds", 4.0).coerceAtLeast(1.5) }
        val sumRaw = rawDurations.sum().coerceAtLeast(1.0)
        val normalizedDurations = rawDurations.mapIndexed { idx, d ->
            if (idx == rawScenes.lastIndex) {
                0L // calculated after loop so exact sum matches targetDurationMs
            } else {
                val scaled = ((d / sumRaw) * targetDurationMs).roundToLong()
                // Snap to nearest 250ms, min 1500ms
                ((scaled / 250L) * 250L).coerceAtLeast(1_500L)
            }
        }.toMutableList()

        val allocatedSoFar = normalizedDurations.dropLast(1).sum()
        val remaining = (targetDurationMs - allocatedSoFar).coerceAtLeast(1_500L)
        normalizedDurations[normalizedDurations.lastIndex] = remaining

        val visualClips = mutableListOf<TimelineClipEntity>()
        val codeClips = mutableListOf<TimelineClipEntity>()
        var cursorMs = 0L

        rawScenes.forEachIndexed { index, scene ->
            val durationMs = normalizedDurations[index]
            val title = scene.optString("title", "Scene ${index + 1}").ifBlank { "Scene ${index + 1}" }
            val visualPrompt = scene.optString("visualPrompt", "Cinematic establishing shot")
            val narration = scene.optString("narrationLine", title)
            val codeSnippet = scene.optString("codeSnippet", "").trim()
            val transition = TransitionType.fromName(scene.optString("transitionType")).name
            val motion = MotionPreset.fromName(scene.optString("motionPreset")).name
            val bgHex = sanitizeHex(scene.optString("backgroundColorHex"), style.defaultBgHex)
            val accentHex = sanitizeHex(scene.optString("accentColorHex"), style.defaultAccentHex)

            val refIndex = scene.optInt("useReferenceAssetIndex", -1)
            val assetUri = if (refIndex in referenceAssetUris.indices) {
                referenceAssetUris[refIndex]
            } else if (referenceAssetUris.isNotEmpty() && index % 2 == 0) {
                referenceAssetUris[index % referenceAssetUris.size]
            } else {
                null
            }

            visualClips.add(
                TimelineClipEntity(
                    projectId = 0L,
                    trackType = ClipTrackType.VISUAL.name,
                    orderIndex = index,
                    title = title,
                    visualPrompt = visualPrompt,
                    narrationLine = narration,
                    codeSnippet = "",
                    codeLanguage = codeLanguage,
                    assetUri = assetUri,
                    startMs = cursorMs,
                    durationMs = durationMs,
                    transitionType = if (index == 0) TransitionType.CUT.name else transition,
                    motionPreset = motion,
                    backgroundColorHex = bgHex,
                    accentColorHex = accentHex
                )
            )

            if (codeSnippet.isNotEmpty()) {
                val codeDur = (durationMs * 0.85f).roundToLong().coerceAtLeast(1_500L)
                val codeStart = cursorMs + ((durationMs - codeDur) / 2L).coerceAtLeast(0L)
                codeClips.add(
                    TimelineClipEntity(
                        projectId = 0L,
                        trackType = ClipTrackType.CODE.name,
                        orderIndex = codeClips.size,
                        title = "$codeLanguage • $title",
                        visualPrompt = "Animated $codeLanguage code block",
                        narrationLine = "",
                        codeSnippet = codeSnippet,
                        codeLanguage = codeLanguage,
                        assetUri = null,
                        startMs = codeStart,
                        durationMs = codeDur,
                        transitionType = TransitionType.CROSSFADE.name,
                        motionPreset = MotionPreset.CODE_TYPEWRITER.name,
                        backgroundColorHex = "#0B1220",
                        accentColorHex = "#38BDF8"
                    )
                )
            }

            cursorMs += durationMs
        }

        val totalMs = cursorMs.coerceAtLeast(targetDurationMs)
        val overlays = mutableListOf<TextOverlayEntity>()
        val overlaysArray = root.optJSONArray("overlays")
        if (overlaysArray != null) {
            for (i in 0 until overlaysArray.length()) {
                val ov = overlaysArray.optJSONObject(i) ?: continue
                val text = ov.optString("text", "").trim()
                if (text.isEmpty()) continue
                val startMs = (ov.optDouble("startSeconds", i * 3.0) * 1000.0)
                    .roundToLong()
                    .coerceIn(0L, (totalMs - 1_500L).coerceAtLeast(0L))
                val durMs = (ov.optDouble("durationSeconds", 3.5) * 1000.0)
                    .roundToLong()
                    .coerceIn(1_200L, (totalMs - startMs).coerceAtLeast(1_200L))
                overlays.add(
                    TextOverlayEntity(
                        projectId = 0L,
                        text = text,
                        subtitle = ov.optString("subtitle", "").trim(),
                        startMs = startMs,
                        durationMs = durMs,
                        position = OverlayPosition.fromName(ov.optString("position")).name,
                        accentHex = sanitizeHex(ov.optString("accentHex"), style.defaultAccentHex)
                    )
                )
            }
        }

        return DirectedStoryboardResult(
            projectTitle = projectTitle,
            directorSummary = summary,
            visualClips = visualClips,
            codeClips = codeClips,
            overlays = overlays
        )
    }

    private suspend fun loadScaledBitmaps(uriStrings: List<String>): List<Bitmap> =
        withContext(Dispatchers.IO) {
            uriStrings.mapNotNull { uriString ->
                runCatching {
                    val uri = Uri.parse(uriString)
                    val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    appContext.contentResolver.openInputStream(uri)?.use {
                        BitmapFactory.decodeStream(it, null, boundsOpts)
                    }
                    val maxDim = maxOf(boundsOpts.outWidth, boundsOpts.outHeight)
                    var sample = 1
                    while (maxDim / sample > 1024) {
                        sample *= 2
                    }
                    val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
                    appContext.contentResolver.openInputStream(uri)?.use {
                        BitmapFactory.decodeStream(it, null, decodeOpts)
                    }
                }.getOrNull()
            }
        }

    private fun sanitizeHex(raw: String?, fallback: String): String {
        val candidate = raw?.trim().orEmpty()
        return if (Regex("^#[0-9A-Fa-f]{6}$").matches(candidate)) candidate else fallback
    }
}
