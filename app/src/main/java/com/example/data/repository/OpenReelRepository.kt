package com.example.data.repository

import android.util.Log
import com.example.data.local.ApiCacheEntity
import com.example.data.local.OpenReelDao
import com.example.data.local.ProjectWithDetails
import com.example.data.local.RenderJobEntity
import com.example.data.local.TextOverlayEntity
import com.example.data.local.TimelineClipEntity
import com.example.data.local.VideoProjectEntity
import com.example.data.remote.HealthResponseDto
import com.example.data.remote.RemoteClipPayloadDto
import com.example.data.remote.RemoteOverlayPayloadDto
import com.example.data.remote.RemoteRenderJobDto
import com.example.data.remote.RemoteRenderRequestDto
import com.example.data.remote.RetrofitClientProvider
import com.example.domain.AspectRatioOption
import com.example.domain.ClipTrackType
import com.example.domain.ResolutionOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File

private const val TAG = "OpenReelRepository"

data class ServerHealthResult(
    val isConnected: Boolean,
    val fromCache: Boolean,
    val latencyMs: Long,
    val engineName: String,
    val version: String,
    val maxResolution: String,
    val message: String
)

class OpenReelRepository(
    private val dao: OpenReelDao,
    private val retrofitProvider: RetrofitClientProvider
) {
    val allProjects: Flow<List<ProjectWithDetails>> = dao.observeAllProjectsWithDetails()
    val allRenderJobs: Flow<List<RenderJobEntity>> = dao.observeAllRenderJobs()
    val apiCacheCount: Flow<Int> = dao.observeCacheCount()

    fun observeProject(projectId: Long): Flow<ProjectWithDetails?> =
        dao.observeProjectWithDetails(projectId)

    fun observeRenderJobs(projectId: Long): Flow<List<RenderJobEntity>> =
        dao.observeRenderJobsForProject(projectId)

    suspend fun getProject(projectId: Long): ProjectWithDetails? =
        dao.getProjectWithDetails(projectId)

    suspend fun createProjectWithTimeline(
        project: VideoProjectEntity,
        clips: List<TimelineClipEntity>,
        overlays: List<TextOverlayEntity>
    ): Long {
        val projectId = dao.insertProject(project)
        val boundClips = clips.map { it.copy(projectId = projectId) }
        val boundOverlays = overlays.map { it.copy(projectId = projectId) }
        dao.insertClips(boundClips)
        dao.insertOverlays(boundOverlays)
        normalizeVisualTrackStartTimes(projectId)
        return projectId
    }

    suspend fun updateProject(project: VideoProjectEntity) {
        dao.updateProject(project.copy(updatedAt = System.currentTimeMillis()))
    }

    suspend fun deleteProject(projectId: Long) {
        dao.deleteProjectById(projectId)
    }

    suspend fun addClip(clip: TimelineClipEntity): Long {
        val id = dao.insertClip(clip)
        if (clip.trackType == ClipTrackType.VISUAL.name) {
            normalizeVisualTrackStartTimes(clip.projectId)
        } else {
            dao.touchProject(clip.projectId)
        }
        return id
    }

    suspend fun updateClip(clip: TimelineClipEntity) {
        dao.updateClip(clip)
        if (clip.trackType == ClipTrackType.VISUAL.name) {
            normalizeVisualTrackStartTimes(clip.projectId)
        } else {
            dao.touchProject(clip.projectId)
        }
    }

    suspend fun deleteClip(projectId: Long, clipId: Long, trackType: String) {
        dao.deleteClipById(clipId)
        if (trackType == ClipTrackType.VISUAL.name) {
            normalizeVisualTrackStartTimes(projectId)
        } else {
            dao.touchProject(projectId)
        }
    }

    suspend fun duplicateClip(clip: TimelineClipEntity) {
        val existing = dao.getClipsForProject(clip.projectId)
            .filter { it.trackType == clip.trackType }
            .sortedBy { it.orderIndex }
        val newClip = clip.copy(
            id = 0L,
            title = "${clip.title} (Copy)",
            orderIndex = clip.orderIndex + 1,
            startMs = clip.startMs + clip.durationMs
        )
        if (clip.trackType == ClipTrackType.VISUAL.name) {
            val shifted = existing.map {
                if (it.orderIndex > clip.orderIndex) it.copy(orderIndex = it.orderIndex + 1) else it
            }
            dao.updateClips(shifted)
            dao.insertClip(newClip)
            normalizeVisualTrackStartTimes(clip.projectId)
        } else {
            dao.insertClip(newClip)
            dao.touchProject(clip.projectId)
        }
    }

    suspend fun splitVisualClip(clip: TimelineClipEntity, splitOffsetMs: Long) {
        if (clip.durationMs < 2_000L) return
        val firstDuration = splitOffsetMs.coerceIn(1_000L, clip.durationMs - 1_000L)
        val secondDuration = clip.durationMs - firstDuration

        val existing = dao.getClipsForProject(clip.projectId)
            .filter { it.trackType == ClipTrackType.VISUAL.name }
            .sortedBy { it.orderIndex }

        val shifted = existing.map {
            when {
                it.id == clip.id -> it.copy(durationMs = firstDuration)
                it.orderIndex > clip.orderIndex -> it.copy(orderIndex = it.orderIndex + 1)
                else -> it
            }
        }
        dao.updateClips(shifted)
        dao.insertClip(
            clip.copy(
                id = 0L,
                title = "${clip.title} Pt. 2",
                orderIndex = clip.orderIndex + 1,
                durationMs = secondDuration
            )
        )
        normalizeVisualTrackStartTimes(clip.projectId)
    }

    suspend fun moveVisualClip(projectId: Long, clipId: Long, delta: Int) {
        val visuals = dao.getClipsForProject(projectId)
            .filter { it.trackType == ClipTrackType.VISUAL.name }
            .sortedBy { it.orderIndex }
            .toMutableList()
        val idx = visuals.indexOfFirst { it.id == clipId }
        val target = idx + delta
        if (idx < 0 || target !in visuals.indices) return
        val item = visuals.removeAt(idx)
        visuals.add(target, item)
        var cursor = 0L
        val updated = visuals.mapIndexed { index, clip ->
            val next = clip.copy(orderIndex = index, startMs = cursor)
            cursor += clip.durationMs
            next
        }
        dao.updateClips(updated)
        dao.touchProject(projectId)
    }

    private suspend fun normalizeVisualTrackStartTimes(projectId: Long) {
        val visuals = dao.getClipsForProject(projectId)
            .filter { it.trackType == ClipTrackType.VISUAL.name }
            .sortedBy { it.orderIndex }
        var cursor = 0L
        val normalized = visuals.mapIndexed { index, clip ->
            val safeDuration = clip.durationMs.coerceAtLeast(1_000L)
            val updated = clip.copy(orderIndex = index, startMs = cursor, durationMs = safeDuration)
            cursor += safeDuration
            updated
        }
        if (normalized.isNotEmpty()) {
            dao.updateClips(normalized)
        }
        dao.touchProject(projectId)
    }

    suspend fun addOverlay(overlay: TextOverlayEntity): Long {
        val id = dao.insertOverlay(overlay)
        dao.touchProject(overlay.projectId)
        return id
    }

    suspend fun updateOverlay(overlay: TextOverlayEntity) {
        dao.updateOverlay(overlay)
        dao.touchProject(overlay.projectId)
    }

    suspend fun deleteOverlay(projectId: Long, overlayId: Long) {
        dao.deleteOverlayById(overlayId)
        dao.touchProject(projectId)
    }

    // Render jobs
    suspend fun insertRenderJob(job: RenderJobEntity): Long = dao.insertRenderJob(job)

    suspend fun updateRenderJob(job: RenderJobEntity) = dao.updateRenderJob(job)

    suspend fun deleteRenderJob(jobId: Long) = dao.deleteRenderJobById(jobId)

    // Retrofit Remote API with Room Cache
    fun configureRemoteEndpoint(baseUrl: String, token: String) {
        retrofitProvider.updateEndpoint(baseUrl, token)
    }

    suspend fun pingRemoteServer(forceRefresh: Boolean = true): ServerHealthResult =
        withContext(Dispatchers.IO) {
            val baseUrl = retrofitProvider.currentBaseUrl()
            val cacheKey = "health:$baseUrl"
            val healthAdapter = retrofitProvider.moshi.adapter(HealthResponseDto::class.java)

            if (!forceRefresh) {
                val cached = dao.getCacheEntry(cacheKey)
                if (cached != null && System.currentTimeMillis() - cached.cachedAtMs < cached.ttlMs) {
                    val dto = runCatching { healthAdapter.fromJson(cached.payloadJson) }.getOrNull()
                    if (dto != null) {
                        return@withContext ServerHealthResult(
                            isConnected = true,
                            fromCache = true,
                            latencyMs = 0L,
                            engineName = dto.engine,
                            version = dto.version,
                            maxResolution = dto.maxResolution,
                            message = "Cached healthy server (${dto.engine} v${dto.version})"
                        )
                    }
                }
            }

            val startNs = System.nanoTime()
            try {
                val response = retrofitProvider.apiService.checkHealth()
                val latencyMs = (System.nanoTime() - startNs) / 1_000_000L
                val json = healthAdapter.toJson(response)
                dao.upsertCacheEntry(
                    ApiCacheEntity(
                        cacheKey = cacheKey,
                        endpoint = "${baseUrl}health",
                        payloadJson = json,
                        cachedAtMs = System.currentTimeMillis(),
                        ttlMs = 600_000L
                    )
                )
                ServerHealthResult(
                    isConnected = true,
                    fromCache = false,
                    latencyMs = latencyMs,
                    engineName = response.engine,
                    version = response.version,
                    maxResolution = response.maxResolution,
                    message = "Connected to ${response.engine} v${response.version} (${latencyMs}ms)"
                )
            } catch (e: Exception) {
                Log.w(TAG, "Remote render server health check failed: ${e.message}")
                val cached = dao.getCacheEntry(cacheKey)
                val cachedDto = cached?.let { runCatching { healthAdapter.fromJson(it.payloadJson) }.getOrNull() }
                ServerHealthResult(
                    isConnected = false,
                    fromCache = cachedDto != null,
                    latencyMs = (System.nanoTime() - startNs) / 1_000_000L,
                    engineName = cachedDto?.engine ?: "Unreachable",
                    version = cachedDto?.version ?: "-",
                    maxResolution = cachedDto?.maxResolution ?: "-",
                    message = e.localizedMessage ?: "Unable to reach $baseUrl"
                )
            }
        }

    suspend fun submitRemoteRender(
        details: ProjectWithDetails,
        resolution: ResolutionOption,
        aspectRatio: AspectRatioOption,
        fps: Int
    ): RemoteRenderJobDto = withContext(Dispatchers.IO) {
        val (w, h) = aspectRatio.computeDimensions(resolution)
        val payload = RemoteRenderRequestDto(
            projectTitle = details.project.title,
            prompt = details.project.prompt,
            width = w,
            height = h,
            fps = fps,
            durationMs = details.totalDurationMs,
            aspectRatio = aspectRatio.label,
            clips = details.clips.map { clip ->
                RemoteClipPayloadDto(
                    trackType = clip.trackType,
                    orderIndex = clip.orderIndex,
                    title = clip.title,
                    visualPrompt = clip.visualPrompt,
                    narrationLine = clip.narrationLine,
                    codeSnippet = clip.codeSnippet,
                    codeLanguage = clip.codeLanguage,
                    startMs = clip.startMs,
                    durationMs = clip.durationMs,
                    transitionType = clip.transitionType,
                    motionPreset = clip.motionPreset,
                    backgroundHex = clip.backgroundColorHex,
                    accentHex = clip.accentColorHex
                )
            },
            overlays = details.overlays.map { overlay ->
                RemoteOverlayPayloadDto(
                    text = overlay.text,
                    subtitle = overlay.subtitle,
                    startMs = overlay.startMs,
                    durationMs = overlay.durationMs,
                    position = overlay.position,
                    accentHex = overlay.accentHex
                )
            }
        )
        val jobDto = retrofitProvider.apiService.submitRender(payload)
        cacheRemoteJob(jobDto)
        jobDto
    }

    suspend fun pollRemoteRender(remoteJobId: String): RemoteRenderJobDto =
        withContext(Dispatchers.IO) {
            val dto = retrofitProvider.apiService.getRenderStatus(remoteJobId)
            cacheRemoteJob(dto)
            dto
        }

    suspend fun cancelRemoteRender(remoteJobId: String) = withContext(Dispatchers.IO) {
        runCatching { retrofitProvider.apiService.cancelRender(remoteJobId) }
    }

    suspend fun downloadRemoteMp4(downloadUrl: String, destinationFile: File): Long =
        withContext(Dispatchers.IO) {
            val body = retrofitProvider.apiService.downloadRenderedVideo(downloadUrl)
            destinationFile.parentFile?.mkdirs()
            body.byteStream().use { input ->
                destinationFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            destinationFile.length()
        }

    private suspend fun cacheRemoteJob(dto: RemoteRenderJobDto) {
        val adapter = retrofitProvider.moshi.adapter(RemoteRenderJobDto::class.java)
        dao.upsertCacheEntry(
            ApiCacheEntity(
                cacheKey = "render_job:${dto.jobId}",
                endpoint = "api/v1/renders/${dto.jobId}",
                payloadJson = adapter.toJson(dto),
                cachedAtMs = System.currentTimeMillis(),
                ttlMs = 3_600_000L
            )
        )
    }

    suspend fun clearApiCache() {
        dao.clearApiCache()
    }
}
