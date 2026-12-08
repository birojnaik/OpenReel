package com.example.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.AiDirectorEngine
import com.example.data.local.OpenReelDatabase
import com.example.data.local.ProjectWithDetails
import com.example.data.local.RenderJobEntity
import com.example.data.local.TextOverlayEntity
import com.example.data.local.TimelineClipEntity
import com.example.data.local.VideoProjectEntity
import com.example.data.preferences.StudioPreferences
import com.example.data.preferences.StudioSettings
import com.example.data.remote.RetrofitClientProvider
import com.example.data.repository.OpenReelRepository
import com.example.data.repository.ServerHealthResult
import com.example.domain.AspectRatioOption
import com.example.domain.ClipTrackType
import com.example.domain.MotionPreset
import com.example.domain.OverlayPosition
import com.example.domain.RenderEngineType
import com.example.domain.RenderStatus
import com.example.domain.ResolutionOption
import com.example.domain.StarterTemplate
import com.example.domain.TransitionType
import com.example.domain.VisualStylePreset
import com.example.engine.ExportMediaUtils
import com.example.engine.LocalMp4Renderer
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val TAG = "OpenReelViewModel"

sealed interface GenerationUiState {
    data object Idle : GenerationUiState
    data class InProgress(
        val stepIndex: Int,
        val totalSteps: Int,
        val stageTitle: String,
        val detail: String,
        val progress: Float
    ) : GenerationUiState

    data class Success(val projectId: Long, val title: String) : GenerationUiState
    data class Error(val message: String) : GenerationUiState
}

sealed interface ExportUiState {
    data object Idle : ExportUiState
    data class Running(
        val jobId: Long,
        val engine: RenderEngineType,
        val stage: String,
        val detail: String,
        val progressPercent: Int,
        val currentFrame: Int,
        val totalFrames: Int,
        val elapsedMs: Long,
        val etaMs: Long,
        val throughputFps: Float
    ) : ExportUiState

    data class Completed(
        val jobId: Long,
        val projectTitle: String,
        val outputFilePath: String,
        val fileSizeBytes: Long,
        val dimensionsLabel: String,
        val aspectRatioLabel: String,
        val engine: RenderEngineType
    ) : ExportUiState

    data class Error(val message: String, val engine: RenderEngineType) : ExportUiState
}

sealed interface ServerHealthUiState {
    data object Idle : ServerHealthUiState
    data object Checking : ServerHealthUiState
    data class Checked(val result: ServerHealthResult) : ServerHealthUiState
}

data class CreateFormDraft(
    val title: String = "",
    val prompt: String = "",
    val codeInput: String = "",
    val codeLanguage: String = "Kotlin",
    val importedFileName: String? = null,
    val referenceAssetUris: List<String> = emptyList(),
    val targetDurationSec: Int = 20,
    val aspectRatio: AspectRatioOption = AspectRatioOption.RATIO_16_9,
    val style: VisualStylePreset = VisualStylePreset.DARK_CINEMA
)

class OpenReelViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext: Context = application.applicationContext
    private val database = OpenReelDatabase.getInstance(appContext)
    private val retrofitProvider = RetrofitClientProvider()
    private val repository = OpenReelRepository(database.openReelDao(), retrofitProvider)
    private val preferences = StudioPreferences(appContext)
    private val aiDirector = AiDirectorEngine(appContext)
    private val mp4Renderer = LocalMp4Renderer(appContext)

    val projects: StateFlow<List<ProjectWithDetails>> = repository.allProjects
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val renderJobs: StateFlow<List<RenderJobEntity>> = repository.allRenderJobs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val apiCacheCount: StateFlow<Int> = repository.apiCacheCount
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val settings: StateFlow<StudioSettings> = preferences.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StudioSettings())

    private val _activeProjectId = MutableStateFlow<Long?>(null)
    val activeProjectId: StateFlow<Long?> = _activeProjectId.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val activeProject: StateFlow<ProjectWithDetails?> = _activeProjectId
        .flatMapLatest { id ->
            if (id == null) flowOf(null) else repository.observeProject(id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _draft = MutableStateFlow(CreateFormDraft())
    val draft: StateFlow<CreateFormDraft> = _draft.asStateFlow()

    private val _generationState = MutableStateFlow<GenerationUiState>(GenerationUiState.Idle)
    val generationState: StateFlow<GenerationUiState> = _generationState.asStateFlow()

    private val _exportState = MutableStateFlow<ExportUiState>(ExportUiState.Idle)
    val exportState: StateFlow<ExportUiState> = _exportState.asStateFlow()

    private val _serverHealth = MutableStateFlow<ServerHealthUiState>(ServerHealthUiState.Idle)
    val serverHealth: StateFlow<ServerHealthUiState> = _serverHealth.asStateFlow()

    private val _remixingClipId = MutableStateFlow<Long?>(null)
    val remixingClipId: StateFlow<Long?> = _remixingClipId.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private var generationJob: Job? = null
    private var exportJob: Job? = null
    private var activeRemoteJobId: String? = null

    init {
        viewModelScope.launch {
            preferences.settingsFlow.collect { s ->
                repository.configureRemoteEndpoint(s.remoteApiBaseUrl, s.remoteApiToken)
            }
        }
    }

    fun clearSnackbar() {
        _snackbarMessage.value = null
    }

    fun showMessage(msg: String) {
        _snackbarMessage.value = msg
    }

    fun selectProject(projectId: Long) {
        _activeProjectId.value = projectId
    }

    // Create Studio Draft updates
    fun updateDraft(transform: (CreateFormDraft) -> CreateFormDraft) {
        _draft.value = transform(_draft.value)
    }

    fun applyStarterTemplate(template: StarterTemplate) {
        _draft.value = CreateFormDraft(
            title = template.title,
            prompt = template.prompt,
            codeInput = template.sampleCode,
            codeLanguage = template.codeLanguage,
            targetDurationSec = template.durationSec,
            aspectRatio = template.aspectRatio,
            style = template.style
        )
    }

    fun resetDraft() {
        val currentSettings = settings.value
        _draft.value = CreateFormDraft(aspectRatio = currentSettings.defaultAspectRatio)
    }

    fun importCodeFile(uri: Uri) {
        viewModelScope.launch {
            try {
                val (fileName, contentText) = withContext(Dispatchers.IO) {
                    val name = queryDisplayName(uri) ?: "imported_code.txt"
                    val raw = appContext.contentResolver.openInputStream(uri)?.bufferedReader()?.use {
                        it.readText()
                    }.orEmpty()
                    name to raw.take(12_000)
                }
                val detectedLang = detectLanguageFromFileName(fileName)
                _draft.value = _draft.value.copy(
                    codeInput = contentText,
                    codeLanguage = detectedLang,
                    importedFileName = fileName
                )
                showMessage("Imported $fileName ($detectedLang)")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to import code file", e)
                showMessage("Could not read code file: ${e.localizedMessage ?: "unknown error"}")
            }
        }
    }

    fun attachReferenceAssets(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            try {
                val persistedPaths = withContext(Dispatchers.IO) {
                    val assetDir = File(appContext.filesDir, "reference_assets").apply { mkdirs() }
                    uris.mapNotNull { uri ->
                        runCatching {
                            val outFile = File(assetDir, "ref_${System.currentTimeMillis()}_${uri.hashCode()}.jpg")
                            appContext.contentResolver.openInputStream(uri)?.use { input ->
                                outFile.outputStream().use { output -> input.copyTo(output) }
                            }
                            Uri.fromFile(outFile).toString()
                        }.getOrNull()
                    }
                }
                val merged = (_draft.value.referenceAssetUris + persistedPaths).distinct().take(6)
                _draft.value = _draft.value.copy(referenceAssetUris = merged)
                showMessage("Added ${persistedPaths.size} reference asset(s)")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to copy reference assets", e)
                showMessage("Could not attach image: ${e.localizedMessage ?: "unknown error"}")
            }
        }
    }

    fun removeReferenceAsset(uriString: String) {
        _draft.value = _draft.value.copy(
            referenceAssetUris = _draft.value.referenceAssetUris.filterNot { it == uriString }
        )
    }

    // AI Storyboard Generation
    fun generateAiReel() {
        val form = _draft.value
        if (form.prompt.isBlank() && form.codeInput.isBlank()) {
            showMessage("Enter a video prompt or paste/import code first.")
            return
        }

        generationJob?.cancel()
        generationJob = viewModelScope.launch {
            _generationState.value = GenerationUiState.InProgress(
                stepIndex = 1,
                totalSteps = 4,
                stageTitle = "Initializing AI Director",
                detail = "Preparing multimodal studio request...",
                progress = 0.08f
            )
            try {
                val directed = aiDirector.generateStoryboard(
                    prompt = form.prompt,
                    codeInput = form.codeInput,
                    codeLanguage = form.codeLanguage,
                    referenceAssetUris = form.referenceAssetUris,
                    targetDurationSec = form.targetDurationSec,
                    aspectRatio = form.aspectRatio,
                    style = form.style,
                    onProgress = { update ->
                        _generationState.value = GenerationUiState.InProgress(
                            stepIndex = update.stepIndex,
                            totalSteps = update.totalSteps,
                            stageTitle = update.stageTitle,
                            detail = update.detail,
                            progress = update.progress
                        )
                    }
                )

                val finalTitle = form.title.trim().ifEmpty { directed.projectTitle }
                val project = VideoProjectEntity(
                    title = finalTitle,
                    prompt = form.prompt.trim().ifEmpty { "Code showcase: ${form.codeLanguage}" },
                    codeInput = form.codeInput,
                    codeLanguage = form.codeLanguage,
                    referenceAssetUrisSerialized = form.referenceAssetUris.joinToString("\n"),
                    targetDurationMs = form.targetDurationSec * 1000L,
                    aspectRatio = form.aspectRatio.name,
                    resolution = settings.value.defaultResolution.name,
                    fps = settings.value.defaultFps,
                    visualStyle = form.style.name,
                    directorSummary = directed.directorSummary
                )

                val projectId = repository.createProjectWithTimeline(
                    project = project,
                    clips = directed.visualClips + directed.codeClips,
                    overlays = directed.overlays
                )
                _activeProjectId.value = projectId
                _generationState.value = GenerationUiState.Success(projectId, finalTitle)
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI storyboard generation timed out", e)
                _generationState.value = GenerationUiState.Error(
                    "AI generation timed out after fallback retry. Check your network and try again."
                )
            } catch (e: CancellationException) {
                _generationState.value = GenerationUiState.Idle
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI storyboard generation failed", e)
                _generationState.value = GenerationUiState.Error(
                    e.localizedMessage ?: "Failed to generate storyboard."
                )
            }
        }
    }

    fun cancelGeneration() {
        generationJob?.cancel()
        generationJob = null
        _generationState.value = GenerationUiState.Idle
    }

    fun dismissGenerationState() {
        _generationState.value = GenerationUiState.Idle
    }

    fun createManualTimelineProject(onCreated: (Long) -> Unit) {
        val form = _draft.value
        viewModelScope.launch {
            val durMs = (form.targetDurationSec.coerceIn(5, 600)) * 1000L
            val sceneCount = 3
            val sceneDur = (durMs / sceneCount).coerceAtLeast(2_000L)
            val title = form.title.trim().ifEmpty { "Manual Studio Reel" }

            val project = VideoProjectEntity(
                title = title,
                prompt = form.prompt.trim().ifEmpty { "Custom multi-track manual project" },
                codeInput = form.codeInput,
                codeLanguage = form.codeLanguage,
                referenceAssetUrisSerialized = form.referenceAssetUris.joinToString("\n"),
                targetDurationMs = durMs,
                aspectRatio = form.aspectRatio.name,
                resolution = settings.value.defaultResolution.name,
                fps = settings.value.defaultFps,
                visualStyle = form.style.name,
                directorSummary = "Manual studio timeline ready for editing."
            )

            val visuals = listOf(
                TimelineClipEntity(
                    projectId = 0L,
                    trackType = ClipTrackType.VISUAL.name,
                    orderIndex = 0,
                    title = "Opening Title",
                    visualPrompt = "Bold cinema opening frame",
                    narrationLine = form.prompt.take(90).ifBlank { "Built with OpenReel Studio" },
                    assetUri = form.referenceAssetUris.firstOrNull(),
                    startMs = 0L,
                    durationMs = sceneDur,
                    transitionType = TransitionType.CUT.name,
                    motionPreset = MotionPreset.ZOOM_IN.name,
                    backgroundColorHex = form.style.defaultBgHex,
                    accentColorHex = form.style.defaultAccentHex
                ),
                TimelineClipEntity(
                    projectId = 0L,
                    trackType = ClipTrackType.VISUAL.name,
                    orderIndex = 1,
                    title = "Core Showcase",
                    visualPrompt = "Main visual beat and highlight",
                    narrationLine = "Frame-accurate timeline composition",
                    assetUri = form.referenceAssetUris.getOrNull(1),
                    startMs = sceneDur,
                    durationMs = sceneDur,
                    transitionType = TransitionType.CROSSFADE.name,
                    motionPreset = MotionPreset.KEN_BURNS.name,
                    backgroundColorHex = "#101521",
                    accentColorHex = "#38BDF8"
                ),
                TimelineClipEntity(
                    projectId = 0L,
                    trackType = ClipTrackType.VISUAL.name,
                    orderIndex = 2,
                    title = "Closing Slate",
                    visualPrompt = "Clean call-to-action outro",
                    narrationLine = "Free & Open Source under MIT License",
                    startMs = sceneDur * 2,
                    durationMs = (durMs - sceneDur * 2).coerceAtLeast(2_000L),
                    transitionType = TransitionType.DIP_TO_BLACK.name,
                    motionPreset = MotionPreset.STATIC.name,
                    backgroundColorHex = form.style.defaultBgHex,
                    accentColorHex = form.style.defaultAccentHex
                )
            )

            val codeClips = if (form.codeInput.isNotBlank()) {
                listOf(
                    TimelineClipEntity(
                        projectId = 0L,
                        trackType = ClipTrackType.CODE.name,
                        orderIndex = 0,
                        title = "${form.codeLanguage} Snippet",
                        visualPrompt = "Animated code block",
                        codeSnippet = form.codeInput.take(600),
                        codeLanguage = form.codeLanguage,
                        startMs = sceneDur,
                        durationMs = sceneDur,
                        motionPreset = MotionPreset.CODE_TYPEWRITER.name,
                        backgroundColorHex = "#0B1220",
                        accentColorHex = "#38BDF8"
                    )
                )
            } else {
                emptyList()
            }

            val overlays = listOf(
                TextOverlayEntity(
                    projectId = 0L,
                    text = title,
                    subtitle = "OpenReel Studio • ${form.aspectRatio.label}",
                    startMs = 500L,
                    durationMs = minOf(3_500L, sceneDur),
                    position = OverlayPosition.LOWER_THIRD.name,
                    accentHex = form.style.defaultAccentHex
                )
            )

            val id = repository.createProjectWithTimeline(project, visuals + codeClips, overlays)
            _activeProjectId.value = id
            onCreated(id)
        }
    }

    fun deleteProject(projectId: Long) {
        viewModelScope.launch {
            repository.deleteProject(projectId)
            if (_activeProjectId.value == projectId) {
                _activeProjectId.value = null
            }
            showMessage("Project removed from local cache")
        }
    }

    // Timeline Editor Mutations
    fun updateProjectFormat(aspectRatio: AspectRatioOption, resolution: ResolutionOption, fps: Int) {
        val current = activeProject.value?.project ?: return
        viewModelScope.launch {
            repository.updateProject(
                current.copy(
                    aspectRatio = aspectRatio.name,
                    resolution = resolution.name,
                    fps = fps
                )
            )
        }
    }

    fun updateClip(clip: TimelineClipEntity) {
        viewModelScope.launch { repository.updateClip(clip) }
    }

    fun addVisualScene(projectId: Long, styleHex: String, accentHex: String) {
        val details = activeProject.value ?: return
        val nextOrder = details.visualClips.size
        val start = details.visualClips.sumOf { it.durationMs }
        viewModelScope.launch {
            repository.addClip(
                TimelineClipEntity(
                    projectId = projectId,
                    trackType = ClipTrackType.VISUAL.name,
                    orderIndex = nextOrder,
                    title = "Scene ${nextOrder + 1}",
                    visualPrompt = "Custom studio visual beat",
                    narrationLine = "Describe your next key moment",
                    startMs = start,
                    durationMs = 4_000L,
                    transitionType = TransitionType.CROSSFADE.name,
                    motionPreset = MotionPreset.KEN_BURNS.name,
                    backgroundColorHex = styleHex,
                    accentColorHex = accentHex
                )
            )
            showMessage("Added Scene ${nextOrder + 1} to V1 track")
        }
    }

    fun addCodeClip(projectId: Long, atPlayheadMs: Long, defaultLanguage: String) {
        val details = activeProject.value ?: return
        val start = atPlayheadMs.coerceIn(0L, (details.totalDurationMs - 1_500L).coerceAtLeast(0L))
        viewModelScope.launch {
            repository.addClip(
                TimelineClipEntity(
                    projectId = projectId,
                    trackType = ClipTrackType.CODE.name,
                    orderIndex = details.codeClips.size,
                    title = "$defaultLanguage Block",
                    visualPrompt = "Typewriter code overlay",
                    codeSnippet = "// Edit this snippet in the Clip Inspector\nfun renderScene(frame: Int) {\n    println(\"Rendering frame \$frame\")\n}",
                    codeLanguage = defaultLanguage,
                    startMs = start,
                    durationMs = 4_000L,
                    transitionType = TransitionType.CROSSFADE.name,
                    motionPreset = MotionPreset.CODE_TYPEWRITER.name,
                    backgroundColorHex = "#0B1220",
                    accentColorHex = "#38BDF8"
                )
            )
            showMessage("Added animated code clip to C1 track")
        }
    }

    fun addTextOverlay(projectId: Long, atPlayheadMs: Long) {
        val details = activeProject.value ?: return
        val start = atPlayheadMs.coerceIn(0L, (details.totalDurationMs - 1_200L).coerceAtLeast(0L))
        viewModelScope.launch {
            repository.addOverlay(
                TextOverlayEntity(
                    projectId = projectId,
                    text = "Key Callout",
                    subtitle = "Tap to customize in inspector",
                    startMs = start,
                    durationMs = 3_500L,
                    position = OverlayPosition.LOWER_THIRD.name,
                    accentHex = "#F59E0B"
                )
            )
            showMessage("Added title overlay to T1 track")
        }
    }

    fun updateOverlay(overlay: TextOverlayEntity) {
        viewModelScope.launch { repository.updateOverlay(overlay) }
    }

    fun deleteOverlay(projectId: Long, overlayId: Long) {
        viewModelScope.launch { repository.deleteOverlay(projectId, overlayId) }
    }

    fun deleteClip(clip: TimelineClipEntity) {
        val visuals = activeProject.value?.visualClips.orEmpty()
        if (clip.trackType == ClipTrackType.VISUAL.name && visuals.size <= 1) {
            showMessage("Timeline requires at least one visual scene.")
            return
        }
        viewModelScope.launch {
            repository.deleteClip(clip.projectId, clip.id, clip.trackType)
        }
    }

    fun duplicateClip(clip: TimelineClipEntity) {
        viewModelScope.launch {
            repository.duplicateClip(clip)
            showMessage("Duplicated \"${clip.title}\"")
        }
    }

    fun splitVisualClipAtPlayhead(clip: TimelineClipEntity, playheadMs: Long) {
        val offset = playheadMs - clip.startMs
        if (offset < 1_000L || clip.durationMs - offset < 1_000L) {
            showMessage("Move the playhead inside the clip (at least 1s from edges) to split.")
            return
        }
        viewModelScope.launch {
            repository.splitVisualClip(clip, offset)
            showMessage("Split \"${clip.title}\" at ${playheadMs / 1000f}s")
        }
    }

    fun moveVisualClip(projectId: Long, clipId: Long, delta: Int) {
        viewModelScope.launch { repository.moveVisualClip(projectId, clipId, delta) }
    }

    fun remixClipWithAi(clip: TimelineClipEntity) {
        val details = activeProject.value ?: return
        viewModelScope.launch {
            _remixingClipId.value = clip.id
            try {
                val remixed = aiDirector.remixScene(
                    projectPrompt = details.project.prompt,
                    clip = clip,
                    style = VisualStylePreset.fromName(details.project.visualStyle)
                )
                repository.updateClip(
                    clip.copy(
                        title = remixed.title,
                        visualPrompt = remixed.visualPrompt,
                        narrationLine = remixed.narrationLine,
                        codeSnippet = if (clip.trackType == ClipTrackType.CODE.name) remixed.codeSnippet.ifBlank { clip.codeSnippet } else clip.codeSnippet,
                        motionPreset = remixed.motionPreset,
                        transitionType = remixed.transitionType,
                        backgroundColorHex = remixed.backgroundColorHex,
                        accentColorHex = remixed.accentColorHex
                    )
                )
                showMessage("AI remixed \"${remixed.title}\"")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI remix failed", e)
                showMessage("AI remix failed: ${e.localizedMessage ?: "try again"}")
            } finally {
                _remixingClipId.value = null
            }
        }
    }

    // Export Orchestration (On-Device MediaCodec MP4 OR Remote Retrofit Server)
    fun startExport(
        details: ProjectWithDetails,
        resolution: ResolutionOption,
        aspectRatio: AspectRatioOption,
        fps: Int,
        engine: RenderEngineType
    ) {
        exportJob?.cancel()
        activeRemoteJobId = null

        exportJob = viewModelScope.launch {
            val initialJob = RenderJobEntity(
                projectId = details.project.id,
                projectTitle = details.project.title,
                engineType = engine.name,
                status = RenderStatus.ANALYZING.name,
                progressPercent = 0,
                currentStage = "Initializing ${engine.label}",
                resolution = resolution.label,
                aspectRatio = aspectRatio.label,
                fps = fps,
                durationMs = details.totalDurationMs
            )
            val jobId = repository.insertRenderJob(initialJob)
            val startWall = System.currentTimeMillis()
            val outputFile = ExportMediaUtils.createExportFile(
                appContext,
                details.project.title,
                "${resolution.label}_${aspectRatio.label}"
            )

            try {
                if (engine == RenderEngineType.LOCAL_MEDIACODEC) {
                    val result = mp4Renderer.renderToMp4(
                        details = details,
                        resolution = resolution,
                        aspectRatio = aspectRatio,
                        fps = fps,
                        outputFile = outputFile,
                        onProgress = { progress ->
                            _exportState.value = ExportUiState.Running(
                                jobId = jobId,
                                engine = engine,
                                stage = progress.stage,
                                detail = progress.detail,
                                progressPercent = progress.progressPercent,
                                currentFrame = progress.currentFrame,
                                totalFrames = progress.totalFrames,
                                elapsedMs = progress.elapsedMs,
                                etaMs = progress.etaMs,
                                throughputFps = progress.throughputFps
                            )
                            viewModelScope.launch {
                                repository.updateRenderJob(
                                    initialJob.copy(
                                        id = jobId,
                                        status = RenderStatus.RENDERING.name,
                                        progressPercent = progress.progressPercent,
                                        currentFrame = progress.currentFrame,
                                        totalFrames = progress.totalFrames,
                                        currentStage = progress.stage
                                    )
                                )
                            }
                        }
                    )

                    repository.updateRenderJob(
                        initialJob.copy(
                            id = jobId,
                            status = RenderStatus.COMPLETED.name,
                            progressPercent = 100,
                            currentFrame = result.totalFrames,
                            totalFrames = result.totalFrames,
                            currentStage = "Completed",
                            outputFilePath = result.outputFile.absolutePath,
                            fileSizeBytes = result.fileSizeBytes,
                            completedAt = System.currentTimeMillis()
                        )
                    )
                    _exportState.value = ExportUiState.Completed(
                        jobId = jobId,
                        projectTitle = details.project.title,
                        outputFilePath = result.outputFile.absolutePath,
                        fileSizeBytes = result.fileSizeBytes,
                        dimensionsLabel = "${result.width}×${result.height} • ${fps}fps",
                        aspectRatioLabel = aspectRatio.label,
                        engine = engine
                    )
                } else {
                    // Remote Retrofit Render Pipeline
                    _exportState.value = ExportUiState.Running(
                        jobId = jobId,
                        engine = engine,
                        stage = "Dispatching via Retrofit",
                        detail = "POST /api/v1/renders -> ${retrofitProvider.currentBaseUrl()}",
                        progressPercent = 8,
                        currentFrame = 0,
                        totalFrames = 0,
                        elapsedMs = 0L,
                        etaMs = 0L,
                        throughputFps = 0f
                    )
                    val submitted = repository.submitRemoteRender(details, resolution, aspectRatio, fps)
                    activeRemoteJobId = submitted.jobId

                    var latest = submitted
                    while (latest.status.lowercase() !in listOf("completed", "done", "failed", "cancelled", "error")) {
                        val elapsed = System.currentTimeMillis() - startWall
                        _exportState.value = ExportUiState.Running(
                            jobId = jobId,
                            engine = engine,
                            stage = latest.stage.ifBlank { "Remote Rendering" },
                            detail = "Job ${latest.jobId} • ${latest.progress}% (cached in Room)",
                            progressPercent = latest.progress.coerceIn(10, 95),
                            currentFrame = latest.currentFrame,
                            totalFrames = latest.totalFrames,
                            elapsedMs = elapsed,
                            etaMs = 0L,
                            throughputFps = 0f
                        )
                        repository.updateRenderJob(
                            initialJob.copy(
                                id = jobId,
                                status = RenderStatus.RENDERING.name,
                                progressPercent = latest.progress.coerceIn(10, 95),
                                currentFrame = latest.currentFrame,
                                totalFrames = latest.totalFrames,
                                currentStage = latest.stage,
                                remoteJobId = latest.jobId
                            )
                        )
                        delay(1_200L)
                        latest = repository.pollRemoteRender(submitted.jobId)
                    }

                    if (latest.status.lowercase() in listOf("failed", "error", "cancelled")) {
                        throw IllegalStateException(latest.error ?: "Remote render ended with status: ${latest.status}")
                    }

                    val downloadUrl = latest.downloadUrl
                        ?: throw IllegalStateException("Remote render completed without a download_url.")

                    _exportState.value = ExportUiState.Running(
                        jobId = jobId,
                        engine = engine,
                        stage = "Downloading Rendered MP4",
                        detail = "Streaming final MP4 from remote worker...",
                        progressPercent = 96,
                        currentFrame = latest.totalFrames,
                        totalFrames = latest.totalFrames,
                        elapsedMs = System.currentTimeMillis() - startWall,
                        etaMs = 0L,
                        throughputFps = 0f
                    )
                    val bytes = repository.downloadRemoteMp4(downloadUrl, outputFile)
                    val (w, h) = aspectRatio.computeDimensions(resolution)
                    repository.updateRenderJob(
                        initialJob.copy(
                            id = jobId,
                            status = RenderStatus.COMPLETED.name,
                            progressPercent = 100,
                            currentFrame = latest.totalFrames,
                            totalFrames = latest.totalFrames,
                            currentStage = "Downloaded",
                            outputFilePath = outputFile.absolutePath,
                            fileSizeBytes = bytes,
                            remoteJobId = latest.jobId,
                            completedAt = System.currentTimeMillis()
                        )
                    )
                    _exportState.value = ExportUiState.Completed(
                        jobId = jobId,
                        projectTitle = details.project.title,
                        outputFilePath = outputFile.absolutePath,
                        fileSizeBytes = bytes,
                        dimensionsLabel = "${w}×${h} • ${fps}fps",
                        aspectRatioLabel = aspectRatio.label,
                        engine = engine
                    )
                }
            } catch (e: CancellationException) {
                activeRemoteJobId?.let { remoteId ->
                    viewModelScope.launch { repository.cancelRemoteRender(remoteId) }
                }
                repository.updateRenderJob(
                    initialJob.copy(
                        id = jobId,
                        status = RenderStatus.CANCELLED.name,
                        currentStage = "Cancelled by user"
                    )
                )
                _exportState.value = ExportUiState.Idle
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Export failed", e)
                val errorMsg = e.localizedMessage ?: "Video export failed."
                repository.updateRenderJob(
                    initialJob.copy(
                        id = jobId,
                        status = RenderStatus.FAILED.name,
                        currentStage = "Failed",
                        errorMessage = errorMsg
                    )
                )
                _exportState.value = ExportUiState.Error(errorMsg, engine)
            }
        }
    }

    fun cancelExport() {
        exportJob?.cancel()
        exportJob = null
        _exportState.value = ExportUiState.Idle
        showMessage("Export cancelled")
    }

    fun dismissExportState() {
        _exportState.value = ExportUiState.Idle
    }

    fun saveExportToGallery(filePath: String, title: String) {
        viewModelScope.launch {
            val res = ExportMediaUtils.saveVideoToGallery(appContext, File(filePath), title)
            res.onSuccess { msg -> showMessage(msg) }
                .onFailure { err -> showMessage("Gallery export failed: ${err.localizedMessage}") }
        }
    }

    fun deleteRenderJob(job: RenderJobEntity) {
        viewModelScope.launch {
            job.outputFilePath?.let { path -> runCatching { File(path).delete() } }
            repository.deleteRenderJob(job.id)
            showMessage("Removed export record")
        }
    }

    // Settings & Retrofit Health Check
    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { preferences.setThemeMode(mode) }
    }

    fun saveExportDefaults(resolution: ResolutionOption, aspectRatio: AspectRatioOption, fps: Int) {
        viewModelScope.launch {
            preferences.setExportDefaults(resolution, aspectRatio, fps)
            showMessage("Saved default export settings")
        }
    }

    fun saveAndTestRemoteApi(baseUrl: String, token: String) {
        viewModelScope.launch {
            preferences.setRemoteApiConfig(baseUrl, token)
            repository.configureRemoteEndpoint(baseUrl, token)
            _serverHealth.value = ServerHealthUiState.Checking
            val result = repository.pingRemoteServer(forceRefresh = true)
            _serverHealth.value = ServerHealthUiState.Checked(result)
        }
    }

    fun clearApiCache() {
        viewModelScope.launch {
            repository.clearApiCache()
            showMessage("Cleared Room API cache")
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) return cursor.getString(idx)
                }
            }
        return uri.lastPathSegment
    }

    private fun detectLanguageFromFileName(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "kt", "kts" -> "Kotlin"
        "py" -> "Python"
        "ts", "tsx" -> "TypeScript"
        "js", "jsx" -> "JavaScript"
        "rs" -> "Rust"
        "go" -> "Go"
        "java" -> "Java"
        "cpp", "cc", "h", "hpp" -> "C++"
        "sh", "bash" -> "Bash"
        "json" -> "JSON"
        "html", "xml" -> "HTML"
        "css" -> "CSS"
        else -> "Code"
    }
}
