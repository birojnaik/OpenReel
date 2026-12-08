package com.example.domain

import kotlin.math.roundToInt

enum class AspectRatioOption(
    val label: String,
    val subtitle: String,
    val widthRatio: Float,
    val heightRatio: Float
) {
    RATIO_16_9("16:9", "Widescreen / YouTube", 16f, 9f),
    RATIO_9_16("9:16", "Vertical / Shorts & Reels", 9f, 16f),
    RATIO_1_1("1:1", "Square / Feed", 1f, 1f),
    RATIO_4_5("4:5", "Portrait / Social", 4f, 5f),
    RATIO_21_9("21:9", "CinemaScope", 21f, 9f);

    val floatRatio: Float get() = widthRatio / heightRatio

    fun computeDimensions(resolution: ResolutionOption): Pair<Int, Int> {
        val baseShort = resolution.shortEdge
        val rawW: Int
        val rawH: Int
        if (widthRatio >= heightRatio) {
            rawH = baseShort
            rawW = (baseShort * (widthRatio / heightRatio)).roundToInt()
        } else {
            rawW = baseShort
            rawH = (baseShort * (heightRatio / widthRatio)).roundToInt()
        }
        // Align to multiples of 16 for H.264 MediaCodec macroblock compatibility
        val alignedW = ((rawW + 8) / 16) * 16
        val alignedH = ((rawH + 8) / 16) * 16
        return alignedW.coerceAtLeast(160) to alignedH.coerceAtLeast(160)
    }

    companion object {
        fun fromName(name: String): AspectRatioOption =
            entries.firstOrNull { it.name == name } ?: RATIO_16_9
    }
}

enum class ResolutionOption(
    val label: String,
    val badge: String,
    val shortEdge: Int,
    val bitrateBps: Int
) {
    SD_480P("480p SD", "Fast Draft", 480, 2_500_000),
    HD_720P("720p HD", "Balanced", 720, 5_000_000),
    FHD_1080P("1080p Full HD", "Studio Crisp", 1080, 9_500_000),
    UHD_4K("4K UHD", "Master 2160p", 2160, 20_000_000);

    companion object {
        fun fromName(name: String): ResolutionOption =
            entries.firstOrNull { it.name == name } ?: HD_720P
    }
}

enum class FpsOption(val fps: Int, val label: String) {
    FPS_24(24, "24 fps Cinema"),
    FPS_30(30, "30 fps Standard"),
    FPS_60(60, "60 fps Smooth");

    companion object {
        fun fromInt(fps: Int): FpsOption = entries.firstOrNull { it.fps == fps } ?: FPS_30
    }
}

enum class ClipTrackType(val label: String) {
    VISUAL("V1 Visual"),
    CODE("C1 Code");

    companion object {
        fun fromName(name: String): ClipTrackType =
            entries.firstOrNull { it.name == name } ?: VISUAL
    }
}

enum class TransitionType(val label: String, val shortCode: String) {
    CUT("Hard Cut", "CUT"),
    CROSSFADE("Crossfade", "FADE"),
    SLIDE_LEFT("Slide Left", "SLIDE"),
    WIPE_RIGHT("Wipe", "WIPE"),
    DIP_TO_BLACK("Dip to Black", "DIP");

    companion object {
        fun fromName(name: String): TransitionType =
            entries.firstOrNull { it.name == name } ?: CROSSFADE
    }
}

enum class MotionPreset(val label: String) {
    KEN_BURNS("Ken Burns"),
    ZOOM_IN("Slow Push-In"),
    PAN_LEFT("Cinema Pan"),
    CODE_TYPEWRITER("Code Reveal"),
    STATIC("Locked Frame");

    companion object {
        fun fromName(name: String): MotionPreset =
            entries.firstOrNull { it.name == name } ?: KEN_BURNS
    }
}

enum class OverlayPosition(val label: String) {
    TOP("Top Bar"),
    CENTER("Center Title"),
    LOWER_THIRD("Lower Third");

    companion object {
        fun fromName(name: String): OverlayPosition =
            entries.firstOrNull { it.name == name } ?: LOWER_THIRD
    }
}

