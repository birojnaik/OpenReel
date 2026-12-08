package com.example.data.remote

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import okhttp3.ResponseBody
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Streaming
import retrofit2.http.Url

@JsonClass(generateAdapter = true)
data class HealthResponseDto(
    @Json(name = "status") val status: String = "ok",
    @Json(name = "engine") val engine: String = "openreel-worker",
    @Json(name = "version") val version: String = "1.0.0",
    @Json(name = "max_resolution") val maxResolution: String = "4K",
    @Json(name = "gpu_accelerated") val gpuAccelerated: Boolean = false
)

@JsonClass(generateAdapter = true)
data class RemotePresetDto(
    @Json(name = "id") val id: String,
    @Json(name = "name") val name: String,
    @Json(name = "codec") val codec: String = "h264",
    @Json(name = "description") val description: String = ""
)

@JsonClass(generateAdapter = true)
data class RemoteClipPayloadDto(
    @Json(name = "track_type") val trackType: String,
    @Json(name = "order_index") val orderIndex: Int,
    @Json(name = "title") val title: String,
    @Json(name = "visual_prompt") val visualPrompt: String,
    @Json(name = "narration_line") val narrationLine: String,
    @Json(name = "code_snippet") val codeSnippet: String,
    @Json(name = "code_language") val codeLanguage: String,
    @Json(name = "start_ms") val startMs: Long,
    @Json(name = "duration_ms") val durationMs: Long,
    @Json(name = "transition_type") val transitionType: String,
    @Json(name = "motion_preset") val motionPreset: String,
    @Json(name = "background_hex") val backgroundHex: String,
    @Json(name = "accent_hex") val accentHex: String
)

@JsonClass(generateAdapter = true)
data class RemoteOverlayPayloadDto(
    @Json(name = "text") val text: String,
    @Json(name = "subtitle") val subtitle: String,
    @Json(name = "start_ms") val startMs: Long,
    @Json(name = "duration_ms") val durationMs: Long,
    @Json(name = "position") val position: String,
    @Json(name = "accent_hex") val accentHex: String
)

@JsonClass(generateAdapter = true)
data class RemoteRenderRequestDto(
    @Json(name = "project_title") val projectTitle: String,
    @Json(name = "prompt") val prompt: String,
    @Json(name = "width") val width: Int,
    @Json(name = "height") val height: Int,
    @Json(name = "fps") val fps: Int,
    @Json(name = "duration_ms") val durationMs: Long,
    @Json(name = "aspect_ratio") val aspectRatio: String,
    @Json(name = "clips") val clips: List<RemoteClipPayloadDto>,
    @Json(name = "overlays") val overlays: List<RemoteOverlayPayloadDto>
)

@JsonClass(generateAdapter = true)
data class RemoteRenderJobDto(
    @Json(name = "job_id") val jobId: String,
    @Json(name = "status") val status: String,
    @Json(name = "progress") val progress: Int = 0,
    @Json(name = "stage") val stage: String = "Queued",
    @Json(name = "current_frame") val currentFrame: Int = 0,
    @Json(name = "total_frames") val totalFrames: Int = 0,
    @Json(name = "download_url") val downloadUrl: String? = null,
    @Json(name = "error") val error: String? = null
)

interface RenderApiService {
    @GET("health")
    suspend fun checkHealth(): HealthResponseDto

    @GET("api/v1/presets")
    suspend fun getServerPresets(): List<RemotePresetDto>

    @POST("api/v1/renders")
    suspend fun submitRender(@Body request: RemoteRenderRequestDto): RemoteRenderJobDto

    @GET("api/v1/renders/{jobId}")
    suspend fun getRenderStatus(@Path("jobId") jobId: String): RemoteRenderJobDto

    @DELETE("api/v1/renders/{jobId}")
    suspend fun cancelRender(@Path("jobId") jobId: String): RemoteRenderJobDto

    @Streaming
    @GET
    suspend fun downloadRenderedVideo(@Url downloadUrl: String): ResponseBody
}
