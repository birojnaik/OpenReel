package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.MovieCreation
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.ai.configureAppCheck
import com.example.engine.ExportMediaUtils
import com.example.ui.GenerationUiState
import com.example.ui.OpenReelViewModel
import com.example.ui.components.ExportStudioBottomSheet
import com.example.ui.components.GenerationProgressDialog
import com.example.ui.screens.CreateReelScreen
import com.example.ui.screens.ExportsHistoryScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.StudioHubScreen
import com.example.ui.screens.TimelineEditorScreen
import com.example.ui.theme.OpenReelTheme
import java.io.File

const val ROUTE_HUB = "hub"
const val ROUTE_CREATE = "create"
const val ROUTE_EXPORTS = "exports"
const val ROUTE_SETTINGS = "settings"
const val ROUTE_EDITOR = "editor/{projectId}"

private data class TopLevelDestination(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val StudioDestinations = listOf(
    TopLevelDestination(ROUTE_HUB, "Studio", Icons.Filled.MovieCreation, Icons.Outlined.MovieCreation),
    TopLevelDestination(ROUTE_CREATE, "Create", Icons.Filled.AddCircle, Icons.Outlined.AddCircleOutline),
    TopLevelDestination(ROUTE_EXPORTS, "Exports", Icons.Filled.VideoLibrary, Icons.Outlined.VideoLibrary),
    TopLevelDestination(ROUTE_SETTINGS, "Settings", Icons.Filled.Settings, Icons.Outlined.Settings)
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent BEFORE Compose UI or ViewModels
        configureAppCheck(this, intent)

        enableEdgeToEdge()

        setContent {
            OpenReelAppRoot()
        }
    }
}