enum class VisualStylePreset(
    val label: String,
    val description: String,
    val defaultBgHex: String,
    val defaultAccentHex: String
) {
    DARK_CINEMA("Dark Cinema", "Obsidian grades & warm amber highlights", "#0D1017", "#F59E0B"),
    CYBER_TERMINAL("Code Terminal", "Carbon IDE aesthetic & electric cyan syntax", "#0B1220", "#38BDF8"),
    MINIMAL_DOC("Editorial Doc", "Clean slate geometry & crisp contrast", "#15171E", "#E2E8F0"),
    NEON_EXPLAINER("Kinetic Tech", "Deep indigo canvas & vibrant violet/cyan", "#120D24", "#A78BFA"),
    WARM_ANALOG("35mm Analog", "Warm charcoal grain & golden tungsten tones", "#17120E", "#FBBF24");

    companion object {
        fun fromName(name: String): VisualStylePreset =
            entries.firstOrNull { it.name == name } ?: DARK_CINEMA
    }
}

enum class RenderEngineType(val label: String) {
    LOCAL_MEDIACODEC("On-Device MP4 Engine"),
    REMOTE_RETROFIT("Remote Retrofit Server");

    companion object {
        fun fromName(name: String): RenderEngineType =
            entries.firstOrNull { it.name == name } ?: LOCAL_MEDIACODEC
    }
}

enum class RenderStatus(val label: String) {
    QUEUED("Queued"),
    ANALYZING("Analyzing"),
    RENDERING("Rendering"),
    COMPLETED("Completed"),
    FAILED("Failed"),
    CANCELLED("Cancelled");

    companion object {
        fun fromName(name: String): RenderStatus =
            entries.firstOrNull { it.name == name } ?: QUEUED
    }
}

data class StarterTemplate(
    val id: String,
    val title: String,
    val category: String,
    val prompt: String,
    val sampleCode: String,
    val codeLanguage: String,
    val durationSec: Int,
    val aspectRatio: AspectRatioOption,
    val style: VisualStylePreset
)

val OpenReelStarterTemplates = listOf(
    StarterTemplate(
        id = "code_explainer",
        title = "Kotlin Coroutines Explainer",
        category = "Code Walkthrough",
        prompt = "Create a sleek developer explainer breaking down structured concurrency with Kotlin Flow, visual architecture beats, and crisp lower-third callouts.",
        sampleCode = """
suspend fun streamFrames(sceneCount: Int): Flow<Frame> = flow {
    for (index in 0 until sceneCount) {
        val frame = compositor.renderFrame(index)
        emit(frame)
    }
}.flowOn(Dispatchers.Default)
        """.trimIndent(),
        codeLanguage = "Kotlin",
        durationSec = 24,
        aspectRatio = AspectRatioOption.RATIO_16_9,
        style = VisualStylePreset.CYBER_TERMINAL
    ),
    StarterTemplate(
        id = "launch_reel",
        title = "Open-Source Launch Teaser",
        category = "Vertical Reel",
        prompt = "High-energy 9:16 launch teaser for an MIT-licensed developer tool. Open with bold typography, highlight zero-lock-in local rendering, and finish with a call to contribute.",
        sampleCode = """
// MIT Licensed — Fork, customize, deploy anywhere
openreel render --input storyboard.json \
  --resolution 1080p --ratio 9:16 --fps 30
        """.trimIndent(),
        codeLanguage = "Bash",
        durationSec = 18,
        aspectRatio = AspectRatioOption.RATIO_9_16,
        style = VisualStylePreset.DARK_CINEMA
    ),
    StarterTemplate(
        id = "arch_deep_dive",
        title = "AI Pipeline Deep Dive",
        category = "Technical Storyboard",
        prompt = "Documentary-style visual breakdown of how multimodal prompts, code context, and reference images become frame-accurate MP4 videos on mobile.",
        sampleCode = "",
        codeLanguage = "TypeScript",
        durationSec = 40,
        aspectRatio = AspectRatioOption.RATIO_21_9,
        style = VisualStylePreset.NEON_EXPLAINER
    )
)

object TimecodeFormatter {
    fun formatTimecode(ms: Long): String {
        val clamped = ms.coerceAtLeast(0L)
        val totalSeconds = clamped / 1000L
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        val centis = (clamped % 1000L) / 10L
        return "%02d:%02d.%02d".format(minutes, seconds, centis)
    }

    fun formatDurationShort(ms: Long): String {
        val totalSeconds = (ms.coerceAtLeast(0L) / 1000L).toInt()
        val m = totalSeconds / 60
        val s = totalSeconds % 60
        return if (m > 0) "${m}m ${s}s" else "${s}s"
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0L) return "0 KB"
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        return if (mb >= 1.0) "%.1f MB".format(mb) else "%.0f KB".format(kb)
    }
}