@Composable
private fun OpenReelAppRoot(
    viewModel: OpenReelViewModel = viewModel()
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val projects by viewModel.projects.collectAsStateWithLifecycle()
    val renderJobs by viewModel.renderJobs.collectAsStateWithLifecycle()
    val apiCacheCount by viewModel.apiCacheCount.collectAsStateWithLifecycle()
    val draft by viewModel.draft.collectAsStateWithLifecycle()
    val activeProject by viewModel.activeProject.collectAsStateWithLifecycle()
    val generationState by viewModel.generationState.collectAsStateWithLifecycle()
    val exportState by viewModel.exportState.collectAsStateWithLifecycle()
    val serverHealth by viewModel.serverHealth.collectAsStateWithLifecycle()
    val remixingClipId by viewModel.remixingClipId.collectAsStateWithLifecycle()
    val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()

    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val isInEditor = currentRoute?.startsWith("editor/") == true

    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showExportSheet by remember { mutableStateOf(false) }

    // Navigate directly to the NLE Timeline Editor once AI generation finishes
    LaunchedEffect(generationState) {
        if (generationState is GenerationUiState.Success) {
            val id = (generationState as GenerationUiState.Success).projectId
            viewModel.dismissGenerationState()
            viewModel.selectProject(id)
            navController.navigate("editor/$id") {
                launchSingleTop = true
            }
        }
    }

    LaunchedEffect(snackbarMessage) {
        snackbarMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearSnackbar()
        }
    }

    fun shareMp4File(filePath: String, title: String) {
        val file = File(filePath)
        if (!file.exists()) {
            viewModel.showMessage("Exported MP4 file not found on disk.")
            return
        }
        runCatching {
            val intent = ExportMediaUtils.buildShareIntent(context, file, title)
            context.startActivity(Intent.createChooser(intent, "Share MP4 Video"))
        }.onFailure { err ->
            viewModel.showMessage("Share failed: ${err.localizedMessage}")
        }
    }

    fun navigateTopLevel(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    OpenReelTheme(themeMode = settings.themeMode) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val useNavRail = maxWidth >= 600.dp

                Row(modifier = Modifier.fillMaxSize()) {
                    if (useNavRail && !isInEditor) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surface
                        ) {
                            StudioDestinations.forEach { dest ->
                                val selected = currentRoute == dest.route
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { navigateTopLevel(dest.route) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = dest.label
                                        )
                                    },
                                    label = { Text(dest.label) },
                                    modifier = Modifier.testTag("nav_rail_${dest.route}")
                                )
                            }
                        }
                    }

                    Scaffold(
                        modifier = Modifier.weight(1f),
                        contentWindowInsets = WindowInsets.safeDrawing,
                        snackbarHost = { SnackbarHost(snackbarHostState) },
                        bottomBar = {
                            if (!useNavRail && !isInEditor) {
                                NavigationBar(
                                    containerColor = MaterialTheme.colorScheme.surface
                                ) {
                                    StudioDestinations.forEach { dest ->
                                        val selected = currentRoute == dest.route
                                        NavigationBarItem(
                                            selected = selected,
                                            onClick = { navigateTopLevel(dest.route) },
                                            icon = {
                                                Icon(
                                                    imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                                    contentDescription = dest.label
                                                )
                                            },
                                            label = { Text(dest.label) },
                                            modifier = Modifier.testTag("nav_bar_${dest.route}")
                                        )
                                    }
                                }
                            }
                        }
                    ) { innerPadding ->
                        NavHost(
                            navController = navController,
                            startDestination = ROUTE_HUB,
                            modifier = if (isInEditor) {
                                Modifier.fillMaxSize()
                            } else {
                                Modifier
                                    .fillMaxSize()
                                    .padding(innerPadding)
                            }
                        ) {
                            composable(ROUTE_HUB) {
                                StudioHubScreen(
                                    projects = projects,
                                    onNewReelClick = {
                                        viewModel.resetDraft()
                                        navigateTopLevel(ROUTE_CREATE)
                                    },
                                    onTemplateClick = { template ->
                                        viewModel.applyStarterTemplate(template)
                                        navigateTopLevel(ROUTE_CREATE)
                                    },
                                    onOpenProject = { id ->
                                        viewModel.selectProject(id)
                                        navController.navigate("editor/$id")
                                    },
                                    onDeleteProject = viewModel::deleteProject,
                                    modifier = Modifier.widthIn(max = 920.dp)
                                )
                            }

                            composable(ROUTE_CREATE) {
                                CreateReelScreen(
                                    draft = draft,
                                    onUpdateDraft = viewModel::updateDraft,
                                    onImportCodeFile = viewModel::importCodeFile,
                                    onAttachAssets = viewModel::attachReferenceAssets,
                                    onRemoveAsset = viewModel::removeReferenceAsset,
                                    onGenerateAiReel = viewModel::generateAiReel,
                                    onCreateManualReel = {
                                        viewModel.createManualTimelineProject { id ->
                                            navController.navigate("editor/$id")
                                        }
                                    },
                                    modifier = Modifier.widthIn(max = 820.dp)
                                )
                            }

                            composable(
                                route = ROUTE_EDITOR,
                                arguments = listOf(navArgument("projectId") { type = NavType.LongType })
                            ) { backStack ->
                                val projectId = backStack.arguments?.getLong("projectId") ?: return@composable
                                LaunchedEffect(projectId) {
                                    viewModel.selectProject(projectId)
                                }
                                TimelineEditorScreen(
                                    details = activeProject,
                                    remixingClipId = remixingClipId,
                                    onBack = { navController.popBackStack() },
                                    onOpenExportSheet = {
                                        viewModel.dismissExportState()
                                        showExportSheet = true
                                    },
                                    onUpdateProjectFormat = viewModel::updateProjectFormat,
                                    onAddVisualScene = viewModel::addVisualScene,
                                    onAddCodeClip = viewModel::addCodeClip,
                                    onAddTextOverlay = viewModel::addTextOverlay,
                                    onUpdateClip = viewModel::updateClip,
                                    onDeleteClip = viewModel::deleteClip,
                                    onDuplicateClip = viewModel::duplicateClip,
                                    onSplitVisualClip = viewModel::splitVisualClipAtPlayhead,
                                    onMoveVisualClip = viewModel::moveVisualClip,
                                    onAiRemixClip = viewModel::remixClipWithAi,
                                    onUpdateOverlay = viewModel::updateOverlay,
                                    onDeleteOverlay = viewModel::deleteOverlay
                                )
                            }

                            composable(ROUTE_EXPORTS) {
                                ExportsHistoryScreen(
                                    renderJobs = renderJobs,
                                    onSaveToGallery = viewModel::saveExportToGallery,
                                    onShareMp4 = ::shareMp4File,
                                    onDeleteJob = viewModel::deleteRenderJob,
                                    modifier = Modifier.widthIn(max = 860.dp)
                                )
                            }

                            composable(ROUTE_SETTINGS) {
                                SettingsScreen(
                                    settings = settings,
                                    apiCacheCount = apiCacheCount,
                                    serverHealth = serverHealth,
                                    onThemeModeChange = viewModel::setThemeMode,
                                    onSaveAndTestRemoteApi = viewModel::saveAndTestRemoteApi,
                                    onClearApiCache = viewModel::clearApiCache,
                                    onSaveExportDefaults = viewModel::saveExportDefaults,
                                    modifier = Modifier.widthIn(max = 820.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Real-Time AI Storyboard Generation Progress Overlay
            GenerationProgressDialog(
                state = generationState,
                onCancel = viewModel::cancelGeneration,
                onRetry = viewModel::generateAiReel,
                onDismissError = viewModel::dismissGenerationState
            )

            // Export Config + Real-Time Frame Render Progress Modal
            val projectForExport = activeProject
            if (showExportSheet && projectForExport != null) {
                ExportStudioBottomSheet(
                    details = projectForExport,
                    exportState = exportState,
                    remoteBaseUrl = settings.remoteApiBaseUrl,
                    onDismiss = {
                        showExportSheet = false
                        viewModel.dismissExportState()
                    },
                    onStartExport = { res, ratio, fps, engine ->
                        viewModel.startExport(projectForExport, res, ratio, fps, engine)
                    },
                    onCancelExport = viewModel::cancelExport,
                    onSaveToGallery = viewModel::saveExportToGallery,
                    onShareMp4 = ::shareMp4File,
                    onOpenExportsHistory = {
                        showExportSheet = false
                        viewModel.dismissExportState()
                        navigateTopLevel(ROUTE_EXPORTS)
                    }
                )
            }
        }
    }
}
